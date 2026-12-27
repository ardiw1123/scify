package io.github.ardiw1123.scify.platform.webplayer

import io.github.ardiw1123.scify.domain.model.WebPlaybackSnapshot
import io.github.ardiw1123.scify.domain.model.WebRepeatMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPlayerBridgeParserTest {

    @Test
    fun parsesValidTrackSnapshot() {
        val raw = """
            {
              "type": "snapshot",
              "title": "Nights",
              "artist": "Frank Ocean",
              "album": "Blonde",
              "durationMs": 307000,
              "positionMs": 42500,
              "isPlaying": true,
              "isAd": false,
              "shuffleEnabled": true,
              "repeatMode": "track",
              "controlsAvailable": true,
              "repeatControlAvailable": true,
              "extraIgnoredField": "ignored"
            }
        """.trimIndent()

        val parsed = WebPlayerBridgeParser.parseSnapshotJson(raw)

        assertEquals(
            WebPlaybackSnapshot(
                title = "Nights",
                artist = "Frank Ocean",
                album = "Blonde",
                durationMs = 307_000L,
                positionMs = 42_500L,
                isPlaying = true,
                isAd = false,
                shuffleEnabled = true,
                repeatMode = WebRepeatMode.Track,
                controlsAvailable = true,
                repeatControlAvailable = true,
            ),
            parsed,
        )
    }

    @Test
    fun parsesAdSnapshotWithoutCrashing() {
        val raw = """
            {
              "type": "snapshot",
              "title": "Advertisement",
              "artist": "Spotify",
              "durationMs": 30000,
              "positionMs": 5000,
              "isPlaying": true,
              "isAd": true,
              "shuffleEnabled": false,
              "repeatMode": "context",
              "controlsAvailable": true,
              "repeatControlAvailable": false
            }
        """.trimIndent()

        val parsed = WebPlayerBridgeParser.parseSnapshotJson(raw)

        assertNotNull(parsed)
        assertTrue(parsed!!.isAd)
        assertTrue(parsed.isPlaying)
        assertEquals("Advertisement", parsed.title)
        assertEquals("Spotify", parsed.artist)
        assertEquals("", parsed.album)
        assertEquals(WebRepeatMode.Context, parsed.repeatMode)
        assertTrue(parsed.controlsAvailable)
        assertFalse(parsed.repeatControlAvailable)
    }

    @Test
    fun returnsNullOnMalformedJsonOrNonSnapshotType() {
        assertNull(WebPlayerBridgeParser.parseSnapshotJson(""))
        assertNull(WebPlayerBridgeParser.parseSnapshotJson("   "))
        assertNull(WebPlayerBridgeParser.parseSnapshotJson("{malformed"))
        assertNull(WebPlayerBridgeParser.parseSnapshotJson("[]"))
        assertNull(WebPlayerBridgeParser.parseSnapshotJson("""{"title":"No Type"}"""))
        assertNull(
            WebPlayerBridgeParser.parseSnapshotJson(
                """{"type":"pong","title":"Song","isPlaying":true}""",
            ),
        )
    }

    @Test
    fun mapsUnknownRepeatStringToOff() {
        val rawUnknown = """
            {
              "type": "snapshot",
              "title": "Track A",
              "repeatMode": "unexpected_value"
            }
        """.trimIndent()
        val parsedUnknown = WebPlayerBridgeParser.parseSnapshotJson(rawUnknown)

        assertNotNull(parsedUnknown)
        assertEquals(WebRepeatMode.Off, parsedUnknown!!.repeatMode)

        val rawContext = """{"type":"snapshot","repeatMode":"CONTEXT"}"""
        assertEquals(
            WebRepeatMode.Context,
            WebPlayerBridgeParser.parseSnapshotJson(rawContext)?.repeatMode,
        )
    }

    @Test
    fun encodesSetShuffleSetRepeatAndTransportCommands() {
        val shuffleJson = Json.parseToJsonElement(
            WebPlayerBridgeParser.encodeCommandJson(type = "setShuffle", enabled = true),
        ).jsonObject
        assertEquals("setShuffle", shuffleJson["type"]?.jsonPrimitive?.content)
        assertEquals(true, shuffleJson["enabled"]?.jsonPrimitive?.boolean)
        assertNull(shuffleJson["value"])
        assertNull(shuffleJson["positionMs"])

        val repeatJson = Json.parseToJsonElement(
            WebPlayerBridgeParser.encodeCommandJson(type = "setRepeat", value = "track"),
        ).jsonObject
        assertEquals("setRepeat", repeatJson["type"]?.jsonPrimitive?.content)
        assertEquals("track", repeatJson["value"]?.jsonPrimitive?.content)
        assertNull(repeatJson["enabled"])

        val playPauseJson = Json.parseToJsonElement(
            WebPlayerBridgeParser.encodeCommandJson(type = "playPause"),
        ).jsonObject
        assertEquals("playPause", playPauseJson["type"]?.jsonPrimitive?.content)

        val nextJson = Json.parseToJsonElement(
            WebPlayerBridgeParser.encodeCommandJson(type = "next"),
        ).jsonObject
        assertEquals("next", nextJson["type"]?.jsonPrimitive?.content)

        val previousJson = Json.parseToJsonElement(
            WebPlayerBridgeParser.encodeCommandJson(type = "previous"),
        ).jsonObject
        assertEquals("previous", previousJson["type"]?.jsonPrimitive?.content)

        val restartJson = Json.parseToJsonElement(
            WebPlayerBridgeParser.encodeCommandJson(type = "restartTrack", positionMs = 0L),
        ).jsonObject
        assertEquals("restartTrack", restartJson["type"]?.jsonPrimitive?.content)
        assertEquals(0L, restartJson["positionMs"]?.jsonPrimitive?.long)
    }

    @Test
    fun parsesIsLoggedInTrueEvenWithoutPlaybackControls() {
        val raw = """
            {
              "type": "snapshot",
              "isLoggedIn": true,
              "controlsAvailable": false
            }
        """.trimIndent()

        val parsed = WebPlayerBridgeParser.parseSnapshotJson(raw)

        assertNotNull(parsed)
        assertTrue(parsed!!.isLoggedIn)
        assertFalse(parsed.controlsAvailable)
    }

    @Test
    fun defaultsIsLoggedInToFalseWhenFieldOmitted() {
        val raw = """
            {
              "type": "snapshot",
              "title": "Track A",
              "controlsAvailable": true
            }
        """.trimIndent()

        val parsed = WebPlayerBridgeParser.parseSnapshotJson(raw)

        assertNotNull(parsed)
        assertFalse(parsed!!.isLoggedIn)
        assertTrue(parsed.controlsAvailable)
        assertFalse(parsed.shuffleControlAvailable)
        assertFalse(parsed.isRemoteConnectPlayback)
    }

    @Test
    fun parsesShuffleControlAvailabilityAndRemoteConnectPlayback() {
        val raw = """
            {
              "type": "snapshot",
              "controlsAvailable": true,
              "shuffleControlAvailable": true,
              "repeatControlAvailable": true,
              "isRemoteConnectPlayback": true
            }
        """.trimIndent()

        val parsed = WebPlayerBridgeParser.parseSnapshotJson(raw)

        assertNotNull(parsed)
        assertTrue(parsed!!.controlsAvailable)
        assertTrue(parsed.shuffleControlAvailable)
        assertTrue(parsed.repeatControlAvailable)
        assertTrue(parsed.isRemoteConnectPlayback)
    }

    @Test
    fun sanitizesOversizedMetadataAndClampsDurations() {
        val longTitle = "A".repeat(400)
        val raw = """
            {
              "type": "snapshot",
              "title": "$longTitle\nInjected",
              "artist": "Artist\r\u0000Name",
              "album": "Album\nLine",
              "durationMs": 999999999999,
              "positionMs": -50
            }
        """.trimIndent()
        val parsed = WebPlayerBridgeParser.parseSnapshotJson(raw)
        assertNotNull(parsed)
        assertEquals(WebPlayerBridgeParser.MAX_METADATA_LENGTH, parsed!!.title.length)
        assertFalse(parsed.artist.contains('\r'))
        assertFalse(parsed.artist.contains('\u0000'))
        assertFalse(parsed.album.contains('\n'))
        assertEquals(WebPlayerBridgeParser.MAX_TRACK_DURATION_MS, parsed.durationMs)
        assertEquals(0L, parsed.positionMs)
    }
}
