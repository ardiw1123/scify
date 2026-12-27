package io.github.ardiw1123.scify.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.ardiw1123.scify.BuildConfig
import io.github.ardiw1123.scify.data.AppLanguage
import io.github.ardiw1123.scify.data.ScifySettings
import io.github.ardiw1123.scify.data.SettingsRepository
import io.github.ardiw1123.scify.data.ThemeMode
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.CustomAdPattern
import io.github.ardiw1123.scify.domain.model.PatternMatchMode
import io.github.ardiw1123.scify.platform.update.AppUpdateChecker
import io.github.ardiw1123.scify.platform.update.RemoteReleaseInfo
import io.github.ardiw1123.scify.platform.update.UpdateCheckResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateUiState
    data class UpdateAvailable(val currentVersion: String, val release: RemoteReleaseInfo) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val updateChecker: AppUpdateChecker = AppUpdateChecker(),
) : ViewModel() {

    private val retryTrigger = MutableStateFlow(0)
    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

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

    fun checkForUpdate(currentVersion: String = BuildConfig.VERSION_NAME) {
        if (_updateState.value is UpdateUiState.Checking) {
            return
        }
        _updateState.value = UpdateUiState.Checking
        viewModelScope.launch {
            _updateState.value = when (val result = updateChecker.checkForUpdate(currentVersion)) {
                is UpdateCheckResult.UpdateAvailable -> UpdateUiState.UpdateAvailable(
                    currentVersion = result.currentVersion,
                    release = result.release,
                )
                is UpdateCheckResult.UpToDate -> UpdateUiState.UpToDate(
                    currentVersion = result.currentVersion,
                    latestVersion = result.latestVersion,
                )
                is UpdateCheckResult.Error -> UpdateUiState.Error(result.message)
            }
        }
    }

    fun dismissUpdateDialog() {
        if (_updateState.value is UpdateUiState.UpdateAvailable) {
            _updateState.value = UpdateUiState.Idle
        }
    }

    fun reportUpdateError(message: String) {
        _updateState.value = UpdateUiState.Error(message)
    }

    companion object {
        fun factory(container: ScifyAppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SettingsViewModel(
                        settingsRepository = container.settingsRepository,
                        applicationScope = container.coordinatorScope,
                        updateChecker = container.appUpdateChecker,
                    ) as T
                }
            }
    }
}
