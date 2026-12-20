package io.github.ardiw1123.scify.domain.detector

import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.CustomAdPattern
import io.github.ardiw1123.scify.domain.model.PatternMatchMode
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.SignalSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdClassifierTest {

    private fun signal(
        packageName: String = PlaybackSignal.SPOTIFY_PACKAGE,
        title: String? = "Normal Song",
        artist: String? = "Real Artist",
        album: String? = "Real Album",
        mediaId: String? = "spotify:track:123",
        durationMs: Long = 200_000L,
        isPlaying: Boolean = true,
        timestampMs: Long = 1_000L,
        source: SignalSource = SignalSource.MediaSession,
    ) = PlaybackSignal(
        packageName = packageName,
        title = title,
        artist = artist,
        album = album,
        mediaId = mediaId,
        durationMs = durationMs,
        isPlaying = isPlaying,
        timestampMs = timestampMs,
        source = source,
    )

    @Test
    fun nonSpotifyPackageIsIgnoredEvenWithAdMetadata() {
        val result = AdClassifier.classify(
            signal = signal(
                packageName = "com.google.android.youtube",
                title = "Advertisement",
                artist = null,
                album = null,
                mediaId = "spotify:ad:999",
                durationMs = 15_000L,
            ),
            previous = PlaybackClassification.Idle,
            patterns = emptyList(),
        )

        assertEquals(PlaybackClassification.Idle, result.classification)
        assertEquals(AdMatchReason.NonSpotifyIgnored, result.reason)
    }

    @Test
    fun inactivePlaybackClassifiesAsIdle() {
        val result = AdClassifier.classify(
            signal = signal(
                title = "Advertisement",
                artist = null,
                album = null,
                mediaId = "spotify:ad:999",
                isPlaying = false,
            ),
            previous = PlaybackClassification.AdPlaying,
            patterns = emptyList(),
        )

        assertEquals(PlaybackClassification.Idle, result.classification)
        assertEquals(AdMatchReason.PlaybackInactive, result.reason)
    }

    @Test
    fun spotifyAdMediaIdPrefixMatchesCaseInsensitively() {
        val result = AdClassifier.classify(
            signal = signal(
                title = "Brand Campaign",
                artist = "Some Sponsor",
                album = "Campaign Album",
                mediaId = "  SPOTIFY:AD:abc123  ",
                durationMs = 60_000L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = emptyList(),
        )

        assertEquals(PlaybackClassification.AdPlaying, result.classification)
        assertEquals(AdMatchReason.SpotifyAdMediaId, result.reason)
    }

    @Test
    fun webPlayerAdMediaIdClassifiesAsSpotifyAdMediaId() {
        val result = AdClassifier.classify(
            signal = signal(
                title = "Advertisement",
                artist = null,
                album = null,
                mediaId = "spotify:ad:web",
                durationMs = 30_000L,
                isPlaying = true,
                source = SignalSource.WebPlayer,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = emptyList(),
        )

        assertEquals(PlaybackClassification.AdPlaying, result.classification)
        assertEquals(AdMatchReason.SpotifyAdMediaId, result.reason)
    }

    @Test
    fun builtInTitleMarkersMatchWhenArtistAndAlbumAreBlankOrSpotify() {
        val markers = listOf("Advertisement", "Spotify", "iklan", "  Spotify Free ", "SPONSORED")

        markers.forEach { marker ->
            val resultBlank = AdClassifier.classify(
                signal = signal(
                    title = marker,
                    artist = null,
                    album = "  ",
                    mediaId = null,
                    durationMs = 0L,
                ),
                previous = PlaybackClassification.TrackPlaying,
                patterns = emptyList(),
            )
            assertEquals(PlaybackClassification.AdPlaying, resultBlank.classification)
            assertEquals(AdMatchReason.BuiltInTitleMarker, resultBlank.reason)

            val resultSpotifyLabel = AdClassifier.classify(
                signal = signal(
                    title = marker,
                    artist = "spotify",
                    album = "Spotify",
                    mediaId = null,
                    durationMs = 0L,
                ),
                previous = PlaybackClassification.TrackPlaying,
                patterns = emptyList(),
            )
            assertEquals(PlaybackClassification.AdPlaying, resultSpotifyLabel.classification)
            assertEquals(AdMatchReason.BuiltInTitleMarker, resultSpotifyLabel.reason)
        }
    }

    @Test
    fun builtInTitleMarkerRejectedWhenRealArtistOrRealAlbumPresent() {
        val withRealArtist = AdClassifier.classify(
            signal = signal(
                title = "Spotify",
                artist = "The Band",
                album = null,
                mediaId = null,
                durationMs = 180_000L,
            ),
            previous = PlaybackClassification.Idle,
            patterns = emptyList(),
        )
        assertEquals(PlaybackClassification.TrackPlaying, withRealArtist.classification)
        assertEquals(AdMatchReason.NotAnAd, withRealArtist.reason)

        val withRealAlbum = AdClassifier.classify(
            signal = signal(
                title = "Advertisement",
                artist = "Spotify",
                album = "Real Studio Album",
                mediaId = null,
                durationMs = 180_000L,
            ),
            previous = PlaybackClassification.Idle,
            patterns = emptyList(),
        )
        assertEquals(PlaybackClassification.TrackPlaying, withRealAlbum.classification)
        assertEquals(AdMatchReason.NotAnAd, withRealAlbum.reason)
    }

    @Test
    fun customAdPatternExactAndContainsMatchInSafeMode() {
        val patterns = listOf(
            CustomAdPattern(id = "1", keyword = "Promo Gratis", mode = PatternMatchMode.Exact, enabled = true),
            CustomAdPattern(id = "2", keyword = "diskon", mode = PatternMatchMode.Contains, enabled = true),
            CustomAdPattern(id = "3", keyword = "disabled", mode = PatternMatchMode.Contains, enabled = false),
            CustomAdPattern(id = "4", keyword = "   ", mode = PatternMatchMode.Contains, enabled = true),
        )

        val exactMatch = AdClassifier.classify(
            signal = signal(
                title = "  promo gratis ",
                artist = null,
                album = "Promo Album",
                mediaId = null,
                durationMs = 60_000L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = patterns,
        )
        assertEquals(PlaybackClassification.AdPlaying, exactMatch.classification)
        assertEquals(AdMatchReason.CustomAdPattern, exactMatch.reason)
        assertEquals("Promo Gratis", exactMatch.matchedPatternKeyword)

        val containsMatch = AdClassifier.classify(
            signal = signal(
                title = "Mega Diskon Akhir Tahun",
                artist = "Spotify",
                album = null,
                mediaId = null,
                durationMs = 60_000L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = patterns,
        )
        assertEquals(PlaybackClassification.AdPlaying, containsMatch.classification)
        assertEquals(AdMatchReason.CustomAdPattern, containsMatch.reason)
        assertEquals("diskon", containsMatch.matchedPatternKeyword)

        val exactDoesNotMatchPartial = AdClassifier.classify(
            signal = signal(
                title = "Promo Gratis Sekarang",
                artist = null,
                album = null,
                mediaId = null,
                durationMs = 60_000L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = listOf(patterns.first()),
        )
        assertEquals(PlaybackClassification.TrackPlaying, exactDoesNotMatchPartial.classification)
        assertEquals(AdMatchReason.NotAnAd, exactDoesNotMatchPartial.reason)

        val disabledIgnored = AdClassifier.classify(
            signal = signal(
                title = "disabled promo",
                artist = null,
                album = null,
                mediaId = null,
                durationMs = 60_000L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = patterns,
        )
        assertEquals(PlaybackClassification.TrackPlaying, disabledIgnored.classification)
        assertEquals(AdMatchReason.NotAnAd, disabledIgnored.reason)
    }

    @Test
    fun customAdPatternRejectedWhenRealArtistExists() {
        val patterns = listOf(
            CustomAdPattern(id = "1", keyword = "Sponsor", mode = PatternMatchMode.Contains, enabled = true),
        )

        val result = AdClassifier.classify(
            signal = signal(
                title = "Sponsor Song",
                artist = "Indie Band",
                album = "Debut",
                mediaId = null,
                durationMs = 210_000L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = patterns,
        )

        assertEquals(PlaybackClassification.TrackPlaying, result.classification)
        assertEquals(AdMatchReason.NotAnAd, result.reason)
        assertNull(result.matchedPatternKeyword)
    }

    @Test
    fun shortDurationMissingArtistClassifiesAsAdWithinOneToFortyFiveSeconds() {
        listOf(1L, 30_000L, 45_000L).forEach { duration ->
            val adResult = AdClassifier.classify(
                signal = signal(
                    title = "Brand Audio",
                    artist = "   ",
                    album = null,
                    mediaId = null,
                    durationMs = duration,
                ),
                previous = PlaybackClassification.TrackPlaying,
                patterns = emptyList(),
            )
            assertEquals(PlaybackClassification.AdPlaying, adResult.classification)
            assertEquals(AdMatchReason.ShortDurationMissingArtist, adResult.reason)
        }

        val tooLongResult = AdClassifier.classify(
            signal = signal(
                title = "Podcast Intro",
                artist = null,
                album = null,
                mediaId = null,
                durationMs = 45_001L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = emptyList(),
        )
        assertEquals(PlaybackClassification.TrackPlaying, tooLongResult.classification)
        assertEquals(AdMatchReason.NotAnAd, tooLongResult.reason)

        val shortWithArtist = AdClassifier.classify(
            signal = signal(
                title = "Interlude",
                artist = "Daft Punk",
                album = "Discovery",
                mediaId = null,
                durationMs = 20_000L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = emptyList(),
        )
        assertEquals(PlaybackClassification.TrackPlaying, shortWithArtist.classification)
        assertEquals(AdMatchReason.NotAnAd, shortWithArtist.reason)
    }

    @Test
    fun zeroDurationWithRealArtistStaysTrackPlaying() {
        val zeroDuration = AdClassifier.classify(
            signal = signal(
                title = "Live Stream Track",
                artist = "Radiohead",
                album = "OK Computer",
                mediaId = null,
                durationMs = 0L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = emptyList(),
        )
        assertEquals(PlaybackClassification.TrackPlaying, zeroDuration.classification)
        assertEquals(AdMatchReason.NotAnAd, zeroDuration.reason)

        val negativeDuration = AdClassifier.classify(
            signal = signal(
                title = "Track",
                artist = "Radiohead",
                album = null,
                mediaId = null,
                durationMs = -1L,
            ),
            previous = PlaybackClassification.Idle,
            patterns = emptyList(),
        )
        assertEquals(PlaybackClassification.TrackPlaying, negativeDuration.classification)
        assertEquals(AdMatchReason.NotAnAd, negativeDuration.reason)
    }

    @Test
    fun blankTitleHoldsAdPlayingAndUnmutePendingDuringMidBreakGaps() {
        val holdFromAd = AdClassifier.classify(
            signal = signal(
                title = "  ",
                artist = null,
                album = null,
                mediaId = null,
                durationMs = 0L,
            ),
            previous = PlaybackClassification.AdPlaying,
            patterns = emptyList(),
        )
        assertEquals(PlaybackClassification.AdPlaying, holdFromAd.classification)
        assertEquals(AdMatchReason.MidBreakBlankTitleHold, holdFromAd.reason)

        val holdFromPending = AdClassifier.classify(
            signal = signal(
                title = null,
                artist = null,
                album = null,
                mediaId = null,
                durationMs = 0L,
            ),
            previous = PlaybackClassification.UnmutePending,
            patterns = emptyList(),
        )
        assertEquals(PlaybackClassification.AdPlaying, holdFromPending.classification)
        assertEquals(AdMatchReason.MidBreakBlankTitleHold, holdFromPending.reason)

        val noHoldFromTrack = AdClassifier.classify(
            signal = signal(
                title = null,
                artist = null,
                album = null,
                mediaId = null,
                durationMs = 0L,
            ),
            previous = PlaybackClassification.TrackPlaying,
            patterns = emptyList(),
        )
        assertEquals(PlaybackClassification.TrackPlaying, noHoldFromTrack.classification)
        assertEquals(AdMatchReason.NotAnAd, noHoldFromTrack.reason)
    }
}
