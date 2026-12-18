package io.github.ardiw1123.scify.domain.detector

import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.ClassificationResult
import io.github.ardiw1123.scify.domain.model.DetectionSettings
import io.github.ardiw1123.scify.domain.model.DetectorCommand
import io.github.ardiw1123.scify.domain.model.DetectorOutput
import io.github.ardiw1123.scify.domain.model.DetectorSnapshot
import io.github.ardiw1123.scify.domain.model.DiagnosticAction
import io.github.ardiw1123.scify.domain.model.DiagnosticEntry
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.domain.model.SignalSource

class AdDetectorStateMachine(
    private val idGenerator: () -> String = { java.util.UUID.randomUUID().toString() },
) {
    var snapshot: DetectorSnapshot = DetectorSnapshot()
        private set

    fun onProtectionStateChanged(
        newState: ProtectionState,
        settings: DetectionSettings,
        timestampMs: Long,
    ): DetectorOutput {
        if (newState == snapshot.protectionState) {
            return DetectorOutput(snapshot, emptyList())
        }

        if (newState != ProtectionState.Active) {
            val commands = mutableListOf<DetectorCommand>()
            if (snapshot.classification == PlaybackClassification.UnmutePending) {
                commands += DetectorCommand.CancelDebounce
            }
            if (snapshot.managedMuteActive) {
                commands += DetectorCommand.RestoreAudio(settings.bluetoothCompatMode)
                commands += DetectorCommand.LogDiagnostic(
                    buildDiagnostic(
                        signal = snapshot.lastSignal,
                        timestampMs = timestampMs,
                        classification = PlaybackClassification.Idle,
                        reason = AdMatchReason.PlaybackInactive,
                        action = DiagnosticAction.Restored,
                    ),
                )
            }
            val updatedSnapshot = snapshot.copy(
                protectionState = newState,
                classification = PlaybackClassification.Idle,
                managedMuteActive = false,
                manualOverrideActive = false,
                lastReason = AdMatchReason.PlaybackInactive,
            )
            snapshot = updatedSnapshot
            return DetectorOutput(updatedSnapshot, commands)
        }

        val updatedSnapshot = snapshot.copy(protectionState = ProtectionState.Active)
        snapshot = updatedSnapshot
        return DetectorOutput(updatedSnapshot, emptyList())
    }

    fun onPlaybackSignal(
        signal: PlaybackSignal,
        settings: DetectionSettings,
        isStreamAlreadyMuted: Boolean,
    ): DetectorOutput {
        if (snapshot.protectionState != ProtectionState.Active) {
            return DetectorOutput(snapshot, emptyList())
        }

        val result = AdClassifier.classify(
            signal = signal,
            previous = snapshot.classification,
            patterns = settings.customAdPatterns,
        )

        if (result.reason == AdMatchReason.NonSpotifyIgnored) {
            return DetectorOutput(snapshot, emptyList())
        }

        return when (result.classification) {
            PlaybackClassification.Idle -> handleIdle(signal, result, settings)
            PlaybackClassification.AdPlaying -> handleAdPlaying(signal, result, settings, isStreamAlreadyMuted)
            PlaybackClassification.TrackPlaying -> handleTrackPlaying(signal, result, settings)
            PlaybackClassification.UnmutePending -> handleTrackPlaying(signal, result, settings)
        }
    }

    fun onDebounceElapsed(
        settings: DetectionSettings,
        timestampMs: Long,
    ): DetectorOutput {
        if (
            snapshot.protectionState != ProtectionState.Active ||
            snapshot.classification != PlaybackClassification.UnmutePending
        ) {
            return DetectorOutput(snapshot, emptyList())
        }

        val commands = mutableListOf<DetectorCommand>()
        val wasManagedMute = snapshot.managedMuteActive
        val updatedSnapshot = snapshot.copy(
            classification = PlaybackClassification.TrackPlaying,
            managedMuteActive = false,
            manualOverrideActive = false,
        )
        snapshot = updatedSnapshot

        if (wasManagedMute) {
            commands += DetectorCommand.RestoreAudio(settings.bluetoothCompatMode)
            commands += DetectorCommand.LogDiagnostic(
                buildDiagnostic(
                    signal = snapshot.lastSignal,
                    timestampMs = timestampMs,
                    classification = PlaybackClassification.TrackPlaying,
                    reason = snapshot.lastReason,
                    action = DiagnosticAction.Restored,
                ),
            )
        } else {
            commands += DetectorCommand.LogDiagnostic(
                buildDiagnostic(
                    signal = snapshot.lastSignal,
                    timestampMs = timestampMs,
                    classification = PlaybackClassification.TrackPlaying,
                    reason = snapshot.lastReason,
                    action = DiagnosticAction.ClassifiedTrack,
                ),
            )
        }

        return DetectorOutput(updatedSnapshot, commands)
    }

    fun onManualOverride(timestampMs: Long): DetectorOutput {
        if (snapshot.protectionState != ProtectionState.Active || !snapshot.managedMuteActive) {
            return DetectorOutput(snapshot, emptyList())
        }

        val commands = mutableListOf<DetectorCommand>()
        if (snapshot.classification == PlaybackClassification.UnmutePending) {
            commands += DetectorCommand.CancelDebounce
        }

        val updatedSnapshot = snapshot.copy(
            managedMuteActive = false,
            manualOverrideActive = true,
        )
        snapshot = updatedSnapshot

        commands += DetectorCommand.LogDiagnostic(
            buildDiagnostic(
                signal = snapshot.lastSignal,
                timestampMs = timestampMs,
                classification = updatedSnapshot.classification,
                reason = updatedSnapshot.lastReason,
                action = DiagnosticAction.ManualOverrideDetected,
            ),
        )

        return DetectorOutput(updatedSnapshot, commands)
    }

    fun onPermissionRevoked(
        settings: DetectionSettings,
        timestampMs: Long,
    ): DetectorOutput {
        val commands = mutableListOf<DetectorCommand>()
        if (snapshot.classification == PlaybackClassification.UnmutePending) {
            commands += DetectorCommand.CancelDebounce
        }
        if (snapshot.managedMuteActive) {
            commands += DetectorCommand.RestoreAudio(settings.bluetoothCompatMode)
        }

        val updatedSnapshot = snapshot.copy(
            protectionState = ProtectionState.Stopped,
            classification = PlaybackClassification.Idle,
            managedMuteActive = false,
            manualOverrideActive = false,
            lastReason = AdMatchReason.PlaybackInactive,
        )
        snapshot = updatedSnapshot

        commands += DetectorCommand.LogDiagnostic(
            buildDiagnostic(
                signal = snapshot.lastSignal,
                timestampMs = timestampMs,
                classification = PlaybackClassification.Idle,
                reason = AdMatchReason.PlaybackInactive,
                action = DiagnosticAction.PermissionRevoked,
            ),
        )

        return DetectorOutput(updatedSnapshot, commands)
    }

    fun onTrackBoundaryAdDetected(
        timestampMs: Long,
        settings: DetectionSettings,
        isStreamAlreadyMuted: Boolean,
    ): DetectorOutput {
        if (
            snapshot.protectionState != ProtectionState.Active ||
            snapshot.classification == PlaybackClassification.AdPlaying
        ) {
            return DetectorOutput(snapshot, emptyList())
        }

        val commands = mutableListOf<DetectorCommand>()
        if (snapshot.classification == PlaybackClassification.UnmutePending) {
            commands += DetectorCommand.CancelDebounce
        }

        val previousSignal = snapshot.lastSignal
        val syntheticSignal = PlaybackSignal(
            packageName = PlaybackSignal.SPOTIFY_PACKAGE,
            title = "Advertisement (track boundary)",
            artist = "Spotify",
            album = previousSignal?.album,
            mediaId = null,
            durationMs = DEFAULT_ESTIMATED_AD_DURATION_MS,
            isPlaying = true,
            timestampMs = timestampMs,
            source = SignalSource.BroadcastFallback,
        )

        val newManagedMute = !isStreamAlreadyMuted
        val diagnosticAction = if (isStreamAlreadyMuted) {
            DiagnosticAction.SkippedPreMuted
        } else {
            commands += DetectorCommand.MuteAudio(settings.bluetoothCompatMode)
            commands += DetectorCommand.RecordMutedAd(
                estimatedDurationMs = DEFAULT_ESTIMATED_AD_DURATION_MS,
                timestampMs = timestampMs,
            )
            DiagnosticAction.Muted
        }

        val updatedSnapshot = snapshot.copy(
            classification = PlaybackClassification.AdPlaying,
            managedMuteActive = newManagedMute,
            manualOverrideActive = false,
            lastSignal = syntheticSignal,
            lastReason = AdMatchReason.TrackBoundaryAdSuspected,
        )
        snapshot = updatedSnapshot

        commands += DetectorCommand.LogDiagnostic(
            buildDiagnostic(
                signal = syntheticSignal,
                timestampMs = timestampMs,
                classification = PlaybackClassification.AdPlaying,
                reason = AdMatchReason.TrackBoundaryAdSuspected,
                action = diagnosticAction,
            ),
        )

        return DetectorOutput(updatedSnapshot, commands)
    }

    fun onTrackBoundarySilenceRestored(
        timestampMs: Long,
        settings: DetectionSettings,
    ): DetectorOutput {
        if (
            snapshot.protectionState != ProtectionState.Active ||
            snapshot.classification != PlaybackClassification.AdPlaying ||
            snapshot.lastReason != AdMatchReason.TrackBoundaryAdSuspected
        ) {
            return DetectorOutput(snapshot, emptyList())
        }

        val commands = mutableListOf<DetectorCommand>()
        val action = if (snapshot.managedMuteActive) {
            commands += DetectorCommand.RestoreAudio(settings.bluetoothCompatMode)
            DiagnosticAction.Restored
        } else {
            DiagnosticAction.ClassifiedIdle
        }

        val updatedSnapshot = snapshot.copy(
            classification = PlaybackClassification.Idle,
            managedMuteActive = false,
            manualOverrideActive = false,
            lastReason = AdMatchReason.PlaybackInactive,
        )
        snapshot = updatedSnapshot

        commands += DetectorCommand.LogDiagnostic(
            buildDiagnostic(
                signal = snapshot.lastSignal,
                timestampMs = timestampMs,
                classification = PlaybackClassification.Idle,
                reason = AdMatchReason.PlaybackInactive,
                action = action,
            ),
        )

        return DetectorOutput(updatedSnapshot, commands)
    }

    private fun handleIdle(
        signal: PlaybackSignal,
        result: ClassificationResult,
        settings: DetectionSettings,
    ): DetectorOutput {
        val commands = mutableListOf<DetectorCommand>()
        if (snapshot.classification == PlaybackClassification.UnmutePending) {
            commands += DetectorCommand.CancelDebounce
        }
        if (snapshot.managedMuteActive) {
            commands += DetectorCommand.RestoreAudio(settings.bluetoothCompatMode)
        }

        val updatedSnapshot = snapshot.copy(
            classification = PlaybackClassification.Idle,
            managedMuteActive = false,
            manualOverrideActive = false,
            lastSignal = signal,
            lastReason = result.reason,
        )
        snapshot = updatedSnapshot

        commands += DetectorCommand.LogDiagnostic(
            buildDiagnostic(
                signal = signal,
                timestampMs = signal.timestampMs,
                classification = PlaybackClassification.Idle,
                reason = result.reason,
                action = DiagnosticAction.ClassifiedIdle,
            ),
        )

        return DetectorOutput(updatedSnapshot, commands)
    }

    private fun handleAdPlaying(
        signal: PlaybackSignal,
        result: ClassificationResult,
        settings: DetectionSettings,
        isStreamAlreadyMuted: Boolean,
    ): DetectorOutput {
        val previous = snapshot.classification
        val previousSignal = snapshot.lastSignal
        val commands = mutableListOf<DetectorCommand>()

        if (previous == PlaybackClassification.UnmutePending) {
            commands += DetectorCommand.CancelDebounce
        }

        val trimmedMediaId = signal.mediaId?.trim().orEmpty()
        val previousMediaId = previousSignal?.mediaId?.trim().orEmpty()
        val hasNewAdMediaId = trimmedMediaId.startsWith("spotify:ad:", ignoreCase = true) &&
            !trimmedMediaId.equals(previousMediaId, ignoreCase = true)

        val isNewAdSegment = result.reason != AdMatchReason.MidBreakBlankTitleHold &&
            ((previous != PlaybackClassification.AdPlaying && previous != PlaybackClassification.UnmutePending) ||
                hasNewAdMediaId)

        val overrideActive = if (isNewAdSegment) {
            false
        } else {
            snapshot.manualOverrideActive
        }

        var newManagedMute = snapshot.managedMuteActive
        var diagnosticAction: DiagnosticAction? = null

        if (result.reason == AdMatchReason.MidBreakBlankTitleHold) {
            diagnosticAction = DiagnosticAction.HeldMidBreak
        } else if (!overrideActive && !snapshot.managedMuteActive) {
            if (isStreamAlreadyMuted) {
                newManagedMute = false
                diagnosticAction = DiagnosticAction.SkippedPreMuted
            } else {
                newManagedMute = true
                commands += DetectorCommand.MuteAudio(settings.bluetoothCompatMode)
                diagnosticAction = DiagnosticAction.Muted
            }
        } else if ((isNewAdSegment || previous == PlaybackClassification.UnmutePending) && snapshot.managedMuteActive) {
            diagnosticAction = DiagnosticAction.Muted
        }

        if (isNewAdSegment && newManagedMute) {
            val estimatedDurationMs = signal.durationMs.takeIf { it > 0L } ?: DEFAULT_ESTIMATED_AD_DURATION_MS
            commands += DetectorCommand.RecordMutedAd(
                estimatedDurationMs = estimatedDurationMs,
                timestampMs = signal.timestampMs,
            )
        }

        val updatedSnapshot = snapshot.copy(
            classification = PlaybackClassification.AdPlaying,
            managedMuteActive = newManagedMute,
            manualOverrideActive = overrideActive,
            lastSignal = signal,
            lastReason = result.reason,
        )
        snapshot = updatedSnapshot

        if (diagnosticAction != null) {
            commands += DetectorCommand.LogDiagnostic(
                buildDiagnostic(
                    signal = signal,
                    timestampMs = signal.timestampMs,
                    classification = PlaybackClassification.AdPlaying,
                    reason = result.reason,
                    action = diagnosticAction,
                ),
            )
        }

        return DetectorOutput(updatedSnapshot, commands)
    }

    private fun handleTrackPlaying(
        signal: PlaybackSignal,
        result: ClassificationResult,
        settings: DetectionSettings,
    ): DetectorOutput {
        val previous = snapshot.classification
        val previousSignal = snapshot.lastSignal
        val commands = mutableListOf<DetectorCommand>()

        if (previous == PlaybackClassification.AdPlaying) {
            val updatedSnapshot = snapshot.copy(
                classification = PlaybackClassification.UnmutePending,
                lastSignal = signal,
                lastReason = result.reason,
            )
            snapshot = updatedSnapshot
            commands += DetectorCommand.ScheduleDebounce(settings.clampedDebounceMs.toLong())
            commands += DetectorCommand.LogDiagnostic(
                buildDiagnostic(
                    signal = signal,
                    timestampMs = signal.timestampMs,
                    classification = PlaybackClassification.UnmutePending,
                    reason = result.reason,
                    action = DiagnosticAction.UnmuteScheduled,
                ),
            )
            return DetectorOutput(updatedSnapshot, commands)
        }

        if (previous == PlaybackClassification.UnmutePending) {
            val updatedSnapshot = snapshot.copy(
                lastSignal = signal,
                lastReason = result.reason,
            )
            snapshot = updatedSnapshot
            return DetectorOutput(updatedSnapshot, emptyList())
        }

        if (snapshot.managedMuteActive) {
            commands += DetectorCommand.RestoreAudio(settings.bluetoothCompatMode)
        }

        val trackChanged = previous != PlaybackClassification.TrackPlaying ||
            previousSignal?.title?.trim() != signal.title?.trim() ||
            previousSignal?.artist?.trim() != signal.artist?.trim()

        val updatedSnapshot = snapshot.copy(
            classification = PlaybackClassification.TrackPlaying,
            managedMuteActive = false,
            manualOverrideActive = false,
            lastSignal = signal,
            lastReason = result.reason,
        )
        snapshot = updatedSnapshot

        if (trackChanged) {
            commands += DetectorCommand.LogDiagnostic(
                buildDiagnostic(
                    signal = signal,
                    timestampMs = signal.timestampMs,
                    classification = PlaybackClassification.TrackPlaying,
                    reason = result.reason,
                    action = DiagnosticAction.ClassifiedTrack,
                ),
            )
        }

        return DetectorOutput(updatedSnapshot, commands)
    }

    private fun buildDiagnostic(
        signal: PlaybackSignal?,
        timestampMs: Long,
        classification: PlaybackClassification,
        reason: AdMatchReason,
        action: DiagnosticAction,
    ): DiagnosticEntry {
        return DiagnosticEntry(
            id = idGenerator(),
            timestampMs = timestampMs,
            title = signal?.title?.trim().orEmpty(),
            artist = signal?.artist?.trim().orEmpty(),
            durationMs = signal?.durationMs ?: 0L,
            classification = classification,
            reason = reason,
            action = action,
            source = signal?.source ?: SignalSource.MediaSession,
        )
    }

    companion object {
        const val DEFAULT_ESTIMATED_AD_DURATION_MS = 30_000L
    }
}
