# Scify Implementation Plans Index

Ordered 6-phase implementation plan for rebuilding Mutify into Scify (full v1.0, v1.1, and v2.0 scope). Each phase ends with an independently runnable verification gate and handoff log.

## Stage roadmap

| Phase | Plan file | Primary deliverable | Depends on |
|---|---|---|---|
| 1 | [phase-1-build-and-branding.md](phase-1-build-and-branding.md) | Gradle 9.3.1 + AGP 9.1.1 + Kotlin 2.3.20 build, legacy removal, Satoshi fonts, icons, EN/ID strings, Manifest | `STATE.md`, `specs/tech-stack.md` |
| 2 | [phase-2-domain-and-ad-detector.md](phase-2-domain-and-ad-detector.md) | Pure Kotlin domain models, `AdClassifier`, `AdDetectorStateMachine`, TDD unit tests | Phase 1 |
| 3 | [phase-3-persistence-and-manual-di.md](phase-3-persistence-and-manual-di.md) | DataStore + `kotlinx.serialization`, `SettingsRepository`, `ActivityRepository`, `ScifyAppContainer` | Phase 2 |
| 4 | [phase-4-android-platform-and-services.md](phase-4-android-platform-and-services.md) | `VolumeController`, `ScifyNotificationListener`, `ScifyForegroundService`, `SpotifyBroadcastReceiver`, `ScifyTileService`, `OemBatteryIntents`, `ProtectionCoordinator` | Phase 3 |
| 5 | [phase-5-design-system-and-ui.md](phase-5-design-system-and-ui.md) | `ScifyTheme`, Satoshi typography, Onboarding `PermissionGate`, `Home`, `Activity`, `Settings`, 7-day chart | Phase 4 |
| 6 | [phase-6-e2e-harness-avd-and-uat.md](phase-6-e2e-harness-avd-and-uat.md) | Debug-only Spotify simulation harness, `scify_e2e_api37` AVD, 5 E2E test suites, release audit, `docs/UAT-MANUAL-CHECKLIST.md` | Phase 5 |

## Definition of Done (DoD)

1. All 6 phase plans pass their individual DoD and Success Criteria gates in order.
2. Legacy Mutify Java/XML code and Play Core are removed while preserving git history and MIT `LICENSE`.
3. `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease connectedDebugAndroidTest` passes on `JDK 25.0.2` and `scify_e2e_api37` with zero skipped or relaxed assertions.
4. `docs/UAT-MANUAL-CHECKLIST.md` is ready for physical-device verification, and `antislop` Delivery Gate reports PASS across Dark and Light themes and `en`/`id` locales.

## Success Criteria

1. Release merged manifest contains `BIND_NOTIFICATION_LISTENER_SERVICE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, `POST_NOTIFICATIONS`, `<queries>` for `com.spotify.music`, and `locales_config`, with `0` occurrences of `INTERNET`, `RECEIVE_BOOT_COMPLETED`, or `SimulatedSpotify*`.
2. Automated E2E confirms mute latency `<= 500 ms` on `AudioManager.STREAM_MUSIC`, `0` mid-break leaks during `UnmuteDebounce`, `0` permanent false mutes, exact `BluetoothCompatibilityMode` level restoration, and `ManualOverride` cancellation until segment end.
3. Data invariants hold: diagnostic ring buffer max `50` entries, `MuteStatistics` rolling `7` days plus all-time, `Reset` zeroes all counters, `Clear` empties logs, and corrupt JSON falls back cleanly.
4. Contrast meets WCAG AA (`>= 4.5:1` text, `>= 3.0:1` large text and interactive borders) in both themes, touch targets `>= 48dp`, and layouts remain unclipped at `200%` font scale.

## Re-plan if:

- Gradle `9.3.1` or AGP `9.1.1` rejects `JDK 25.0.2` or Kotlin `2.3.20`.
- Official Satoshi static font files cannot be obtained from Fontshare.
- Local emulator `android-37.0` cannot boot under Windows hypervisor acceleration.
- An `antislop` Delivery Gate check uncovers a layout or contrast conflict requiring architectural UI changes.
