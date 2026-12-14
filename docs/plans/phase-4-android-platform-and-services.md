# Phase 4 Plan: Android Platform Integration and Background Services

**Goal:** Implement Android audio control (`VolumeController` + `BluetoothCompatibilityMode` + `ManualOverride` detection), `ScifyNotificationListener`, dynamic `SpotifyBroadcastReceiver`, `ScifyForegroundService` (`specialUse`), `ScifyTileService`, `OemBatteryIntents`, `PermissionChecker`, and `ProtectionCoordinator`.

**Read first:** [architecture.md](../specs/architecture.md), [ADR 0002](../adr/0002-mediasession-primary-detection-and-service-decoupling.md), and [tech-stack.md](../specs/tech-stack.md).

## Files to create or update

- `app/src/main/java/io/github/ardiw1123/scify/platform/audio/VolumeController.kt` (interface: `mute(useBluetoothCompat: Boolean)`, `restore(useBluetoothCompat: Boolean)`, `isCurrentlyMuted(): Boolean`, `observeManualOverride(): Flow<Unit>`)
- `app/src/main/java/io/github/ardiw1123/scify/platform/audio/AndroidAudioVolumeController.kt` (implements `ADJUST_MUTE`/`ADJUST_UNMUTE`, `BluetoothCompatibilityMode` save/set-0/restore integer level, and public `Settings.System` `ContentObserver` with ~350 ms internal self-action guard, never using `@hide` `VOLUME_CHANGED_ACTION`)
- `app/src/main/java/io/github/ardiw1123/scify/platform/permission/PermissionChecker.kt` (`NotificationManagerCompat` / `Settings.Secure` `enabled_notification_listeners`, `POST_NOTIFICATIONS` on API 33+, `PowerManager.isIgnoringBatteryOptimizations`)
- `app/src/main/java/io/github/ardiw1123/scify/platform/oem/OemBatteryIntents.kt` (safe intent resolver + launcher with fallback chain for Xiaomi/HyperOS, Samsung, Oppo/Realme/OnePlus, Vivo/iQOO, Huawei/Honor, and stock Android)
- `app/src/main/java/io/github/ardiw1123/scify/platform/spotify/SpotifySessionBridge.kt` (`MediaController.transportControls` previous/playPause/next + `isSpotifyInstalled()` + `openSpotify()` using `<queries>`)
- `app/src/main/java/io/github/ardiw1123/scify/service/ScifyNotificationListener.kt` (`NotificationListenerService` + `MediaSessionManager.getActiveSessions`, strict `com.spotify.music` filter, `SecurityException` recovery, forwards metadata/state/audioInfo to `ProtectionCoordinator` only when `ProtectionState == Active`)
- `app/src/main/java/io/github/ardiw1123/scify/service/SpotifyBroadcastReceiver.kt` (dynamically registered with `RECEIVER_EXPORTED` inside `ScifyForegroundService`, safe `Int`/`Long` `length` parsing, ignored when `MediaSession` recently active)
- `app/src/main/java/io/github/ardiw1123/scify/service/ScifyForegroundService.kt` (`specialUse` foreground service, updates notification via `ProtectionCoordinator.uiState`, `FLAG_IMMUTABLE` actions for `Pause`/`Resume`/`Stop`, survives `MainActivity` closure from Recents)
- `app/src/main/java/io/github/ardiw1123/scify/service/ScifyTileService.kt` (`TileService` synced via `requestListeningState`, toggles `Active`/`Stopped` when permissions granted, calls `startActivityAndCollapse(PendingIntent)` on API 34+ or `Intent` on API 26 to 33 when permissions missing)
- `app/src/main/java/io/github/ardiw1123/scify/runtime/ProtectionCoordinator.kt` (owns `StateFlow<ProtectionCoordinatorState>`, coroutine debounce job, signal deduplication, `ManualOverride` handling, emergency mute toggle, optional `autoLaunchSpotifyOnActivate`)
- Update `di/ScifyAppContainer.kt` to wire all platform services and `ProtectionCoordinator`.
- `app/src/test/java/io/github/ardiw1123/scify/runtime/ProtectionCoordinatorTest.kt` (unit test with fake `VolumeController` and fake signal injector covering Review Focus #3, #4, #5).

## Steps

1. Write `ProtectionCoordinatorTest` first covering: signal deduplication between `MediaSession` and fallback broadcast, `Int` vs `Long` broadcast `length`, internal self-action guard vs real `ManualOverride`, runtime permission revocation recovery (`SecurityException` -> `Stopped` + audio restore), and `autoLaunchSpotifyOnActivate` (default OFF, launches when ON).
2. Implement `VolumeController` and `AndroidAudioVolumeController`.
3. Implement `PermissionChecker`, `OemBatteryIntents`, and `SpotifySessionBridge`.
4. Implement `ProtectionCoordinator`, `ScifyNotificationListener`, `SpotifyBroadcastReceiver`, `ScifyForegroundService`, and `ScifyTileService`, and complete wiring in `ScifyAppContainer`.
5. Run `.\gradlew.bat testDebugUnitTest assembleDebug --console=plain`, log completion in `docs/logs/004-phase-4-android-platform-and-services.md`, and update `docs/STATE.md`.

## Definition of Done (DoD)

1. All 4 background/system components (`ScifyNotificationListener`, `ScifyForegroundService`, `SpotifyBroadcastReceiver`, `ScifyTileService`) use `FLAG_IMMUTABLE`, hold zero static `Activity` references, and decouple completely from `MainActivity` lifecycle.
2. `AndroidAudioVolumeController` avoids `@hide` APIs (`VOLUME_CHANGED_ACTION`), preserves pre-existing user mutes, supports `BluetoothCompatibilityMode`, and handles `ManualOverride`.
3. `.\gradlew.bat testDebugUnitTest assembleDebug` passes with zero errors.
4. Handoff log `004` and `STATE.md` are updated.

## Success Criteria

1. `.\gradlew.bat testDebugUnitTest --tests "*.runtime.*"` exits `0` with 100% pass rate.
2. `.\gradlew.bat assembleDebug` compiles and merges `AndroidManifest.xml` cleanly targeting `compileSdk 37` / `targetSdk 36`.
3. Review Focus items #3, #4, and #5 pass automated assertions in `ProtectionCoordinatorTest`.

## Re-plan if:

- `Settings.System` `ContentObserver` or `MediaController.Callback.onAudioInfoChanged` behaves inconsistently across API 26 to 36 and requires an additional public signal to detect `ManualOverride`.
- `specialUse` foreground service declaration triggers a manifest or runtime restriction on `targetSdk 36` / API 37 emulator.
