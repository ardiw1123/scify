package io.github.ardiw1123.scify.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.ardiw1123.scify.data.AppLanguage
import io.github.ardiw1123.scify.data.ScifySettings
import io.github.ardiw1123.scify.data.SettingsRepository
import io.github.ardiw1123.scify.data.ThemeMode
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.CustomAdPattern
import io.github.ardiw1123.scify.domain.model.PatternMatchMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface SettingsScreenState {
    data object Loading : SettingsScreenState
    data class Ready(
        val settings: ScifySettings,
        val patterns: List<CustomAdPattern>,
    ) : SettingsScreenState
    data class Error(val message: String) : SettingsScreenState
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel() {

    private val retryTrigger = MutableStateFlow(0)

    val uiState: StateFlow<SettingsScreenState> = retryTrigger
        .flatMapLatest {
            settingsRepository.settings
                .map { settings ->
                    SettingsScreenState.Ready(
                        settings = settings,
                        patterns = settings.customAdPatterns.map { it.toDomain() },
                    ) as SettingsScreenState
                }
                .onStart { emit(SettingsScreenState.Loading) }
                .catch { throwable ->
                    emit(SettingsScreenState.Error(throwable.message.orEmpty()))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = SettingsScreenState.Loading,
        )

    fun retry() {
        retryTrigger.update { it + 1 }
    }

    fun setUnmuteDebounceMs(ms: Int) {
        viewModelScope.launch {
            settingsRepository.setUnmuteDebounceMs(ms)
        }
    }

    fun setBluetoothCompatMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBluetoothCompatMode(enabled)
        }
    }

    fun setAutoLaunchSpotify(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoLaunchSpotifyOnActivate(enabled)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun setAppLanguage(language: AppLanguage) {
        applicationScope.launch {
            settingsRepository.setAppLanguage(language)
        }
    }

    fun selectAppLanguage(language: AppLanguage, onPersisted: () -> Unit) {
        applicationScope.launch {
            settingsRepository.setAppLanguage(language)
            withContext(Dispatchers.Main.immediate) {
                onPersisted()
            }
        }
    }

    fun upsertPattern(id: String?, keyword: String, mode: PatternMatchMode) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return

        val existingEnabled = (uiState.value as? SettingsScreenState.Ready)
            ?.patterns
            ?.firstOrNull { it.id == id }
            ?.enabled
            ?: true

        val pattern = CustomAdPattern(
            id = id ?: UUID.randomUUID().toString(),
            keyword = trimmed,
            mode = mode,
            enabled = existingEnabled,
        )
        viewModelScope.launch {
            settingsRepository.upsertCustomPattern(pattern)
        }
    }

    fun togglePattern(id: String, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.toggleCustomPattern(id = id, enabled = enabled)
        }
    }

    fun deletePattern(id: String) {
        viewModelScope.launch {
            settingsRepository.deleteCustomPattern(id)
        }
    }

    companion object {
        fun factory(container: ScifyAppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SettingsViewModel(
                        settingsRepository = container.settingsRepository,
                        applicationScope = container.coordinatorScope,
                    ) as T
                }
            }
    }
}
