# Phase 2 Plan: Pure Kotlin Domain Model and `AdDetector` State Machine

**Goal:** Implement the pure Kotlin domain models and TDD-verified `AdClassifier` + `AdDetectorStateMachine` covering all detection rules, `UnmuteDebounce`, `ManagedMute`, `ManualOverride`, safe-mode `CustomAdPattern`, zero/missing duration handling, `MuteStatistics`, and `DiagnosticEntry` emission.

**Read first:** [GLOSSARY.md](../../GLOSSARY.md) and [architecture.md](../specs/architecture.md) (Domain model section).

## Files to create

- `app/src/main/java/io/github/ardiw1123/scify/domain/clock/Clock.kt` (`interface Clock { fun nowEpochMs(): Long }`, `SystemClock`)
- `app/src/main/java/io/github/ardiw1123/scify/domain/model/ProtectionState.kt` (`enum class ProtectionState { Active, Paused, Stopped }`)
- `app/src/main/java/io/github/ardiw1123/scify/domain/model/PlaybackClassification.kt` (`enum class PlaybackClassification { Idle, TrackPlaying, AdPlaying, UnmutePending }`)
- `app/src/main/java/io/github/ardiw1123/scify/domain/model/PlaybackSignal.kt` (`SignalSource`, `PlaybackSignal` with `packageName`, `title`, `artist`, `album`, `mediaId`, `durationMs`, `isPlaying`, `timestampMs`, `source`)
- `app/src/main/java/io/github/ardiw1123/scify/domain/model/AdDetectionModels.kt` (`AdMatchReason`, `PatternMatchMode`, `CustomAdPattern`, `DetectionSettings`, `DiagnosticAction`, `DiagnosticEntry`, `DailyMuteBucket`, `MuteStatistics`, `DetectorOutput`)
- `app/src/main/java/io/github/ardiw1123/scify/domain/detector/AdClassifier.kt` (`fun classify(signal: PlaybackSignal, previous: PlaybackClassification, patterns: List<CustomAdPattern>): ClassificationResult`)
- `app/src/main/java/io/github/ardiw1123/scify/domain/detector/AdDetectorStateMachine.kt` (stateless or encapsulated pure state machine returning explicit `DetectorOutput` commands: `MuteAudio`, `RestoreAudio`, `ScheduleDebounce(delayMs)`, `CancelDebounce`, `LogDiagnostic`, `RecordMutedAd`)
- `app/src/test/java/io/github/ardiw1123/scify/domain/detector/AdClassifierTest.kt`
- `app/src/test/java/io/github/ardiw1123/scify/domain/detector/AdDetectorStateMachineTest.kt`

## Steps (TDD cycle)

1. Write failing `AdClassifierTest` covering: `spotify:ad:` prefix, built-in markers (`Advertisement`, `Spotify`, `Iklan`, `Spotify Free`, `Sponsored`), safe-mode `CustomAdPattern` (`Exact` and `Contains` gated on blank/`"Spotify"` artist), rejection of custom patterns when a real artist exists, short duration `1..45_000 ms` with missing artist, `durationMs == 0` with real artist staying `TrackPlaying`, blank title holding `AdPlaying`/`UnmutePending`, and non-Spotify package rejection.
2. Run `.\gradlew.bat testDebugUnitTest --tests "*AdClassifierTest"` to confirm red failure before implementation.
3. Implement domain model files and `AdClassifier`. Run `AdClassifierTest` to confirm green pass.
4. Write failing `AdDetectorStateMachineTest` covering: `Stopped`/`Paused` ignoring signals and restoring any `ManagedMute`; `AdPlaying` emitting `MuteAudio`; `AdBreak` gap transitioning to `UnmutePending` for `unmuteDebounceMs` (`200..1500 ms`) and cancelling unmute when a second ad arrives before expiry; `onDebounceElapsed()` restoring audio on `TrackPlaying`; pre-muted device skipping `ManagedMute` and not unmuting after ad; `ManualOverride` suppressing re-mute until next track/`Idle`; pause/stop restoring `ManagedMute`; `MuteStatistics` counting only new `AdSegment` transitions.
5. Run `.\gradlew.bat testDebugUnitTest --tests "*AdDetectorStateMachineTest"` to confirm red failure, then implement `AdDetectorStateMachine` and verify green pass.
6. Log completion in `docs/logs/002-phase-2-domain-and-ad-detector.md` and update `docs/STATE.md`.

## Definition of Done (DoD)

1. Domain package contains zero Android framework imports (`android.*`), depending only on Kotlin stdlib.
2. All terminology matches `GLOSSARY.md` (`ProtectionState`, `PlaybackClassification`, `PlaybackSignal`, `CustomAdPattern`, `ManagedMute`, `ManualOverride`, `UnmuteDebounce`, `DiagnosticEntry`, `MuteStatistics`).
3. All unit tests in `AdClassifierTest` and `AdDetectorStateMachineTest` pass via `.\gradlew.bat testDebugUnitTest`.
4. Handoff log `002` and `STATE.md` are updated.

## Success Criteria

1. `.\gradlew.bat testDebugUnitTest --tests "*.domain.*"` exits `0` with 100% pass rate and 0 skipped tests.
2. Every Review Focus item affecting domain classification (#1 zero/missing duration & blank mid-break title, #2 pre-muted device preservation, #3 `ManualOverride` lifecycle) has a passing unit test assertion.

## Re-plan if:

- A Spotify metadata rule ambiguity cannot be resolved deterministically without breaking one of the existing PRD heuristics.
