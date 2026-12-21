package io.github.ardiw1123.scify.platform.webplayer

import io.github.ardiw1123.scify.domain.model.WebPlayerDisplayMode
import io.github.ardiw1123.scify.domain.model.resolveNextDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Test

class WebPlayerDisplayModeTest {

    @Test
    fun authGateAutoEntersNativeDashboardWhenReturningCookieIsLoggedIn() {
        val nextFromLoggedIn = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.AuthGate,
            sessionActive = true,
            isLoggedIn = true,
            controlsAvailable = false,
            onSpotifyPlayerOrigin = true,
        )
        assertEquals(WebPlayerDisplayMode.NativeDashboard, nextFromLoggedIn)

        val nextFromControls = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.AuthGate,
            sessionActive = true,
            isLoggedIn = false,
            controlsAvailable = true,
            onSpotifyPlayerOrigin = true,
        )
        assertEquals(WebPlayerDisplayMode.NativeDashboard, nextFromControls)

        val staysAuthGateWhenNotLoggedIn = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.AuthGate,
            sessionActive = true,
            isLoggedIn = false,
            controlsAvailable = false,
            onSpotifyPlayerOrigin = true,
        )
        assertEquals(WebPlayerDisplayMode.AuthGate, staysAuthGateWhenNotLoggedIn)
    }

    @Test
    fun loginWebViewStaysOpenDuringIntermediateOAuthRedirect() {
        val onOAuthHost = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.LoginWebView,
            sessionActive = true,
            isLoggedIn = false,
            controlsAvailable = false,
            onSpotifyPlayerOrigin = false,
        )
        assertEquals(WebPlayerDisplayMode.LoginWebView, onOAuthHost)

        val staleLoggedInOnOAuthHost = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.LoginWebView,
            sessionActive = true,
            isLoggedIn = true,
            controlsAvailable = true,
            onSpotifyPlayerOrigin = false,
        )
        assertEquals(WebPlayerDisplayMode.LoginWebView, staleLoggedInOnOAuthHost)
    }

    @Test
    fun loginWebViewSwitchesToNativeDashboardOnlyOnOpenSpotifyLoggedIn() {
        val loggedInOnPlayer = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.LoginWebView,
            sessionActive = true,
            isLoggedIn = true,
            controlsAvailable = false,
            onSpotifyPlayerOrigin = true,
        )
        assertEquals(WebPlayerDisplayMode.NativeDashboard, loggedInOnPlayer)

        val controlsOnPlayer = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.LoginWebView,
            sessionActive = true,
            isLoggedIn = false,
            controlsAvailable = true,
            onSpotifyPlayerOrigin = true,
        )
        assertEquals(WebPlayerDisplayMode.NativeDashboard, controlsOnPlayer)

        val unauthenticatedOnPlayer = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.LoginWebView,
            sessionActive = true,
            isLoggedIn = false,
            controlsAvailable = false,
            onSpotifyPlayerOrigin = true,
        )
        assertEquals(WebPlayerDisplayMode.LoginWebView, unauthenticatedOnPlayer)
    }

    @Test
    fun manualWebViewRemainsOpenEvenWhenLoggedIn() {
        val next = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.ManualWebView,
            sessionActive = true,
            isLoggedIn = true,
            controlsAvailable = true,
            onSpotifyPlayerOrigin = true,
        )
        assertEquals(WebPlayerDisplayMode.ManualWebView, next)
    }

    @Test
    fun nativeDashboardStaysStableAgainstTransientFlicker() {
        val next = resolveNextDisplayMode(
            current = WebPlayerDisplayMode.NativeDashboard,
            sessionActive = true,
            isLoggedIn = false,
            controlsAvailable = false,
            onSpotifyPlayerOrigin = true,
        )
        assertEquals(WebPlayerDisplayMode.NativeDashboard, next)
    }

    @Test
    fun stoppedSessionResetsToAuthGateOrReconnectable() {
        for (mode in WebPlayerDisplayMode.entries) {
            val next = resolveNextDisplayMode(
                current = mode,
                sessionActive = false,
                isLoggedIn = true,
                controlsAvailable = true,
                onSpotifyPlayerOrigin = true,
            )
            assertEquals(WebPlayerDisplayMode.AuthGate, next)
        }
    }
}
