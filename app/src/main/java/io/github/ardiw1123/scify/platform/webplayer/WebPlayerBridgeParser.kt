package io.github.ardiw1123.scify.platform.webplayer

import io.github.ardiw1123.scify.domain.model.WebPlaybackSnapshot
import io.github.ardiw1123.scify.domain.model.WebRepeatMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object WebPlayerBridgeParser {

    private const val SNAPSHOT_TYPE = "snapshot"

    private val json = Json {
        ignoreUnknownKeys = true
    }

    @Serializable
    private data class WebSnapshotDto(
        val type: String? = null,
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val durationMs: Long = 0L,
        val positionMs: Long = 0L,
        val isPlaying: Boolean = false,
        val isAd: Boolean = false,
        val shuffleEnabled: Boolean = false,
        val repeatMode: String = "off",
        val controlsAvailable: Boolean = false,
        val shuffleControlAvailable: Boolean = false,
        val repeatControlAvailable: Boolean = false,
        val isLoggedIn: Boolean = false,
        val isRemoteConnectPlayback: Boolean = false,
    )

    fun parseSnapshotJson(rawJson: String): WebPlaybackSnapshot? {
        if (rawJson.isBlank()) {
            return null
        }

        val dto = try {
            json.decodeFromString(WebSnapshotDto.serializer(), rawJson)
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }

        if (dto.type != SNAPSHOT_TYPE) {
            return null
        }

        return WebPlaybackSnapshot(
            title = dto.title,
            artist = dto.artist,
            album = dto.album,
            durationMs = dto.durationMs.coerceAtLeast(0L),
            positionMs = dto.positionMs.coerceAtLeast(0L),
            isPlaying = dto.isPlaying,
            isAd = dto.isAd,
            shuffleEnabled = dto.shuffleEnabled,
            repeatMode = mapRepeatMode(dto.repeatMode),
            controlsAvailable = dto.controlsAvailable,
            shuffleControlAvailable = dto.shuffleControlAvailable,
            repeatControlAvailable = dto.repeatControlAvailable,
            isLoggedIn = dto.isLoggedIn,
            isRemoteConnectPlayback = dto.isRemoteConnectPlayback,
        )
    }

    fun encodeCommandJson(
        type: String,
        value: String? = null,
        enabled: Boolean? = null,
        positionMs: Long? = null,
    ): String = buildJsonObject {
        put("type", type)
        if (value != null) {
            put("value", value)
        }
        if (enabled != null) {
            put("enabled", enabled)
        }
        if (positionMs != null) {
            put("positionMs", positionMs)
        }
    }.toString()

    private fun mapRepeatMode(rawMode: String): WebRepeatMode = when (rawMode.trim().lowercase()) {
        "track" -> WebRepeatMode.Track
        "context" -> WebRepeatMode.Context
        else -> WebRepeatMode.Off
    }
}
