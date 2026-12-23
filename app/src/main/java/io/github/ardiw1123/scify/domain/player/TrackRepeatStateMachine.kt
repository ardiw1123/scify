package io.github.ardiw1123.scify.domain.player

import io.github.ardiw1123.scify.domain.model.TrackRepeatCommand
import io.github.ardiw1123.scify.domain.model.TrackRepeatOutput
import io.github.ardiw1123.scify.domain.model.TrackRepeatSnapshot
import io.github.ardiw1123.scify.domain.model.WebPlaybackSnapshot
import io.github.ardiw1123.scify.domain.model.WebRepeatMode
import java.util.Locale
import kotlin.math.max

class TrackRepeatStateMachine(
    initialTargetCount: Int = TrackRepeatSnapshot.DEFAULT_REPEAT_COUNT,
) {
    var snapshot: TrackRepeatSnapshot = TrackRepeatSnapshot(
        targetCount = clampTargetCount(initialTargetCount),
    )
        private set

    private var lastPlayback: WebPlaybackSnapshot? = null
    private var fallbackTriggeredForCurrentEnd: Boolean = false

    fun setRepeatEnabled(enabled: Boolean): TrackRepeatOutput {
        if (!enabled) {
            fallbackTriggeredForCurrentEnd = false
            val updated = TrackRepeatSnapshot(targetCount = snapshot.targetCount)
            snapshot = updated
            return TrackRepeatOutput(
                snapshot = updated,
                commands = listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)),
            )
        }

        val currentPlayback = lastPlayback
        val currentTrackKey = currentPlayback
            ?.takeUnless { it.isAd }
            ?.let(::trackKeyOf)

        fallbackTriggeredForCurrentEnd = false

        if (currentPlayback == null || currentTrackKey == null) {
            val updated = TrackRepeatSnapshot(
                repeatEnabled = true,
                armedWaitingForTrack = true,
                targetCount = snapshot.targetCount,
            )
            snapshot = updated
            return TrackRepeatOutput(updated, emptyList())
        }

        val updated = TrackRepeatSnapshot(
            repeatEnabled = true,
            armedWaitingForTrack = false,
            targetCount = snapshot.targetCount,
            currentPlayIndex = 1,
            activeTrackKey = currentTrackKey,
            lastPositionMs = currentPlayback.positionMs.coerceAtLeast(0L),
            wrapConsumedForCurrentStart = false,
        )
        snapshot = updated

        val commands = if (currentPlayback.repeatControlAvailable) {
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Track))
        } else {
            emptyList()
        }
        return TrackRepeatOutput(updated, commands)
    }

    fun setTargetCount(count: Int): TrackRepeatOutput {
        val clamped = clampTargetCount(count)
        val wasAtOrAboveTarget = snapshot.currentPlayIndex >= snapshot.targetCount
        val updated = snapshot.copy(targetCount = clamped)
        snapshot = updated

        val commands = if (updated.repeatEnabled && !updated.armedWaitingForTrack) {
            if (updated.currentPlayIndex >= clamped) {
                listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off))
            } else if (wasAtOrAboveTarget && lastPlayback?.repeatControlAvailable == true) {
                listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Track))
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        return TrackRepeatOutput(updated, commands)
    }

    fun resetRepeatToDefault(): TrackRepeatOutput {
        fallbackTriggeredForCurrentEnd = false
        val commands = if (snapshot.repeatEnabled) {
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off))
        } else {
            emptyList()
        }
        val updated = TrackRepeatSnapshot(targetCount = TrackRepeatSnapshot.DEFAULT_REPEAT_COUNT)
        snapshot = updated
        return TrackRepeatOutput(updated, commands)
    }

    fun onPlaybackSnapshot(playback: WebPlaybackSnapshot): TrackRepeatOutput {
        if (playback.isAd) {
            return TrackRepeatOutput(snapshot, emptyList())
        }

        val trackKey = trackKeyOf(playback)
        if (trackKey == null) {
            return TrackRepeatOutput(snapshot, emptyList())
        }

        lastPlayback = playback

        if (!snapshot.repeatEnabled) {
            return TrackRepeatOutput(snapshot, emptyList())
        }

        val positionMs = playback.positionMs.coerceAtLeast(0L)
        val durationMs = playback.durationMs.coerceAtLeast(0L)

        if (snapshot.armedWaitingForTrack) {
            fallbackTriggeredForCurrentEnd = false
            val updated = snapshot.copy(
                armedWaitingForTrack = false,
                currentPlayIndex = 1,
                activeTrackKey = trackKey,
                lastPositionMs = positionMs,
                wrapConsumedForCurrentStart = false,
            )
            snapshot = updated
            val commands = if (playback.repeatControlAvailable && updated.currentPlayIndex < updated.targetCount) {
                listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Track))
            } else {
                emptyList()
            }
            return TrackRepeatOutput(updated, commands)
        }

        if (trackKey != snapshot.activeTrackKey) {
            val shouldSendOff = snapshot.currentPlayIndex < snapshot.targetCount ||
                playback.repeatMode != WebRepeatMode.Off
            fallbackTriggeredForCurrentEnd = false
            val updated = TrackRepeatSnapshot(targetCount = snapshot.targetCount)
            snapshot = updated
            val commands = if (shouldSendOff) {
                listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off))
            } else {
                emptyList()
            }
            return TrackRepeatOutput(updated, commands)
        }

        var wrapConsumed = snapshot.wrapConsumedForCurrentStart
        var currentPlayIndex = snapshot.currentPlayIndex
        val commands = mutableListOf<TrackRepeatCommand>()
        val nearEndThresholdMs = if (durationMs > 0L) {
            max(durationMs - NEAR_END_OFFSET_MS, (durationMs * NEAR_END_RATIO).toLong())
        } else {
            Long.MAX_VALUE
        }

        // Hold wrapConsumed while waiting for a fallback seek to leave the end window.
        if (positionMs > START_WINDOW_MS && !fallbackTriggeredForCurrentEnd) {
            wrapConsumed = false
        }

        val wrappedFromNearEnd = durationMs > 0L &&
            snapshot.lastPositionMs >= nearEndThresholdMs &&
            positionMs <= START_WINDOW_MS &&
            !wrapConsumed &&
            currentPlayIndex < snapshot.targetCount

        if (wrappedFromNearEnd) {
            currentPlayIndex += 1
            wrapConsumed = true
            fallbackTriggeredForCurrentEnd = false
            if (playback.repeatControlAvailable) {
                if (currentPlayIndex >= snapshot.targetCount) {
                    commands += TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)
                } else if (playback.repeatMode != WebRepeatMode.Track) {
                    commands += TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Track)
                }
            }
        } else {
            if (durationMs > 0L && positionMs < nearEndThresholdMs) {
                fallbackTriggeredForCurrentEnd = false
            }

            val shouldFallbackRestart = !playback.repeatControlAvailable &&
                playback.isPlaying &&
                durationMs > 0L &&
                (durationMs - positionMs) <= FALLBACK_REMAINING_MS &&
                !fallbackTriggeredForCurrentEnd &&
                currentPlayIndex < snapshot.targetCount

            if (shouldFallbackRestart) {
                currentPlayIndex += 1
                wrapConsumed = true
                fallbackTriggeredForCurrentEnd = true
                commands += TrackRepeatCommand.FallbackRestartTrack
            } else if (
                playback.repeatControlAvailable &&
                currentPlayIndex < snapshot.targetCount &&
                playback.repeatMode != WebRepeatMode.Track
            ) {
                commands += TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Track)
            } else if (
                playback.repeatControlAvailable &&
                currentPlayIndex >= snapshot.targetCount &&
                playback.repeatMode == WebRepeatMode.Track
            ) {
                commands += TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)
            }
        }

        val updated = snapshot.copy(
            currentPlayIndex = currentPlayIndex,
            lastPositionMs = positionMs,
            wrapConsumedForCurrentStart = wrapConsumed,
        )
        snapshot = updated
        return TrackRepeatOutput(updated, commands)
    }

    fun reset(): TrackRepeatOutput {
        lastPlayback = null
        fallbackTriggeredForCurrentEnd = false
        val updated = TrackRepeatSnapshot(targetCount = snapshot.targetCount)
        snapshot = updated
        return TrackRepeatOutput(updated, emptyList())
    }

    private fun clampTargetCount(count: Int): Int = count.coerceIn(
        TrackRepeatSnapshot.MIN_REPEAT_COUNT,
        TrackRepeatSnapshot.MAX_REPEAT_COUNT,
    )

    private fun trackKeyOf(playback: WebPlaybackSnapshot): String? {
        val normalizedTitle = playback.title.trim().lowercase(Locale.ROOT)
        val normalizedArtist = playback.artist.trim().lowercase(Locale.ROOT)
        if (normalizedTitle.isEmpty()) return null
        return "$normalizedTitle|$normalizedArtist"
    }

    companion object {
        const val START_WINDOW_MS = 3_000L
        const val NEAR_END_OFFSET_MS = 5_000L
        const val NEAR_END_RATIO = 0.8
        const val FALLBACK_REMAINING_MS = 1_200L
    }
}
