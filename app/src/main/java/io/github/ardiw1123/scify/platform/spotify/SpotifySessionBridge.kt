package io.github.ardiw1123.scify.platform.spotify

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.service.SpotifyBroadcastReceiver

interface SpotifyBridge {
    fun isSpotifyInstalled(): Boolean
    fun openSpotify(): Boolean
    fun openSpotifyBroadcastSettings(): Boolean = openSpotify()
    fun hasRecentSpotifyBroadcast(): Boolean = false
    fun skipToPrevious()
    fun togglePlayPause()
    fun skipToNext()
}

class SpotifySessionBridge(
    private val context: Context,
) : SpotifyBridge {

    private val audioManager by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    override fun isSpotifyInstalled(): Boolean {
        val packageManager = context.packageManager
        val hasPackage = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    PlaybackSignal.SPOTIFY_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(PlaybackSignal.SPOTIFY_PACKAGE, 0)
            }
            true
        }.getOrDefault(false)
        return hasPackage || packageManager.getLaunchIntentForPackage(PlaybackSignal.SPOTIFY_PACKAGE) != null
    }

    override fun openSpotify(): Boolean {
        val launchIntent = context.packageManager
            .getLaunchIntentForPackage(PlaybackSignal.SPOTIFY_PACKAGE)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return false
        return startIntentSafely(launchIntent)
    }

    override fun openSpotifyBroadcastSettings(): Boolean {
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse(SPOTIFY_PLAYBACK_SETTINGS_URI))
                .setPackage(PlaybackSignal.SPOTIFY_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Intent.ACTION_APPLICATION_PREFERENCES)
                .setPackage(PlaybackSignal.SPOTIFY_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        for (intent in candidates) {
            if (startIntentSafely(intent)) {
                return true
            }
        }
        return openSpotify()
    }

    override fun hasRecentSpotifyBroadcast(): Boolean =
        SpotifyBroadcastReceiver.hasStickySpotifyBroadcast(context)

    override fun skipToPrevious() {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    override fun togglePlayPause() {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    }

    override fun skipToNext() {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    private fun startIntentSafely(intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val manager = audioManager ?: return
        val eventTime = SystemClock.uptimeMillis()
        manager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0))
        manager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0))
    }

    companion object {
        private const val SPOTIFY_PLAYBACK_SETTINGS_URI = "spotify:settings:playback"
    }
}
