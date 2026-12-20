package io.github.ardiw1123.scify.domain.model

enum class SignalSource {
    MediaSession,
    BroadcastFallback,
    Simulated,
    WebPlayer,
}

data class PlaybackSignal(
    val packageName: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val mediaId: String?,
    val durationMs: Long,
    val isPlaying: Boolean,
    val timestampMs: Long,
    val source: SignalSource,
    val playbackPositionMs: Long? = null,
    val timeSentMs: Long? = null,
) {
    companion object {
        const val SPOTIFY_PACKAGE = "com.spotify.music"
    }
}
