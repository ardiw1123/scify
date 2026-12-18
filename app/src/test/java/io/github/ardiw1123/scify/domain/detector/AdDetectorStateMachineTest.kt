package io.github.ardiw1123.scify.domain.detector

import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.DetectionSettings
import io.github.ardiw1123.scify.domain.model.DetectorCommand
import io.github.ardiw1123.scify.domain.model.DiagnosticAction
import io.github.ardiw1123.scify.domain.model.MuteStatistics
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.domain.model.SignalSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdDetectorStateMachineTest {

    private fun createStateMachine(): AdDetectorStateMachine {
        var counter = 0
        return AdDetectorStateMachine(idGenerator = { "diag-${++counter}" })
    }

    private fun trackSignal(
        title: String = "Midnight City",
        artist: String = "M83",
        mediaId: String? = "spotify:track:1",
        durationMs: Long = 243_000L,
        isPlaying: Boolean = true,
        timestampMs: Long = 10_000L,
    ) = PlaybackSignal(
        packageName = PlaybackSignal.SPOTIFY_PACKAGE,
        title = title,
        artist = artist,
        album = "Hurry Up, We're Dreaming",
        mediaId = mediaId,
        durationMs = durationMs,
        isPlaying = isPlaying,
        timestampMs = timestampMs,
        source = SignalSource.MediaSession,
    )

    private fun adSignal(
        title: String? = "Advertisement",
        artist: String? = null,
        album: String? = null,
        mediaId: String? = "spotify:ad:ad1",
        durationMs: Long = 30_000L,
        isPlaying: Boolean = true,
        timestampMs: Long = 20_000L,
        source: SignalSource = SignalSource.MediaSession,
    ) = PlaybackSignal(
        packageName = PlaybackSignal.SPOTIFY_PACKAGE,
        title = title,
        artist = artist,
        album = album,
        mediaId = mediaId,
        durationMs = durationMs,
        isPlaying = isPlaying,
        timestampMs = timestampMs,
        source = source,
    )

    @Test
    fun initialStateIsStoppedAndIdle() {
        val sm = createStateMachine()

        assertEquals(ProtectionState.Stopped, sm.snapshot.protectionState)
        assertEquals(PlaybackClassification.Idle, sm.snapshot.classification)
        assertFalse(sm.snapshot.managedMuteActive)
        assertFalse(sm.snapshot.manualOverrideActive)
    }

    @Test
    fun stoppedAndPausedStatesIgnorePlaybackSignals() {
        val sm = createStateMachine()
        val settings = DetectionSettings()

        val stoppedOutput = sm.onPlaybackSignal(adSignal(), settings, isStreamAlreadyMuted = false)
        assertTrue(stoppedOutput.commands.isEmpty())
        assertEquals(ProtectionState.Stopped, stoppedOutput.snapshot.protectionState)
        assertEquals(PlaybackClassification.Idle, stoppedOutput.snapshot.classification)
        assertFalse(stoppedOutput.snapshot.managedMuteActive)

        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)
        sm.onProtectionStateChanged(ProtectionState.Paused, settings, 2_000L)

        val pausedOutput = sm.onPlaybackSignal(adSignal(), settings, isStreamAlreadyMuted = false)
        assertTrue(pausedOutput.commands.isEmpty())
        assertEquals(ProtectionState.Paused, pausedOutput.snapshot.protectionState)
        assertEquals(PlaybackClassification.Idle, pausedOutput.snapshot.classification)
        assertFalse(pausedOutput.snapshot.managedMuteActive)
    }

    @Test
    fun adPlayingEmitsMuteAudioAndRecordsEstimatedDuration() {
        val sm = createStateMachine()
        val settings = DetectionSettings(bluetoothCompatMode = true)
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        val output = sm.onPlaybackSignal(
            signal = adSignal(title = "Advertisement", mediaId = null, durationMs = 0L, timestampMs = 5_000L),
            settings = settings,
            isStreamAlreadyMuted = false,
        )

        assertEquals(PlaybackClassification.AdPlaying, output.snapshot.classification)
        assertTrue(output.snapshot.managedMuteActive)
        assertTrue(output.commands.contains(DetectorCommand.MuteAudio(useBluetoothCompat = true)))
        assertTrue(
            output.commands.contains(
                DetectorCommand.RecordMutedAd(
                    estimatedDurationMs = AdDetectorStateMachine.DEFAULT_ESTIMATED_AD_DURATION_MS,
                    timestampMs = 5_000L,
                ),
            ),
        )
        val diag = output.commands.filterIsInstance<DetectorCommand.LogDiagnostic>().single()
        assertEquals(DiagnosticAction.Muted, diag.entry.action)
        assertEquals(AdMatchReason.BuiltInTitleMarker, diag.entry.reason)
    }

    @Test
    fun duplicateAdSignalsDoNotDoubleCountMuteStatistics() {
        val sm = createStateMachine()
        val settings = DetectionSettings()
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        val first = sm.onPlaybackSignal(
            signal = adSignal(mediaId = "spotify:ad:1", durationMs = 25_000L, timestampMs = 2_000L),
            settings = settings,
            isStreamAlreadyMuted = false,
        )
        assertEquals(1, first.commands.filterIsInstance<DetectorCommand.RecordMutedAd>().size)
        assertEquals(1, first.commands.filterIsInstance<DetectorCommand.MuteAudio>().size)

        val duplicateFromBroadcast = sm.onPlaybackSignal(
            signal = adSignal(
                mediaId = "spotify:ad:1",
                durationMs = 25_000L,
                timestampMs = 2_100L,
                source = SignalSource.BroadcastFallback,
            ),
            settings = settings,
            isStreamAlreadyMuted = true,
        )
        assertTrue(duplicateFromBroadcast.commands.filterIsInstance<DetectorCommand.RecordMutedAd>().isEmpty())
        assertTrue(duplicateFromBroadcast.commands.filterIsInstance<DetectorCommand.MuteAudio>().isEmpty())
        assertTrue(duplicateFromBroadcast.snapshot.managedMuteActive)

        val secondDistinctAd = sm.onPlaybackSignal(
            signal = adSignal(mediaId = "spotify:ad:2", durationMs = 15_000L, timestampMs = 27_000L),
            settings = settings,
            isStreamAlreadyMuted = true,
        )
        assertEquals(
            listOf(DetectorCommand.RecordMutedAd(estimatedDurationMs = 15_000L, timestampMs = 27_000L)),
            secondDistinctAd.commands.filterIsInstance<DetectorCommand.RecordMutedAd>(),
        )
        assertTrue(secondDistinctAd.commands.filterIsInstance<DetectorCommand.MuteAudio>().isEmpty())
        assertTrue(secondDistinctAd.snapshot.managedMuteActive)
    }

    @Test
    fun midBreakBlankTitleHoldsAdPlayingWithoutDoubleCountingOrUnmuting() {
        val sm = createStateMachine()
        val settings = DetectionSettings()
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        sm.onPlaybackSignal(adSignal(mediaId = "spotify:ad:1"), settings, isStreamAlreadyMuted = false)

        val gapOutput = sm.onPlaybackSignal(
            signal = adSignal(title = "  ", artist = null, album = null, mediaId = null, durationMs = 0L, timestampMs = 25_000L),
            settings = settings,
            isStreamAlreadyMuted = true,
        )

        assertEquals(PlaybackClassification.AdPlaying, gapOutput.snapshot.classification)
        assertEquals(AdMatchReason.MidBreakBlankTitleHold, gapOutput.snapshot.lastReason)
        assertTrue(gapOutput.snapshot.managedMuteActive)
        assertTrue(gapOutput.commands.filterIsInstance<DetectorCommand.RecordMutedAd>().isEmpty())
        assertTrue(gapOutput.commands.filterIsInstance<DetectorCommand.RestoreAudio>().isEmpty())
        val diag = gapOutput.commands.filterIsInstance<DetectorCommand.LogDiagnostic>().single()
        assertEquals(DiagnosticAction.HeldMidBreak, diag.entry.action)
    }

    @Test
    fun unmuteDebounceHoldsMuteAcrossGapAndCancelsWhenSecondAdArrives() {
        val sm = createStateMachine()
        val settings = DetectionSettings(unmuteDebounceMs = 500, bluetoothCompatMode = false)
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        sm.onPlaybackSignal(adSignal(mediaId = "spotify:ad:1"), settings, isStreamAlreadyMuted = false)

        val trackBlip = sm.onPlaybackSignal(trackSignal(timestampMs = 22_000L), settings, isStreamAlreadyMuted = true)
        assertEquals(PlaybackClassification.UnmutePending, trackBlip.snapshot.classification)
        assertTrue(trackBlip.snapshot.managedMuteActive)
        assertTrue(trackBlip.commands.contains(DetectorCommand.ScheduleDebounce(500L)))
        assertTrue(trackBlip.commands.filterIsInstance<DetectorCommand.RestoreAudio>().isEmpty())
        assertEquals(
            DiagnosticAction.UnmuteScheduled,
            trackBlip.commands.filterIsInstance<DetectorCommand.LogDiagnostic>().single().entry.action,
        )

        val secondTrackUpdateDuringDebounce = sm.onPlaybackSignal(
            trackSignal(timestampMs = 22_100L),
            settings,
            isStreamAlreadyMuted = true,
        )
        assertEquals(PlaybackClassification.UnmutePending, secondTrackUpdateDuringDebounce.snapshot.classification)
        assertTrue(secondTrackUpdateDuringDebounce.commands.isEmpty())

        val secondAd = sm.onPlaybackSignal(
            adSignal(mediaId = "spotify:ad:2", timestampMs = 22_250L),
            settings,
            isStreamAlreadyMuted = true,
        )
        assertEquals(PlaybackClassification.AdPlaying, secondAd.snapshot.classification)
        assertTrue(secondAd.snapshot.managedMuteActive)
        assertTrue(secondAd.commands.contains(DetectorCommand.CancelDebounce))
        assertTrue(secondAd.commands.filterIsInstance<DetectorCommand.RestoreAudio>().isEmpty())
    }

    @Test
    fun debounceElapsedRestoresAudioWhenTrackConfirmed() {
        val sm = createStateMachine()
        val settings = DetectionSettings(unmuteDebounceMs = 9_999, bluetoothCompatMode = true)
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        sm.onPlaybackSignal(adSignal(), settings, isStreamAlreadyMuted = false)
        val pending = sm.onPlaybackSignal(trackSignal(), settings, isStreamAlreadyMuted = true)
        assertTrue(pending.commands.contains(DetectorCommand.ScheduleDebounce(1_500L)))

        val restored = sm.onDebounceElapsed(settings, timestampMs = 25_000L)
        assertEquals(PlaybackClassification.TrackPlaying, restored.snapshot.classification)
        assertFalse(restored.snapshot.managedMuteActive)
        assertFalse(restored.snapshot.manualOverrideActive)
        assertTrue(restored.commands.contains(DetectorCommand.RestoreAudio(useBluetoothCompat = true)))
        val diag = restored.commands.filterIsInstance<DetectorCommand.LogDiagnostic>().single()
        assertEquals(DiagnosticAction.Restored, diag.entry.action)

        val extraElapsed = sm.onDebounceElapsed(settings, timestampMs = 26_000L)
        assertTrue(extraElapsed.commands.isEmpty())
    }

    @Test
    fun preMutedDeviceSkipsManagedMuteAndDoesNotRestoreAfterAd() {
        val sm = createStateMachine()
        val settings = DetectionSettings()
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        val adOutput = sm.onPlaybackSignal(adSignal(), settings, isStreamAlreadyMuted = true)
        assertEquals(PlaybackClassification.AdPlaying, adOutput.snapshot.classification)
        assertFalse(adOutput.snapshot.managedMuteActive)
        assertTrue(adOutput.commands.filterIsInstance<DetectorCommand.MuteAudio>().isEmpty())
        assertTrue(adOutput.commands.filterIsInstance<DetectorCommand.RecordMutedAd>().isEmpty())
        assertEquals(
            DiagnosticAction.SkippedPreMuted,
            adOutput.commands.filterIsInstance<DetectorCommand.LogDiagnostic>().single().entry.action,
        )

        val pendingOutput = sm.onPlaybackSignal(trackSignal(), settings, isStreamAlreadyMuted = true)
        assertEquals(PlaybackClassification.UnmutePending, pendingOutput.snapshot.classification)
        assertFalse(pendingOutput.snapshot.managedMuteActive)

        val elapsedOutput = sm.onDebounceElapsed(settings, timestampMs = 30_000L)
        assertEquals(PlaybackClassification.TrackPlaying, elapsedOutput.snapshot.classification)
        assertFalse(elapsedOutput.snapshot.managedMuteActive)
        assertTrue(elapsedOutput.commands.filterIsInstance<DetectorCommand.RestoreAudio>().isEmpty())
        assertEquals(
            DiagnosticAction.ClassifiedTrack,
            elapsedOutput.commands.filterIsInstance<DetectorCommand.LogDiagnostic>().single().entry.action,
        )
    }

    @Test
    fun manualOverrideSuppressesReMuteUntilTrackOrIdle() {
        val sm = createStateMachine()
        val settings = DetectionSettings()
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        sm.onPlaybackSignal(adSignal(mediaId = "spotify:ad:1"), settings, isStreamAlreadyMuted = false)

        val overrideOutput = sm.onManualOverride(timestampMs = 21_000L)
        assertFalse(overrideOutput.snapshot.managedMuteActive)
        assertTrue(overrideOutput.snapshot.manualOverrideActive)
        assertTrue(overrideOutput.commands.filterIsInstance<DetectorCommand.MuteAudio>().isEmpty())
        assertEquals(
            DiagnosticAction.ManualOverrideDetected,
            overrideOutput.commands.filterIsInstance<DetectorCommand.LogDiagnostic>().single().entry.action,
        )

        val sameAdUpdate = sm.onPlaybackSignal(
            adSignal(mediaId = "spotify:ad:1", timestampMs = 21_500L),
            settings,
            isStreamAlreadyMuted = false,
        )
        assertFalse(sameAdUpdate.snapshot.managedMuteActive)
        assertTrue(sameAdUpdate.snapshot.manualOverrideActive)
        assertTrue(sameAdUpdate.commands.filterIsInstance<DetectorCommand.MuteAudio>().isEmpty())

        sm.onPlaybackSignal(trackSignal(timestampMs = 25_000L), settings, isStreamAlreadyMuted = false)
        val trackConfirmed = sm.onDebounceElapsed(settings, timestampMs = 25_400L)
        assertFalse(trackConfirmed.snapshot.manualOverrideActive)
        assertTrue(trackConfirmed.commands.filterIsInstance<DetectorCommand.RestoreAudio>().isEmpty())

        val nextAd = sm.onPlaybackSignal(
            adSignal(mediaId = "spotify:ad:2", timestampMs = 60_000L),
            settings,
            isStreamAlreadyMuted = false,
        )
        assertTrue(nextAd.snapshot.managedMuteActive)
        assertFalse(nextAd.snapshot.manualOverrideActive)
        assertTrue(nextAd.commands.contains(DetectorCommand.MuteAudio(useBluetoothCompat = false)))
    }

    @Test
    fun manualOverrideDuringUnmutePendingCancelsDebounce() {
        val sm = createStateMachine()
        val settings = DetectionSettings()
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        sm.onPlaybackSignal(adSignal(mediaId = "spotify:ad:1"), settings, isStreamAlreadyMuted = false)
        sm.onPlaybackSignal(trackSignal(), settings, isStreamAlreadyMuted = true)

        val overrideDuringPending = sm.onManualOverride(timestampMs = 25_100L)
        assertTrue(overrideDuringPending.commands.contains(DetectorCommand.CancelDebounce))
        assertFalse(overrideDuringPending.snapshot.managedMuteActive)
        assertTrue(overrideDuringPending.snapshot.manualOverrideActive)
    }

    @Test
    fun pauseAndStopRestoreManagedMuteAndCancelDebounce() {
        val sm = createStateMachine()
        val settings = DetectionSettings(bluetoothCompatMode = true)
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        sm.onPlaybackSignal(adSignal(), settings, isStreamAlreadyMuted = false)
        sm.onPlaybackSignal(trackSignal(), settings, isStreamAlreadyMuted = true)

        val paused = sm.onProtectionStateChanged(ProtectionState.Paused, settings, 30_000L)
        assertEquals(ProtectionState.Paused, paused.snapshot.protectionState)
        assertEquals(PlaybackClassification.Idle, paused.snapshot.classification)
        assertFalse(paused.snapshot.managedMuteActive)
        assertFalse(paused.snapshot.manualOverrideActive)
        assertTrue(paused.commands.contains(DetectorCommand.CancelDebounce))
        assertTrue(paused.commands.contains(DetectorCommand.RestoreAudio(useBluetoothCompat = true)))

        sm.onProtectionStateChanged(ProtectionState.Active, settings, 31_000L)
        sm.onPlaybackSignal(adSignal(), settings, isStreamAlreadyMuted = false)

        val stopped = sm.onProtectionStateChanged(ProtectionState.Stopped, settings, 32_000L)
        assertEquals(ProtectionState.Stopped, stopped.snapshot.protectionState)
        assertEquals(PlaybackClassification.Idle, stopped.snapshot.classification)
        assertFalse(stopped.snapshot.managedMuteActive)
        assertTrue(stopped.commands.contains(DetectorCommand.RestoreAudio(useBluetoothCompat = true)))
    }

    @Test
    fun inactivePlaybackRestoresManagedMuteAndClearsManualOverride() {
        val sm = createStateMachine()
        val settings = DetectionSettings()
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        sm.onPlaybackSignal(adSignal(), settings, isStreamAlreadyMuted = false)
        sm.onPlaybackSignal(trackSignal(), settings, isStreamAlreadyMuted = true)

        val idleOutput = sm.onPlaybackSignal(
            signal = trackSignal(isPlaying = false, timestampMs = 35_000L),
            settings = settings,
            isStreamAlreadyMuted = true,
        )

        assertEquals(PlaybackClassification.Idle, idleOutput.snapshot.classification)
        assertFalse(idleOutput.snapshot.managedMuteActive)
        assertFalse(idleOutput.snapshot.manualOverrideActive)
        assertTrue(idleOutput.commands.contains(DetectorCommand.CancelDebounce))
        assertTrue(idleOutput.commands.contains(DetectorCommand.RestoreAudio(useBluetoothCompat = false)))
        assertEquals(
            DiagnosticAction.ClassifiedIdle,
            idleOutput.commands.filterIsInstance<DetectorCommand.LogDiagnostic>().single().entry.action,
        )
    }

    @Test
    fun nonSpotifySignalWhileActiveDoesNotAlterCurrentAdState() {
        val sm = createStateMachine()
        val settings = DetectionSettings()
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        val ad = adSignal(mediaId = "spotify:ad:1", timestampMs = 10_000L)
        sm.onPlaybackSignal(ad, settings, isStreamAlreadyMuted = false)

        val youtubeSignal = trackSignal(title = "YouTube Video", artist = "Creator").copy(
            packageName = "com.google.android.youtube",
            timestampMs = 12_000L,
        )
        val output = sm.onPlaybackSignal(youtubeSignal, settings, isStreamAlreadyMuted = true)

        assertTrue(output.commands.isEmpty())
        assertEquals(PlaybackClassification.AdPlaying, output.snapshot.classification)
        assertTrue(output.snapshot.managedMuteActive)
        assertEquals(ad, output.snapshot.lastSignal)
    }

    @Test
    fun permissionRevokedStopsProtectionCancelsDebounceAndRestoresAudio() {
        val sm = createStateMachine()
        val settings = DetectionSettings(bluetoothCompatMode = true)
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)
        sm.onPlaybackSignal(adSignal(), settings, isStreamAlreadyMuted = false)
        sm.onPlaybackSignal(trackSignal(), settings, isStreamAlreadyMuted = true)

        val revoked = sm.onPermissionRevoked(settings, timestampMs = 40_000L)
        assertEquals(ProtectionState.Stopped, revoked.snapshot.protectionState)
        assertEquals(PlaybackClassification.Idle, revoked.snapshot.classification)
        assertFalse(revoked.snapshot.managedMuteActive)
        assertFalse(revoked.snapshot.manualOverrideActive)
        assertTrue(revoked.commands.contains(DetectorCommand.CancelDebounce))
        assertTrue(revoked.commands.contains(DetectorCommand.RestoreAudio(useBluetoothCompat = true)))
        assertEquals(
            DiagnosticAction.PermissionRevoked,
            revoked.commands.filterIsInstance<DetectorCommand.LogDiagnostic>().single().entry.action,
        )
    }

    @Test
    fun detectionSettingsClampsDebounceAndMuteStatisticsComputesMinutes() {
        assertEquals(200, DetectionSettings(unmuteDebounceMs = 50).clampedDebounceMs)
        assertEquals(1500, DetectionSettings(unmuteDebounceMs = 5000).clampedDebounceMs)
        assertEquals(750, DetectionSettings(unmuteDebounceMs = 750).clampedDebounceMs)

        assertEquals(3L, MuteStatistics(estimatedMutedMs = 185_000L).estimatedMutedMinutes)
        assertEquals(0L, MuteStatistics(estimatedMutedMs = 59_999L).estimatedMutedMinutes)
    }

    @Test
    fun manualOverrideResetsWhenNextDistinctAdStartsDirectly() {
        val sm = createStateMachine()
        val settings = DetectionSettings()
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)

        sm.onPlaybackSignal(adSignal(mediaId = "spotify:ad:1", timestampMs = 2_000L), settings, isStreamAlreadyMuted = false)
        sm.onManualOverride(timestampMs = 3_000L)
        assertTrue(sm.snapshot.manualOverrideActive)
        assertFalse(sm.snapshot.managedMuteActive)

        val secondAdDirect = sm.onPlaybackSignal(
            adSignal(mediaId = "spotify:ad:2", timestampMs = 20_000L),
            settings,
            isStreamAlreadyMuted = false,
        )
        assertFalse(secondAdDirect.snapshot.manualOverrideActive)
        assertTrue(secondAdDirect.snapshot.managedMuteActive)
        assertTrue(secondAdDirect.commands.contains(DetectorCommand.MuteAudio(useBluetoothCompat = false)))
    }

    @Test
    fun trackBoundaryAdDetectedAndSilenceRestoredTransitionCleanly() {
        val sm = createStateMachine()
        val settings = DetectionSettings(bluetoothCompatMode = true)
        sm.onProtectionStateChanged(ProtectionState.Active, settings, 1_000L)
        sm.onPlaybackSignal(trackSignal(timestampMs = 2_000L), settings, isStreamAlreadyMuted = false)

        val boundaryOut = sm.onTrackBoundaryAdDetected(
            timestampMs = 245_000L,
            settings = settings,
            isStreamAlreadyMuted = false,
        )
        assertEquals(PlaybackClassification.AdPlaying, boundaryOut.snapshot.classification)
        assertEquals(AdMatchReason.TrackBoundaryAdSuspected, boundaryOut.snapshot.lastReason)
        assertTrue(boundaryOut.snapshot.managedMuteActive)
        assertTrue(boundaryOut.commands.contains(DetectorCommand.MuteAudio(useBluetoothCompat = true)))

        val restoreOut = sm.onTrackBoundarySilenceRestored(
            timestampMs = 260_000L,
            settings = settings,
        )
        assertEquals(PlaybackClassification.Idle, restoreOut.snapshot.classification)
        assertFalse(restoreOut.snapshot.managedMuteActive)
        assertTrue(restoreOut.commands.contains(DetectorCommand.RestoreAudio(useBluetoothCompat = true)))
    }
}
