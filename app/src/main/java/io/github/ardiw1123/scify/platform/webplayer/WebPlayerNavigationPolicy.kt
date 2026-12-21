package io.github.ardiw1123.scify.platform.webplayer

import java.net.URI
import java.net.URISyntaxException

object WebPlayerNavigationPolicy {

    data class DisplayAddress(
        val label: String,
        val isHttps: Boolean,
    )

    private val ALLOWED_EXACT_OAUTH_HOSTS = setOf(
        "accounts.google.com",
        "appleid.apple.com",
        "www.facebook.com",
        "m.facebook.com",
        "facebook.com",
    )

    private const val LOOPBACK_HOST = "127.0.0.1"
    private const val SPOTIFY_PLAYER_HOST = "open.spotify.com"

    fun isAllowedNavigation(uri: String, allowLoopbackDebug: Boolean = false): Boolean {
        val parsed = parseSafeUri(uri) ?: return false
        val scheme = parsed.scheme?.lowercase() ?: return false
        val host = parsed.host?.lowercase() ?: return false
        if (!parsed.userInfo.isNullOrEmpty()) {
            return false
        }

        if (allowLoopbackDebug && scheme == "http" && host == LOOPBACK_HOST) {
            return true
        }

        if (scheme != "https") {
            return false
        }

        return isSpotifyDomain(host) ||
            isScdnDomain(host) ||
            host in ALLOWED_EXACT_OAUTH_HOSTS
    }

    fun isAllowedDrmOrigin(uri: String, allowLoopbackDebug: Boolean = false): Boolean =
        isAllowedSpotifyOrigin(uri, allowLoopbackDebug)

    fun isAllowedAutoplayOrigin(uri: String, allowLoopbackDebug: Boolean = false): Boolean =
        isAllowedSpotifyOrigin(uri, allowLoopbackDebug)

    fun isSpotifyPlayerOrigin(uri: String, allowLoopbackDebug: Boolean = false): Boolean {
        val parsed = parseSafeUri(uri) ?: return false
        val scheme = parsed.scheme?.lowercase() ?: return false
        val host = parsed.host?.lowercase() ?: return false
        if (!parsed.userInfo.isNullOrEmpty()) {
            return false
        }

        if (allowLoopbackDebug && scheme == "http" && host == LOOPBACK_HOST) {
            return true
        }

        return scheme == "https" && host == SPOTIFY_PLAYER_HOST
    }

    fun formatDisplayAddress(rawUri: String): DisplayAddress {
        val parsed = parseSafeUri(rawUri) ?: return DisplayAddress(label = "", isHttps = false)
        val scheme = parsed.scheme?.lowercase() ?: return DisplayAddress(label = "", isHttps = false)
        val host = parsed.host?.lowercase() ?: return DisplayAddress(label = "", isHttps = false)
        if (scheme.isEmpty() || host.isEmpty() || !parsed.userInfo.isNullOrEmpty()) {
            return DisplayAddress(label = "", isHttps = false)
        }
        return DisplayAddress(
            label = "$scheme://$host",
            isHttps = scheme == "https",
        )
    }

    private fun isAllowedSpotifyOrigin(uri: String, allowLoopbackDebug: Boolean): Boolean {
        val parsed = parseSafeUri(uri) ?: return false
        val scheme = parsed.scheme?.lowercase() ?: return false
        val host = parsed.host?.lowercase() ?: return false
        if (!parsed.userInfo.isNullOrEmpty()) {
            return false
        }

        if (allowLoopbackDebug && scheme == "http" && host == LOOPBACK_HOST) {
            return true
        }

        return scheme == "https" && isSpotifyDomain(host)
    }

    private fun parseSafeUri(rawUri: String): URI? {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty()) {
            return null
        }
        return try {
            URI(trimmed)
        } catch (_: URISyntaxException) {
            null
        }
    }

    private fun isSpotifyDomain(host: String): Boolean =
        host == "spotify.com" || host.endsWith(".spotify.com")

    private fun isScdnDomain(host: String): Boolean =
        host == "scdn.co" || host.endsWith(".scdn.co")
}
