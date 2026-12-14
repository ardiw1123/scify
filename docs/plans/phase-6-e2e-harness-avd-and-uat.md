# Phase 6 Plan: Debug E2E Harness, AVD Execution, Release Audit, and Manual UAT

**Goal:** Implement the debug-only Spotify simulation harness, create and boot local AVD `scify_e2e_api37` (`android-37.0`), pass all 5 Automated Instrumented E2E suites (`Compose UI Test` + `UI Automator`), audit the release APK isolation, author `docs/UAT-MANUAL-CHECKLIST.md`, and complete the `antislop` Delivery Gate.

**Read first:** [testing-uat.md](../specs/testing-uat.md), [ADR 0004](../adr/0004-simulated-spotify-session-for-automated-e2e.md), and [PRD.md](../../PRD.md).

## Files to create or update

- Debug-only simulation harness (never compiled into `release`):
  - `app/src/debug/java/io/github/ardiw1123/scify/debug/SimulatedSpotifyHarness.kt`
  - `app/src/debug/java/io/github/ardiw1123/scify/debug/SimulatedSpotifyBroadcastReceiver.kt`
  - `app/src/debug/AndroidManifest.xml`
- Instrumented E2E test suites (`app/src/androidTest/java/io/github/ardiw1123/scify/e2e/`):
  - `PermissionGateE2ETest.kt`
  - `AdMutingAndAudioRestoreE2ETest.kt`
  - `ForegroundServicePersistenceE2ETest.kt`
  - `SettingsActivityAndLocaleE2ETest.kt`
  - `QuickSettingsTileE2ETest.kt`
- Manual physical-device UAT guide:
  - `docs/UAT-MANUAL-CHECKLIST.md`

## Steps

1. Build debug-only `SimulatedSpotifyHarness` and `SimulatedSpotifyBroadcastReceiver` injecting `PlaybackSignal` transitions into `ProtectionCoordinator` without exposing any hook in `release`.
2. Write all 5 instrumented E2E suites using Jetpack Compose UI Test and UI Automator `2.3.0` covering every acceptance criterion in `PRD.md` US-1 to US-5 and the 5 Review Focus edge cases.
3. Create local AVD `scify_e2e_api37` from `system-images;android-37.0;google_apis_playstore;x86_64` using `avdmanager.bat`, launch emulator headless/windowed via `emulator.exe`, wait for `sys.boot_completed=1`, and run `.\gradlew.bat connectedDebugAndroidTest`.
4. Audit release build (`app/build/outputs/apk/release/` and merged release manifest) to verify zero `SimulatedSpotify*`, zero `INTERNET`, and zero `RECEIVE_BOOT_COMPLETED`.
5. Run interactive `antislop` Delivery Gate click-through on the running emulator across Dark and Light themes, `en` and `id` locales, and `200%` font scale, recording per-control evidence.
6. Author `docs/UAT-MANUAL-CHECKLIST.md` for live Spotify Free + Bluetooth headset testing on a physical phone.
7. Write `docs/logs/006-phase-6-e2e-and-uat.md` and mark all phases complete in `docs/STATE.md`.

## Definition of Done (DoD)

1. Debug-only harness resides exclusively in `app/src/debug/` and is proven absent from release APK/manifest.
2. AVD `scify_e2e_api37` boots cleanly and `.\gradlew.bat connectedDebugAndroidTest` passes all 5 E2E classes with zero skipped or relaxed assertions.
3. `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease` passes after final edits.
4. `docs/UAT-MANUAL-CHECKLIST.md` is created and `antislop` Delivery Gate report records PASS on every item with concrete click-through evidence.
5. Handoff log `006` and `STATE.md` are updated.

## Success Criteria

1. `connectedDebugAndroidTest` passes 100% across `PermissionGateE2ETest`, `AdMutingAndAudioRestoreE2ETest`, `ForegroundServicePersistenceE2ETest`, `SettingsActivityAndLocaleE2ETest`, and `QuickSettingsTileE2ETest`.
2. Automated E2E measures `<= 500 ms` mute latency on `AudioManager.STREAM_MUSIC`, `0` mid-break leaks during `UnmuteDebounce`, `0` false permanent mutes, exact numeric restore in `BluetoothCompatibilityMode`, and working `ManualOverride`.
3. Release merged manifest inspection returns `0` matches for `SimulatedSpotify`, `INTERNET`, and `RECEIVE_BOOT_COMPLETED`.
4. Every interactive element across Dark, Light, `en`, `id`, and `200%` font scale passes click-through verification without crashes or clipping.

## Re-plan if:

- Local AVD `android-37.0` fails to boot due to Windows hypervisor issues (WHPX/AEHD) or insufficient disk/RAM.
- UI Automator cannot grant `Notification Access` or interact with the system Quick Settings shade on `android-37.0` without an adjusted ADB/shell setup step.
- Any E2E suite fails twice after a targeted fix.
