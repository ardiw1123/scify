<div align="center">

<a href="https://scify-download.my.id"><img src=".github/assets/scify-logo.svg" width="160" alt="Scify logo"></a>

# Scify

**Mute Spotify ads automatically on Android.**<br>
Free and open source. No tracking. No data analysis. Everything stays on your phone.

[📦 Download](#-download) • [⚡ Highlights](#-highlights) • [📋 Features](#-features) • [🔒 Privacy](#-privacy) • [❓ FAQ](#-faq) • [🌐 Website](https://scify-download.my.id) • [🐛 Issues](https://github.com/ardiw1123/scify/issues)

<a href="https://github.com/ardiw1123/scify/releases/latest"><img src="https://img.shields.io/github/v/release/ardiw1123/scify?label=release&color=1DB954" alt="release"></a> <a href="https://github.com/ardiw1123/scify/releases"><img src="https://img.shields.io/github/downloads/ardiw1123/scify/total?label=downloads&color=2EA44F" alt="downloads"></a> <a href="https://github.com/ardiw1123/scify/stargazers"><img src="https://img.shields.io/github/stars/ardiw1123/scify?label=stars&style=flat&color=E3B341&logo=github&logoColor=white" alt="stars"></a> <a href="https://github.com/ardiw1123/scify/releases/latest"><img src="https://img.shields.io/badge/platform-Android_8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+"></a> <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/kotlin-Jetpack_Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose"></a> <a href="LICENSE"><img src="https://img.shields.io/github/license/ardiw1123/scify?label=license&color=D73A49" alt="license"></a> <a href="https://github.com/ardiw1123/scify/actions/workflows/gradle.yml"><img src="https://img.shields.io/github/actions/workflow/status/ardiw1123/scify/gradle.yml?branch=master&label=build" alt="build"></a> <a href="https://github.com/ardiw1123/scify/commits/master"><img src="https://img.shields.io/github/last-commit/ardiw1123/scify?label=updated&color=0E8A9A" alt="last update"></a>

<a href="https://github.com/ardiw1123/scify/releases/latest"><img src=".github/assets/download-apk.svg" width="300" alt="Download APK"></a>&nbsp;&nbsp;<a href="https://scify-download.my.id"><img src=".github/assets/visit-website.svg" width="300" alt="Visit the Scify website"></a>

English • [Bahasa Indonesia](README.id.md)

</div>

## ⚡ Highlights

- 🔇 **Ads muted automatically.** Scify turns media volume down when a Spotify ad starts and brings it back when the next song plays.
- 🔒 **Nothing leaves your phone.** No tracking, no analytics, and no Scify server collecting your listening history.
- 🎵 **Optional Player mode.** Sign in inside the built-in Spotify player to get Shuffle and counted Repeat for Free accounts.
- 🚨 **One-tap emergency mute.** Silence media right away from the app or the Quick Settings tile when an unfamiliar ad slips through.

## 📦 Download

| Platform | File | Needs |
|---|---|---|
| 🤖 Android | [`.apk`](https://github.com/ardiw1123/scify/releases/latest) | Android 8.0 or newer, standard Spotify app |

1. Install the APK and open Scify.
2. Open Spotify Settings, turn on **Device broadcast status**, then restart Spotify.
3. Return to Scify and tap **Activate** on the **Home** tab.

**Something not working?** [Open an issue](https://github.com/ardiw1123/scify/issues) with your phone model and Android version.

## 📋 Features

| | |
|---|---|
| 🔇 **Ad muting** | Mutes detected Spotify ads automatically and restores your previous volume when music returns |
| 🎧 **Any output** | Works with speakers, wired headphones, and Bluetooth headsets (including Bluetooth Compatibility Mode) |
| 🚨 **Emergency mute** | Tap **Mute Media Now** in the app or use the **Scify Protection** Quick Settings tile |
| 🎵 **Player mode** | Optional built-in Spotify player with Shuffle, Repeat (2 to 99 times), lock screen controls, and optional Auto-Mute |
| 📊 **Stats & log** | 7-day local mute counts and a diagnostic log you can copy when reporting an issue |
| 🎨 **Look & language** | Light, Dark, and System themes, plus English and Indonesian language switching |
| ✍️ **Custom patterns** | Add your own ad patterns safely to catch regional or new ads |

**Not there yet:** Spotify Lite, iOS, and a Play Store listing.

## 🔒 Privacy

Scify has no backend server, no analytics, and no telemetry. **Home** mode works completely offline while listening for playback status from the Spotify app. In optional **Player** mode, internet access is used only to load Spotify's own web player, and Scify's helper never runs on Spotify login pages.

For APK verification steps, checksums, and the full permission audit, see [SECURITY.md](SECURITY.md).

## 🧵 How it works

In **Home** mode, Spotify shares what is playing with Android when **Device broadcast status** is enabled. Scify checks that playback info on your phone, spots ad segments, lowers the media volume to zero, and restores it when music resumes (while respecting manual volume changes you make). In optional **Player** mode, Scify runs Spotify's web player inside the app so you can control Shuffle, Repeat, and Auto-Mute independently from Home mode.

## ❓ FAQ

<details>
<summary><b>Is it really free?</b></summary>

<br>

Yes. Scify is free and open source under the MIT License, with no ads or paid tier.

</details>

<details>
<summary><b>Does Scify collect my data?</b></summary>

<br>

No. Scify does not track you, analyze your data, or send anything to a server. Mute counts and diagnostic logs stay on your device.

</details>

<details>
<summary><b>Which permissions does Scify use?</b></summary>

<br>

Scify avoids notification-listener, accessibility, boot, and SMS permissions.

| Permission | Why Scify asks for it |
|---|---|
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | Keeps Scify listening for Spotify playback changes in the background |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Keeps Player mode playing with lock screen and Bluetooth controls |
| `INTERNET` / `ACCESS_NETWORK_STATE` | Loads Spotify's web player in optional Player mode |
| `POST_NOTIFICATIONS` | Shows the "Scify is running" notification on Android 13 and newer |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Lets you stop Android from pausing Scify in the background |
| `WAKE_LOCK` / `MODIFY_AUDIO_SETTINGS` | Supports background media playback and volume control |

</details>

<details>
<summary><b>Why does Android warn me when installing the APK?</b></summary>

<br>

Android shows a standard warning whenever an app is installed from outside the Play Store. Download Scify only from [GitHub Releases](https://github.com/ardiw1123/scify/releases) or [scify-download.my.id](https://scify-download.my.id). You can verify the downloaded file with the checksums listed in [SECURITY.md](SECURITY.md).

</details>

<details>
<summary><b>Why isn't Spotify Lite supported?</b></summary>

<br>

Spotify Lite does not share what is playing with other apps, so Scify cannot tell when an ad starts.

</details>

<details>
<summary><b>Is my Spotify login safe in Player mode?</b></summary>

<br>

When you use optional Player mode, you sign in directly on Spotify's own login page (Android Autofill works too). Scify's helper script only runs on Spotify's web player page and never on login pages. Your session stays on your phone, and tapping **Log Out / Clear Session** wipes it right away.

</details>

<details>
<summary><b>Is Scify affiliated with Spotify?</b></summary>

<br>

No. Scify is an independent project and is not affiliated with or endorsed by Spotify.

</details>

<details>
<summary><b>Ads still play sometimes, or Bluetooth volume acts up?</b></summary>

<br>

Try these steps:

1. Check that **Device broadcast status** is turned on in Spotify Settings, then restart Spotify.
2. Allow **Unrestricted Battery** for Scify so Android does not pause detection when the screen is off.
3. Turn on **Bluetooth Compatibility Mode** in Scify Settings if your headset ignores standard mute.
4. Add a custom ad pattern in Settings if a specific ad keeps playing.
5. If the issue continues, copy the diagnostic log from Scify and attach it to a [GitHub Issue](https://github.com/ardiw1123/scify/issues).

</details>

## 🛠️ Build from source

Clone the repository and open it in Android Studio, or run these commands from the project folder:

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

## 💬 Community

Report bugs and suggest features on [GitHub Issues](https://github.com/ardiw1123/scify/issues). Pull requests are welcome.

## 🙏 Credits & License

Scify builds on [Mutify](https://github.com/teekamsuthar/Mutify) by Teekam Suthar. Released under the MIT License, see [LICENSE](LICENSE).
