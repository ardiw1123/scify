# Scify Project State

Personal offline Android app (`io.github.ardiw1123.scify`, `minSdk 26`, `compileSdk 37`, `targetSdk 36`) rebuilding `teekamsuthar/Mutify` in Kotlin, Jetpack Compose, and Material 3 across full v1.0 + v1.1 + v2.0 scope. Read this file first, then open only the spec, plan, or latest log required for the active phase.

## Current status

- Active milestone: Phase 1 complete (Gradle 9.3.1, AGP 9.1.1, Kotlin 2.3.20, Compose BOM 2026.12.00, `compileSdk 37` / `targetSdk 36`, Satoshi TTF fonts, Scify icons, EN/ID resources, and Android 14 to 16 Manifest verified on JDK 25.0.2).
- Next phase: Phase 2 (Domain Model and Ad Detector State Machine), ready to start from `docs/plans/phase-2-domain-and-ad-detector.md`.
- Latest handoff log: [001-phase-1-build-and-branding.md](logs/001-phase-1-build-and-branding.md).

## Phase tracker

| Phase | Scope | Status | Plan | Log |
|---|---|---|---|---|
| 0 | Decisions, WCAG audit, `docs/` scaffold | Done | [plans/README.md](plans/README.md) | [000](logs/000-baseline-and-docs-scaffold.md) |
| 1 | Gradle 9.3.1, AGP 9.1.1, Kotlin 2.3.20, Satoshi, icons, EN/ID | Done | [phase-1](plans/phase-1-build-and-branding.md) | [001](logs/001-phase-1-build-and-branding.md) |
| 2 | Domain enums, `AdClassifier`, `AdDetectorStateMachine`, TDD | Pending | [phase-2](plans/phase-2-domain-and-ad-detector.md) | Pending |
| 3 | DataStore + `kotlinx.serialization`, `ScifyAppContainer` | Pending | [phase-3](plans/phase-3-persistence-and-manual-di.md) | Pending |
| 4 | Audio, NotificationListener, FGS `specialUse`, Tile, OEM | Pending | [phase-4](plans/phase-4-android-platform-and-services.md) | Pending |
| 5 | `ScifyTheme`, Onboarding `PermissionGate`, Home/Activity/Settings | Pending | [phase-5](plans/phase-5-design-system-and-ui.md) | Pending |
| 6 | Debug simulation harness, AVD `android-37.0`, E2E, UAT | Pending | [phase-6](plans/phase-6-e2e-harness-avd-and-uat.md) | Pending |

## Non-negotiable invariants

1. AGP `9.1.1` has built-in Kotlin: omit `org.jetbrains.kotlin.android` and anchor `2.3.20` via Compose/Serialization plugins (`apply false` at root).
2. No `INTERNET`, no `RECEIVE_BOOT_COMPLETED`, no Play Core, no Room/Hilt/KSP; preserve git history and MIT `LICENSE`.
3. Keep `ProtectionState` (`Active`, `Paused`, `Stopped`) separate from `PlaybackClassification` (`Idle`, `TrackPlaying`, `AdPlaying`, `UnmutePending`).
4. Use `values-id/strings.xml` plus `locales_config.xml` (`en`, `id`) and `AppCompatDelegate.setApplicationLocales` (never `values-in`).
5. Apply `antislop` `during` mode (`ENERGY 2 / RHYTHM 2 / MOTION 1`), flat solid cards with tactile outlines, `#1DB954` dark-first WCAG AA palette, no dynamic wallpaper color.
6. Keep `SimulatedSpotifyHarness` strictly inside `app/src/debug/` and `app/src/androidTest/`, never in `release`.

## Context pointers (load on demand)

| Read this when... | Target |
|---|---|
| Editing Gradle, `libs.versions.toml`, Manifest, or localization | [specs/tech-stack.md](specs/tech-stack.md) |
| Building domain logic, `VolumeController`, services, or DataStore | [specs/architecture.md](specs/architecture.md) |
| Designing Compose themes, typography, icons, or screens | [specs/design-system.md](specs/design-system.md) |
| Writing unit tests, debug harness, AVD E2E, or UAT checklist | [specs/testing-uat.md](specs/testing-uat.md) |
| Checking canonical domain terminology or avoiding banned synonyms | [../GLOSSARY.md](../GLOSSARY.md) |
| Checking user stories, acceptance thresholds, or non-goals | [../PRD.md](../PRD.md) |
| Checking visual layout reference before palette adaptation | [../DESIGN.md](../DESIGN.md) |
| Checking architectural rationale (0001 to 0004) | [adr/](adr/) |
| Executing a specific build phase | [plans/README.md](plans/README.md) |
| Resuming after a completed phase or checking past verifications | [logs/README.md](logs/README.md) |

## Agent handoff protocol

1. Read `docs/STATE.md` and only the phase plan + latest log file for the current phase.
2. After completing and verifying a phase, append `docs/logs/NNN-phase-X-slug.md` with exact commands, outputs, and changed files.
3. Update `docs/STATE.md` status/tracker/latest-log link, and update `docs/specs/*` only if a verified contract changed.
