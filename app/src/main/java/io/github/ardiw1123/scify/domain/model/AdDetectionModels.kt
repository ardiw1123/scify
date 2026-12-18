package io.github.ardiw1123.scify.domain.model

enum class AdMatchReason {
    SpotifyAdMediaId,
    BuiltInTitleMarker,
    CustomAdPattern,
    ShortDurationMissingArtist,
    MidBreakBlankTitleHold,
    TrackBoundaryAdSuspected,
    NotAnAd,
    PlaybackInactive,
    NonSpotifyIgnored,
}

enum class PatternMatchMode {
    Exact,
    Contains,
}

data class CustomAdPattern(
    val id: String,
    val keyword: String,
    val mode: PatternMatchMode,
    val enabled: Boolean = true,
)

data class DetectionSettings(
    val unmuteDebounceMs: Int = DEFAULT_UNMUTE_DEBOUNCE_MS,
    val bluetoothCompatMode: Boolean = false,
    val autoLaunchSpotifyOnActivate: Boolean = false,
    val customAdPatterns: List<CustomAdPattern> = emptyList(),
) {
    val clampedDebounceMs: Int
        get() = unmuteDebounceMs.coerceIn(MIN_UNMUTE_DEBOUNCE_MS, MAX_UNMUTE_DEBOUNCE_MS)

    companion object {
        const val MIN_UNMUTE_DEBOUNCE_MS = 200
        const val MAX_UNMUTE_DEBOUNCE_MS = 1500
        const val DEFAULT_UNMUTE_DEBOUNCE_MS = 400
    }
}

enum class DiagnosticAction {
    Muted,
    UnmuteScheduled,
    Restored,
    SkippedPreMuted,
    ManualOverrideDetected,
    IgnoredProtectionInactive,
    HeldMidBreak,
    ClassifiedTrack,
    ClassifiedIdle,
    PermissionRevoked,
}

data class DiagnosticEntry(
    val id: String,
    val timestampMs: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val classification: PlaybackClassification,
    val reason: AdMatchReason,
    val action: DiagnosticAction,
    val source: SignalSource,
)

data class DailyMuteBucket(
    val epochDay: Long,
    val mutedSegments: Int,
    val estimatedMutedMs: Long,
)

data class MuteStatistics(
    val sessionMutedSegments: Int = 0,
    val lastSevenDaysMutedSegments: Int = 0,
    val allTimeMutedSegments: Int = 0,
    val estimatedMutedMs: Long = 0L,
    val dailyBuckets: List<DailyMuteBucket> = emptyList(),
) {
    val estimatedMutedMinutes: Long
        get() = estimatedMutedMs / 60_000L
}

data class ClassificationResult(
    val classification: PlaybackClassification,
    val reason: AdMatchReason,
    val matchedPatternKeyword: String? = null,
)

sealed interface DetectorCommand {
    data class MuteAudio(val useBluetoothCompat: Boolean) : DetectorCommand
    data class RestoreAudio(val useBluetoothCompat: Boolean) : DetectorCommand
    data class ScheduleDebounce(val delayMs: Long) : DetectorCommand
    data object CancelDebounce : DetectorCommand
    data class LogDiagnostic(val entry: DiagnosticEntry) : DetectorCommand
    data class RecordMutedAd(val estimatedDurationMs: Long, val timestampMs: Long) : DetectorCommand
}

data class DetectorSnapshot(
    val protectionState: ProtectionState = ProtectionState.Stopped,
    val classification: PlaybackClassification = PlaybackClassification.Idle,
    val managedMuteActive: Boolean = false,
    val manualOverrideActive: Boolean = false,
    val lastSignal: PlaybackSignal? = null,
    val lastReason: AdMatchReason = AdMatchReason.PlaybackInactive,
)

data class DetectorOutput(
    val snapshot: DetectorSnapshot,
    val commands: List<DetectorCommand>,
)
