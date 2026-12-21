package io.github.ardiw1123.scify.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.ardiw1123.scify.data.ActivityRepository
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.MuteStatistics
import io.github.ardiw1123.scify.platform.spotify.SpotifyBridge
import io.github.ardiw1123.scify.runtime.ProtectionCoordinator
import io.github.ardiw1123.scify.runtime.ProtectionUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

sealed interface HomeScreenState {
    data object Loading : HomeScreenState
    data class Ready(
        val protection: ProtectionUiState,
        val stats: MuteStatistics,
        val spotifyInstalled: Boolean,
        val webPlayerAutoMuteActive: Boolean = false,
    ) : HomeScreenState
    data class Error(val message: String) : HomeScreenState
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val coordinator: ProtectionCoordinator,
    private val activityRepository: ActivityRepository,
    private val spotifyBridge: SpotifyBridge,
) : ViewModel() {

    private val retryTrigger = MutableStateFlow(0)

    val uiState: StateFlow<HomeScreenState> = retryTrigger
        .flatMapLatest {
            combine(
                coordinator.uiState,
                coordinator.webPlayerProtectionState,
                activityRepository.statistics,
            ) { protection, webProtection, stats ->
                HomeScreenState.Ready(
                    protection = protection,
                    stats = stats,
                    spotifyInstalled = spotifyBridge.isSpotifyInstalled(),
                    webPlayerAutoMuteActive = webProtection.autoMuteEnabled,
                ) as HomeScreenState
            }
                .onStart { emit(HomeScreenState.Loading) }
                .catch { throwable ->
                    emit(HomeScreenState.Error(throwable.message.orEmpty()))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = HomeScreenState.Loading,
        )

    fun retry() {
        retryTrigger.update { it + 1 }
    }

    fun activate() {
        coordinator.activate()
    }

    fun pause() {
        coordinator.pause()
    }

    fun resume() {
        coordinator.resume()
    }

    fun stop() {
        coordinator.stop()
    }

    fun toggleEmergencyMute() {
        coordinator.toggleEmergencyMute()
    }

    fun skipPrevious() {
        spotifyBridge.skipToPrevious()
    }

    fun togglePlayPause() {
        spotifyBridge.togglePlayPause()
    }

    fun skipNext() {
        spotifyBridge.skipToNext()
    }

    fun openSpotify(): Boolean = spotifyBridge.openSpotify()

    fun clearPermissionError() {
        coordinator.clearPermissionRevokedError()
    }

    companion object {
        fun factory(container: ScifyAppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return HomeViewModel(
                        coordinator = container.protectionCoordinator,
                        activityRepository = container.activityRepository,
                        spotifyBridge = container.spotifyBridge,
                    ) as T
                }
            }
    }
}
