package io.github.ardiw1123.scify.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import io.github.ardiw1123.scify.domain.model.CustomAdPattern
import io.github.ardiw1123.scify.domain.model.DetectionSettings
import io.github.ardiw1123.scify.domain.model.TrackRepeatSnapshot
import kotlinx.coroutines.flow.Flow

class SettingsRepository(
    private val dataStore: DataStore<ScifySettings>,
) {
    val settings: Flow<ScifySettings> = dataStore.data

    suspend fun setUnmuteDebounceMs(ms: Int) {
        val clamped = ms.coerceIn(
            DetectionSettings.MIN_UNMUTE_DEBOUNCE_MS,
            DetectionSettings.MAX_UNMUTE_DEBOUNCE_MS,
        )
        dataStore.updateData { current ->
            current.copy(unmuteDebounceMs = clamped)
        }
    }

    suspend fun setBluetoothCompatMode(enabled: Boolean) {
        dataStore.updateData { current ->
            current.copy(bluetoothCompatMode = enabled)
        }
    }

    suspend fun setAutoLaunchSpotifyOnActivate(enabled: Boolean) {
        dataStore.updateData { current ->
            current.copy(autoLaunchSpotifyOnActivate = enabled)
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.updateData { current ->
            current.copy(onboardingCompleted = completed)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.updateData { current ->
            current.copy(themeMode = mode)
        }
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        dataStore.updateData { current ->
            current.copy(appLanguage = language)
        }
    }

    suspend fun upsertCustomPattern(pattern: CustomAdPattern) {
        val trimmedKeyword = pattern.keyword.trim()
        if (trimmedKeyword.isEmpty()) return

        val dto = CustomAdPatternDto.fromDomain(pattern.copy(keyword = trimmedKeyword))
        dataStore.updateData { current ->
            val exists = current.customAdPatterns.any { it.id == dto.id }
            val updated = if (exists) {
                current.customAdPatterns.map { existing ->
                    if (existing.id == dto.id) dto else existing
                }
            } else {
                current.customAdPatterns + dto
            }
            current.copy(customAdPatterns = updated)
        }
    }

    suspend fun toggleCustomPattern(id: String, enabled: Boolean) {
        dataStore.updateData { current ->
            current.copy(
                customAdPatterns = current.customAdPatterns.map { pattern ->
                    if (pattern.id == id) pattern.copy(enabled = enabled) else pattern
                },
            )
        }
    }

    suspend fun deleteCustomPattern(id: String) {
        dataStore.updateData { current ->
            current.copy(
                customAdPatterns = current.customAdPatterns.filterNot { it.id == id },
            )
        }
    }

    suspend fun setDefaultRepeatCount(count: Int) {
        val clamped = count.coerceIn(
            TrackRepeatSnapshot.MIN_REPEAT_COUNT,
            TrackRepeatSnapshot.MAX_REPEAT_COUNT,
        )
        dataStore.updateData { current ->
            current.copy(defaultRepeatCount = clamped)
        }
    }

    suspend fun setWebPlayerAutoMuteEnabled(enabled: Boolean) {
        dataStore.updateData { current ->
            current.copy(webPlayerAutoMuteEnabled = enabled)
        }
    }

    companion object {
        private const val SETTINGS_FILE_NAME = "scify_settings.json"

        fun create(context: Context): SettingsRepository {
            val dataStore = DataStoreFactory.create(
                serializer = SettingsSerializer,
                corruptionHandler = ReplaceFileCorruptionHandler { ScifySettings() },
                produceFile = { context.dataStoreFile(SETTINGS_FILE_NAME) },
            )
            return SettingsRepository(dataStore)
        }
    }
}
