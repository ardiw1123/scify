package io.github.ardiw1123.scify.e2e

import android.Manifest
import android.app.Instrumentation
import android.media.AudioManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.uiautomator.UiDevice
import kotlin.math.max

internal object E2ETestHelpers {

    const val PACKAGE_NAME = "io.github.ardiw1123.scify"
    const val LISTENER_COMPONENT =
        "$PACKAGE_NAME/io.github.ardiw1123.scify.service.ScifyNotificationListener"
    const val TILE_COMPONENT =
        "$PACKAGE_NAME/io.github.ardiw1123.scify.service.ScifyTileService"

    fun wakeAndDismissKeyguard(instrumentation: Instrumentation) {
        val device = UiDevice.getInstance(instrumentation)
        runCatching {
            if (!device.isScreenOn) {
                device.wakeUp()
            }
        }
        runShellCommand(instrumentation, "wm dismiss-keyguard")
    }

    fun pauseActiveMediaIfPlaying(instrumentation: Instrumentation, audioManager: AudioManager) {
        if (audioManager.isMusicActive) {
            runCatching {
                runShellCommand(instrumentation, "input keyevent 127")
            }
            waitUntil(timeoutMs = 1_500L, pollIntervalMs = 50L) {
                !audioManager.isMusicActive
            }
        }
    }

    fun stopExternalSpotifyForSyntheticTest(
        instrumentation: Instrumentation,
        audioManager: AudioManager,
    ) {
        runCatching {
            runShellCommand(instrumentation, "am force-stop com.spotify.music")
        }
        pauseActiveMediaIfPlaying(instrumentation, audioManager)
    }

    fun grantRequiredPermissions(instrumentation: Instrumentation) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runShellCommand(instrumentation, "cmd notification allow_listener $LISTENER_COMPONENT")
        } else {
            val current = runShellCommand(instrumentation, "settings get secure enabled_notification_listeners")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val parts = current?.split(":")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            if (LISTENER_COMPONENT !in parts) {
                val updated = (parts + LISTENER_COMPONENT).joinToString(":")
                runShellCommand(
                    instrumentation,
                    "settings put secure enabled_notification_listeners $updated",
                )
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runShellCommand(
                instrumentation,
                "pm grant $PACKAGE_NAME ${Manifest.permission.POST_NOTIFICATIONS}",
            )
        }
    }

    fun disallowNotificationListener(instrumentation: Instrumentation) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runShellCommand(instrumentation, "cmd notification disallow_listener $LISTENER_COMPONENT")
        } else {
            val current = runShellCommand(instrumentation, "settings get secure enabled_notification_listeners")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
            val remaining = current?.split(":")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && it != LISTENER_COMPONENT }
                .orEmpty()
            val updated = remaining.joinToString(":")
            runShellCommand(
                instrumentation,
                "settings put secure enabled_notification_listeners $updated",
            )
        }
    }

    fun safeUnmuteAndBaselineMusicVolume(
        audioManager: AudioManager,
        timeoutMs: Long = 1_000L,
    ) {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        // Keep baseline level near one-third of max to avoid Android's Safe Media Volume warning dialog on headphones.
        val baselineVol = max(2, maxVol / 3).coerceAtMost(maxVol)
        runCatching {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, baselineVol, 0)
        }
        waitUntil(timeoutMs = timeoutMs, pollIntervalMs = 15L) {
            !audioManager.isStreamMute(AudioManager.STREAM_MUSIC) &&
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == baselineVol
        }
    }

    fun runShellCommand(instrumentation: Instrumentation, command: String): String {
        val pfd = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    fun waitUntil(
        timeoutMs: Long,
        pollIntervalMs: Long = 20L,
        predicate: () -> Boolean,
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (predicate()) return true
            SystemClock.sleep(pollIntervalMs)
        }
        return predicate()
    }
}
