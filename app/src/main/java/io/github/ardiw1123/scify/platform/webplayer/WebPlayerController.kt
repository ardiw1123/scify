package io.github.ardiw1123.scify.platform.webplayer

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import io.github.ardiw1123.scify.BuildConfig
import io.github.ardiw1123.scify.data.SettingsRepository
import io.github.ardiw1123.scify.domain.clock.Clock
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.SignalSource
import io.github.ardiw1123.scify.domain.model.TrackRepeatCommand
import io.github.ardiw1123.scify.domain.model.TrackRepeatSnapshot
import io.github.ardiw1123.scify.domain.model.WebPlayerDisplayMode
import io.github.ardiw1123.scify.domain.model.WebPlayerUiState
import io.github.ardiw1123.scify.domain.model.WebRepeatMode
import io.github.ardiw1123.scify.domain.model.resolveNextDisplayMode
import io.github.ardiw1123.scify.domain.player.TrackRepeatStateMachine
import io.github.ardiw1123.scify.platform.permission.PermissionChecker
import io.github.ardiw1123.scify.runtime.ProtectionCoordinator
import io.github.ardiw1123.scify.service.WebPlayerForegroundService
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError

class WebPlayerController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val settingsRepository: SettingsRepository,
    private val protectionCoordinator: ProtectionCoordinator,
    private val permissionChecker: PermissionChecker,
    private val onStartOrSyncService: (Context) -> Boolean = {
        WebPlayerForegroundService.startOrSync(it)
    },
    private val onStopService: (Context) -> Unit = {
        WebPlayerForegroundService.stopService(it)
    },
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()
    private val repeatStateMachine = TrackRepeatStateMachine()

    private var geckoRuntime: GeckoRuntime? = null
    @Volatile
    private var geckoSession: GeckoSession? = null
    private var registeredExtension: WebExtension? = null
    private var attachedViewRef: WeakReference<GeckoView>? = null
    private var bridgePort: WebExtension.Port? = null
    private var activeMediaSession: MediaSession? = null

    private var sessionActive = false
    private var sessionGeneration = 0L
    private var serviceStarted = false
    private var contentProcessDead = false
    private var lastProcessRecoveryMs = Long.MIN_VALUE / 4
    private var latestAutoMuteEnabled = false
    private var lastBridgeSnapshotMs = Long.MIN_VALUE / 4
    private var lastAutoRepeatCommandMs = Long.MIN_VALUE / 4
    private var lastAutoRepeatCommandMode: WebRepeatMode? = null

    private var fallbackTitle = ""
    private var fallbackArtist = ""
    private var fallbackAlbum = ""
    private var fallbackDurationMs = 0L
    private var fallbackPositionMs = 0L
    private var fallbackIsPlaying = false

    private val _uiState = MutableStateFlow(WebPlayerUiState())
    val uiState: StateFlow<WebPlayerUiState> = _uiState.asStateFlow()

    private val navigationDelegate = object : GeckoSession.NavigationDelegate {
        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny> {
            val allowed = WebPlayerNavigationPolicy.isAllowedNavigation(
                uri = request.uri,
                allowLoopbackDebug = BuildConfig.DEBUG,
            )
            return GeckoResult.fromValue(if (allowed) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        }

        override fun onNewSession(
            session: GeckoSession,
            uri: String,
        ): GeckoResult<GeckoSession>? {
            if (WebPlayerNavigationPolicy.isAllowedNavigation(uri, BuildConfig.DEBUG)) {
                session.loadUri(uri)
            }
            return null
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            synchronized(stateLock) {
                _uiState.value = _uiState.value.copy(canGoBack = canGoBack)
            }
        }

        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: List<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            if (session !== geckoSession) return
            if (!url.isNullOrBlank()) {
                val onPlayerOrigin = WebPlayerNavigationPolicy.isSpotifyPlayerOrigin(url, BuildConfig.DEBUG)
                val idleSignal = synchronized(stateLock) {
                    if (onPlayerOrigin) {
                        _uiState.value = _uiState.value.copy(pageUrl = url)
                        null
                    } else {
                        resetFallbackPlaybackLocked()
                        _uiState.value = _uiState.value.copy(
                            pageUrl = url,
                            isSecureConnection = false,
                            isLoggedIn = false,
                            isPlaying = false,
                            isAd = false,
                            controlsAvailable = false,
                            shuffleControlAvailable = false,
                            repeatControlAvailable = false,
                            isRemoteConnectPlayback = false,
                        )
                        buildIdleResetSignalLocked(clock.nowEpochMs())
                    }
                }
                idleSignal?.let { protectionCoordinator.onPlaybackSignal(it) }
            }
        }

        override fun onLoadError(
            session: GeckoSession,
            uri: String?,
            error: WebRequestError,
        ): GeckoResult<String>? {
            if (session !== geckoSession) return null
            val idleSignal = synchronized(stateLock) {
                resetFallbackPlaybackLocked()
                _uiState.value = _uiState.value.copy(
                    pageUrl = "",
                    isSecureConnection = false,
                    isPlaying = false,
                    isAd = false,
                    pageLoading = false,
                    errorMessage = "Load failed (error ${error.code})",
                )
                buildIdleResetSignalLocked(clock.nowEpochMs())
            }
            idleSignal?.let { protectionCoordinator.onPlaybackSignal(it) }
            return null
        }
    }

    private val permissionDelegate = object : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: GeckoSession.PermissionDelegate.ContentPermission,
        ): GeckoResult<Int> {
            val origin = perm.uri.orEmpty()
            val allowed = when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> {
                    WebPlayerNavigationPolicy.isAllowedDrmOrigin(origin, BuildConfig.DEBUG)
                }
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                -> {
                    WebPlayerNavigationPolicy.isAllowedAutoplayOrigin(origin, BuildConfig.DEBUG)
                }
                else -> false
            }
            val decision = if (allowed) {
                GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
            } else {
                GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
            }
            return GeckoResult.fromValue(decision)
        }

        override fun onMediaPermissionRequest(
            session: GeckoSession,
            uri: String,
            video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
            audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
            callback: GeckoSession.PermissionDelegate.MediaCallback,
        ) {
            callback.reject()
        }
    }

    private val progressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onSecurityChange(
            session: GeckoSession,
            securityInfo: GeckoSession.ProgressDelegate.SecurityInformation,
        ) {
            if (session !== geckoSession) return
            synchronized(stateLock) {
                _uiState.value = _uiState.value.copy(
                    isSecureConnection = securityInfo.isSecure,
                )
            }
        }

        override fun onPageStart(session: GeckoSession, url: String) {
            if (session !== geckoSession) return
            val onPlayerOrigin = WebPlayerNavigationPolicy.isSpotifyPlayerOrigin(url, BuildConfig.DEBUG)
            val idleSignal = synchronized(stateLock) {
                if (onPlayerOrigin) {
                    _uiState.value = _uiState.value.copy(
                        pageLoading = true,
                        pageUrl = url,
                        isSecureConnection = false,
                        errorMessage = null,
                    )
                    null
                } else {
                    resetFallbackPlaybackLocked()
                    _uiState.value = _uiState.value.copy(
                        pageLoading = true,
                        pageUrl = url,
                        isSecureConnection = false,
                        isLoggedIn = false,
                        isPlaying = false,
                        isAd = false,
                        controlsAvailable = false,
                        shuffleControlAvailable = false,
                        repeatControlAvailable = false,
                        isRemoteConnectPlayback = false,
                        errorMessage = null,
                    )
                    buildIdleResetSignalLocked(clock.nowEpochMs())
                }
            }
            idleSignal?.let { protectionCoordinator.onPlaybackSignal(it) }
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            if (session !== geckoSession) return
            synchronized(stateLock) {
                _uiState.value = _uiState.value.copy(pageLoading = false)
            }
        }
    }

    private val contentDelegate = object : GeckoSession.ContentDelegate {
        override fun onCrash(session: GeckoSession) {
            handleContentProcessTerminated(session)
        }

        override fun onKill(session: GeckoSession) {
            handleContentProcessTerminated(session)
        }

        override fun onFirstComposite(session: GeckoSession) {
            synchronized(stateLock) {
                contentProcessDead = false
                _uiState.value = _uiState.value.copy(pageLoading = false)
            }
        }
    }

    private val mediaSessionDelegate = object : MediaSession.Delegate {
        override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
            if (session !== geckoSession) return
            synchronized(stateLock) {
                if (!isOnActivePlayerOriginLocked()) return@synchronized
                activeMediaSession = mediaSession
            }
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            if (session !== geckoSession) return
            val nowMs = clock.nowEpochMs()
            val fallbackSignal = synchronized(stateLock) {
                if (activeMediaSession === mediaSession) {
                    activeMediaSession = null
                }
                if (!isOnActivePlayerOriginLocked()) return@synchronized null
                fallbackIsPlaying = false
                if (!shouldUseFallbackLocked(nowMs)) {
                    null
                } else {
                    _uiState.value = _uiState.value.copy(isPlaying = false)
                    buildFallbackSignalLocked(nowMs)
                }
            }
            fallbackSignal?.let { protectionCoordinator.onPlaybackSignal(it) }
        }

        override fun onMetadata(
            session: GeckoSession,
            mediaSession: MediaSession,
            metadata: MediaSession.Metadata,
        ) {
            if (session !== geckoSession) return
            val nowMs = clock.nowEpochMs()
            val fallbackSignal = synchronized(stateLock) {
                if (!isOnActivePlayerOriginLocked()) return@synchronized null
                activeMediaSession = mediaSession
                fallbackTitle = WebPlayerBridgeParser.sanitizeMetadataField(metadata.title.orEmpty())
                fallbackArtist = WebPlayerBridgeParser.sanitizeMetadataField(metadata.artist.orEmpty())
                fallbackAlbum = WebPlayerBridgeParser.sanitizeMetadataField(metadata.album.orEmpty())
                if (!shouldUseFallbackLocked(nowMs)) {
                    null
                } else {
                    _uiState.value = _uiState.value.copy(
                        title = fallbackTitle,
                        artist = fallbackArtist,
                        album = fallbackAlbum,
                    )
                    buildFallbackSignalLocked(nowMs)
                }
            }
            fallbackSignal?.let { protectionCoordinator.onPlaybackSignal(it) }
        }

        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            if (session !== geckoSession) return
            val nowMs = clock.nowEpochMs()
            val fallbackSignal = synchronized(stateLock) {
                if (!isOnActivePlayerOriginLocked()) return@synchronized null
                activeMediaSession = mediaSession
                fallbackIsPlaying = true
                if (!shouldUseFallbackLocked(nowMs)) {
                    null
                } else {
                    _uiState.value = _uiState.value.copy(isPlaying = true)
                    buildFallbackSignalLocked(nowMs)
                }
            }
            fallbackSignal?.let {
                protectionCoordinator.onPlaybackSignal(it)
                maybeStartForegroundService()
            }
        }

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
            if (session !== geckoSession) return
            val nowMs = clock.nowEpochMs()
            val fallbackSignal = synchronized(stateLock) {
                if (!isOnActivePlayerOriginLocked()) return@synchronized null
                activeMediaSession = mediaSession
                fallbackIsPlaying = false
                if (!shouldUseFallbackLocked(nowMs)) {
                    null
                } else {
                    _uiState.value = _uiState.value.copy(isPlaying = false)
                    buildFallbackSignalLocked(nowMs)
                }
            }
            fallbackSignal?.let { protectionCoordinator.onPlaybackSignal(it) }
        }

        override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
            if (session !== geckoSession) return
            val nowMs = clock.nowEpochMs()
            val fallbackSignal = synchronized(stateLock) {
                if (!isOnActivePlayerOriginLocked()) return@synchronized null
                activeMediaSession = mediaSession
                fallbackIsPlaying = false
                if (!shouldUseFallbackLocked(nowMs)) {
                    null
                } else {
                    _uiState.value = _uiState.value.copy(isPlaying = false)
                    buildFallbackSignalLocked(nowMs)
                }
            }
            fallbackSignal?.let { protectionCoordinator.onPlaybackSignal(it) }
        }

        override fun onPositionState(
            session: GeckoSession,
            mediaSession: MediaSession,
            state: MediaSession.PositionState,
        ) {
            if (session !== geckoSession) return
            val nowMs = clock.nowEpochMs()
            synchronized(stateLock) {
                if (!isOnActivePlayerOriginLocked()) return@synchronized
                activeMediaSession = mediaSession
                fallbackDurationMs = secondsToMs(state.duration)
                fallbackPositionMs = secondsToMs(state.position)
                if (shouldUseFallbackLocked(nowMs)) {
                    _uiState.value = _uiState.value.copy(
                        durationMs = fallbackDurationMs,
                        positionMs = fallbackPositionMs,
                    )
                }
            }
        }
    }

    private val webExtensionMessageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            val previousPort = synchronized(stateLock) {
                val prev = bridgePort
                bridgePort = port
                _uiState.value = _uiState.value.copy(bridgeConnected = true)
                prev
            }
            if (previousPort != null && previousPort !== port) {
                runCatching { previousPort.disconnect() }
            }
            port.setDelegate(webExtensionPortDelegate)
        }

        override fun onMessage(
            nativeApp: String,
            message: Any,
            sender: WebExtension.MessageSender,
        ): GeckoResult<Any>? {
            if (nativeApp != WEB_EXTENSION_NATIVE_APP) {
                return null
            }
            val senderSession = sender.session
            if (senderSession != null && senderSession !== geckoSession) {
                return null
            }
            handleRawBridgeMessage(message)
            return null
        }
    }

    private val webExtensionPortDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val isCurrent = synchronized(stateLock) { bridgePort === port }
            if (!isCurrent) {
                return
            }
            handleRawBridgeMessage(message)
        }

        override fun onDisconnect(port: WebExtension.Port) {
            val idleSignal = synchronized(stateLock) {
                if (bridgePort === port) {
                    bridgePort = null
                    resetFallbackPlaybackLocked()
                    _uiState.value = _uiState.value.copy(
                        bridgeConnected = false,
                        isPlaying = false,
                        isAd = false,
                        controlsAvailable = false,
                        shuffleControlAvailable = false,
                        repeatControlAvailable = false,
                        isRemoteConnectPlayback = false,
                    )
                    buildIdleResetSignalLocked(clock.nowEpochMs())
                } else {
                    null
                }
            }
            idleSignal?.let { protectionCoordinator.onPlaybackSignal(it) }
        }
    }

    init {
        scope.launch {
            settingsRepository.settings
                .map { it.defaultRepeatCount to it.webPlayerAutoMuteEnabled }
                .distinctUntilChanged()
                .collect { (defaultRepeatCount, autoMuteEnabled) ->
                    val output = synchronized(stateLock) {
                        latestAutoMuteEnabled = autoMuteEnabled
                        val out = repeatStateMachine.setTargetCount(defaultRepeatCount)
                        applyRepeatSnapshotLocked(out.snapshot)
                        _uiState.value = _uiState.value.copy(autoMuteEnabled = autoMuteEnabled)
                        out
                    }
                    executeRepeatCommands(output.commands)
                    syncAutoMuteToCoordinator()
                }
        }
        scope.launch {
            protectionCoordinator.webPlayerProtectionState.collect { protectionState ->
                val shouldStopForRevocation = synchronized(stateLock) {
                    _uiState.value = _uiState.value.copy(
                        adMuted = protectionState.managedMuteActive,
                        manualOverrideActive = protectionState.manualOverrideActive,
                    )
                    sessionActive
                } && !permissionChecker.checkStatus().allRequiredGranted
                if (shouldStopForRevocation) {
                    stopSession()
                }
            }
        }
    }

    fun ensureInitialized() {
        runOnMainThread {
            initOnMainThread(initialUrl = SPOTIFY_WEB_PLAYER_URL)
        }
    }

    fun openLoginWebView() {
        synchronized(stateLock) {
            _uiState.value = _uiState.value.copy(
                displayMode = WebPlayerDisplayMode.LoginWebView,
                errorMessage = null,
            )
        }
        runOnMainThread {
            val session = initOnMainThread(initialUrl = SPOTIFY_LOGIN_URL)
            val shouldLoadLoginUrl = synchronized(stateLock) {
                val currentUrl = _uiState.value.pageUrl
                val isHttpsPlayer = currentUrl.startsWith("https://open.spotify.com", ignoreCase = true)
                isHttpsPlayer && !_uiState.value.isLoggedIn && !_uiState.value.controlsAvailable
            }
            if (shouldLoadLoginUrl) {
                session.loadUri(SPOTIFY_LOGIN_URL)
            }
        }
    }

    fun closeLoginWebView() {
        synchronized(stateLock) {
            val nextMode = if (_uiState.value.isLoggedIn || _uiState.value.controlsAvailable) {
                WebPlayerDisplayMode.NativeDashboard
            } else {
                WebPlayerDisplayMode.AuthGate
            }
            _uiState.value = _uiState.value.copy(displayMode = nextMode)
        }
    }

    fun showManualWebView() {
        synchronized(stateLock) {
            _uiState.value = _uiState.value.copy(displayMode = WebPlayerDisplayMode.ManualWebView)
        }
        runOnMainThread {
            initOnMainThread(initialUrl = SPOTIFY_WEB_PLAYER_URL)
        }
    }

    fun hideManualWebView() {
        synchronized(stateLock) {
            val nextMode = if (_uiState.value.isLoggedIn || _uiState.value.controlsAvailable) {
                WebPlayerDisplayMode.NativeDashboard
            } else {
                WebPlayerDisplayMode.AuthGate
            }
            _uiState.value = _uiState.value.copy(displayMode = nextMode)
        }
    }

    fun reconnectSession() {
        runOnMainThread {
            val session = initOnMainThread(initialUrl = SPOTIFY_WEB_PLAYER_URL)
            val view = attachedViewRef?.get()
            if (view != null && view.session !== session) {
                if (view.session != null) {
                    view.releaseSession()
                }
                view.setSession(session)
            }
        }
    }

    fun attachView(view: GeckoView) {
        runOnMainThread {
            val recoveryUrl = currentRecoveryUrl()
            val needsRecreate = synchronized(stateLock) { contentProcessDead }
            val session = if (needsRecreate) {
                recreateSessionOnMainThread(recoveryUrl) ?: initOnMainThread(initialUrl = SPOTIFY_WEB_PLAYER_URL)
            } else {
                initOnMainThread(initialUrl = SPOTIFY_WEB_PLAYER_URL)
            }
            val previousView = attachedViewRef?.get()
            if (previousView != null && previousView !== view && previousView.session === session) {
                previousView.releaseSession()
            }
            if (view.session !== session) {
                if (view.session != null) {
                    view.releaseSession()
                }
                view.setSession(session)
            }
            attachedViewRef = WeakReference(view)
            session.setActive(true)
            view.requestNewSurface()
        }
    }

    fun onBrowserVisibilityChanged(visible: Boolean) {
        if (!visible) {
            return
        }
        runOnMainThread {
            val shouldRecreate = synchronized(stateLock) { sessionActive && contentProcessDead }
            if (shouldRecreate) {
                recreateSessionOnMainThread(currentRecoveryUrl())
                return@runOnMainThread
            }
            geckoSession?.takeIf { it.isOpen }?.setActive(true)
            attachedViewRef?.get()?.requestNewSurface()
        }
    }

    fun detachView(view: GeckoView) {
        runOnMainThread {
            if (attachedViewRef?.get() === view) {
                attachedViewRef = null
            }
            val currentViewSession = view.session
            if (currentViewSession != null && (geckoSession == null || currentViewSession === geckoSession)) {
                view.releaseSession()
            }
        }
    }

    fun toggleShuffle() {
        val nextEnabled = synchronized(stateLock) { !_uiState.value.shuffleEnabled }
        sendBridgeCommand(type = COMMAND_SET_SHUFFLE, enabled = nextEnabled)
    }

    fun toggleRepeat() {
        val output = synchronized(stateLock) {
            val nextEnabled = !repeatStateMachine.snapshot.repeatEnabled
            repeatStateMachine.setRepeatEnabled(nextEnabled).also {
                applyRepeatSnapshotLocked(it.snapshot)
            }
        }
        executeRepeatCommands(output.commands, isExplicitUserAction = true)
    }

    fun incrementRepeatTarget() {
        updateRepeatTargetBy(1)
    }

    fun decrementRepeatTarget() {
        updateRepeatTargetBy(-1)
    }

    fun setRepeatTarget(count: Int) {
        val (output, newTarget) = synchronized(stateLock) {
            val out = repeatStateMachine.setTargetCount(count)
            applyRepeatSnapshotLocked(out.snapshot)
            out to out.snapshot.targetCount
        }
        executeRepeatCommands(output.commands, isExplicitUserAction = true)
        scope.launch {
            settingsRepository.setDefaultRepeatCount(newTarget)
        }
    }

    fun resetRepeatTarget() {
        val (output, newTarget) = synchronized(stateLock) {
            val out = repeatStateMachine.resetRepeatToDefault()
            applyRepeatSnapshotLocked(out.snapshot)
            out to out.snapshot.targetCount
        }
        executeRepeatCommands(output.commands, isExplicitUserAction = true)
        scope.launch {
            settingsRepository.setDefaultRepeatCount(newTarget)
        }
    }

    fun toggleAutoMute() {
        val nextEnabled = synchronized(stateLock) {
            val updated = !latestAutoMuteEnabled
            latestAutoMuteEnabled = updated
            _uiState.value = _uiState.value.copy(autoMuteEnabled = updated)
            updated
        }
        syncAutoMuteToCoordinator()
        scope.launch {
            settingsRepository.setWebPlayerAutoMuteEnabled(nextEnabled)
        }
    }

    fun reload() {
        synchronized(stateLock) {
            _uiState.value = _uiState.value.copy(
                pageLoading = true,
                errorMessage = null,
            )
        }
        runOnMainThread {
            val session = geckoSession
            val (active, dead) = synchronized(stateLock) { sessionActive to contentProcessDead }
            if (session == null || !active || !session.isOpen || dead) {
                recreateSessionOnMainThread(currentRecoveryUrl())
            } else {
                session.setActive(true)
                attachedViewRef?.get()?.requestNewSurface()
                session.reload(GeckoSession.LOAD_FLAGS_BYPASS_CACHE)
            }
        }
    }

    fun goBack(): Boolean {
        if (!synchronized(stateLock) { _uiState.value.canGoBack }) {
            return false
        }
        val session = geckoSession ?: return false
        runOnMainThread {
            session.goBack()
        }
        return true
    }

    fun playPause() {
        val useBridge = synchronized(stateLock) {
            bridgePort != null && _uiState.value.controlsAvailable
        }
        if (useBridge && sendBridgeCommand(type = COMMAND_PLAY_PAUSE)) {
            return
        }
        runOnMainThread {
            val mediaSession = activeMediaSession ?: return@runOnMainThread
            if (_uiState.value.isPlaying) {
                mediaSession.pause()
            } else {
                mediaSession.play()
            }
        }
    }

    fun skipNext() {
        val useBridge = synchronized(stateLock) {
            bridgePort != null && _uiState.value.controlsAvailable
        }
        if (useBridge && sendBridgeCommand(type = COMMAND_NEXT)) {
            return
        }
        runOnMainThread {
            activeMediaSession?.nextTrack()
        }
    }

    fun skipPrevious() {
        val useBridge = synchronized(stateLock) {
            bridgePort != null && _uiState.value.controlsAvailable
        }
        if (useBridge && sendBridgeCommand(type = COMMAND_PREVIOUS)) {
            return
        }
        runOnMainThread {
            activeMediaSession?.previousTrack()
        }
    }

    fun stopSession() {
        val (portToDisconnect, capturedGeneration, autoMutePref, repeatTarget) = synchronized(stateLock) {
            sessionActive = false
            sessionGeneration += 1L
            serviceStarted = false
            val existingPort = bridgePort
            bridgePort = null
            lastBridgeSnapshotMs = Long.MIN_VALUE / 4
            lastAutoRepeatCommandMs = Long.MIN_VALUE / 4
            lastAutoRepeatCommandMode = null
            fallbackTitle = ""
            fallbackArtist = ""
            fallbackAlbum = ""
            fallbackDurationMs = 0L
            fallbackPositionMs = 0L
            fallbackIsPlaying = false
            val resetOutput = repeatStateMachine.reset()
            _uiState.value = WebPlayerUiState(
                initialized = false,
                displayMode = WebPlayerDisplayMode.AuthGate,
                isLoggedIn = false,
                repeatTargetCount = resetOutput.snapshot.targetCount,
                autoMuteEnabled = latestAutoMuteEnabled,
            )
            StopSessionSnapshot(
                port = existingPort,
                generation = sessionGeneration,
                autoMutePref = latestAutoMuteEnabled,
                repeatTarget = resetOutput.snapshot.targetCount,
            )
        }
        protectionCoordinator.setWebPlayerAutoMuteActive(false)
        onStopService(appContext)

        runOnMainThread {
            runCatching { portToDisconnect?.disconnect() }
            if (synchronized(stateLock) { sessionActive || sessionGeneration != capturedGeneration }) {
                return@runOnMainThread
            }
            activeMediaSession?.stop()
            activeMediaSession = null
            val session = geckoSession
            geckoSession = null
            val view = attachedViewRef?.get()
            attachedViewRef = null
            if (view != null && view.session != null && (session == null || view.session === session)) {
                view.releaseSession()
            }
            session?.stop()
            session?.close()
            synchronized(stateLock) {
                if (!sessionActive && sessionGeneration == capturedGeneration) {
                    _uiState.value = _uiState.value.copy(
                        initialized = false,
                        displayMode = WebPlayerDisplayMode.AuthGate,
                        isLoggedIn = false,
                        controlsAvailable = false,
                        shuffleControlAvailable = false,
                        repeatControlAvailable = false,
                        isRemoteConnectPlayback = false,
                        repeatTargetCount = repeatTarget,
                        autoMuteEnabled = autoMutePref,
                    )
                }
            }
        }
    }

    fun logoutAndClearSession() {
        stopSession()
        val capturedGeneration = synchronized(stateLock) { sessionGeneration }
        runOnMainThread {
            val flags = StorageController.ClearFlags.COOKIES or
                StorageController.ClearFlags.SITE_DATA or
                StorageController.ClearFlags.AUTH_SESSIONS or
                StorageController.ClearFlags.ALL_CACHES or
                StorageController.ClearFlags.DOM_STORAGES or
                StorageController.ClearFlags.SITE_SETTINGS
            val storageController = geckoRuntime?.storageController
            synchronized(stateLock) {
                if (sessionGeneration == capturedGeneration) {
                    _uiState.value = _uiState.value.copy(
                        displayMode = WebPlayerDisplayMode.AuthGate,
                        isLoggedIn = false,
                        controlsAvailable = false,
                        shuffleControlAvailable = false,
                        repeatControlAvailable = false,
                        isRemoteConnectPlayback = false,
                        pageUrl = "",
                        isSecureConnection = false,
                        errorMessage = null,
                    )
                }
            }
            if (storageController != null) {
                storageController.clearData(flags).accept(
                    { /* cleared */ },
                    { error ->
                        synchronized(stateLock) {
                            _uiState.value = _uiState.value.copy(
                                errorMessage = error?.message ?: "Failed to clear Spotify session data",
                            )
                        }
                    },
                )
            }
        }
    }

    @VisibleForTesting
    fun loadCustomUrlForTest(url: String) {
        if (!WebPlayerNavigationPolicy.isAllowedNavigation(url, BuildConfig.DEBUG)) {
            return
        }
        runOnMainThread {
            val existing = geckoSession?.takeIf { it.isOpen }
            if (existing == null) {
                initOnMainThread(initialUrl = url)
            } else {
                synchronized(stateLock) {
                    sessionActive = true
                    sessionGeneration += 1L
                    _uiState.value = _uiState.value.copy(
                        pageUrl = url,
                        errorMessage = null,
                    )
                }
                syncAutoMuteToCoordinator()
                existing.loadUri(url)
            }
        }
    }

    private fun handleContentProcessTerminated(session: GeckoSession) {
        val nowMs = clock.nowEpochMs()
        val (shouldRecover, recoveryUrl, capturedGeneration, idleSignal) = synchronized(stateLock) {
            if (geckoSession !== session) {
                return
            }
            contentProcessDead = true
            bridgePort = null
            resetFallbackPlaybackLocked()
            _uiState.value = _uiState.value.copy(
                bridgeConnected = false,
                isPlaying = false,
                isAd = false,
                isSecureConnection = false,
                controlsAvailable = false,
                shuffleControlAvailable = false,
                repeatControlAvailable = false,
                isRemoteConnectPlayback = false,
                pageLoading = false,
            )
            val canAutoRecover = sessionActive &&
                attachedViewRef?.get() != null &&
                (nowMs - lastProcessRecoveryMs) >= PROCESS_RECOVERY_COOLDOWN_MS
            if (canAutoRecover) {
                lastProcessRecoveryMs = nowMs
            }
            RecoveryPlan(
                shouldRecover = canAutoRecover,
                url = currentRecoveryUrlLocked(),
                generation = sessionGeneration,
                idleSignal = buildIdleResetSignalLocked(nowMs),
            )
        }
        idleSignal?.let { protectionCoordinator.onPlaybackSignal(it) }
        if (shouldRecover) {
            runOnMainThread {
                recreateSessionOnMainThread(recoveryUrl, expectedGeneration = capturedGeneration)
            }
        }
    }

    private fun recreateSessionOnMainThread(url: String, expectedGeneration: Long? = null): GeckoSession? {
        val existingPort = synchronized(stateLock) {
            if (expectedGeneration != null && (!sessionActive || sessionGeneration != expectedGeneration)) {
                return null
            }
            contentProcessDead = false
            val port = bridgePort
            bridgePort = null
            port
        }
        runCatching { existingPort?.disconnect() }
        activeMediaSession?.stop()
        activeMediaSession = null
        val oldSession = geckoSession
        geckoSession = null
        val view = attachedViewRef?.get()
        if (view != null && view.session != null && (oldSession == null || view.session === oldSession)) {
            view.releaseSession()
        }
        runCatching { oldSession?.stop() }
        runCatching { oldSession?.close() }
        val newSession = initOnMainThread(initialUrl = url)
        if (view != null) {
            if (view.session !== newSession) {
                view.setSession(newSession)
            }
            newSession.setActive(true)
            view.requestNewSurface()
        }
        return newSession
    }

    private fun currentRecoveryUrl(): String = synchronized(stateLock) {
        currentRecoveryUrlLocked()
    }

    private fun currentRecoveryUrlLocked(): String {
        val current = _uiState.value.pageUrl
        return if (
            current.isNotBlank() &&
            WebPlayerNavigationPolicy.isAllowedNavigation(current, BuildConfig.DEBUG)
        ) {
            current
        } else {
            SPOTIFY_WEB_PLAYER_URL
        }
    }

    private fun initOnMainThread(initialUrl: String): GeckoSession {
        val runtime = ensureRuntime()
        val isDead = synchronized(stateLock) { contentProcessDead }
        geckoSession?.takeIf { it.isOpen && !isDead }?.let { existing ->
            synchronized(stateLock) {
                sessionActive = true
                sessionGeneration += 1L
                _uiState.value = _uiState.value.copy(initialized = true)
            }
            existing.setActive(true)
            syncAutoMuteToCoordinator()
            return existing
        }

        val sessionSettings = GeckoSessionSettings.Builder()
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_DESKTOP)
            .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_DESKTOP)
            .suspendMediaWhenInactive(false)
            .allowJavascript(true)
            .build()

        val session = GeckoSession(sessionSettings).apply {
            this.navigationDelegate = this@WebPlayerController.navigationDelegate
            this.permissionDelegate = this@WebPlayerController.permissionDelegate
            this.progressDelegate = this@WebPlayerController.progressDelegate
            this.mediaSessionDelegate = this@WebPlayerController.mediaSessionDelegate
            this.contentDelegate = this@WebPlayerController.contentDelegate
            open(runtime)
            setPriorityHint(GeckoSession.PRIORITY_HIGH)
            setActive(true)
        }
        geckoSession = session

        synchronized(stateLock) {
            contentProcessDead = false
            sessionActive = true
            sessionGeneration += 1L
            _uiState.value = _uiState.value.copy(
                initialized = true,
                pageUrl = initialUrl,
                errorMessage = null,
            )
        }
        syncAutoMuteToCoordinator()

        if (WebPlayerNavigationPolicy.isAllowedNavigation(initialUrl, BuildConfig.DEBUG)) {
            session.loadUri(initialUrl)
        }
        return session
    }

    private fun ensureRuntime(): GeckoRuntime {
        geckoRuntime?.let { return it }
        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .consoleOutput(BuildConfig.DEBUG)
            .remoteDebuggingEnabled(BuildConfig.DEBUG)
            .build()
        val runtime = GeckoRuntime.create(appContext, runtimeSettings)
        geckoRuntime = runtime
        registerWebExtension(runtime)
        return runtime
    }

    private fun registerWebExtension(runtime: GeckoRuntime) {
        if (registeredExtension != null) {
            return
        }
        runtime.webExtensionController
            .ensureBuiltIn(WEB_EXTENSION_URI, WEB_EXTENSION_ID)
            .accept(
                { extension ->
                    if (extension != null) {
                        runOnMainThread {
                            extension.setMessageDelegate(
                                webExtensionMessageDelegate,
                                WEB_EXTENSION_NATIVE_APP,
                            )
                            registeredExtension = extension
                        }
                    }
                },
                { error ->
                    synchronized(stateLock) {
                        _uiState.value = _uiState.value.copy(
                            errorMessage = error?.message ?: "Failed to register Scify Web Bridge",
                        )
                    }
                },
            )
    }

    private fun handleRawBridgeMessage(message: Any) {
        val snapshot = WebPlayerBridgeParser.parseSnapshotJson(message.toString()) ?: return
        val nowMs = clock.nowEpochMs()

        val repeatOutput = synchronized(stateLock) {
            if (!sessionActive) {
                return
            }
            val currentState = _uiState.value
            val onPlayerOrigin = WebPlayerNavigationPolicy.isSpotifyPlayerOrigin(
                uri = currentState.pageUrl,
                allowLoopbackDebug = BuildConfig.DEBUG,
            )
            if (!onPlayerOrigin) {
                return
            }
            lastBridgeSnapshotMs = nowMs
            val output = repeatStateMachine.onPlaybackSnapshot(snapshot)
            val nextDisplayMode = resolveNextDisplayMode(
                current = currentState.displayMode,
                sessionActive = sessionActive,
                isLoggedIn = snapshot.isLoggedIn,
                controlsAvailable = snapshot.controlsAvailable,
                onSpotifyPlayerOrigin = true,
            )
            _uiState.value = currentState.copy(
                bridgeConnected = true,
                displayMode = nextDisplayMode,
                isLoggedIn = snapshot.isLoggedIn,
                controlsAvailable = snapshot.controlsAvailable,
                shuffleControlAvailable = snapshot.shuffleControlAvailable,
                repeatControlAvailable = snapshot.repeatControlAvailable,
                isRemoteConnectPlayback = snapshot.isRemoteConnectPlayback,
                title = snapshot.title,
                artist = snapshot.artist,
                album = snapshot.album,
                durationMs = snapshot.durationMs,
                positionMs = snapshot.positionMs,
                isPlaying = snapshot.isPlaying,
                isAd = snapshot.isAd,
                shuffleEnabled = snapshot.shuffleEnabled,
                repeatEnabled = output.snapshot.repeatEnabled,
                repeatTargetCount = output.snapshot.targetCount,
                repeatCurrentPlayIndex = output.snapshot.currentPlayIndex,
            )
            output
        }

        executeRepeatCommands(repeatOutput.commands)

        val signal = PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = snapshot.title.takeIf { it.isNotBlank() },
            artist = snapshot.artist.takeIf { it.isNotBlank() },
            album = snapshot.album.takeIf { it.isNotBlank() },
            mediaId = if (snapshot.isAd) WEB_AD_MEDIA_ID else null,
            durationMs = snapshot.durationMs,
            isPlaying = snapshot.isPlaying,
            timestampMs = nowMs,
            source = SignalSource.WebPlayer,
            playbackPositionMs = snapshot.positionMs,
        )
        protectionCoordinator.onPlaybackSignal(signal)

        if (snapshot.isPlaying) {
            maybeStartForegroundService()
        }
    }

    private fun executeRepeatCommands(
        commands: List<TrackRepeatCommand>,
        isExplicitUserAction: Boolean = false,
    ) {
        val nowMs = clock.nowEpochMs()
        for (command in commands) {
            when (command) {
                is TrackRepeatCommand.SetWebRepeatMode -> {
                    val shouldSkip = synchronized(stateLock) {
                        if (
                            !isExplicitUserAction &&
                            lastAutoRepeatCommandMode == command.mode &&
                            (nowMs - lastAutoRepeatCommandMs) < REPEAT_COMMAND_COOLDOWN_MS
                        ) {
                            true
                        } else {
                            lastAutoRepeatCommandMode = command.mode
                            lastAutoRepeatCommandMs = nowMs
                            false
                        }
                    }
                    if (!shouldSkip) {
                        sendBridgeCommand(
                            type = COMMAND_SET_REPEAT,
                            value = command.mode.toWireValue(),
                        )
                    }
                }
                TrackRepeatCommand.FallbackRestartTrack -> {
                    sendBridgeCommand(type = COMMAND_RESTART_TRACK)
                }
            }
        }
    }

    private fun sendBridgeCommand(
        type: String,
        value: String? = null,
        enabled: Boolean? = null,
        positionMs: Long? = null,
    ): Boolean {
        val port = synchronized(stateLock) { bridgePort } ?: return false
        val encoded = WebPlayerBridgeParser.encodeCommandJson(
            type = type,
            value = value,
            enabled = enabled,
            positionMs = positionMs,
        )
        val payload = JSONObject(encoded)
        runOnMainThread {
            runCatching {
                port.postMessage(payload)
            }
        }
        return true
    }

    private fun updateRepeatTargetBy(delta: Int) {
        val (output, newTarget) = synchronized(stateLock) {
            val out = repeatStateMachine.setTargetCount(repeatStateMachine.snapshot.targetCount + delta)
            applyRepeatSnapshotLocked(out.snapshot)
            out to out.snapshot.targetCount
        }
        executeRepeatCommands(output.commands, isExplicitUserAction = true)
        scope.launch {
            settingsRepository.setDefaultRepeatCount(newTarget)
        }
    }

    private fun applyRepeatSnapshotLocked(repeatSnapshot: TrackRepeatSnapshot) {
        _uiState.value = _uiState.value.copy(
            repeatEnabled = repeatSnapshot.repeatEnabled,
            repeatTargetCount = repeatSnapshot.targetCount,
            repeatCurrentPlayIndex = repeatSnapshot.currentPlayIndex,
        )
    }

    private fun syncAutoMuteToCoordinator() {
        val shouldActivate = synchronized(stateLock) {
            sessionActive && latestAutoMuteEnabled
        } && permissionChecker.checkStatus().allRequiredGranted
        protectionCoordinator.setWebPlayerAutoMuteActive(shouldActivate)
    }

    private fun maybeStartForegroundService() {
        val capturedGeneration = synchronized(stateLock) {
            if (!sessionActive || serviceStarted) {
                return
            }
            sessionGeneration
        }
        if (!permissionChecker.checkStatus().allRequiredGranted) {
            stopSession()
            return
        }
        if (!onStartOrSyncService(appContext)) {
            return
        }
        val shouldCancelStaleStart = synchronized(stateLock) {
            if (sessionActive && sessionGeneration == capturedGeneration) {
                serviceStarted = true
                false
            } else if (!sessionActive) {
                true
            } else {
                !serviceStarted
            }
        }
        if (shouldCancelStaleStart) {
            onStopService(appContext)
        }
    }

    private fun shouldUseFallbackLocked(nowMs: Long): Boolean {
        return sessionActive && !isBridgeFreshLocked(nowMs)
    }

    private fun isBridgeFreshLocked(nowMs: Long): Boolean {
        return bridgePort != null && (nowMs - lastBridgeSnapshotMs) <= BRIDGE_PRIORITY_WINDOW_MS
    }

    private fun buildFallbackSignalLocked(nowMs: Long): PlaybackSignal {
        return PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = fallbackTitle.takeIf { it.isNotBlank() },
            artist = fallbackArtist.takeIf { it.isNotBlank() },
            album = fallbackAlbum.takeIf { it.isNotBlank() },
            mediaId = null,
            durationMs = fallbackDurationMs,
            isPlaying = fallbackIsPlaying,
            timestampMs = nowMs,
            source = SignalSource.WebPlayer,
            playbackPositionMs = fallbackPositionMs,
        )
    }

    private fun isOnActivePlayerOriginLocked(): Boolean {
        return sessionActive && WebPlayerNavigationPolicy.isSpotifyPlayerOrigin(
            uri = _uiState.value.pageUrl,
            allowLoopbackDebug = BuildConfig.DEBUG,
        )
    }

    private fun resetFallbackPlaybackLocked() {
        fallbackTitle = ""
        fallbackArtist = ""
        fallbackAlbum = ""
        fallbackDurationMs = 0L
        fallbackPositionMs = 0L
        fallbackIsPlaying = false
    }

    private fun buildIdleResetSignalLocked(nowMs: Long): PlaybackSignal? {
        if (!sessionActive) return null
        return PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = null,
            artist = null,
            album = null,
            mediaId = null,
            durationMs = 0L,
            isPlaying = false,
            timestampMs = nowMs,
            source = SignalSource.WebPlayer,
            playbackPositionMs = 0L,
        )
    }

    private fun secondsToMs(seconds: Double): Long {
        if (!seconds.isFinite() || seconds <= 0.0) {
            return 0L
        }
        val maxSeconds = WebPlayerBridgeParser.MAX_TRACK_DURATION_MS / 1000.0
        return (seconds.coerceAtMost(maxSeconds) * 1000.0).toLong()
    }

    private data class RecoveryPlan(
        val shouldRecover: Boolean,
        val url: String,
        val generation: Long,
        val idleSignal: PlaybackSignal?,
    )

    private fun WebRepeatMode.toWireValue(): String = when (this) {
        WebRepeatMode.Off -> "off"
        WebRepeatMode.Context -> "context"
        WebRepeatMode.Track -> "track"
    }

    private inline fun runOnMainThread(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }

    private data class StopSessionSnapshot(
        val port: WebExtension.Port?,
        val generation: Long,
        val autoMutePref: Boolean,
        val repeatTarget: Int,
    )

    companion object {
        const val SPOTIFY_WEB_PLAYER_URL = "https://open.spotify.com/"
        const val SPOTIFY_LOGIN_URL = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
        const val WEB_EXTENSION_URI = "resource://android/assets/scify_web_bridge/"
        const val WEB_EXTENSION_ID = "scify-web-bridge@scify.local"
        const val WEB_EXTENSION_NATIVE_APP = "scify_bridge"

        private const val WEB_AD_MEDIA_ID = "spotify:ad:web"
        private const val BRIDGE_PRIORITY_WINDOW_MS = 3_000L
        private const val REPEAT_COMMAND_COOLDOWN_MS = 1_200L
        private const val PROCESS_RECOVERY_COOLDOWN_MS = 5_000L

        private const val COMMAND_SET_SHUFFLE = "setShuffle"
        private const val COMMAND_SET_REPEAT = "setRepeat"
        private const val COMMAND_PLAY_PAUSE = "playPause"
        private const val COMMAND_NEXT = "next"
        private const val COMMAND_PREVIOUS = "previous"
        private const val COMMAND_RESTART_TRACK = "restartTrack"
    }
}
