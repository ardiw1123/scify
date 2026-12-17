package io.github.ardiw1123.scify.platform.spotify

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Build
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

    @Volatile
    private var activeController: MediaController? = null

    fun attachController(controller: MediaController?) {
        activeController = controller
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
        activeController?.transportControls?.skipToPrevious()
    }

    override fun togglePlayPause() {
        val controller = activeController ?: return
        val state = controller.playbackState?.state
        if (state == PlaybackState.STATE_PLAYING) {
            controller.transportControls.pause()
        } else {
            controller.transportControls.play()
        }
    }

    override fun skipToNext() {
        activeController?.transportControls?.skipToNext()
    }
}
