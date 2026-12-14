# Phase 5 Plan: Design System and Compose UI

**Goal:** Build Scify's Compose Material 3 UI (`ScifyTheme`, Satoshi typography, tactile outline components) across `OnboardingScreen` (`PermissionGate`), 3-tab Bottom Navigation (`Home`, `Activity`, `Settings`), 7-day mute chart, `CustomAdPattern` editor, Dark/Light/System theming, and EN/ID runtime language switching.

**Read first:** [design-system.md](../specs/design-system.md), [PRD.md](../../PRD.md), and [GLOSSARY.md](../../GLOSSARY.md). Apply `antislop` (`antislop-ui`, `antislop-human`, `antislop-layoutmobile`, `antislop-copywriting`) in `during` mode.

## Files to create or update

### Theme and shared components (`app/src/main/java/io/github/ardiw1123/scify/ui/`)
- `theme/ScifyColors.kt` (verified WCAG AA Dark & Light palettes from `design-system.md`, `dynamicColor` disabled)
- `theme/ScifyTypography.kt` (Satoshi font family + `"tnum"` tabular numeral style for stats, durations, debounce ms, timestamps)
- `theme/ScifyShapes.kt` (`28dp` hero, `20dp` standard cards, `14dp` inputs/chips, `CircleShape` pills)
- `theme/ScifyTheme.kt` (supports `Dark`, `Light`, `System` with matching system bar icon appearance)
- `components/ScifyCard.kt` (flat solid fill + `1dp`/`1.5dp` outline border, zero drop shadow)
- `components/ScifyPillButton.kt` (`>= 48dp` touch target, specific action labels, zero decorative arrows)
- `components/StatusBadge.kt` (color + icon + text for `ProtectionState` and `PlaybackClassification`)
- `components/SevenDayMuteChart.kt` (Canvas bar chart with explicit question title, accessible contrast `>= 3:1`, `contentDescription`, and honest empty state)

### Screens, ViewModels, and navigation
- `MainActivity.kt` (`AppCompatActivity`, `enableEdgeToEdge()`, hosts `ScifyApp`)
- `ScifyApp.kt` (strict `PermissionGate` routing + 3-tab Bottom Navigation `Home`, `Activity`, `Settings` with bottom bar `WindowInsets` clearance)
- `onboarding/OnboardingScreen.kt` (checklist for Notification Access, `POST_NOTIFICATIONS`, Battery Optimization, optional Spotify Device Broadcast Status; auto-refresh on `Lifecycle.Event.ON_RESUME`; locked continue CTA until required permissions pass)
- `home/HomeScreen.kt` & `home/HomeViewModel.kt` (hero `ProtectionState` card, `Activate`/`Pause`/`Resume`/`Stop` controls, live `PlaybackSignal` card with `MediaController.transportControls` Previous/Play-Pause/Next + `Open Spotify`, emergency mute/restore pill, honest session counter)
- `activity/ActivityScreen.kt` & `activity/ActivityViewModel.kt` (`MuteStatistics` summary, 7-day chart, `Reset Statistics` confirmation dialog, 50-entry `DiagnosticEntry` list with `Copy Logs` via `ClipboardManager` and `Clear Logs`, plus empty/loading/error states)
- `settings/SettingsScreen.kt`, `settings/SettingsViewModel.kt`, & `settings/CustomAdPatternEditorDialog.kt` (`UnmuteDebounce` slider `200..1500 ms`, `BluetoothCompatibilityMode` toggle, `Auto-launch Spotify` toggle, `CustomAdPattern` safe-mode CRUD dialog with `imePadding()` and validation, permission & `OemBatteryIntents` row, Theme picker, Language picker via `AppCompatDelegate.setApplicationLocales`, About section with MIT attribution)
- `res/values/strings.xml` & `res/values-id/strings.xml`: complete, natural EN and ID strings using `GLOSSARY.md` terms with zero em dashes and zero AI buzzwords.

## Steps

1. Implement `ScifyColors`, `ScifyTypography`, `ScifyShapes`, `ScifyTheme`, and shared components (`ScifyCard`, `ScifyPillButton`, `StatusBadge`, `SevenDayMuteChart`).
2. Complete EN (`values/strings.xml`) and ID (`values-id/strings.xml`) copy, verifying zero em dashes (`U+2014`) and matching `GLOSSARY.md` terms.
3. Implement `OnboardingScreen` (`PermissionGate`) and `ScifyApp` navigation shell + `MainActivity`.
4. Implement `HomeScreen`, `ActivityScreen`, and `SettingsScreen` + `CustomAdPatternEditorDialog` with ViewModels wired to `ScifyAppContainer`.
5. Run `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease --console=plain` and inspect contrast/copy/empty states. Log completion in `docs/logs/005-phase-5-design-system-and-ui.md` and update `docs/STATE.md`.

## Definition of Done (DoD)

1. All 4 screens (`Onboarding`, `Home`, `Activity`, `Settings`) plus `CustomAdPatternEditorDialog` are wired to real `ProtectionCoordinator` / repositories with zero dead buttons or fabricated metrics.
2. Both Dark and Light themes and both `en` and `id` locales work cleanly; `dynamicColor` is off; Satoshi fonts and tabular numerals render across stats/logs.
3. Every data view provides explicit Empty, Loading, and Error states, `>= 48dp` touch targets, `imePadding()` on dialog inputs, and safe reflow at `200%` font scale.
4. `.\gradlew.bat lintDebug assembleDebug assembleRelease` exits `0` with zero lint errors.
5. Handoff log `005` and `STATE.md` are updated.

## Success Criteria

1. `.\gradlew.bat lintDebug` reports `0 errors`.
2. `.\gradlew.bat assembleDebug assembleRelease` produces valid debug and release APKs on `JDK 25.0.2`.
3. `antislop` UI, Human, Layoutmobile, and Copywriting static checks report zero violations (zero em dashes, zero dead controls, zero failed WCAG AA pairs).

## Re-plan if:

- Compose BOM `2026.12.00` or Material 3 API changes cause compilation errors against Kotlin `2.3.20`.
- Layout testing reveals clipping or contrast failures in Dark or Light mode that require changing screen composition.
