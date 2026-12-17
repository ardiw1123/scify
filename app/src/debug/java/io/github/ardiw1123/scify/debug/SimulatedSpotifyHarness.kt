package io.github.ardiw1123.scify.debug

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.SignalSource

object SimulatedSpotifyHarness {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun emitTrackPlaying(
        context: Context,
        title: String = "Midnight City",
        artist: String = "M83",
        album: String = "Hurry Up",
        durationMs: Long = 243_000L,
        source: SignalSource = SignalSource.MediaSession,
    ) {
        val app = ScifyApplication.from(context)
        val signal = PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = title,
            artist = artist,
            album = album,
            mediaId = null,
            durationMs = durationMs,
            isPlaying = true,
            timestampMs = app.container.clock.nowEpochMs(),
            source = source,
        )
        emitSignal(context, signal)
    }

    fun emitAdPlaying(
        context: Context,
        title: String = "Advertisement",
        artist: String = "",
        album: String = "",
        mediaId: String? = "spotify:ad:ad1",
        durationMs: Long = 30_000L,
        source: SignalSource = SignalSource.MediaSession,
    ) {
        val app = ScifyApplication.from(context)
        val signal = PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = title,
            artist = artist,
            album = album,
            mediaId = mediaId,
            durationMs = durationMs,
            isPlaying = true,
            timestampMs = app.container.clock.nowEpochMs(),
            source = source,
        )
        emitSignal(context, signal)
    }

    fun emitMidBreakBlankTitle(
        context: Context,
        source: SignalSource = SignalSource.MediaSession,
    ) {
        val app = ScifyApplication.from(context)
        val signal = PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = "",
            artist = "",
            album = "",
            mediaId = null,
            durationMs = 0L,
            isPlaying = true,
            timestampMs = app.container.clock.nowEpochMs(),
            source = source,
        )
        emitSignal(context, signal)
    }

    fun emitPlaybackPaused(
        context: Context,
        title: String = "Midnight City",
        artist: String = "M83",
    ) {
        val app = ScifyApplication.from(context)
        val signal = PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = title,
            artist = artist,
            album = null,
            mediaId = null,
            durationMs = 243_000L,
            isPlaying = false,
            timestampMs = app.container.clock.nowEpochMs(),
            source = SignalSource.MediaSession,
        )
        emitSignal(context, signal)
    }

    fun triggerManualOverride(context: Context) {
        val appContext = context.applicationContext
        val action = Runnable {
            ScifyApplication.from(appContext).container.protectionCoordinator.onManualOverrideDetected()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }

    fun emitSignal(context: Context, signal: PlaybackSignal) {
        val appContext = context.applicationContext
        val action = Runnable {
            ScifyApplication.from(appContext).container.protectionCoordinator.onPlaybackSignal(signal)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }
}
