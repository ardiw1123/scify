package io.github.ardiw1123.scify.domain.model

enum class WebRepeatMode {
    Off,
    Context,
    Track,
}

enum class WebPlayerDisplayMode {
    AuthGate,
    LoginWebView,
    NativeDashboard,
    ManualWebView,
}

fun resolveNextDisplayMode(
    current: WebPlayerDisplayMode,
    sessionActive: Boolean,
    isLoggedIn: Boolean,
    controlsAvailable: Boolean,
    onSpotifyPlayerOrigin: Boolean,
): WebPlayerDisplayMode {
    if (!sessionActive) {
        return WebPlayerDisplayMode.AuthGate
    }
    val authenticatedOnPlayer = onSpotifyPlayerOrigin && (isLoggedIn || controlsAvailable)
    return when (current) {
        WebPlayerDisplayMode.AuthGate -> {
            if (authenticatedOnPlayer) WebPlayerDisplayMode.NativeDashboard else WebPlayerDisplayMode.AuthGate
        }
        WebPlayerDisplayMode.LoginWebView -> {
            if (authenticatedOnPlayer) WebPlayerDisplayMode.NativeDashboard else WebPlayerDisplayMode.LoginWebView
        }
        WebPlayerDisplayMode.NativeDashboard -> WebPlayerDisplayMode.NativeDashboard
        WebPlayerDisplayMode.ManualWebView -> WebPlayerDisplayMode.ManualWebView
    }
}

data class WebPlaybackSnapshot(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isAd: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: WebRepeatMode = WebRepeatMode.Off,
    val controlsAvailable: Boolean = false,
    val shuffleControlAvailable: Boolean = false,
    val repeatControlAvailable: Boolean = false,
    val isLoggedIn: Boolean = false,
    val isRemoteConnectPlayback: Boolean = false,
)

data class TrackRepeatSnapshot(
    val repeatEnabled: Boolean = false,
    val armedWaitingForTrack: Boolean = false,
    val targetCount: Int = DEFAULT_REPEAT_COUNT,
    val currentPlayIndex: Int = 0,
    val activeTrackKey: String? = null,
    val lastPositionMs: Long = 0L,
    val wrapConsumedForCurrentStart: Boolean = false,
) {
    companion object {
        const val MIN_REPEAT_COUNT = 2
        const val MAX_REPEAT_COUNT = 99
        const val DEFAULT_REPEAT_COUNT = 2
    }
}

sealed interface TrackRepeatCommand {
    data class SetWebRepeatMode(val mode: WebRepeatMode) : TrackRepeatCommand
    data object FallbackRestartTrack : TrackRepeatCommand
}

data class TrackRepeatOutput(
    val snapshot: TrackRepeatSnapshot,
    val commands: List<TrackRepeatCommand>,
)

data class WebPlayerUiState(
    val initialized: Boolean = false,
    val displayMode: WebPlayerDisplayMode = WebPlayerDisplayMode.AuthGate,
    val isLoggedIn: Boolean = false,
    val pageUrl: String = "",
    val isSecureConnection: Boolean = false,
    val pageLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val bridgeConnected: Boolean = false,
    val controlsAvailable: Boolean = false,
    val shuffleControlAvailable: Boolean = false,
    val repeatControlAvailable: Boolean = false,
    val isRemoteConnectPlayback: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isAd: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatEnabled: Boolean = false,
    val repeatTargetCount: Int = TrackRepeatSnapshot.DEFAULT_REPEAT_COUNT,
    val repeatCurrentPlayIndex: Int = 0,
    val autoMuteEnabled: Boolean = false,
    val adMuted: Boolean = false,
    val manualOverrideActive: Boolean = false,
    val errorMessage: String? = null,
)
