package io.github.ardiw1123.scify.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.SignalSource
import io.github.ardiw1123.scify.runtime.ProtectionCoordinator

class SimulatedSpotifyBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null || intent.action != ACTION_SIMULATE_SIGNAL) {
            return
        }

        val extras = intent.extras
        val durationMs = ProtectionCoordinator.parseBroadcastDurationMs(
            extras?.get(EXTRA_DURATION_MS),
        )
        val isPlaying = parseIsPlaying(extras?.get(EXTRA_IS_PLAYING))
        val source = parseSignalSource(intent.getStringExtra(EXTRA_SOURCE))
        val timestampMs = ScifyApplication.from(context).container.clock.nowEpochMs()

        val signal = PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = intent.getStringExtra(EXTRA_TITLE),
            artist = intent.getStringExtra(EXTRA_ARTIST),
            album = intent.getStringExtra(EXTRA_ALBUM),
            mediaId = intent.getStringExtra(EXTRA_MEDIA_ID),
            durationMs = durationMs,
            isPlaying = isPlaying,
            timestampMs = timestampMs,
            source = source,
        )
        SimulatedSpotifyHarness.emitSignal(context, signal)
    }

    private fun parseIsPlaying(rawValue: Any?): Boolean = when (rawValue) {
        is Boolean -> rawValue
        is String -> rawValue.trim().toBooleanStrictOrNull() ?: true
        is Number -> rawValue.toInt() != 0
        else -> true
    }

    private fun parseSignalSource(rawSource: String?): SignalSource {
        val trimmed = rawSource?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return SignalSource.Simulated
        }
        return SignalSource.entries.firstOrNull {
            it.name.equals(trimmed, ignoreCase = true)
        } ?: SignalSource.Simulated
    }

    companion object {
        const val ACTION_SIMULATE_SIGNAL = "io.github.ardiw1123.scify.debug.SIMULATE_SIGNAL"
        const val EXTRA_TITLE = "title"
        const val EXTRA_ARTIST = "artist"
        const val EXTRA_ALBUM = "album"
        const val EXTRA_MEDIA_ID = "media_id"
        const val EXTRA_DURATION_MS = "duration_ms"
        const val EXTRA_IS_PLAYING = "is_playing"
        const val EXTRA_SOURCE = "source"
    }
}
