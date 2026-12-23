package io.github.ardiw1123.scify.domain.player

import io.github.ardiw1123.scify.domain.model.TrackRepeatCommand
import io.github.ardiw1123.scify.domain.model.TrackRepeatSnapshot
import io.github.ardiw1123.scify.domain.model.WebPlaybackSnapshot
import io.github.ardiw1123.scify.domain.model.WebRepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackRepeatStateMachineTest {

    private fun trackSnapshot(
        title: String = "Song A",
        artist: String = "Artist A",
        durationMs: Long = 180_000L,
        positionMs: Long = 0L,
        isPlaying: Boolean = true,
        isAd: Boolean = false,
        repeatMode: WebRepeatMode = WebRepeatMode.Off,
        repeatControlAvailable: Boolean = true,
    ): WebPlaybackSnapshot = WebPlaybackSnapshot(
        title = title,
        artist = artist,
        durationMs = durationMs,
        positionMs = positionMs,
        isPlaying = isPlaying,
        isAd = isAd,
        repeatMode = repeatMode,
        controlsAvailable = true,
        repeatControlAvailable = repeatControlAvailable,
    )

    @Test
    fun repeatThreePlaysAdvancesAndTurnsOffAfterFinalTrackEnds() {
        val machine = TrackRepeatStateMachine()
        machine.setTargetCount(3)
        machine.setRepeatEnabled(true)

        val start = machine.onPlaybackSnapshot(trackSnapshot(positionMs = 0L))
        assertEquals(1, start.snapshot.currentPlayIndex)
        assertEquals(3, start.snapshot.targetCount)
        assertTrue(start.snapshot.repeatEnabled)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Track)),
            start.commands,
        )

        val nearEndFirst = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 178_000L, repeatMode = WebRepeatMode.Track),
        )
        assertEquals(1, nearEndFirst.snapshot.currentPlayIndex)
        assertTrue(nearEndFirst.commands.isEmpty())

        val secondPlay = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 500L, repeatMode = WebRepeatMode.Track),
        )
        assertEquals(2, secondPlay.snapshot.currentPlayIndex)
        assertTrue(secondPlay.snapshot.repeatEnabled)
        assertFalse(secondPlay.commands.contains(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)))

        val nearEndSecond = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 179_000L, repeatMode = WebRepeatMode.Track),
        )
        assertEquals(2, nearEndSecond.snapshot.currentPlayIndex)

        val thirdPlay = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 400L, repeatMode = WebRepeatMode.Track),
        )
        assertEquals(3, thirdPlay.snapshot.currentPlayIndex)
        assertTrue(thirdPlay.snapshot.repeatEnabled)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)),
            thirdPlay.commands,
        )

        val nextTrack = machine.onPlaybackSnapshot(
            trackSnapshot(title = "Song B", artist = "Artist B", positionMs = 0L, repeatMode = WebRepeatMode.Off),
        )
        assertFalse(nextTrack.snapshot.repeatEnabled)
        assertEquals(0, nextTrack.snapshot.currentPlayIndex)
        assertTrue(nextTrack.commands.isEmpty())
    }

    @Test
    fun manualScrubBackwardFromEarlyPositionDoesNotIncrementCount() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 3)
        machine.setRepeatEnabled(true)

        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 0L))
        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 20_000L, repeatMode = WebRepeatMode.Track))
        val afterScrub = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 2_000L, repeatMode = WebRepeatMode.Track),
        )

        assertEquals(1, afterScrub.snapshot.currentPlayIndex)
        assertTrue(afterScrub.snapshot.repeatEnabled)
    }

    @Test
    fun repeatedPollingNearStartAfterWrapIncrementsOnlyOnce() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 3)
        machine.setRepeatEnabled(true)

        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 0L))
        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 179_000L, repeatMode = WebRepeatMode.Track))

        val wrapped = machine.onPlaybackSnapshot(trackSnapshot(positionMs = 200L, repeatMode = WebRepeatMode.Track))
        val poll800 = machine.onPlaybackSnapshot(trackSnapshot(positionMs = 800L, repeatMode = WebRepeatMode.Track))
        val poll2500 = machine.onPlaybackSnapshot(trackSnapshot(positionMs = 2_500L, repeatMode = WebRepeatMode.Track))

        assertEquals(2, wrapped.snapshot.currentPlayIndex)
        assertEquals(2, poll800.snapshot.currentPlayIndex)
        assertEquals(2, poll2500.snapshot.currentPlayIndex)
        assertTrue(poll2500.snapshot.wrapConsumedForCurrentStart)

        val pastStartWindow = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 4_000L, repeatMode = WebRepeatMode.Track),
        )
        assertFalse(pastStartWindow.snapshot.wrapConsumedForCurrentStart)
        assertEquals(2, pastStartWindow.snapshot.currentPlayIndex)

        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 176_000L, repeatMode = WebRepeatMode.Track))
        val thirdWrap = machine.onPlaybackSnapshot(trackSnapshot(positionMs = 300L, repeatMode = WebRepeatMode.Track))
        assertEquals(3, thirdWrap.snapshot.currentPlayIndex)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)),
            thirdWrap.commands,
        )
    }

    @Test
    fun adBetweenRepeatsNeitherIncrementsNorCancels() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 3)
        machine.setRepeatEnabled(true)

        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 0L))
        val duringAd = machine.onPlaybackSnapshot(
            trackSnapshot(
                title = "Advertisement",
                artist = "",
                durationMs = 30_000L,
                positionMs = 5_000L,
                isAd = true,
                repeatMode = WebRepeatMode.Track,
            ),
        )
        assertEquals(1, duringAd.snapshot.currentPlayIndex)
        assertTrue(duringAd.snapshot.repeatEnabled)
        assertTrue(duringAd.commands.isEmpty())

        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 178_000L, repeatMode = WebRepeatMode.Track))
        val afterWrap = machine.onPlaybackSnapshot(trackSnapshot(positionMs = 500L, repeatMode = WebRepeatMode.Track))
        assertEquals(2, afterWrap.snapshot.currentPlayIndex)
        assertTrue(afterWrap.snapshot.repeatEnabled)
    }

    @Test
    fun manualTrackSkipBeforeFinalPlayCancelsRepeat() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 3)
        machine.setRepeatEnabled(true)

        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 0L))
        val skipped = machine.onPlaybackSnapshot(
            trackSnapshot(title = "Song B", artist = "Artist B", positionMs = 0L, repeatMode = WebRepeatMode.Track),
        )

        assertFalse(skipped.snapshot.repeatEnabled)
        assertEquals(0, skipped.snapshot.currentPlayIndex)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)),
            skipped.commands,
        )
    }

    @Test
    fun enablingWhileIdleArmsForFirstNonAdTrack() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 4)
        val armed = machine.setRepeatEnabled(true)

        assertTrue(armed.snapshot.repeatEnabled)
        assertTrue(armed.snapshot.armedWaitingForTrack)
        assertEquals(0, armed.snapshot.currentPlayIndex)
        assertTrue(armed.commands.isEmpty())

        val adOutput = machine.onPlaybackSnapshot(
            trackSnapshot(title = "Advertisement", artist = "", durationMs = 30_000L, isAd = true),
        )
        assertTrue(adOutput.snapshot.armedWaitingForTrack)
        assertEquals(0, adOutput.snapshot.currentPlayIndex)
        assertTrue(adOutput.commands.isEmpty())

        val firstTrack = machine.onPlaybackSnapshot(trackSnapshot(positionMs = 0L))
        assertFalse(firstTrack.snapshot.armedWaitingForTrack)
        assertEquals(1, firstTrack.snapshot.currentPlayIndex)
        assertEquals(4, firstTrack.snapshot.targetCount)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Track)),
            firstTrack.commands,
        )
    }

    @Test
    fun loweringTargetAtOrBelowCurrentPlayIndexSetsWebRepeatOff() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 4)
        machine.setRepeatEnabled(true)

        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 0L))
        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 178_000L, repeatMode = WebRepeatMode.Track))
        val secondPlay = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 500L, repeatMode = WebRepeatMode.Track),
        )
        assertEquals(2, secondPlay.snapshot.currentPlayIndex)

        val lowered = machine.setTargetCount(2)
        assertEquals(2, lowered.snapshot.targetCount)
        assertEquals(2, lowered.snapshot.currentPlayIndex)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)),
            lowered.commands,
        )
    }

    @Test
    fun fallbackRestartFiresWhenRepeatControlUnavailableNearTrackEnd() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 3)
        machine.setRepeatEnabled(true)

        val start = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 0L, repeatControlAvailable = false),
        )
        assertEquals(1, start.snapshot.currentPlayIndex)
        assertTrue(start.commands.isEmpty())

        val nearEnd = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 179_100L, repeatControlAvailable = false),
        )
        assertEquals(2, nearEnd.snapshot.currentPlayIndex)
        assertEquals(listOf(TrackRepeatCommand.FallbackRestartTrack), nearEnd.commands)

        val stillNearEnd = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 179_500L, repeatControlAvailable = false),
        )
        assertEquals(2, stillNearEnd.snapshot.currentPlayIndex)
        assertTrue(stillNearEnd.commands.isEmpty())

        val afterSeek = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 300L, repeatControlAvailable = false),
        )
        assertEquals(2, afterSeek.snapshot.currentPlayIndex)
        assertTrue(afterSeek.commands.isEmpty())
    }

    @Test
    fun manualDisableRestoresWebRepeatOff() {
        val machine = TrackRepeatStateMachine(initialTargetCount = TrackRepeatSnapshot.DEFAULT_REPEAT_COUNT)
        machine.setRepeatEnabled(true)
        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 0L))

        val disabled = machine.setRepeatEnabled(false)
        assertFalse(disabled.snapshot.repeatEnabled)
        assertEquals(0, disabled.snapshot.currentPlayIndex)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)),
            disabled.commands,
        )
    }

    @Test
    fun finalPlaySelfHealsWebRepeatOffIfStillTrackMode() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 2)
        machine.setRepeatEnabled(true)

        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 0L))
        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 178_000L, repeatMode = WebRepeatMode.Track))

        val finalPlayWrap = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 500L, repeatMode = WebRepeatMode.Track),
        )
        assertEquals(2, finalPlayWrap.snapshot.currentPlayIndex)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)),
            finalPlayWrap.commands,
        )

        val stillTrackMode = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 1_500L, repeatMode = WebRepeatMode.Track),
        )
        assertEquals(2, stillTrackMode.snapshot.currentPlayIndex)
        assertTrue(stillTrackMode.snapshot.repeatEnabled)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)),
            stillTrackMode.commands,
        )

        val settledOff = machine.onPlaybackSnapshot(
            trackSnapshot(positionMs = 2_500L, repeatMode = WebRepeatMode.Off),
        )
        assertEquals(2, settledOff.snapshot.currentPlayIndex)
        assertTrue(settledOff.commands.isEmpty())
    }

    @Test
    fun resetRepeatToDefaultDisablesActiveRepeatRestoresDefaultCountAndKeepsLastPlayback() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 50)
        machine.onPlaybackSnapshot(trackSnapshot(positionMs = 10_000L))
        machine.setRepeatEnabled(true)

        val reset = machine.resetRepeatToDefault()
        assertFalse(reset.snapshot.repeatEnabled)
        assertFalse(reset.snapshot.armedWaitingForTrack)
        assertEquals(TrackRepeatSnapshot.DEFAULT_REPEAT_COUNT, reset.snapshot.targetCount)
        assertEquals(0, reset.snapshot.currentPlayIndex)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Off)),
            reset.commands,
        )

        val reEnabled = machine.setRepeatEnabled(true)
        assertTrue(reEnabled.snapshot.repeatEnabled)
        assertFalse(reEnabled.snapshot.armedWaitingForTrack)
        assertEquals(1, reEnabled.snapshot.currentPlayIndex)
        assertEquals(TrackRepeatSnapshot.DEFAULT_REPEAT_COUNT, reEnabled.snapshot.targetCount)
        assertEquals(
            listOf(TrackRepeatCommand.SetWebRepeatMode(WebRepeatMode.Track)),
            reEnabled.commands,
        )
    }

    @Test
    fun resetRepeatToDefaultWhenAlreadyDisabledRestoresDefaultWithoutCommands() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 99)

        val reset = machine.resetRepeatToDefault()
        assertFalse(reset.snapshot.repeatEnabled)
        assertEquals(TrackRepeatSnapshot.DEFAULT_REPEAT_COUNT, reset.snapshot.targetCount)
        assertEquals(0, reset.snapshot.currentPlayIndex)
        assertTrue(reset.commands.isEmpty())
    }

    @Test
    fun setTargetCountDirectJumpAndClampsBounds() {
        val machine = TrackRepeatStateMachine(initialTargetCount = 2)

        val jumped = machine.setTargetCount(50)
        assertEquals(50, jumped.snapshot.targetCount)

        val belowMin = machine.setTargetCount(0)
        assertEquals(TrackRepeatSnapshot.MIN_REPEAT_COUNT, belowMin.snapshot.targetCount)

        val aboveMax = machine.setTargetCount(150)
        assertEquals(TrackRepeatSnapshot.MAX_REPEAT_COUNT, aboveMax.snapshot.targetCount)
    }
}
