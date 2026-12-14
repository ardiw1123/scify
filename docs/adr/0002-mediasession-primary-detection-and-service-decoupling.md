# MediaSession primary detection with decoupled background service lifecycle

Upstream Mutify guessed ad boundaries from Spotify broadcast song-end timers inside `MainActivity`, causing failures when the Activity closed or entered Doze Mode. We decided to use `NotificationListenerService` paired with `MediaSessionManager` as the primary signal source for `com.spotify.music`, keep Spotify `Device Broadcast Status` as a dynamically registered fallback inside a dedicated `FOREGROUND_SERVICE_SPECIAL_USE` service, and strictly decouple user-controlled **Protection State** (`Active`, `Paused`, `Stopped`) from **Playback Classification**.

## Considered options

- Dynamic broadcast receiver only (relying solely on Spotify `Device Broadcast Status`): rejected because Spotify broadcast behavior is inconsistent across updates and requires manual Spotify settings changes as a hard blocker.
- Relying on `NotificationListenerService` alone without a `ForegroundService` and auto-arming whenever Spotify plays: rejected because explicit user activation (`Active`, `Paused`, `Stopped`) with a persistent foreground notification gives predictable control and stronger resistance to aggressive OEM background killing.
- Network, DNS, or APK-level ad blocking: rejected as out of scope; Scify uses only documented public Android APIs with zero `INTERNET` permission.

## Consequences

- Because Android keeps `NotificationListenerService` bound whenever Notification Access is granted, the listener must check **Protection State** and discard events while `Stopped` or `Paused`.
- Scify enforces a strict onboarding **Permission Gate** requiring Notification Access and `POST_NOTIFICATIONS` (Android 13+) before entering the main dashboard.
- Scify remains `Stopped` after device reboot (no `RECEIVE_BOOT_COMPLETED` permission), matching explicit activation.
