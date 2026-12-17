package io.github.ardiw1123.scify.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.github.ardiw1123.scify.MainActivity
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.runtime.ProtectionUiState
import kotlinx.coroutines.launch

class ScifyForegroundService : LifecycleService() {

    private var broadcastReceiver: SpotifyBroadcastReceiver? = null
    private var receiverRegistered = false

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        registerSpotifyReceiver()

        val coordinator = ScifyApplication.from(this).container.protectionCoordinator
        startForegroundInternal(buildNotification(coordinator.uiState.value))

        lifecycleScope.launch {
            coordinator.uiState.collect { state ->
                if (state.protectionState == ProtectionState.Stopped) {
                    ServiceCompat.stopForeground(
                        this@ScifyForegroundService,
                        ServiceCompat.STOP_FOREGROUND_REMOVE,
                    )
                    stopSelf()
                } else {
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    manager?.notify(NOTIFICATION_ID, buildNotification(state))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val coordinator = ScifyApplication.from(this).container.protectionCoordinator

        startForegroundInternal(buildNotification(coordinator.uiState.value))

        when (intent?.action) {
            ACTION_PAUSE -> coordinator.pause()
            ACTION_RESUME -> coordinator.resume()
            ACTION_STOP -> coordinator.stop()
        }

        val currentState = coordinator.uiState.value
        if (currentState.protectionState == ProtectionState.Stopped) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        unregisterSpotifyReceiver()
        super.onDestroy()
    }

    private fun startForegroundInternal(notification: Notification) {
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
    }

    private fun registerSpotifyReceiver() {
        if (receiverRegistered) return
        val receiver = SpotifyBroadcastReceiver()
        val filter = IntentFilter().apply {
            addAction(SpotifyBroadcastReceiver.ACTION_METADATA_CHANGED)
            addAction(SpotifyBroadcastReceiver.ACTION_PLAYBACK_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        broadcastReceiver = receiver
        receiverRegistered = true
    }

    private fun unregisterSpotifyReceiver() {
        if (!receiverRegistered) return
        val receiver = broadcastReceiver
        broadcastReceiver = null
        receiverRegistered = false
        if (receiver != null) {
            runCatching {
                unregisterReceiver(receiver)
            }
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.fgs_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.fgs_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(state: ProtectionUiState): Notification {
        val (titleRes, bodyRes) = when {
            state.permissionRevokedError -> {
                R.string.fgs_title_permission_revoked to R.string.fgs_body_permission_revoked
            }
            state.protectionState == ProtectionState.Active -> when (state.classification) {
                PlaybackClassification.AdPlaying -> {
                    R.string.fgs_title_ad_muted to R.string.fgs_body_ad_muted
                }
                PlaybackClassification.UnmutePending -> {
                    R.string.fgs_title_unmute_pending to R.string.fgs_body_unmute_pending
                }
                PlaybackClassification.Idle,
                PlaybackClassification.TrackPlaying,
                -> {
                    R.string.fgs_title_monitoring to R.string.fgs_body_monitoring
                }
            }
            state.protectionState == ProtectionState.Paused -> {
                R.string.fgs_title_paused to R.string.fgs_body_paused
            }
            else -> {
                R.string.fgs_title_stopped to R.string.fgs_body_stopped
            }
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_scify)
            .setContentTitle(getString(titleRes))
            .setContentText(getString(bodyRes))
            .setContentIntent(contentPendingIntent)
            .setOngoing(state.protectionState != ProtectionState.Stopped)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)

        if (state.protectionState == ProtectionState.Active) {
            builder.addAction(
                0,
                getString(R.string.action_pause),
                serviceActionPendingIntent(ACTION_PAUSE, REQUEST_CODE_PAUSE),
            )
        } else if (state.protectionState == ProtectionState.Paused) {
            builder.addAction(
                0,
                getString(R.string.action_resume),
                serviceActionPendingIntent(ACTION_RESUME, REQUEST_CODE_RESUME),
            )
        }

        if (state.protectionState != ProtectionState.Stopped) {
            builder.addAction(
                0,
                getString(R.string.action_stop),
                serviceActionPendingIntent(ACTION_STOP, REQUEST_CODE_STOP),
            )
        }

        return builder.build()
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, ScifyForegroundService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        const val CHANNEL_ID = "scify_protection_status"
        const val NOTIFICATION_ID = 1001

        const val ACTION_PAUSE = "io.github.ardiw1123.scify.action.PAUSE"
        const val ACTION_RESUME = "io.github.ardiw1123.scify.action.RESUME"
        const val ACTION_STOP = "io.github.ardiw1123.scify.action.STOP"

        private const val REQUEST_CODE_OPEN_APP = 100
        private const val REQUEST_CODE_PAUSE = 101
        private const val REQUEST_CODE_RESUME = 102
        private const val REQUEST_CODE_STOP = 103

        fun startOrSync(context: Context): Boolean {
            val intent = Intent(context, ScifyForegroundService::class.java)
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
            val intent = Intent(context, ScifyForegroundService::class.java)
            context.stopService(intent)
        }
    }
}
