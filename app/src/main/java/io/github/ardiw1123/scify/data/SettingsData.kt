package io.github.ardiw1123.scify.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import io.github.ardiw1123.scify.domain.model.CustomAdPattern
import io.github.ardiw1123.scify.domain.model.DetectionSettings
import io.github.ardiw1123.scify.domain.model.PatternMatchMode
import io.github.ardiw1123.scify.domain.model.TrackRepeatSnapshot
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

@Serializable
enum class ThemeMode {
    Dark,
    Light,
    System,
}

@Serializable
enum class AppLanguage(val tag: String) {
    System(""),
    Indonesian("id"),
    English("en"),
}

@Serializable
data class CustomAdPatternDto(
    val id: String,
    val keyword: String,
    val mode: String,
    val enabled: Boolean = true,
) {
    fun toDomain(): CustomAdPattern = CustomAdPattern(
        id = id,
        keyword = keyword,
        mode = runCatching { enumValueOf<PatternMatchMode>(mode) }
            .getOrDefault(PatternMatchMode.Contains),
        enabled = enabled,
    )

    companion object {
        fun fromDomain(pattern: CustomAdPattern): CustomAdPatternDto = CustomAdPatternDto(
            id = pattern.id,
            keyword = pattern.keyword,
            mode = pattern.mode.name,
            enabled = pattern.enabled,
        )
    }
}

@Serializable
data class ScifySettings(
    val unmuteDebounceMs: Int = DetectionSettings.DEFAULT_UNMUTE_DEBOUNCE_MS,
    val bluetoothCompatMode: Boolean = false,
    val autoLaunchSpotifyOnActivate: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.Dark,
    val appLanguage: AppLanguage = AppLanguage.System,
    val customAdPatterns: List<CustomAdPatternDto> = emptyList(),
    val defaultRepeatCount: Int = TrackRepeatSnapshot.DEFAULT_REPEAT_COUNT,
    val webPlayerAutoMuteEnabled: Boolean = false,
)

fun ScifySettings.toDetectionSettings(): DetectionSettings = DetectionSettings(
    unmuteDebounceMs = unmuteDebounceMs.coerceIn(
        DetectionSettings.MIN_UNMUTE_DEBOUNCE_MS,
        DetectionSettings.MAX_UNMUTE_DEBOUNCE_MS,
    ),
    bluetoothCompatMode = bluetoothCompatMode,
    autoLaunchSpotifyOnActivate = autoLaunchSpotifyOnActivate,
    customAdPatterns = customAdPatterns.map { it.toDomain() },
)

object SettingsSerializer : Serializer<ScifySettings> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val defaultValue: ScifySettings = ScifySettings()

    override suspend fun readFrom(input: InputStream): ScifySettings {
        val raw = input.readBytes().decodeToString()
        return try {
            json.decodeFromString(ScifySettings.serializer(), raw)
        } catch (exception: SerializationException) {
            throw CorruptionException("Cannot read ScifySettings.", exception)
        }
    }

    override suspend fun writeTo(t: ScifySettings, output: OutputStream) {
        val encoded = json.encodeToString(ScifySettings.serializer(), t)
        output.write(encoded.encodeToByteArray())
    }
}
