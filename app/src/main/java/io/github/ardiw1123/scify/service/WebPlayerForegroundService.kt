package io.github.ardiw1123.scify.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.github.ardiw1123.scify.MainActivity
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.domain.model.WebPlayerUiState
import io.github.ardiw1123.scify.platform.webplayer.WebPlayerController
import kotlin.math.abs
import kotlinx.coroutines.launch

class WebPlayerForegroundService : LifecycleService() {

    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var stopping = false
    private var lastNotificationKey: NotificationKey? = null
    private var lastMetadataKey: MediaMetadataKey? = null
    private var lastPlaybackIsPlaying: Boolean? = null
    private var lastPlaybackPositionMs: Long = 0L
    private var lastPlaybackRealtimeMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        val controller = ScifyApplication.from(this).container.webPlayerController
        val session = createMediaSession(controller)
        mediaSession = session

        val initialState = controller.uiState.value
        syncWakeLock(initialState.isPlaying)
        val nowElapsedMs = SystemClock.elapsedRealtime()
        lastMetadataKey = MediaMetadataKey.from(initialState)
        updateMediaMetadata(session, initialState)
        lastPlaybackIsPlaying = initialState.isPlaying
        lastPlaybackPositionMs = initialState.positionMs.coerceAtLeast(0L)
        lastPlaybackRealtimeMs = nowElapsedMs
        updatePlaybackState(session, initialState)
        lastNotificationKey = NotificationKey.from(initialState)
        startForegroundInternal(buildNotification(session, initialState))

        lifecycleScope.launch {
            controller.uiState.collect { state ->
                if (stopping) {
                    return@collect
                }
                val activeSession = mediaSession ?: return@collect
                syncMediaSessionAndNotification(activeSession, state)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val controller = ScifyApplication.from(this).container.webPlayerController
        val session = mediaSession ?: createMediaSession(controller).also { mediaSession = it }
        startForegroundInternal(buildNotification(session, controller.uiState.value))

        if (intent?.action == null && !controller.uiState.value.initialized) {
            stopping = true
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_PLAY_PAUSE -> controller.playPause()
            ACTION_PREVIOUS -> controller.skipPrevious()
            ACTION_NEXT -> controller.skipNext()
            ACTION_STOP -> {
                stopPlaybackAndService(controller)
                return START_NOT_STICKY
            }
        }

        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        stopping = true
        releaseWakeLock()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    private fun stopPlaybackAndService(controller: WebPlayerController) {
        if (stopping) {
            return
        }
        stopping = true
        releaseWakeLock()
        controller.stopSession()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun syncWakeLock(isPlaying: Boolean) {
        if (isPlaying && !stopping) {
            val lock = wakeLock ?: run {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                    setReferenceCounted(false)
                    wakeLock = this
                }
            }
            if (!lock.isHeld) {
                runCatching { lock.acquire(WAKE_LOCK_TIMEOUT_MS) }
            }
        } else {
            releaseWakeLock()
        }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        if (lock.isHeld) {
            runCatching { lock.release() }
        }
    }

    private fun createMediaSession(controller: WebPlayerController): MediaSession {
        return MediaSession(this, MEDIA_SESSION_TAG).apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (!controller.uiState.value.isPlaying) {
                        controller.playPause()
                    }
                }

                override fun onPause() {
                    if (controller.uiState.value.isPlaying) {
                        controller.playPause()
                    }
                }

                override fun onSkipToNext() {
                    controller.skipNext()
                }

                override fun onSkipToPrevious() {
                    controller.skipPrevious()
                }

                override fun onStop() {
                    stopPlaybackAndService(controller)
                }
            })
            isActive = true
        }
    }

    private fun syncMediaSessionAndNotification(session: MediaSession, state: WebPlayerUiState) {
        syncWakeLock(state.isPlaying)
        val metadataKey = MediaMetadataKey.from(state)
        if (metadataKey != lastMetadataKey) {
            lastMetadataKey = metadataKey
            updateMediaMetadata(session, state)
        }

        val nowElapsedMs = SystemClock.elapsedRealtime()
        val clampedPositionMs = state.positionMs.coerceAtLeast(0L)
        val previousIsPlaying = lastPlaybackIsPlaying
        val isStateTransition = previousIsPlaying == null || previousIsPlaying != state.isPlaying
        val expectedPositionMs = if (previousIsPlaying == true) {
            lastPlaybackPositionMs + (nowElapsedMs - lastPlaybackRealtimeMs).coerceAtLeast(0L)
        } else {
            lastPlaybackPositionMs
        }
        val positionJumpMs = abs(clampedPositionMs - expectedPositionMs)
        if (isStateTransition || positionJumpMs > POSITION_JUMP_THRESHOLD_MS) {
            lastPlaybackIsPlaying = state.isPlaying
            lastPlaybackPositionMs = clampedPositionMs
            lastPlaybackRealtimeMs = nowElapsedMs
            updatePlaybackState(session, state)
        }

        val notificationKey = NotificationKey.from(state)
        if (notificationKey != lastNotificationKey) {
            lastNotificationKey = notificationKey
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.notify(NOTIFICATION_ID, buildNotification(session, state))
        }
    }

    private fun updateMediaMetadata(session: MediaSession, state: WebPlayerUiState) {
        val metadataBuilder = MediaMetadata.Builder()
            .putString(
                MediaMetadata.METADATA_KEY_TITLE,
                state.title.ifBlank { getString(R.string.web_player_fgs_title_idle) },
            )
            .putString(
                MediaMetadata.METADATA_KEY_ARTIST,
                state.artist.ifBlank { getString(R.string.home_playback_unknown_artist) },
            )
            .putString(MediaMetadata.METADATA_KEY_ALBUM, state.album)
        if (state.durationMs > 0L) {
            metadataBuilder.putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs)
        }
        session.setMetadata(metadataBuilder.build())
    }

    private fun updatePlaybackState(session: MediaSession, state: WebPlayerUiState) {
        val playbackStateValue = if (state.isPlaying) {
            PlaybackState.STATE_PLAYING
        } else {
            PlaybackState.STATE_PAUSED
        }
        val playbackActions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_STOP

        val playbackState = PlaybackState.Builder()
            .setActions(playbackActions)
            .setState(
                playbackStateValue,
                state.positionMs.coerceAtLeast(0L),
                if (state.isPlaying) 1f else 0f,
            )
            .build()
        session.setPlaybackState(playbackState)
    }

    private fun startForegroundInternal(notification: Notification) {
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.web_player_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.web_player_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(session: MediaSession, state: WebPlayerUiState): Notification {
        val title = state.title.ifBlank { getString(R.string.web_player_fgs_title_idle) }
        val body = buildNotificationBody(state)

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val playPauseAction = Notification.Action.Builder(
            Icon.createWithResource(
                this,
                if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            ),
            getString(if (state.isPlaying) R.string.action_pause else R.string.action_resume),
            serviceActionPendingIntent(ACTION_PLAY_PAUSE, REQUEST_CODE_PLAY_PAUSE),
        ).build()

        val previousAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_previous),
            getString(R.string.home_playback_prev_cd),
            serviceActionPendingIntent(ACTION_PREVIOUS, REQUEST_CODE_PREVIOUS),
        ).build()

        val nextAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_next),
            getString(R.string.home_playback_next_cd),
            serviceActionPendingIntent(ACTION_NEXT, REQUEST_CODE_NEXT),
        ).build()

        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            getString(R.string.action_stop),
            serviceActionPendingIntent(ACTION_STOP, REQUEST_CODE_STOP),
        ).build()

        val mediaStyle = Notification.MediaStyle()
            .setMediaSession(session.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_scify)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(previousAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(stopAction)
            .setStyle(mediaStyle)
            .build()
    }

    private fun buildNotificationBody(state: WebPlayerUiState): String {
        if (state.adMuted) {
            return getString(R.string.web_player_fgs_body_ad_muted)
        }
        val statusText = when {
            state.repeatEnabled && state.repeatCurrentPlayIndex > 0 -> {
                getString(
                    R.string.web_player_fgs_body_repeat_format,
                    state.repeatCurrentPlayIndex,
                    state.repeatTargetCount,
                )
            }
            state.isPlaying -> getString(R.string.web_player_fgs_body_playing)
            else -> getString(R.string.web_player_fgs_body_paused)
        }
        return if (state.artist.isNotBlank()) {
            "${state.artist} · $statusText"
        } else {
            statusText
        }
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, WebPlayerForegroundService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private data class NotificationKey(
        val title: String,
        val artist: String,
        val adMuted: Boolean,
        val repeatEnabled: Boolean,
        val repeatCurrentPlayIndex: Int,
        val repeatTargetCount: Int,
        val isPlaying: Boolean,
    ) {
        companion object {
            fun from(state: WebPlayerUiState) = NotificationKey(
                title = state.title,
                artist = state.artist,
                adMuted = state.adMuted,
                repeatEnabled = state.repeatEnabled,
                repeatCurrentPlayIndex = state.repeatCurrentPlayIndex,
                repeatTargetCount = state.repeatTargetCount,
                isPlaying = state.isPlaying,
            )
        }
    }

    private data class MediaMetadataKey(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
    ) {
        companion object {
            fun from(state: WebPlayerUiState) = MediaMetadataKey(
                title = state.title,
                artist = state.artist,
                album = state.album,
                durationMs = state.durationMs,
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "scify_web_player_media"
        const val NOTIFICATION_ID = 1002

        const val ACTION_PLAY_PAUSE = "io.github.ardiw1123.scify.action.WEB_PLAYER_PLAY_PAUSE"
        const val ACTION_PREVIOUS = "io.github.ardiw1123.scify.action.WEB_PLAYER_PREVIOUS"
        const val ACTION_NEXT = "io.github.ardiw1123.scify.action.WEB_PLAYER_NEXT"
        const val ACTION_STOP = "io.github.ardiw1123.scify.action.WEB_PLAYER_STOP"

        private const val MEDIA_SESSION_TAG = "ScifyWebPlayer"
        private const val WAKE_LOCK_TAG = "scify:webplayer_playback"
        private const val WAKE_LOCK_TIMEOUT_MS = 4L * 60L * 60L * 1000L
        private const val POSITION_JUMP_THRESHOLD_MS = 3_000L
        private const val REQUEST_CODE_OPEN_APP = 200
        private const val REQUEST_CODE_PREVIOUS = 201
        private const val REQUEST_CODE_PLAY_PAUSE = 202
        private const val REQUEST_CODE_NEXT = 203
        private const val REQUEST_CODE_STOP = 204

        fun startOrSync(context: Context): Boolean {
            val intent = Intent(context, WebPlayerForegroundService::class.java)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (error: IllegalStateException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    error is ForegroundServiceStartNotAllowedException
                ) {
                    false
                } else {
                    throw error
                }
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context, WebPlayerForegroundService::class.java)
            context.stopService(intent)
        }
    }
}
