# Phase 3 Plan: Jetpack DataStore Persistence and Manual DI

**Goal:** Implement `kotlinx.serialization`-backed Jetpack DataStore repositories for settings, custom ad patterns, rolling 7-day plus all-time `MuteStatistics`, and the 50-entry `DiagnosticEntry` ring buffer, wired through `ScifyAppContainer`.

**Read first:** [ADR 0003](../adr/0003-manual-di-and-datastore-persistence.md), [architecture.md](../specs/architecture.md), and [tech-stack.md](../specs/tech-stack.md).

## Files to create or update

- `app/src/main/java/io/github/ardiw1123/scify/data/SettingsData.kt` (`ThemeMode`, `AppLanguage`, `ScifySettings` `@Serializable` with defaults: `unmuteDebounceMs = 400`, `bluetoothCompatMode = false`, `autoLaunchSpotifyOnActivate = false`, `themeMode = ThemeMode.Dark`, `appLanguage = AppLanguage.System`, `customAdPatterns = emptyList()`, plus `SettingsSerializer`)
- `app/src/main/java/io/github/ardiw1123/scify/data/ActivityData.kt` (`PersistedActivityData` `@Serializable`, `ActivitySerializer`, pure helpers for bounded 50-entry `DiagnosticEntry` insertion and rolling 7-day `DailyMuteBucket` pruning)
- `app/src/main/java/io/github/ardiw1123/scify/data/SettingsRepository.kt` (DataStore owner with `ReplaceFileCorruptionHandler`, clamping `unmuteDebounceMs` to `200..1500`, CRUD for `CustomAdPattern`)
- `app/src/main/java/io/github/ardiw1123/scify/data/ActivityRepository.kt` (atomic `recordAdMuted`, `appendDiagnostic`, `clearDiagnostics`, `resetStatistics`, `sessionCount` reset on app process start)
- `app/src/main/java/io/github/ardiw1123/scify/di/ScifyAppContainer.kt` (manual DI graph holding repositories, `Clock`, `AdClassifier`, `AdDetectorStateMachine`, platform bridges, and `ProtectionCoordinator`; supports test instance swap)
- `app/src/main/java/io/github/ardiw1123/scify/ScifyApplication.kt` (creates `ScifyAppContainer` once per process)
- `app/proguard-rules.pro` (keep `@Serializable` companion/serializer classes under AGP 9.1 R8 repackaging)
- `app/src/test/java/io/github/ardiw1123/scify/data/ActivityRingBufferAndStatsTest.kt`
- `app/src/test/java/io/github/ardiw1123/scify/data/DataStoreSerializationTest.kt`

## Steps

1. Write failing `ActivityRingBufferAndStatsTest` (50-entry cap, newest-first eviction, 7-day rolling bucket pruning across date rollovers, all-time retention, estimated muted minutes calculation, `clearDiagnostics`, `resetStatistics`) and `DataStoreSerializationTest` (JSON round-trip and corrupt-JSON fallback recovery).
2. Implement `SettingsData.kt` and `ActivityData.kt` serializers and pure ring-buffer/bucket helpers.
3. Implement `SettingsRepository.kt` and `ActivityRepository.kt` backed by `DataStoreFactory.create` with `ReplaceFileCorruptionHandler` and `Json { ignoreUnknownKeys = true; encodeDefaults = true }`.
4. Implement `ScifyAppContainer.kt` (wiring repositories first; platform/coordinator fields added cleanly in Phase 4) and `ScifyApplication.kt`, plus `@Serializable` ProGuard keep rules.
5. Run `.\gradlew.bat testDebugUnitTest --console=plain`, log completion in `docs/logs/003-phase-3-persistence-and-manual-di.md`, and update `docs/STATE.md`.

## Definition of Done (DoD)

1. Both DataStore stores (`scify_settings.json`, `scify_activity.json`) use `kotlinx.serialization` with `ReplaceFileCorruptionHandler` and zero Room/Hilt/KSP dependencies.
2. Diagnostic ring buffer strictly caps at `50` entries and `DailyMuteBucket` retains only the latest `7` calendar days while keeping all-time counts until explicit user reset.
3. All Phase 2 and Phase 3 unit tests pass via `.\gradlew.bat testDebugUnitTest`.
4. Handoff log `003` and `STATE.md` are updated.

## Success Criteria

1. `.\gradlew.bat testDebugUnitTest --tests "*.data.*"` exits `0` with 100% pass rate.
2. Serializing and deserializing malformed/truncated JSON throws no unhandled exception and restores clean default `ScifySettings` / `PersistedActivityData`.

## Re-plan if:

- AGP 9.1 / Kotlin 2.3.20 `kotlinx-serialization` plugin encounters a compiler or R8 keep-rule conflict on DataStore serializers.
