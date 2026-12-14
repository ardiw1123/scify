# Two-layer UAT with debug-only simulated Spotify session for automated E2E

Real Spotify Free audio advertisements cannot be triggered on demand inside automated Android instrumented tests. We decided to run a two-layer User Acceptance Test strategy: automated instrumented E2E tests using Jetpack Compose UI Test and UI Automator on a local Android Emulator AVD (`android-37.0`) backed by a debug/test-only simulated Spotify signal harness that drives the real `AdDetector`, `VolumeController`, `AudioManager.STREAM_MUSIC`, foreground notification, and Quick Settings Tile; paired with a manual real-device field checklist against the live Spotify app with screen locked and Bluetooth audio.

## Considered options

- Automated tests against the live Spotify Free app (via UI Automator or Maestro): rejected because ad delivery is server-controlled, requires account authentication, and makes automated UAT non-deterministic.
- Unit tests only without real Android system integration: rejected because they cannot verify the strict onboarding **Permission Gate**, `AudioManager` stream muting, notification shade actions, Quick Settings Tile, or `ForegroundService` survival after `MainActivity` is closed.

## Consequences

- The debug/test signal injection seam must never be exposed in release builds.
- Automated E2E guarantees deterministic verification of UI flows, permissions, service persistence, and `STREAM_MUSIC` muting on every build, while live Spotify metadata quirks and Bluetooth Absolute Volume hardware behavior are validated via the real-device UAT checklist.
