# Scify

Scify monitors Spotify playback on an Android device, mutes device media audio during Spotify advertisements, and restores audio when regular playback resumes.

## Protection lifecycle

**Protection State**:
The user-controlled operating mode of Scify: **Active**, **Paused**, or **Stopped**.
_Avoid_: Service state, app status, switch state

**Active**:
The **Protection State** in which Scify monitors Spotify playback and automatically mutes detected **Ad Segments**.
_Avoid_: Running, enabled, guarding, armed

**Paused**:
The **Protection State** in which Scify remains ready in the notification panel for one-tap resume while temporarily suspending automatic muting.
_Avoid_: Standby, snoozed, idle

**Stopped**:
The **Protection State** in which Scify shuts down monitoring completely and ignores Spotify playback until explicitly turned on again by the user.
_Avoid_: Off, disabled, killed, closed

**Permission Gate**:
The mandatory onboarding barrier requiring system notification access and notification posting permission before the user can enter the main dashboard or activate protection.
_Avoid_: Setup wizard, tutorial, first-time dialog

## Playback and ad detection

**Playback Signal**:
A metadata or playback-status update emitted by Spotify describing the currently playing item and whether audio is playing, paused, or stopped.
_Avoid_: Intent, event, broadcast, song update

**Playback Classification**:
Scify's interpretation of the latest **Playback Signal** while **Active**: **Idle**, **Track Playing**, **Ad Playing**, or **Unmute Pending**.
_Avoid_: Detector state, media state

**Idle**:
The **Playback Classification** when Spotify has no active playback, or is paused or stopped.
_Avoid_: Inactive, paused, empty

**Track Playing**:
The **Playback Classification** when Spotify is actively playing regular music or non-ad audio.
_Avoid_: Song state, music mode

**Ad Playing**:
The **Playback Classification** when the current **Playback Signal** matches an **Ad Segment**.
_Avoid_: Commercial, muted state, sponsor

**Unmute Pending**:
The transitional **Playback Classification** during an **Unmute Debounce** countdown after an **Ad Segment** appears to end.
_Avoid_: Grace period, cooldown, restoring

**Ad Segment**:
A single Spotify audio advertisement identified by built-in detection rules or a **Custom Ad Pattern**.
_Avoid_: Commercial, spot, ad block

**Ad Break**:
One or more consecutive **Ad Segments** played back-to-back between regular tracks.
_Avoid_: Ad cluster, ad sequence, ad loop

**Unmute Debounce**:
A short configurable delay between an **Ad Segment** ending and audio restoration so brief gaps inside an **Ad Break** do not leak sound.
_Avoid_: Unmute timer, restore delay, sleep

**Custom Ad Pattern**:
A user-defined keyword rule used to classify a **Playback Signal** as an **Ad Segment** when its artist field is empty or labeled Spotify.
_Avoid_: Blocklist, filter rule, regex rule

## Audio control

**Managed Mute**:
A media-volume mute applied by Scify during an **Ad Playing** state, tracked separately from volume changes made by the user.
_Avoid_: Auto mute, app mute, silent mode

**Manual Override**:
A user-initiated volume raise or unmute during an active **Ad Segment** that cancels the current **Managed Mute** until that **Ad Segment** finishes.
_Avoid_: Force unmute, user cancel

**Bluetooth Compatibility Mode**:
An optional muting strategy that saves the numeric media volume level, lowers it to zero during an **Ad Segment**, and restores the saved level afterward for Bluetooth devices that ignore standard mute commands.
_Avoid_: Absolute volume fix, volume zero hack

## Activity and diagnostics

**Diagnostic Entry**:
A single local record capturing a **Playback Signal** transition, its **Playback Classification**, the matching rule reason, and its timestamp.
_Avoid_: Debug line, trace log, event log

**Mute Statistics**:
Local persisted counts of **Ad Segments** muted by Scify (current session, rolling 7 days, and all-time) along with estimated muted duration.
_Avoid_: Analytics, telemetry, metrics
