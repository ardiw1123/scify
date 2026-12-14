# Architecture and Domain Specification

Technical contract for Scify domain logic, Android system integration, persistence, and manual DI. Read [GLOSSARY.md](../../GLOSSARY.md) for canonical term definitions and [ADR 0002](../adr/0002-mediasession-primary-detection-and-service-decoupling.md) / [ADR 0003](../adr/0003-manual-di-and-datastore-persistence.md) for rationale.

## Package layout (`io.github.ardiw1123.scify`)

| Package | Responsibility |
|---|---|
| `domain.model` | Pure Kotlin enums and immutable data classes matching `GLOSSARY.md` |
| `domain.detector` | `AdClassifier` rules and `AdDetectorStateMachine` transitions |
| `domain.clock` | `Clock` abstraction (`SystemClock` in prod, `FakeClock` in tests) |
| `data` | DataStore serializers, `SettingsRepository`, `ActivityRepository` |
| `di` | `ScifyAppContainer` singleton graph and `ScifyApplication` owner |
| `platform.audio` | `VolumeController` and `AndroidAudioVolumeController` |
| `platform.permission` | Runtime permission checks for Notification Access, notifications, battery |
| `platform.oem` | `OemBatteryIntents` resolver for Xiaomi, Samsung, Oppo, Vivo, Huawei |
| `platform.spotify` | `SpotifySessionBridge` (`MediaController.transportControls`, app launch) |
| `service` | `ScifyNotificationListener`, `SpotifyBroadcastReceiver`, `ScifyForegroundService`, `ScifyTileService` |
| `runtime` | `ProtectionCoordinator` tying signals, detector, volume, services, and repos |
| `ui` | Compose theme, components, navigation, Onboarding, Home, Activity, Settings |

## Domain model and `AdDetectorStateMachine`

### Separated state enums

`ProtectionState` (`Active`, `Paused`, `Stopped`) stays strictly independent from `PlaybackClassification` (`Idle`, `TrackPlaying`, `AdPlaying`, `UnmutePending`). After device reboot, `ProtectionState` starts as `Stopped` because Scify omits `RECEIVE_BOOT_COMPLETED` and activates only on explicit user action.

### Classification priority for `com.spotify.music`

`AdClassifier` inspects incoming `PlaybackSignal` instances in strict order:

1. `mediaId` starts with `"spotify:ad:"` (case-insensitive) -> `AdPlaying` (`SpotifyAdMediaId`).
2. `title` exact case-insensitive match against built-in markers (`Advertisement`, `Spotify`, `Iklan`, `Spotify Free`, `Sponsored`) while `artist` and `album` are blank or `"Spotify"` -> `AdPlaying` (`BuiltInTitleMarker`).
3. Enabled `CustomAdPattern` safe-mode match (`Exact` or `Contains`, case-insensitive on trimmed title) ONLY when `artist` is blank or `"Spotify"` -> `AdPlaying` (`CustomAdPattern`).
4. Missing `artist` with `durationMs in 1L..45_000L` while `isPlaying` is true -> `AdPlaying` (`ShortDurationMissingArtist`).
5. Zero or missing `durationMs` handling:
   - If `title` is blank while current classification is `AdPlaying` or `UnmutePending`, hold the current classification so mid-break gaps do not leak audio.
   - If `artist` is non-empty and not `"Spotify"`, classify as `TrackPlaying` even when `durationMs <= 0`.
   - If `isPlaying` is false (paused, stopped, or session lost), classify immediately as `Idle` and restore any `ManagedMute`.

### Debounce, `ManagedMute`, and `ManualOverride`

1. `UnmuteDebounce`: configurable `200..1500 ms` (default `400 ms`). Moving from `AdPlaying` to `TrackPlaying` enters `UnmutePending` for the debounce window; receiving another ad signal cancels the pending restore and keeps audio muted.
2. Pre-existing user mute: before muting `STREAM_MUSIC`, `VolumeController` checks whether the stream is already muted (or level `0` in `BluetoothCompatibilityMode`). If already muted by the user, Scify does not record `ManagedMute` and will not unmute when music resumes.
3. `ManualOverride`: if the user raises volume or unmutes during an active `AdSegment`, `VolumeController` cancels the current `ManagedMute` and blocks re-muting until that `AdSegment` ends (`TrackPlaying` or `Idle`).
4. `Auto-launch Spotify`: optional setting (`autoLaunchSpotifyOnActivate`, default `false`) that launches `com.spotify.music` when the user switches `ProtectionState` to `Active`.

## Android platform and service contracts

1. `AndroidAudioVolumeController`:
   - Standard mode uses `AudioManager.adjustStreamVolume(STREAM_MUSIC, ADJUST_MUTE / ADJUST_UNMUTE, 0)`.
   - `BluetoothCompatibilityMode` captures `getStreamVolume(STREAM_MUSIC)`, sets level `0` via `setStreamVolume`, and restores the exact saved integer later.
   - User volume changes are observed via public `Settings.System` `ContentObserver` paired with `MediaController.Callback.onAudioInfoChanged` (avoiding hidden `@hide` `VOLUME_CHANGED_ACTION`), guarded by a ~350 ms internal self-action window so Scify's own mute calls never trigger false `ManualOverride`.
2. `ScifyNotificationListener`: extends `NotificationListenerService`, queries `MediaSessionManager.getActiveSessions(componentName)`, filters strictly for `com.spotify.music`, discards events when `ProtectionState != Active`, catches `SecurityException` on revoked access (transitioning to `Stopped` and restoring volume), and exposes `MediaController.transportControls` (previous, play/pause, next).
3. `SpotifyBroadcastReceiver`: dynamically registered with `RECEIVER_EXPORTED` inside `ScifyForegroundService` for `com.spotify.music.metadatachanged` and `com.spotify.music.playbackstatechanged`. Reads `extras?.get("length")` safely for both `Int` and `Long`. Deduplicates against active `MediaSession` updates so `MuteStatistics` never double-count.
4. `ScifyForegroundService`: declares `android:foregroundServiceType="specialUse"` with `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" ... />`, displays status notification using `ic_stat_scify` and `FLAG_IMMUTABLE` actions (`Pause`/`Resume` and `Stop`), and survives `MainActivity` removal from Recents.
5. `ScifyTileService`: synced via `TileService.requestListeningState`. When mandatory permissions are missing, opens `MainActivity` using `startActivityAndCollapse(PendingIntent)` on API 34+ (`Intent` overload on API 26 to 33).
6. `OemBatteryIntents`: resolves vendor autostart or unrestricted battery settings in priority order for Xiaomi/HyperOS, Samsung OneUI, Oppo/Realme/OnePlus, Vivo/iQOO, Huawei/Honor, falling back to `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` or app details.

## Persistence and Manual DI (`ScifyAppContainer`)

1. `SettingsRepository` (`scify_settings.json`): persists `unmuteDebounceMs`, `bluetoothCompatMode`, `autoLaunchSpotifyOnActivate`, `themeMode`, `appLanguage`, and `customAdPatterns`. Uses `ReplaceFileCorruptionHandler` to recover cleanly to defaults on corrupt JSON.
2. `ActivityRepository` (`scify_activity.json`): persists a newest-first 50-entry `DiagnosticEntry` ring buffer and rolling 7-day `DailyMuteBucket` entries alongside all-time `MuteStatistics`. Supports atomic clear logs and reset statistics.
3. `ScifyAppContainer`: instantiated once in `ScifyApplication` (`Application` subclass) and overridable in debug/instrumented E2E tests without Hilt or KSP.
