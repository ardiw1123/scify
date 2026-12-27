package io.github.ardiw1123.scify.platform.webplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPlayerNavigationPolicyTest {

    @Test
    fun allowsSpotifyAndOAuthHosts() {
        assertTrue(WebPlayerNavigationPolicy.isAllowedNavigation("https://open.spotify.com/"))
        assertTrue(WebPlayerNavigationPolicy.isAllowedNavigation("https://accounts.spotify.com/login"))
        assertTrue(WebPlayerNavigationPolicy.isAllowedNavigation("https://open.scdn.co/static/assets/player.js"))
        assertTrue(WebPlayerNavigationPolicy.isAllowedNavigation("https://accounts.google.com/o/oauth2/auth"))
        assertTrue(WebPlayerNavigationPolicy.isAllowedNavigation("https://appleid.apple.com/"))
        assertTrue(WebPlayerNavigationPolicy.isAllowedNavigation("https://www.facebook.com/login"))
    }

    @Test
    fun blocksNonSpotifyExternalLinks() {
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation("https://evil.example.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation("https://spotify.com.evil.example.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation("https://open.spotify.com@evil.example.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation("https://@open.spotify.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation("https://open.spotify.com:8443/"))
        assertTrue(WebPlayerNavigationPolicy.isAllowedNavigation("https://open.spotify.com:443/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation("javascript:alert(1)"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation("http://open.spotify.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation("file:///android_asset/index.html"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation(""))
    }

    @Test
    fun allowsLoopbackOnlyWhenDebugFlagEnabled() {
        val mockUrl = "http://127.0.0.1:43210/mock.html"
        assertFalse(WebPlayerNavigationPolicy.isAllowedNavigation(mockUrl, allowLoopbackDebug = false))
        assertTrue(WebPlayerNavigationPolicy.isAllowedNavigation(mockUrl, allowLoopbackDebug = true))
    }

    @Test
    fun drmOriginAllowsOnlyHttpsSpotifyOrDebugLoopback() {
        assertTrue(WebPlayerNavigationPolicy.isAllowedDrmOrigin("https://open.spotify.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedDrmOrigin("http://open.spotify.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedDrmOrigin("https://accounts.google.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedDrmOrigin("https://open.scdn.co/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedDrmOrigin("https://evil.example.com/"))

        val loopbackOrigin = "http://127.0.0.1:1234/"
        assertFalse(WebPlayerNavigationPolicy.isAllowedDrmOrigin(loopbackOrigin, allowLoopbackDebug = false))
        assertTrue(WebPlayerNavigationPolicy.isAllowedDrmOrigin(loopbackOrigin, allowLoopbackDebug = true))
    }

    @Test
    fun autoplayOriginAllowsOnlyHttpsOpenSpotifyOrDebugLoopback() {
        assertTrue(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin("https://open.spotify.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin("https://accounts.spotify.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin("http://open.spotify.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin("https://accounts.google.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin("https://evil.example.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin("https://open.spotify.com@evil.example.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin("https://@open.spotify.com/"))
        assertFalse(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin("https://open.spotify.com:8443/"))

        val loopbackOrigin = "http://127.0.0.1:43210/"
        assertFalse(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin(loopbackOrigin, allowLoopbackDebug = false))
        assertTrue(WebPlayerNavigationPolicy.isAllowedAutoplayOrigin(loopbackOrigin, allowLoopbackDebug = true))
    }

    @Test
    fun spotifyPlayerOriginExcludesAccountsAndOAuthHosts() {
        assertTrue(WebPlayerNavigationPolicy.isSpotifyPlayerOrigin("https://open.spotify.com/"))
        assertTrue(WebPlayerNavigationPolicy.isSpotifyPlayerOrigin("https://open.spotify.com/playlist/123"))
        assertFalse(WebPlayerNavigationPolicy.isSpotifyPlayerOrigin("https://accounts.spotify.com/login"))
        assertFalse(WebPlayerNavigationPolicy.isSpotifyPlayerOrigin("https://accounts.google.com/"))
        assertFalse(WebPlayerNavigationPolicy.isSpotifyPlayerOrigin("http://open.spotify.com/"))
        assertFalse(WebPlayerNavigationPolicy.isSpotifyPlayerOrigin("https://open.spotify.com@evil.example.com/"))
        assertFalse(WebPlayerNavigationPolicy.isSpotifyPlayerOrigin("https://evil.example.com/"))

        val loopbackUrl = "http://127.0.0.1:43210/mock_spotify_web_player.html"
        assertFalse(WebPlayerNavigationPolicy.isSpotifyPlayerOrigin(loopbackUrl, allowLoopbackDebug = false))
        assertTrue(WebPlayerNavigationPolicy.isSpotifyPlayerOrigin(loopbackUrl, allowLoopbackDebug = true))
    }

    @Test
    fun formatDisplayAddressShowsSchemeAndHostOnly() {
        val spotifyAddr = WebPlayerNavigationPolicy.formatDisplayAddress(
            "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F",
        )
        assertTrue(spotifyAddr.isHttps)
        assertEquals("https://accounts.spotify.com", spotifyAddr.label)

        val googleAddr = WebPlayerNavigationPolicy.formatDisplayAddress(
            "https://accounts.google.com/o/oauth2/auth?client_id=123",
        )
        assertTrue(googleAddr.isHttps)
        assertEquals("https://accounts.google.com", googleAddr.label)

        val loopbackAddr = WebPlayerNavigationPolicy.formatDisplayAddress(
            "http://127.0.0.1:43210/mock_spotify_web_player.html",
        )
        assertFalse(loopbackAddr.isHttps)
        assertEquals("http://127.0.0.1", loopbackAddr.label)

        val blankAddr = WebPlayerNavigationPolicy.formatDisplayAddress("")
        assertFalse(blankAddr.isHttps)
        assertEquals("", blankAddr.label)

        val malformedAddr = WebPlayerNavigationPolicy.formatDisplayAddress("not a valid uri")
        assertFalse(malformedAddr.isHttps)
        assertEquals("", malformedAddr.label)

        val emptyUserInfoAddr = WebPlayerNavigationPolicy.formatDisplayAddress("https://@open.spotify.com/")
        assertFalse(emptyUserInfoAddr.isHttps)
        assertEquals("", emptyUserInfoAddr.label)

        val nonDefaultPortAddr = WebPlayerNavigationPolicy.formatDisplayAddress("https://open.spotify.com:8443/")
        assertFalse(nonDefaultPortAddr.isHttps)
        assertEquals("", nonDefaultPortAddr.label)
    }
}
