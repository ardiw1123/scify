# Scify

Scify (`io.github.ardiw1123.scify`) is an offline Android utility that mutes media volume during Spotify ads and restores playback volume when music resumes. It builds on the open-source MIT foundation of [Mutify](https://github.com/teekamsuthar/Mutify) with a Kotlin codebase, Jetpack Compose UI, and local persistence.

## Requirements and compatibility

Scify targets Android SDK 36 (`compileSdk 37`) and supports Android 8.0 (`minSdk 26`) and newer. It detects playback from the standard Spotify app (`com.spotify.music`) and does not support Spotify Lite.

## How detection works

1. `ScifyNotificationListener` attaches to Android's `NotificationListenerService` and `MediaSessionManager` to observe active Spotify media metadata and playback state.
2. When enabled, `SpotifyBroadcastReceiver` acts as an optional fallback for Spotify Device Broadcast Status updates while preserving duration metadata.
3. `AdDetectorStateMachine` classifies ad segments, applies a configurable unmute debounce (`200` to `1500 ms`), and resets `manualOverrideActive` when a distinct new ad segment starts.
4. `AndroidAudioVolumeController` verifies `PLAYBACK_TYPE_LOCAL` before adjusting stream volume so remote cast sessions stay untouched.

## Features

- Automatic ad muting and volume restoration across speaker and wired output.
- Bluetooth compatibility mode that saves and restores numeric media stream volume.
- Emergency mute toggle available inside the app and from the `ScifyTileService` Quick Settings tile, including locked-screen unlock prompts via `unlockAndRun`.
- Custom ad patterns in safe mode requiring a blank or `"Spotify"` artist field.
- Local 7-day mute statistics and a 50-entry diagnostic activity log with clipboard export.
- Light, Dark, and System theme options alongside runtime English and Indonesian language switching, with build-time `values-in` generation via `SyncLegacyIndonesianResTask` for Android 12 and older devices.
- Background execution via `ScifyForegroundService` with an optional helper to open system battery optimization settings.

## Privacy and permissions

Scify runs locally on your device. Its manifest declares no `INTERNET` permission and no `RECEIVE_BOOT_COMPLETED` permission, and all settings, statistics, and logs remain in local DataStore storage.

The app uses these permissions:

| Permission | Purpose |
| --- | --- |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Read Spotify playback state and metadata |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | Keep `ScifyForegroundService` active while listening |
| `POST_NOTIFICATIONS` | Show the foreground service notification on Android 13+ |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Let users exempt the app from aggressive background limits |

## Build and test

Debug and instrumentation builds include `SimulatedSpotify` test fixtures under `app/src/debug` and `app/src/androidTest` for automated E2E testing. Release builds omit those fixtures and enable code shrinking and resource shrinking.

Run verification tasks from the repository root with Gradle:

```powershell
.\gradlew.bat testDebugUnitTest --console=plain
.\gradlew.bat lintDebug --console=plain
.\gradlew.bat assembleDebug --console=plain
.\gradlew.bat assembleRelease --console=plain
.\gradlew.bat connectedDebugAndroidTest --console=plain
```

## License

Scify is distributed under the MIT License; see [LICENSE](LICENSE) for the full text.

```text
MIT License

Copyright (c) 2020 Teekam Suthar

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
