package io.github.ardiw1123.scify.service

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.domain.model.SignalSource
import io.github.ardiw1123.scify.platform.audio.AndroidAudioVolumeController

class ScifyNotificationListener : NotificationListenerService() {

    @Volatile
    private var isConnected = false

    @Volatile
    private var activeSpotifyController: MediaController? = null

    private var mediaSessionManager: MediaSessionManager? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            val controller = activeSpotifyController ?: return
            emitSignalFromController(controller, metadataOverride = metadata)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val controller = activeSpotifyController ?: return
            emitSignalFromController(controller, playbackStateOverride = state)
        }

        override fun onSessionDestroyed() {
            val hadController = activeSpotifyController != null
            detachActiveController()
            if (hadController) {
                emitSessionLostSignal()
            }
        }

        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) {
            if (info.playbackType != MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL) {
                return
            }
            val container = containerOrNull() ?: return
            if (container.protectionCoordinator.uiState.value.protectionState != ProtectionState.Active) {
                return
            }
            val volumeController = container.volumeController as? AndroidAudioVolumeController
            volumeController?.notifyAudioInfoChanged(info.currentVolume)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        mediaSessionManager = manager
        val component = ComponentName(this, ScifyNotificationListener::class.java)
        val listener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            handleActiveSessions(controllers.orEmpty())
        }
        sessionsListener = listener

        try {
            manager.addOnActiveSessionsChangedListener(listener, component, mainHandler)
            val controllers = manager.getActiveSessions(component)
            handleActiveSessions(controllers)
        } catch (_: SecurityException) {
            detachActiveController()
            containerOrNull()?.protectionCoordinator?.onPermissionRevoked()
        }
    }

    override fun onListenerDisconnected() {
        isConnected = false
        unregisterSessionsListener()
        detachActiveController()
        val container = containerOrNull()
        if (container != null && !container.permissionChecker.checkStatus().notificationAccessGranted) {
            container.protectionCoordinator.onPermissionRevoked()
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        isConnected = false
        unregisterSessionsListener()
        detachActiveController()
        super.onDestroy()
    }

    private fun unregisterSessionsListener() {
        val listener = sessionsListener ?: return
        val manager = mediaSessionManager ?: return
        runCatching {
            manager.removeOnActiveSessionsChangedListener(listener)
        }
        sessionsListener = null
    }

    private fun handleActiveSessions(controllers: List<MediaController>) {
        if (!isConnected) return
        val spotifyController = controllers.firstOrNull {
            it.packageName == PlaybackSignal.SPOTIFY_PACKAGE
        }
        if (spotifyController == null) {
            val hadController = activeSpotifyController != null
            detachActiveController()
            if (hadController) {
                emitSessionLostSignal()
            }
            return
        }

        val currentController = activeSpotifyController
        if (currentController == null || currentController.sessionToken != spotifyController.sessionToken) {
            detachActiveController()
            spotifyController.registerCallback(controllerCallback, mainHandler)
            activeSpotifyController = spotifyController
            containerOrNull()?.spotifyBridge?.attachController(spotifyController)
        }

        emitSignalFromController(spotifyController)
    }

    private fun detachActiveController() {
        val existing = activeSpotifyController
        activeSpotifyController = null
        if (existing != null) {
            runCatching {
                existing.unregisterCallback(controllerCallback)
            }
        }
        containerOrNull()?.spotifyBridge?.attachController(null)
    }

    private fun emitSignalFromController(
        controller: MediaController,
        metadataOverride: MediaMetadata? = null,
        playbackStateOverride: PlaybackState? = null,
    ) {
        if (!isConnected) return
        if (controller.packageName != PlaybackSignal.SPOTIFY_PACKAGE) return
        val container = containerOrNull() ?: return
        val coordinator = container.protectionCoordinator
        if (coordinator.uiState.value.protectionState != ProtectionState.Active) return

        val metadata = metadataOverride ?: controller.metadata
        val playbackState = playbackStateOverride ?: controller.playbackState
        val stateCode = playbackState?.state ?: PlaybackState.STATE_NONE
        val isPlaying = stateCode == PlaybackState.STATE_PLAYING ||
            stateCode == PlaybackState.STATE_BUFFERING

        val signal = PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM),
            mediaId = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
            durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L,
            isPlaying = isPlaying,
            timestampMs = container.clock.nowEpochMs(),
            source = SignalSource.MediaSession,
        )
        coordinator.onPlaybackSignal(signal)
    }

    private fun emitSessionLostSignal() {
        if (!isConnected) return
        val container = containerOrNull() ?: return
        val coordinator = container.protectionCoordinator
        if (coordinator.uiState.value.protectionState != ProtectionState.Active) return

        val signal = PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = null,
            artist = null,
            album = null,
            mediaId = null,
            durationMs = 0L,
            isPlaying = false,
            timestampMs = container.clock.nowEpochMs(),
            source = SignalSource.MediaSession,
        )
        coordinator.onPlaybackSignal(signal)
    }

    private fun containerOrNull(): ScifyAppContainer? {
        return (applicationContext as? ScifyApplication)?.container
    }
}
