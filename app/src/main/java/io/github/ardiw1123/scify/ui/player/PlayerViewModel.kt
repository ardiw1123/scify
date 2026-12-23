package io.github.ardiw1123.scify.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.WebPlayerUiState
import io.github.ardiw1123.scify.platform.spotify.SpotifyBridge
import io.github.ardiw1123.scify.platform.webplayer.WebPlayerController
import kotlinx.coroutines.flow.StateFlow
import org.mozilla.geckoview.GeckoView

class PlayerViewModel(
    private val controller: WebPlayerController,
    private val spotifyBridge: SpotifyBridge,
) : ViewModel() {

    val uiState: StateFlow<WebPlayerUiState> = controller.uiState

    val isSpotifyInstalled: Boolean
        get() = spotifyBridge.isSpotifyInstalled()

    fun ensureInitialized() {
        controller.ensureInitialized()
    }

    fun attachView(view: GeckoView) {
        controller.attachView(view)
    }

    fun detachView(view: GeckoView) {
        controller.detachView(view)
    }

    fun onBrowserVisibilityChanged(visible: Boolean) {
        controller.onBrowserVisibilityChanged(visible)
    }

    fun openLoginWebView() {
        controller.openLoginWebView()
    }

    fun closeLoginWebView() {
        controller.closeLoginWebView()
    }

    fun showManualWebView() {
        controller.showManualWebView()
    }

    fun hideManualWebView() {
        controller.hideManualWebView()
    }

    fun reconnectSession() {
        controller.reconnectSession()
    }

    fun logout() {
        controller.logoutAndClearSession()
    }

    fun toggleAutoMute() {
        controller.toggleAutoMute()
    }

    fun toggleShuffle() {
        controller.toggleShuffle()
    }

    fun toggleRepeat() {
        controller.toggleRepeat()
    }

    fun incrementRepeatTarget() {
        controller.incrementRepeatTarget()
    }

    fun decrementRepeatTarget() {
        controller.decrementRepeatTarget()
    }

    fun setRepeatTarget(count: Int) {
        controller.setRepeatTarget(count)
    }

    fun resetRepeatTarget() {
        controller.resetRepeatTarget()
    }

    fun playPause() {
        controller.playPause()
    }

    fun skipPrevious() {
        controller.skipPrevious()
    }

    fun skipNext() {
        controller.skipNext()
    }

    fun openSpotify(): Boolean = spotifyBridge.openSpotify()

    fun reload() {
        controller.reload()
    }

    fun goBack(): Boolean = controller.goBack()

    companion object {
        fun factory(container: ScifyAppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return PlayerViewModel(
                        controller = container.webPlayerController,
                        spotifyBridge = container.spotifyBridge,
                    ) as T
                }
            }
    }
}
