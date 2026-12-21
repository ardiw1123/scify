# Security and Verification

Scify (`io.github.ardiw1123.scify`) is an open-source Android utility built under the MIT license. This document describes its permission boundaries, browser bridge scope, and how to verify release APKs independently.

## Two playback modes

1. `Home` mode requires no Spotify account and no login. It reads local `Device Broadcast Status` intents sent by `com.spotify.music` and adjusts `AudioManager.STREAM_MUSIC` during ads.
2. `Player` mode (optional) uses an embedded Mozilla `GeckoView` runtime to load `https://open.spotify.com/` for Free-account `Shuffle` and counted single-track `Repeat` (`2..99`). Because `GeckoView` keeps an isolated profile inside Scify's app sandbox, it does not share Chrome cookies or Android Google account sessions. Users who prefer not to type a Google password can sign in with their Spotify email and a 6-digit verification code.

## Scope of `scify_web_bridge`

The built-in WebExtension manifest at `app/src/main/assets/scify_web_bridge/manifest.json` restricts content-script injection strictly to `https://open.spotify.com/*`.

`content.js` does not run on `accounts.spotify.com`, `accounts.google.com`, `appleid.apple.com`, or `facebook.com`, and Scify does not read passwords, tokens, or payment forms.

In release builds, `WebPlayerNavigationPolicy` blocks non-Spotify external navigation and grants Widevine EME and media autoplay permissions solely to `https://*.spotify.com`. Debug loopback overrides (`http://127.0.0.1/*`) exist only in `app/src/debug/` for automated tests and are excluded from release APKs.

## Permissions and excluded capabilities

| Permission | Purpose |
| --- | --- |
| `FOREGROUND_SERVICE` | Run foreground services for reliable background ad muting and playback |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Keep `ScifyForegroundService` listening for Spotify `Device Broadcast Status` intents |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Keep `WebPlayerForegroundService` active with lockscreen and Bluetooth `MediaSession` controls |
| `INTERNET` / `ACCESS_NETWORK_STATE` | Load `https://open.spotify.com/` and official Spotify login pages inside `GeckoView` |
| `POST_NOTIFICATIONS` | Display foreground service status and Stop/Pause controls on Android 13+ |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Allow users to exempt Scify from aggressive background kills |
| `WAKE_LOCK` / `MODIFY_AUDIO_SETTINGS` | Media playback support and transitive audio support from Mozilla `GeckoView` |

Scify permanently excludes these permissions and behaviors:

- `BIND_NOTIFICATION_LISTENER_SERVICE`
- `BIND_ACCESSIBILITY_SERVICE`
- `RECEIVE_BOOT_COMPLETED`
- `READ_SMS` and `RECEIVE_SMS`
- Network ad-request blocking, DNS/VPN filtering, Widevine DRM bypasses, or patching `com.spotify.music`

## Verify a release APK

Release builds triggered by version tags run in `.github/workflows/release.yml`, audit the output APK with `aapt2` and zip inspection, and publish `SHA256SUMS.txt` alongside the APK assets on GitHub Releases.

Verify checksum on Linux/macOS:

```bash
sha256sum -c SHA256SUMS.txt
```

Verify checksum on Windows PowerShell:

```powershell
Get-FileHash .\app-arm64-v8a-release.apk -Algorithm SHA256
```

Inspect permissions and confirm `scify_web_bridge/manifest.json` scope inside the APK:

```bash
aapt2 dump badging app-arm64-v8a-release.apk | grep -E "package:|uses-permission:"
unzip -p app-arm64-v8a-release.apk assets/scify_web_bridge/manifest.json
```

## Open-source distribution readiness (IzzyOnDroid / F-Droid)

- License: MIT (`LICENSE`) with upstream attribution to `teekamsuthar/Mutify`.
- Zero proprietary Play Core SDKs, zero analytics/telemetry endpoints, zero backend servers.
- Automated tag-based release CI in `.github/workflows/release.yml` with `SHA256SUMS.txt` and forbidden-permission checks.
- Remaining requirement before submission to F-Droid/IzzyOnDroid: configure deterministic unsigned/source-reproducible build verification and confirm the exact `geckoview` Maven binary handling policy required by the target repository.
