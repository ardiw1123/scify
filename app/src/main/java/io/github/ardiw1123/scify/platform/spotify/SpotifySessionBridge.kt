package io.github.ardiw1123.scify.platform.spotify

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import io.github.ardiw1123.scify.domain.model.PlaybackSignal

interface SpotifyBridge {
    fun isSpotifyInstalled(): Boolean
    fun openSpotify(): Boolean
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
        return try {
            context.startActivity(launchIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    override fun skipToPrevious() {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    override fun togglePlayPause() {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    }

    override fun skipToNext() {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val manager = audioManager ?: return
        val eventTime = SystemClock.uptimeMillis()
        manager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0))
        manager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0))
    }
}
