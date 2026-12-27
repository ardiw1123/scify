package io.github.ardiw1123.scify.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.domain.model.SignalSource
import io.github.ardiw1123.scify.runtime.ProtectionCoordinator

class SpotifyBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val action = intent.action ?: return
        if (action != ACTION_METADATA_CHANGED && action != ACTION_PLAYBACK_STATE_CHANGED) return

        val app = context.applicationContext as? ScifyApplication ?: return
        val container = app.container
        val coordinator = container.protectionCoordinator
        val currentState = coordinator.uiState.value
        if (currentState.protectionState != ProtectionState.Active) return

        val nowMs = container.clock.nowEpochMs()
        val signal = try {
            val extras = intent.extras ?: return
            val durationMs = if (extras.containsKey(EXTRA_LENGTH)) {
                @Suppress("DEPRECATION")
                val rawLength = extras.get(EXTRA_LENGTH)
                ProtectionCoordinator.parseBroadcastDurationMs(rawLength)
            } else if (action == ACTION_PLAYBACK_STATE_CHANGED) {
                currentState.currentDurationMs.coerceIn(0L, ProtectionCoordinator.MAX_BROADCAST_DURATION_MS)
            } else {
                0L
            }

            val playbackPositionMs = if (extras.containsKey(EXTRA_PLAYBACK_POSITION)) {
                @Suppress("DEPRECATION")
                ProtectionCoordinator.parseBroadcastDurationMs(extras.get(EXTRA_PLAYBACK_POSITION))
            } else if (action == ACTION_METADATA_CHANGED) {
                0L
            } else {
                null
            }

            val timeSentMs = if (extras.containsKey(EXTRA_TIME_SENT)) {
                @Suppress("DEPRECATION")
                ProtectionCoordinator.parseBroadcastTimestampMs(extras.get(EXTRA_TIME_SENT), nowMs)
            } else {
                null
            }

            val rawTitle = extras.getString(EXTRA_TRACK)
                ?: extras.getString(EXTRA_TITLE)
                ?: if (action == ACTION_PLAYBACK_STATE_CHANGED) {
                    currentState.currentTitle.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            val rawArtist = extras.getString(EXTRA_ARTIST)
                ?: if (action == ACTION_PLAYBACK_STATE_CHANGED) {
                    currentState.currentArtist.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            val rawAlbum = extras.getString(EXTRA_ALBUM)
                ?: if (action == ACTION_PLAYBACK_STATE_CHANGED) {
                    currentState.currentAlbum.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            val rawMediaId = extras.getString(EXTRA_ID)

            val isPlaying = if (extras.containsKey(EXTRA_PLAYING)) {
                extras.getBoolean(EXTRA_PLAYING)
            } else {
                action == ACTION_METADATA_CHANGED || currentState.isSpotifyPlaying
            }

            PlaybackSignal(
                packageName = PlaybackSignal.SPOTIFY_PACKAGE,
                title = sanitizeBroadcastField(rawTitle),
                artist = sanitizeBroadcastField(rawArtist),
                album = sanitizeBroadcastField(rawAlbum),
                mediaId = sanitizeBroadcastField(rawMediaId),
                durationMs = durationMs,
                isPlaying = isPlaying,
                timestampMs = nowMs,
                source = SignalSource.BroadcastFallback,
                playbackPositionMs = playbackPositionMs,
                timeSentMs = timeSentMs,
            )
        } catch (_: RuntimeException) {
            return
        }

        coordinator.onPlaybackSignal(signal)
    }

    companion object {
        const val ACTION_METADATA_CHANGED = "com.spotify.music.metadatachanged"
        const val ACTION_PLAYBACK_STATE_CHANGED = "com.spotify.music.playbackstatechanged"
        const val MAX_METADATA_FIELD_LENGTH = 256

        private const val EXTRA_ID = "id"
        private const val EXTRA_TRACK = "track"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ARTIST = "artist"
        private const val EXTRA_ALBUM = "album"
        private const val EXTRA_LENGTH = "length"
        private const val EXTRA_PLAYING = "playing"
        private const val EXTRA_PLAYBACK_POSITION = "playbackPosition"
        private const val EXTRA_TIME_SENT = "timeSent"

        fun sanitizeBroadcastField(raw: String?, maxLen: Int = MAX_METADATA_FIELD_LENGTH): String? {
            if (raw == null) return null
            val cleaned = raw
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replace('\u0000', ' ')
                .trim()
                .take(maxLen)
            return cleaned
        }

        fun hasStickySpotifyBroadcast(context: Context): Boolean = runCatching {
            ContextCompat.registerReceiver(
                context,
                null,
                IntentFilter(ACTION_METADATA_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            ) != null || ContextCompat.registerReceiver(
                context,
                null,
                IntentFilter(ACTION_PLAYBACK_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            ) != null
        }.getOrDefault(false)
    }
}
