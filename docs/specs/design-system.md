# Design System and UI Specification

Visual, typographic, accessibility, and screen specifications for Scify. Adapted from [DESIGN.md](../../DESIGN.md) under the dark-first `#1DB954` palette constraints and `antislop` `during` mode rules.

## Design Read and `antislop` purpose declarations

> Reading this as: personal Android audio-utility app (`Scify`) for daily Spotify Free listeners, in a flat tactile outline and bold typographic style adapted from `DESIGN.md` onto a dark-first `#1DB954` palette, dial `ENERGY 2 / RHYTHM 2 / MOTION 1`.

Design decisions and one-line reasons (R-31):

1. Flat solid surfaces with 0 gradients and 0 drop shadows (R-01, R-12): surface bands and crisp `1dp` to `1.5dp` tactile borders establish hierarchy without heavy elevation blurs or AI glow clutter.
2. Deliberate radius hierarchy (R-11): `28dp` on the hero protection card (`Home` focal point), `20dp` on standard cards, `14dp` on text fields and `CustomAdPattern` chips, and `CircleShape` reserved for primary/secondary pills, transport controls, and nav indicator.
3. Satoshi typography (`Regular 400`, `Medium 500`, `Bold 700`) in `app/src/main/res/font/` (R-06): listed in `DESIGN.md` as the Aeonik Pro substitute, giving geometric clarity on compact mobile cards. Display status titles use tight `32 to 36sp` bold (`lineHeight = 1.05`), body uses `14 to 15sp` (`letterSpacing = -0.01em`), pills and nav labels use `12 to 14sp` bold (`+0.03em`), and numeric counters/durations/timestamps apply OpenType `"tnum"` tabular figures.
4. Calm motion (`MOTION 1`, R-19): animate only meaningful `ProtectionState` and `PlaybackClassification` transitions; avoid endless pulses, glowing dots, marquee strips, and floating stickers.
5. Status signals (R-09, C-4): every badge (`Active`, `AdPlaying`, `Paused`, `Stopped`, `MissingPermission`) pairs text + relevant icon + accessible color, never color alone.

## Verified WCAG AA color tokens (`contrast-check.py`)

Dynamic wallpaper color (`dynamicColor`) is disabled so `#1DB954` and status tones stay predictable in both themes.

| Semantic Token | Dark Theme (Default) | Light Theme | Verified Ratio (`fg` / `bg`) |
|---|---|---|---|
| `background` / `onBackground` | `#0B0D0C` / `#F3F6F4` | `#F4F6F4` / `#0D120F` | Dark `17.92:1` / Light `17.41:1` |
| `surface` / `onSurface` | `#151917` / `#F3F6F4` | `#FFFFFF` / `#0D120F` | Dark `16.31:1` / Light `18.91:1` |
| `surfaceContainerHigh` / `onSurfaceVariant` | `#1E2420` / `#A6B2AA` | `#E7ECE9` / `#4A564E` | Dark `7.20:1` / Light `6.43:1` |
| `primary` / `onPrimary` | `#1DB954` / `#041409` | `#1DB954` / `#041409` | `7.32:1` in both themes |
| `primaryText` on `surface` | `#1ED760` on `#151917` | `#117A37` on `#FFFFFF` | Dark `9.25:1` / Light `5.44:1` |
| `adAmberFill` / `onAdAmber` | `#F5B82E` / `#1F1400` | `#B45309` / `#FFFFFF` | Dark `10.17:1` / Light `5.02:1` |
| `adAmberText` on container | `#F5B82E` on `#151917` | `#92400E` on `#FEF3C7` | Dark `9.95:1` / Light `6.37:1` |
| `errorFill` / `onError` | `#F87171` / `#2B0707` | `#C81E1E` / `#FFFFFF` | Dark `6.68:1` / Light `5.74:1` |
| `errorText` on container | `#FCA5A5` on `#151917` | `#B91C1C` on `#FEE2E2` | Dark `9.35:1` / Light `5.30:1` |
| `outlinePrimary` / `outlineSubtle` | `#637368` on `#151917` | `#121714` / `#59665E` on `#FFFFFF` | Dark `> 3.3:1` / Light `18.13:1` & `6.02:1` |

Note: `#3D4740` on `#151917` measured `1.84:1` (FAIL for WCAG 1.4.11 non-text contrast), so interactive boundaries on Dark surface must use `#637368` (`> 3.3:1`) or `#5A685E` (`3.02:1` minimum).

## Icon and branding assets

1. Adaptive launcher icon (`ic_launcher` + `ic_launcher_round` + `ic_launcher_monochrome`): solid `#0B0D0C` background layer paired with a `#1DB954` monoline vector shield containing a diagonal mute-slash across sound arcs (zero gradients, zero shadows).
2. Status bar notification icon (`ic_stat_scify`): crisp `24dp` `#FFFFFF` vector silhouette on transparent canvas.
3. Legacy Mutify fonts, illustrations, and Play Store launcher PNGs are removed completely.

## Navigation and screen inventory

1. `OnboardingScreen` (`PermissionGate`): strict pre-dashboard gate requiring Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`) and `POST_NOTIFICATIONS` (Android 13+). Shows Battery Optimization exemption (recommended) and Spotify `Device Broadcast Status` (optional fallback). Re-evaluates automatically on `Lifecycle.Event.ON_RESUME`. Primary CTA to enter `Home` stays locked until required permissions are granted.
2. 3-tab Bottom Navigation (`Home`, `Activity`, `Settings`): respects edge-to-edge `WindowInsets`, reserves bottom bar clearance so lists never hide behind nav chrome, and maintains `>= 48dp` touch targets.
3. `HomeScreen`:
   - Single focal point: `28dp` hero `ProtectionState` card (`Active`, `Paused`, `Stopped`) with explicit primary action (`Activate` / `Pause` / `Resume` / `Stop`).
   - Current `PlaybackSignal` card showing track/ad title, artist, `PlaybackClassification` badge, `MediaController.transportControls` (Previous, Play/Pause, Next), and `Open Spotify` action.
   - Emergency manual mute/restore pill button and live session counter (honest empty/idle copy when `Stopped` or `Idle`, zero fabricated numbers).
4. `ActivityScreen`:
   - `MuteStatistics` summary (current session, rolling 7 days, all-time count, estimated muted minutes) with `Reset Statistics` confirmation dialog.
   - 7-day Canvas bar chart titled with the exact metric it answers ("Muted Ad Segments per day, last 7 days"), high-contrast bars (`>= 3:1`), and accessible semantics.
   - 50-entry `DiagnosticEntry` feed (newest-first) with `Copy Logs` and `Clear Logs` actions plus explicit empty state explaining how entries appear when protection is active.
5. `SettingsScreen` + `CustomAdPatternEditorDialog`:
   - `UnmuteDebounce` slider (`200..1500 ms`, step `50 ms`, default `400 ms`).
   - Switches for `BluetoothCompatibilityMode` and `Auto-launch Spotify` (default OFF).
   - `CustomAdPattern` editor supporting safe modes (`Exact` and `Contains`, enforced only when artist is blank or `"Spotify"`), input validation, toggle, and delete.
   - Permission checklist + `OemBatteryIntents` quick link.
   - Theme selector (`Dark`, `Light`, `System`) and Language selector (`System`, `Bahasa Indonesia`, `English`) calling `AppCompatDelegate.setApplicationLocales`.
   - About card (version, MIT attribution to Teekam Suthar, 100% offline notice).

## Resilience and responsive rules

1. Every data screen implements explicit Empty, Loading, and Error states naming the cause and next action (R-27).
2. All scrollable columns and dialogs support `200%` system font scale without clipping or horizontal overflow, and apply `imePadding()` so the on-screen keyboard never covers inputs in `CustomAdPatternEditorDialog`.
3. Both Dark and Light themes, and both `en` and `id` locales, must pass full click-through verification before completion.
