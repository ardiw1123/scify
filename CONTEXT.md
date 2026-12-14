# Scify project context

Scify is a modernized Android fork of `teekamsuthar/Mutify` built to mute Spotify audio ads reliably while the phone is locked or in a pocket, paired with an updated Material 3 UI/UX.

Read `PRD.md` when scoping features, designing UI/UX flows, defining ad-detection heuristics, writing acceptance tests, or sequencing milestones.

## Identity and repository baseline

Target workspace path is `D:\Project\scify`. Upstream source is `https://github.com/teekamsuthar/Mutify` (last commit on `2021-08-10`, licensed under MIT Copyright (c) 2020 Teekam Suthar). Preserve the MIT `LICENSE` file and upstream attribution when creating the fork.

## Scope and compliance boundary

Scify uses only documented public Android APIs (`NotificationListenerService`, `MediaSessionManager`, `AudioManager`, and optional Spotify `Device Broadcast Status` fallback) to detect active Spotify ads and mute `STREAM_MUSIC` until music playback resumes. Keep the official Spotify app unmodified on the device, and keep all logic away from network interception, DRM/Widevine bypasses, APK patching, or free-tier shuffle/playback restriction bypasses.

## Decided architecture

1. Primary detection uses `NotificationListenerService` paired with `MediaSessionManager` to observe the active `com.spotify.music` `MediaController` (`MediaMetadata` and `PlaybackState`) directly from Android system media events.
2. Fallback detection listens dynamically for Spotify `Device Broadcast Status` intents (`com.spotify.music.metadatachanged`, `com.spotify.music.playbackstatechanged`) registered inside the background service with `RECEIVER_EXPORTED` on Android 13+.
3. Background execution lives inside a dedicated `ForegroundService` (declaring a valid Android 14+ `foregroundServiceType`) alongside the system-bound `NotificationListenerService`, completely decoupled from `MainActivity`.

## Audited upstream Mutify bugs to fix

An audit of `teekamsuthar/Mutify` identified six concrete failure sources to resolve during the refactor:

1. `MainActivity.java` guesses ad boundaries using a song-end countdown (`handleNewSongIntent`, `calculateTime`) instead of inspecting metadata for ad markers. All receiver registration, audio muting, and timer logic live in the Activity, so background detection stops once Android destroys the Activity. Each playback event calls `Executors.newScheduledThreadPool(1)` inside `setMuteTimer` and `setUnmuteTimer` without ever calling `shutdown()`. Those background threads also invoke `updateMuteIndicator()` (`getWindow().setNavigationBarColor`), touching the UI off the main thread, while `ScheduledExecutorService` timers drift or freeze under Android Doze Mode.
2. `NotificationService.java` builds a foreground notification without running any receiver, MediaSession listener, or volume controller. Its `PendingIntent` instances omit `FLAG_IMMUTABLE` required since Android 12.
3. `SpotifyBroadcastReceiver.java` reads `length` with a default of `0` inside `PLAYBACK_STATE_CHANGED`, yielding zero or negative delays that mute immediately and skip `setUnmuteTimer()`. Its empty manifest constructor leaves `receiverCallback` as `null`, risking a `NullPointerException` if triggered statically.
4. `StopServiceBroadcastReceiver.java` calls static `MainActivity.closeSwitch()`, which references a static `SwitchMaterial adSwitch` field, leaking the Activity and crashing when the Activity is closed.
5. `AndroidManifest.xml` declares the static receiver with a nonexistent `android:permission="android.permission.A"`, omits `foregroundServiceType` on `NotificationService`, and lacks `POST_NOTIFICATIONS` permission for Android 13+.
6. `app/build.gradle` and root `build.gradle` pin `compileSdkVersion 30`, `targetSdkVersion 30`, Android Gradle Plugin `4.1.1`, the shut-down `jcenter()` repository, and deprecated `com.google.android.play:core:1.8.3`.

## Verified local environment

| Component | Detected state | Setup note |
|---|---|---|
| OS | Windows | PowerShell / Git environment |
| Git | `C:\Program Files\Git\cmd\git.exe` | Ready |
| GitHub CLI | `D:\Apps\gh.exe` | Ready for `gh repo fork` |
| Java | JDK `25.0.2` at `C:\Program Files\Java\jdk-25.0.2` | Verify AGP/Gradle compatibility; configure JDK 17/21 or Android Studio JBR via `org.gradle.java.home` if Gradle rejects JDK 25 |
| Android SDK | `C:\Users\ardig\AppData\Local\Android\Sdk` (`android-34`, `35`, `36`, `37.0`) | `ANDROID_HOME` env var is unset; set `sdk.dir` in `local.properties` or define `ANDROID_HOME` |

## Bootstrap sequence in D:\Project\scify

1. Fork and clone `https://github.com/teekamsuthar/Mutify` into `D:\Project\scify` while the directory is still empty.
2. Copy `CONTEXT.md` and `PRD.md` into `D:\Project\scify` (e.g., repository root or `docs/`).
3. Resolve the `[TBD]` stack and distribution choices listed in `PRD.md`.
4. Upgrade Gradle wrapper, AGP, repositories (`google()`, `mavenCentral()`), and target SDK before implementing MVP components.
