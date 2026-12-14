# Testing, Automated E2E, and UAT Specification

Two-layer verification contract per [ADR 0004](../adr/0004-simulated-spotify-session-for-automated-e2e.md) and [PRD.md](../../PRD.md).

## Layer 1A: JVM unit tests (`app/src/test/`)

Runs on host JDK `25.0.2` via `.\gradlew.bat testDebugUnitTest`:

1. `AdClassifierTest`: built-in markers, `spotify:ad:` prefix, safe-mode `CustomAdPattern` (`Exact` and `Contains` gated on blank/`"Spotify"` artist), short duration `1..45_000 ms` with missing artist, `durationMs == 0` with real artist (must stay `TrackPlaying`), blank title mid-break hold.
2. `AdDetectorStateMachineTest`: `ProtectionState` isolation (`Stopped`/`Paused` ignore signals), `UnmuteDebounce` virtual-clock timing (`200..1500 ms`), ad-break re-trigger cancelling pending unmute, `ManagedMute` vs pre-muted device preservation, `ManualOverride` cancellation and reset on next track/`Idle`, pause/stop volume restore.
3. `ActivityRingBufferAndStatsTest`: 50-entry capacity cap, newest-first order, 7-day rolling bucket pruning, session/7-day/all-time/estimated-minutes math, reset/clear atomicity.
4. `DataStoreSerializationTest`: round-trip JSON serialization for `ScifySettings` and `PersistedActivityData`, `ReplaceFileCorruptionHandler` recovery from malformed JSON.
5. `ProtectionCoordinatorTest`: fake `VolumeController` + fake signal source verifying end-to-end orchestration, broadcast-vs-MediaSession deduplication, and optional auto-launch Spotify toggle.

## Layer 1B: Debug-only simulated Spotify signal harness (`app/src/debug/`)

1. `SimulatedSpotifyHarness` and `SimulatedSpotifyBroadcastReceiver` live strictly under `app/src/debug/` with `app/src/debug/AndroidManifest.xml`.
2. Allows `androidTest` cases to inject deterministic `PlaybackSignal` transitions (track -> ad -> mid-break gap -> second ad -> track -> pause/stop -> `ManualOverride`) directly into `ProtectionCoordinator` while driving real `AndroidAudioVolumeController`, `AudioManager.STREAM_MUSIC`, `ScifyForegroundService`, and `ScifyTileService`.
3. Release verification checks `app/build/outputs/apk/release/` and the merged release manifest to guarantee zero `SimulatedSpotify*` classes or receivers, zero `INTERNET`, and zero `RECEIVE_BOOT_COMPLETED` in release builds.

## Layer 1C: Local AVD and Instrumented E2E (`app/src/androidTest/`)

Target AVD `scify_e2e_api37` created with `avdmanager.bat` from `system-images;android-37.0;google_apis_playstore;x86_64`, executed via `.\gradlew.bat connectedDebugAndroidTest`:

| Test class | Verification scope |
|---|---|
| `PermissionGateE2ETest` | `PermissionGate` blocks `Home` until Notification Access + `POST_NOTIFICATIONS` are granted, then unlocks cleanly |
| `AdMutingAndAudioRestoreE2ETest` | Real `AudioManager.STREAM_MUSIC` mute <= `500 ms`, `UnmuteDebounce` hold across multi-ad `AdBreak`, auto-restore on track/pause/stop, `BluetoothCompatibilityMode` numeric save/restore, `ManualOverride` preservation |
| `ForegroundServicePersistenceE2ETest` | UI Automator verifies foreground notification (`Pause`/`Stop` actions with `FLAG_IMMUTABLE`) and continued ad muting after `MainActivity` is swiped from Recents |
| `SettingsActivityAndLocaleE2ETest` | Theme switching (Dark/Light), runtime EN/ID locale switch, debounce slider, `CustomAdPattern` safe-mode creation, 7-day chart, 50-log feed `Copy`/`Clear`/`Reset` |
| `QuickSettingsTileE2ETest` | `ScifyTileService` state synchronization and tap toggle |

## Five Review Focus invariants (pinned to tests)

| # | Edge condition | Expected behavior | Owning test |
|---|---|---|---|
| 1 | `durationMs == 0` with filled `artist`, or blank `title` mid-`AdBreak` | Real track stays `TrackPlaying`; blank title mid-break holds mute | `AdClassifierTest`, `AdDetectorStateMachineTest` |
| 2 | User muted media stream manually before ad arrives | Scify skips `ManagedMute` and never auto-unmutes when music resumes | `AdDetectorStateMachineTest`, `AdMutingAndAudioRestoreE2ETest` |
| 3 | `Settings.System` observer fires on Scify's own mute vs user volume raise | Internal ~350 ms guard ignores Scify's own write; real user volume raise triggers `ManualOverride` | `ProtectionCoordinatorTest`, `AdMutingAndAudioRestoreE2ETest` |
| 4 | Fallback broadcast `length` as `Int` or `Long`, plus duplicate `MediaSession` event | Safe type extraction without exception; deduplication prevents double-counting `MuteStatistics` | `ProtectionCoordinatorTest` |
| 5 | Runtime revocation of Notification Access or Tile tap on API 34+ without permission | `SecurityException` transitions safely to `Stopped` and restores volume; Tile opens `PermissionGate` via `PendingIntent` | `ProtectionCoordinatorTest`, `QuickSettingsTileE2ETest` |

## Layer 2: Manual real-device UAT (`docs/UAT-MANUAL-CHECKLIST.md`)

Delivered in Phase 6 covering live Spotify Free playback: 20 ad segments with screen locked in pocket (>= 95% accuracy, <= 500 ms latency), 2-hour survival after swiping `MainActivity` from Recents, Bluetooth headset Absolute Volume behavior, hardware volume-up `ManualOverride`, audio isolation against YouTube/WhatsApp Voice Notes, and OEM battery pages.

## UI `antislop` Delivery Gate verification

Before completing Phase 5 and Phase 6:
1. Run `.\gradlew.bat lintDebug` with 0 errors.
2. Verify all color pairings in Dark and Light via `contrast-check.py`.
3. Perform recorded click-through of every interactive control on Dark and Light themes, EN and ID locales, and `200%` font scale on `scify_e2e_api37`.
