package io.github.ardiw1123.scify.domain.detector

import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.ClassificationResult
import io.github.ardiw1123.scify.domain.model.CustomAdPattern
import io.github.ardiw1123.scify.domain.model.PatternMatchMode
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.PlaybackSignal

object AdClassifier {

    private val BUILT_IN_TITLE_MARKERS = listOf(
        "Advertisement",
        "Spotify",
        "Iklan",
        "Spotify Free",
        "Sponsored",
    )

    private const val SPOTIFY_AD_MEDIA_ID_PREFIX = "spotify:ad:"
    private const val SPOTIFY_BRAND_LABEL = "Spotify"
    private const val SHORT_AD_MAX_DURATION_MS = 45_000L

    fun classify(
        signal: PlaybackSignal,
        previous: PlaybackClassification,
        patterns: List<CustomAdPattern>,
    ): ClassificationResult {
        if (signal.packageName != PlaybackSignal.SPOTIFY_PACKAGE) {
            return ClassificationResult(
                classification = PlaybackClassification.Idle,
                reason = AdMatchReason.NonSpotifyIgnored,
            )
        }

        if (!signal.isPlaying) {
            return ClassificationResult(
                classification = PlaybackClassification.Idle,
                reason = AdMatchReason.PlaybackInactive,
            )
        }

        val trimmedMediaId = signal.mediaId?.trim().orEmpty()
        if (trimmedMediaId.startsWith(SPOTIFY_AD_MEDIA_ID_PREFIX, ignoreCase = true)) {
            return ClassificationResult(
                classification = PlaybackClassification.AdPlaying,
                reason = AdMatchReason.SpotifyAdMediaId,
            )
        }

        val trimmedTitle = signal.title?.trim().orEmpty()
        if (
            trimmedTitle.isNotEmpty() &&
            BUILT_IN_TITLE_MARKERS.any { trimmedTitle.equals(it, ignoreCase = true) } &&
            isBlankOrSpotify(signal.artist) &&
            isBlankOrSpotify(signal.album)
        ) {
            return ClassificationResult(
                classification = PlaybackClassification.AdPlaying,
                reason = AdMatchReason.BuiltInTitleMarker,
            )
        }

        if (isBlankOrSpotify(signal.artist) && trimmedTitle.isNotEmpty()) {
            val matchedPattern = patterns.firstOrNull { pattern ->
                val keyword = pattern.keyword.trim()
                pattern.enabled && keyword.isNotEmpty() && when (pattern.mode) {
                    PatternMatchMode.Exact -> trimmedTitle.equals(keyword, ignoreCase = true)
                    PatternMatchMode.Contains -> trimmedTitle.contains(keyword, ignoreCase = true)
                }
            }
            if (matchedPattern != null) {
                return ClassificationResult(
                    classification = PlaybackClassification.AdPlaying,
                    reason = AdMatchReason.CustomAdPattern,
                    matchedPatternKeyword = matchedPattern.keyword,
                )
            }
        }

        if (signal.artist.isNullOrBlank() && signal.durationMs in 1L..SHORT_AD_MAX_DURATION_MS) {
            return ClassificationResult(
                classification = PlaybackClassification.AdPlaying,
                reason = AdMatchReason.ShortDurationMissingArtist,
            )
        }

        if (
            trimmedTitle.isEmpty() &&
            (previous == PlaybackClassification.AdPlaying || previous == PlaybackClassification.UnmutePending)
        ) {
            return ClassificationResult(
                classification = PlaybackClassification.AdPlaying,
                reason = AdMatchReason.MidBreakBlankTitleHold,
            )
        }

        return ClassificationResult(
            classification = PlaybackClassification.TrackPlaying,
            reason = AdMatchReason.NotAnAd,
        )
    }

    private fun isBlankOrSpotify(value: String?): Boolean {
        val trimmed = value?.trim().orEmpty()
        return trimmed.isEmpty() || trimmed.equals(SPOTIFY_BRAND_LABEL, ignoreCase = true)
    }
}
