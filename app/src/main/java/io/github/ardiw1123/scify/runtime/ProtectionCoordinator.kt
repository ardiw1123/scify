package io.github.ardiw1123.scify.runtime

import io.github.ardiw1123.scify.data.ActivityRepository
import io.github.ardiw1123.scify.data.ScifySettings
import io.github.ardiw1123.scify.data.SettingsRepository
import io.github.ardiw1123.scify.data.toDetectionSettings
import io.github.ardiw1123.scify.domain.clock.Clock
import io.github.ardiw1123.scify.domain.detector.AdDetectorStateMachine
import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.DetectionSettings
import io.github.ardiw1123.scify.domain.model.DetectorCommand
import io.github.ardiw1123.scify.domain.model.DetectorSnapshot
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.domain.model.SignalSource
import io.github.ardiw1123.scify.platform.audio.VolumeController
import io.github.ardiw1123.scify.platform.permission.PermissionChecker
import io.github.ardiw1123.scify.platform.spotify.SpotifyBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ProtectionUiState(
    val protectionState: ProtectionState = ProtectionState.Stopped,
    val classification: PlaybackClassification = PlaybackClassification.Idle,
    val managedMuteActive: Boolean = false,
    val manualOverrideActive: Boolean = false,
    val emergencyMuted: Boolean = false,
    val currentTitle: String = "",
    val currentArtist: String = "",
    val currentAlbum: String = "",
    val currentDurationMs: Long = 0L,
    val isSpotifyPlaying: Boolean = false,
    val lastReason: AdMatchReason = AdMatchReason.PlaybackInactive,
    val permissionRevokedError: Boolean = false,
)

data class WebPlayerProtectionUiState(
    val autoMuteEnabled: Boolean = false,
    val classification: PlaybackClassification = PlaybackClassification.Idle,
    val managedMuteActive: Boolean = false,
    val manualOverrideActive: Boolean = false,
    val lastReason: AdMatchReason = AdMatchReason.PlaybackInactive,
)

class ProtectionCoordinator(
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val settingsRepository: SettingsRepository,
    private val activityRepository: ActivityRepository,
    private val volumeController: VolumeController,
    private val spotifyBridge: SpotifyBridge,
    private val permissionChecker: PermissionChecker,
    private val onProtectionStateSideEffect: (ProtectionState, ProtectionUiState) -> Unit = { _, _ -> },
    private val stateMachine: AdDetectorStateMachine = AdDetectorStateMachine(),
    private val webPlayerStateMachine: AdDetectorStateMachine = AdDetectorStateMachine(),
) {
    private val stateLock = Any()
    private var debounceJob: Job? = null
    private var webPlayerDebounceJob: Job? = null
    private var trackEndJob: Job? = null
    private var boundarySilenceJob: Job? = null
    private var lastMediaSessionSignalMs: Long = Long.MIN_VALUE / 4
    private var lastWebPlayerActiveSignalMs: Long = Long.MIN_VALUE / 4

    private val latestSettings: StateFlow<ScifySettings> = settingsRepository.settings.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = ScifySettings(),
    )

    private val persistenceChannel = Channel<DetectorCommand>(
        capacity = PERSISTENCE_CHANNEL_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private val _uiState = MutableStateFlow(ProtectionUiState())
    val uiState: StateFlow<ProtectionUiState> = _uiState.asStateFlow()

    private val _webPlayerProtectionState = MutableStateFlow(WebPlayerProtectionUiState())
    val webPlayerProtectionState: StateFlow<WebPlayerProtectionUiState> =
        _webPlayerProtectionState.asStateFlow()

    fun currentDetectionSettings(): DetectionSettings = latestSettings.value.toDetectionSettings()

    init {
        scope.launch {
            for (command in persistenceChannel) {
                when (command) {
                    is DetectorCommand.LogDiagnostic -> {
                        activityRepository.appendDiagnostic(command.entry)
                    }
                    is DetectorCommand.RecordMutedAd -> {
                        activityRepository.recordAdMuted(
                            estimatedDurationMs = command.estimatedDurationMs,
                            timestampMs = command.timestampMs,
                        )
                    }
                    else -> Unit
                }
            }
        }
        scope.launch {
            volumeController.observeManualOverride().collect {
                onManualOverrideDetected()
            }
        }
    }

    fun activate() {
        val status = permissionChecker.checkStatus()
        if (!status.allRequiredGranted) {
            onPermissionRevoked()
            return
        }

        val currentSettings = latestSettings.value
        val updatedState = synchronized(stateLock) {
            val output = stateMachine.onProtectionStateChanged(
                newState = ProtectionState.Active,
                settings = currentSettings.toDetectionSettings(),
                timestampMs = clock.nowEpochMs(),
            )
            executeCommandsLocked(output.commands)
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = _uiState.value.emergencyMuted,
                permissionRevokedError = false,
            )
            _uiState.value = next
            next
        }

        if (currentSettings.autoLaunchSpotifyOnActivate) {
            spotifyBridge.openSpotify()
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun pause() {
        val currentSettings = latestSettings.value.toDetectionSettings()
        val updatedState = synchronized(stateLock) {
            cancelDebounceLocked()
            cancelBoundaryJobsLocked()
            lastMediaSessionSignalMs = Long.MIN_VALUE / 4
            val output = stateMachine.onProtectionStateChanged(
                newState = ProtectionState.Paused,
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            val restored = executeCommandsLocked(output.commands)
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored) false else _uiState.value.emergencyMuted,
                permissionRevokedError = _uiState.value.permissionRevokedError,
            )
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun resume() {
        val status = permissionChecker.checkStatus()
        if (!status.allRequiredGranted) {
            onPermissionRevoked()
            return
        }

        val currentSettings = latestSettings.value.toDetectionSettings()
        val updatedState = synchronized(stateLock) {
            val output = stateMachine.onProtectionStateChanged(
                newState = ProtectionState.Active,
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            executeCommandsLocked(output.commands)
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = _uiState.value.emergencyMuted,
                permissionRevokedError = false,
            )
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun stop() {
        val currentSettings = latestSettings.value.toDetectionSettings()
        val updatedState = synchronized(stateLock) {
            cancelDebounceLocked()
            cancelBoundaryJobsLocked()
            lastMediaSessionSignalMs = Long.MIN_VALUE / 4
            val output = stateMachine.onProtectionStateChanged(
                newState = ProtectionState.Stopped,
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            val restored = executeCommandsLocked(output.commands)
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored) false else _uiState.value.emergencyMuted,
                permissionRevokedError = false,
            )
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun setWebPlayerAutoMuteActive(active: Boolean) {
        val currentSettings = latestSettings.value.toDetectionSettings()
        val targetState = if (active) ProtectionState.Active else ProtectionState.Stopped
        synchronized(stateLock) {
            if (!active) {
                cancelWebPlayerDebounceLocked()
                lastWebPlayerActiveSignalMs = Long.MIN_VALUE / 4
            }
            val output = webPlayerStateMachine.onProtectionStateChanged(
                newState = targetState,
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            executeCommandsLocked(output.commands, isWebPlayer = true)
            _webPlayerProtectionState.value = buildWebPlayerUiState(output.snapshot)
        }
    }

    fun toggleEmergencyMute() {
        val useBtCompat = latestSettings.value.bluetoothCompatMode
        val updatedState = synchronized(stateLock) {
            val targetMuted = !_uiState.value.emergencyMuted
            volumeController.setEmergencyMute(targetMuted, useBtCompat)
            val next = _uiState.value.copy(emergencyMuted = targetMuted)
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun onPlaybackSignal(signal: PlaybackSignal) {
        if (signal.packageName != PlaybackSignal.SPOTIFY_PACKAGE) {
            return
        }

        val currentSettings = latestSettings.value.toDetectionSettings()
        var sideEffectState: ProtectionUiState? = null

        synchronized(stateLock) {
            if (signal.source == SignalSource.WebPlayer) {
                if (webPlayerStateMachine.snapshot.protectionState != ProtectionState.Active) {
                    return
                }
                if (signal.isPlaying) {
                    lastWebPlayerActiveSignalMs = signal.timestampMs
                    cancelBoundaryJobsLocked()
                }
                val isAlreadyMuted = volumeController.isCurrentlyMuted(currentSettings.bluetoothCompatMode)
                val output = webPlayerStateMachine.onPlaybackSignal(
                    signal = signal,
                    settings = currentSettings,
                    isStreamAlreadyMuted = isAlreadyMuted,
                )
                executeCommandsLocked(output.commands, isWebPlayer = true)
                _webPlayerProtectionState.value = buildWebPlayerUiState(output.snapshot)
                return
            }

            if (stateMachine.snapshot.protectionState != ProtectionState.Active) {
                return
            }
            if (signal.source == SignalSource.MediaSession) {
                lastMediaSessionSignalMs = signal.timestampMs
            } else if (signal.source == SignalSource.BroadcastFallback) {
                if (isWebPlayerRecentlyActiveLocked(signal.timestampMs)) {
                    return
                }
                if (signal.timestampMs - lastMediaSessionSignalMs <= MEDIA_SESSION_PRIORITY_WINDOW_MS) {
                    return
                }
            }

            cancelBoundaryJobsLocked()

            val isAlreadyMuted = volumeController.isCurrentlyMuted(currentSettings.bluetoothCompatMode)
            val output = stateMachine.onPlaybackSignal(
                signal = signal,
                settings = currentSettings,
                isStreamAlreadyMuted = isAlreadyMuted,
            )
            val restored = executeCommandsLocked(output.commands)
            val previous = _uiState.value
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored) false else previous.emergencyMuted,
                permissionRevokedError = previous.permissionRevokedError,
            )
            _uiState.value = next
            if (hasNotificationRelevantChange(previous, next)) {
                sideEffectState = next
            }

            scheduleBoundaryAdMonitorLocked(signal, output.snapshot.classification)
        }

        sideEffectState?.let { updated ->
            onProtectionStateSideEffect(updated.protectionState, updated)
        }
    }

    fun onManualOverrideDetected() {
        var sideEffectState: ProtectionUiState? = null
        synchronized(stateLock) {
            if (webPlayerStateMachine.snapshot.managedMuteActive) {
                val output = webPlayerStateMachine.onManualOverride(clock.nowEpochMs())
                executeCommandsLocked(output.commands, isWebPlayer = true)
                _webPlayerProtectionState.value = buildWebPlayerUiState(output.snapshot)
                return
            }

            val output = stateMachine.onManualOverride(clock.nowEpochMs())
            if (output.commands.isEmpty() && output.snapshot == stateMachine.snapshot &&
                !_uiState.value.managedMuteActive
            ) {
                return
            }
            cancelBoundarySilenceJobLocked()
            executeCommandsLocked(output.commands)
            val previous = _uiState.value
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = previous.emergencyMuted,
                permissionRevokedError = previous.permissionRevokedError,
            )
            _uiState.value = next
            if (hasNotificationRelevantChange(previous, next)) {
                sideEffectState = next
            }
        }

        sideEffectState?.let { updated ->
            onProtectionStateSideEffect(updated.protectionState, updated)
        }
    }

    fun onPermissionRevoked() {
        val currentSettings = latestSettings.value.toDetectionSettings()
        val nowMs = clock.nowEpochMs()
        val updatedState = synchronized(stateLock) {
            cancelDebounceLocked()
            cancelWebPlayerDebounceLocked()
            cancelBoundaryJobsLocked()
            lastMediaSessionSignalMs = Long.MIN_VALUE / 4
            lastWebPlayerActiveSignalMs = Long.MIN_VALUE / 4
            val output = stateMachine.onPermissionRevoked(
                settings = currentSettings,
                timestampMs = nowMs,
            )
            val restored = executeCommandsLocked(output.commands)

            var webRestored = false
            if (
                webPlayerStateMachine.snapshot.protectionState != ProtectionState.Stopped ||
                webPlayerStateMachine.snapshot.managedMuteActive
            ) {
                val webOutput = webPlayerStateMachine.onPermissionRevoked(
                    settings = currentSettings,
                    timestampMs = nowMs,
                )
                webRestored = executeCommandsLocked(webOutput.commands, isWebPlayer = true)
                _webPlayerProtectionState.value = buildWebPlayerUiState(webOutput.snapshot)
            } else {
                _webPlayerProtectionState.value = buildWebPlayerUiState(webPlayerStateMachine.snapshot)
            }

            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored || webRestored) false else _uiState.value.emergencyMuted,
                permissionRevokedError = true,
            )
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun clearPermissionRevokedError() {
        val updatedState = synchronized(stateLock) {
            val next = _uiState.value.copy(permissionRevokedError = false)
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    private fun onDebounceElapsed() {
        val currentSettings = latestSettings.value.toDetectionSettings()
        var sideEffectState: ProtectionUiState? = null

        synchronized(stateLock) {
            debounceJob = null
            val output = stateMachine.onDebounceElapsed(
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            if (output.commands.isEmpty()) {
                return
            }
            val restored = executeCommandsLocked(output.commands)
            val previous = _uiState.value
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored) false else previous.emergencyMuted,
                permissionRevokedError = previous.permissionRevokedError,
            )
            _uiState.value = next
            if (hasNotificationRelevantChange(previous, next)) {
                sideEffectState = next
            }
        }

        sideEffectState?.let { updated ->
            onProtectionStateSideEffect(updated.protectionState, updated)
        }
    }

    private fun onWebPlayerDebounceElapsed() {
        val currentSettings = latestSettings.value.toDetectionSettings()

        synchronized(stateLock) {
            webPlayerDebounceJob = null
            val output = webPlayerStateMachine.onDebounceElapsed(
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            if (output.commands.isEmpty()) {
                return
            }
            executeCommandsLocked(output.commands, isWebPlayer = true)
            _webPlayerProtectionState.value = buildWebPlayerUiState(output.snapshot)
        }
    }

    private fun executeCommandsLocked(
        commands: List<DetectorCommand>,
        isWebPlayer: Boolean = false,
    ): Boolean {
        var didRestoreAudio = false
        for (command in commands) {
            when (command) {
                is DetectorCommand.MuteAudio -> {
                    volumeController.mute(command.useBluetoothCompat)
                }
                is DetectorCommand.RestoreAudio -> {
                    volumeController.restore(command.useBluetoothCompat)
                    didRestoreAudio = true
                }
                is DetectorCommand.ScheduleDebounce -> {
                    if (isWebPlayer) {
                        cancelWebPlayerDebounceLocked()
                        webPlayerDebounceJob = scope.launch {
                            delay(command.delayMs)
                            if (isActive) {
                                onWebPlayerDebounceElapsed()
                            }
                        }
                    } else {
                        cancelDebounceLocked()
                        debounceJob = scope.launch {
                            delay(command.delayMs)
                            if (isActive) {
                                onDebounceElapsed()
                            }
                        }
                    }
                }
                is DetectorCommand.CancelDebounce -> {
                    if (isWebPlayer) {
                        cancelWebPlayerDebounceLocked()
                    } else {
                        cancelDebounceLocked()
                    }
                }
                is DetectorCommand.LogDiagnostic,
                is DetectorCommand.RecordMutedAd,
                -> {
                    persistenceChannel.trySend(command)
                }
            }
        }
        return didRestoreAudio
    }

    private fun cancelDebounceLocked() {
        debounceJob?.cancel()
        debounceJob = null
    }

    private fun cancelWebPlayerDebounceLocked() {
        webPlayerDebounceJob?.cancel()
        webPlayerDebounceJob = null
    }

    private fun isWebPlayerRecentlyActiveLocked(timestampMs: Long): Boolean {
        return webPlayerStateMachine.snapshot.protectionState == ProtectionState.Active &&
            webPlayerStateMachine.snapshot.lastSignal?.isPlaying == true &&
            timestampMs - lastWebPlayerActiveSignalMs <= WEB_PLAYER_PRIORITY_WINDOW_MS
    }

    private fun cancelBoundaryJobsLocked() {
        trackEndJob?.cancel()
        trackEndJob = null
        cancelBoundarySilenceJobLocked()
    }

    private fun cancelBoundarySilenceJobLocked() {
        boundarySilenceJob?.cancel()
        boundarySilenceJob = null
    }

    private fun scheduleBoundaryAdMonitorLocked(
        signal: PlaybackSignal,
        classification: PlaybackClassification,
    ) {
        if (signal.source != SignalSource.BroadcastFallback || signal.durationMs <= 0L) {
            return
        }

        val elapsedSinceSentMs = signal.timeSentMs
            ?.let { sent ->
                if (signal.timestampMs <= sent) 0L else (signal.timestampMs - sent).coerceAtMost(MAX_BROADCAST_DURATION_MS)
            }
            ?: 0L

        val safeDurationMs = signal.durationMs.coerceIn(0L, MAX_BROADCAST_DURATION_MS)
        if (
            signal.isPlaying &&
            (classification == PlaybackClassification.TrackPlaying ||
                classification == PlaybackClassification.UnmutePending)
        ) {
            val positionMs = (signal.playbackPositionMs ?: 0L).coerceIn(0L, safeDurationMs)
            val remainingMs = safeDurationMs - positionMs - elapsedSinceSentMs
            if (remainingMs >= -STALE_BROADCAST_TOLERANCE_MS) {
                val delayMs = (remainingMs + TRACK_END_GRACE_MS)
                    .coerceIn(TRACK_END_MIN_DELAY_MS, MAX_BROADCAST_DURATION_MS)
                scheduleTrackBoundaryCheckLocked(delayMs, signal.timestampMs)
            }
        } else if (!signal.isPlaying && classification == PlaybackClassification.Idle) {
            val positionMs = signal.playbackPositionMs ?: -1L
            if (
                positionMs in 0L..safeDurationMs &&
                (safeDurationMs - positionMs) <= TRACK_END_NEAR_THRESHOLD_MS &&
                elapsedSinceSentMs <= STALE_BROADCAST_TOLERANCE_MS
            ) {
                scheduleTrackBoundaryCheckLocked(TRACK_END_POST_PAUSE_CHECK_MS, signal.timestampMs)
            }
        }
    }

    private fun scheduleTrackBoundaryCheckLocked(
        initialDelayMs: Long,
        expectedSignalTimestampMs: Long,
    ) {
        trackEndJob?.cancel()
        trackEndJob = scope.launch {
            delay(initialDelayMs)
            val retryDelays = longArrayOf(0L, TRACK_BOUNDARY_RETRY_DELAY_MS, TRACK_BOUNDARY_RETRY_DELAY_MS)
            for (extraWaitMs in retryDelays) {
                if (extraWaitMs > 0L) {
                    delay(extraWaitMs)
                }
                if (!isActive) return@launch

                var sideEffectState: ProtectionUiState? = null
                var shouldReturn = false
                synchronized(stateLock) {
                    val snapshot = stateMachine.snapshot
                    if (
                        snapshot.protectionState != ProtectionState.Active ||
                        snapshot.classification == PlaybackClassification.AdPlaying ||
                        snapshot.lastSignal?.timestampMs != expectedSignalTimestampMs ||
                        isWebPlayerRecentlyActiveLocked(clock.nowEpochMs())
                    ) {
                        shouldReturn = true
                        return@synchronized
                    }

                    if (!volumeController.isMediaAudioActive()) {
                        return@synchronized
                    }

                    val settings = latestSettings.value.toDetectionSettings()
                    val alreadyMuted = volumeController.isCurrentlyMuted(settings.bluetoothCompatMode)
                    val output = stateMachine.onTrackBoundaryAdDetected(
                        timestampMs = clock.nowEpochMs(),
                        settings = settings,
                        isStreamAlreadyMuted = alreadyMuted,
                    )
                    executeCommandsLocked(output.commands)
                    val previous = _uiState.value
                    val next = buildUiState(
                        snapshot = output.snapshot,
                        emergencyMuted = previous.emergencyMuted,
                        permissionRevokedError = previous.permissionRevokedError,
                    )
                    _uiState.value = next
                    if (hasNotificationRelevantChange(previous, next)) {
                        sideEffectState = next
                    }
                    startBoundarySilenceMonitorLocked()
                    shouldReturn = true
                }

                sideEffectState?.let { updated ->
                    onProtectionStateSideEffect(updated.protectionState, updated)
                }
                if (shouldReturn) return@launch
            }
        }
    }

    private fun startBoundarySilenceMonitorLocked() {
        boundarySilenceJob?.cancel()
        boundarySilenceJob = scope.launch {
            var consecutiveSilentPolls = 0
            while (isActive) {
                delay(BOUNDARY_SILENCE_POLL_MS)
                var sideEffectState: ProtectionUiState? = null
                var shouldStop = false
                synchronized(stateLock) {
                    val snapshot = stateMachine.snapshot
                    if (
                        snapshot.protectionState != ProtectionState.Active ||
                        snapshot.classification != PlaybackClassification.AdPlaying ||
                        snapshot.lastReason != AdMatchReason.TrackBoundaryAdSuspected
                    ) {
                        shouldStop = true
                        return@synchronized
                    }

                    if (volumeController.isMediaAudioActive()) {
                        consecutiveSilentPolls = 0
                        return@synchronized
                    }

                    consecutiveSilentPolls += 1
                    if (consecutiveSilentPolls < BOUNDARY_SILENCE_RESTORE_POLLS) {
                        return@synchronized
                    }

                    val settings = latestSettings.value.toDetectionSettings()
                    val output = stateMachine.onTrackBoundarySilenceRestored(
                        timestampMs = clock.nowEpochMs(),
                        settings = settings,
                    )
                    val restored = executeCommandsLocked(output.commands)
                    val previous = _uiState.value
                    val next = buildUiState(
                        snapshot = output.snapshot,
                        emergencyMuted = if (restored) false else previous.emergencyMuted,
                        permissionRevokedError = previous.permissionRevokedError,
                    )
                    _uiState.value = next
                    if (hasNotificationRelevantChange(previous, next)) {
                        sideEffectState = next
                    }
                    shouldStop = true
                }

                sideEffectState?.let { updated ->
                    onProtectionStateSideEffect(updated.protectionState, updated)
                }
                if (shouldStop) return@launch
            }
        }
    }

    private fun buildUiState(
        snapshot: DetectorSnapshot,
        emergencyMuted: Boolean,
        permissionRevokedError: Boolean,
    ): ProtectionUiState {
        val showPlayback = snapshot.protectionState == ProtectionState.Active
        val lastSignal = if (showPlayback) snapshot.lastSignal else null
        return ProtectionUiState(
            protectionState = snapshot.protectionState,
            classification = snapshot.classification,
            managedMuteActive = snapshot.managedMuteActive,
            manualOverrideActive = snapshot.manualOverrideActive,
            emergencyMuted = emergencyMuted,
            currentTitle = sanitizeUiField(lastSignal?.title),
            currentArtist = sanitizeUiField(lastSignal?.artist),
            currentAlbum = sanitizeUiField(lastSignal?.album),
            currentDurationMs = lastSignal?.durationMs?.coerceIn(0L, MAX_BROADCAST_DURATION_MS) ?: 0L,
            isSpotifyPlaying = lastSignal?.isPlaying == true,
            lastReason = snapshot.lastReason,
            permissionRevokedError = permissionRevokedError,
        )
    }

    private fun buildWebPlayerUiState(snapshot: DetectorSnapshot): WebPlayerProtectionUiState {
        return WebPlayerProtectionUiState(
            autoMuteEnabled = snapshot.protectionState == ProtectionState.Active,
            classification = snapshot.classification,
            managedMuteActive = snapshot.managedMuteActive,
            manualOverrideActive = snapshot.manualOverrideActive,
            lastReason = snapshot.lastReason,
        )
    }

    private fun hasNotificationRelevantChange(
        previous: ProtectionUiState,
        next: ProtectionUiState,
    ): Boolean {
        return previous.protectionState != next.protectionState ||
            previous.classification != next.classification ||
            previous.managedMuteActive != next.managedMuteActive ||
            previous.manualOverrideActive != next.manualOverrideActive ||
            previous.permissionRevokedError != next.permissionRevokedError
    }

    companion object {
        const val MEDIA_SESSION_PRIORITY_WINDOW_MS = 1500L
        const val WEB_PLAYER_PRIORITY_WINDOW_MS = 5_000L
        const val TRACK_END_GRACE_MS = 250L
        const val TRACK_END_MIN_DELAY_MS = 250L
        const val STALE_BROADCAST_TOLERANCE_MS = 5_000L
        const val TRACK_END_NEAR_THRESHOLD_MS = 3_000L
        const val TRACK_END_POST_PAUSE_CHECK_MS = 700L
        const val TRACK_BOUNDARY_RETRY_DELAY_MS = 800L
        const val BOUNDARY_SILENCE_POLL_MS = 2_000L
        const val BOUNDARY_SILENCE_RESTORE_POLLS = 3
        const val MAX_BROADCAST_DURATION_MS = 86_400_000L
        const val MAX_UI_METADATA_LENGTH = 256
        private const val PERSISTENCE_CHANNEL_CAPACITY = 256
        private const val MAX_TIME_SENT_SKEW_MS = 86_400_000L

        private fun sanitizeUiField(raw: String?): String = raw
            ?.replace('\r', ' ')
            ?.replace('\n', ' ')
            ?.replace('\u0000', ' ')
            ?.trim()
            ?.take(MAX_UI_METADATA_LENGTH)
            .orEmpty()

        fun parseBroadcastDurationMs(rawLength: Any?): Long {
            val parsed = when (rawLength) {
                is Long -> rawLength
                is Int -> rawLength.toLong()
                is Double -> if (rawLength.isFinite()) rawLength.toLong() else 0L
                is Float -> if (rawLength.isFinite()) rawLength.toLong() else 0L
                is Number -> rawLength.toLong()
                is String -> rawLength.trim().toLongOrNull() ?: 0L
                else -> 0L
            }
            return parsed.coerceIn(0L, MAX_BROADCAST_DURATION_MS)
        }

        fun parseBroadcastTimestampMs(rawTimeSent: Any?, nowMs: Long): Long? {
            val parsed = when (rawTimeSent) {
                is Long -> rawTimeSent
                is Int -> rawTimeSent.toLong()
                is Double -> if (rawTimeSent.isFinite()) rawTimeSent.toLong() else return null
                is Float -> if (rawTimeSent.isFinite()) rawTimeSent.toLong() else return null
                is Number -> rawTimeSent.toLong()
                is String -> rawTimeSent.trim().toLongOrNull() ?: return null
                else -> return null
            }
            if (parsed <= 0L) return null
            val diff = if (nowMs >= parsed) nowMs - parsed else parsed - nowMs
            return if (diff <= MAX_TIME_SENT_SKEW_MS) parsed else null
        }
    }
}
