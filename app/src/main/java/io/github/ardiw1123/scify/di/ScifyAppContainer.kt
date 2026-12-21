package io.github.ardiw1123.scify.di

import android.content.Context
import io.github.ardiw1123.scify.data.ActivityRepository
import io.github.ardiw1123.scify.data.SettingsRepository
import io.github.ardiw1123.scify.domain.clock.Clock
import io.github.ardiw1123.scify.domain.clock.SystemClock
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.platform.audio.AndroidAudioVolumeController
import io.github.ardiw1123.scify.platform.audio.VolumeController
import io.github.ardiw1123.scify.platform.oem.OemBatteryIntents
import io.github.ardiw1123.scify.platform.permission.AndroidPermissionChecker
import io.github.ardiw1123.scify.platform.permission.PermissionChecker
import io.github.ardiw1123.scify.platform.spotify.SpotifySessionBridge
import io.github.ardiw1123.scify.platform.update.AppUpdateChecker
import io.github.ardiw1123.scify.platform.webplayer.WebPlayerController
import io.github.ardiw1123.scify.runtime.ProtectionCoordinator
import io.github.ardiw1123.scify.service.ScifyForegroundService
import io.github.ardiw1123.scify.service.ScifyTileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

open class ScifyAppContainer(
    val appContext: Context,
    val clock: Clock = SystemClock(),
    val settingsRepository: SettingsRepository = SettingsRepository.create(appContext),
    val activityRepository: ActivityRepository = ActivityRepository.create(appContext, clock),
    val permissionChecker: PermissionChecker = AndroidPermissionChecker(appContext),
    val oemBatteryIntents: OemBatteryIntents = OemBatteryIntents(appContext),
    val volumeController: VolumeController = AndroidAudioVolumeController(appContext, clock),
    val spotifyBridge: SpotifySessionBridge = SpotifySessionBridge(appContext),
    val appUpdateChecker: AppUpdateChecker = AppUpdateChecker(),
    val coordinatorScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    open val protectionCoordinator: ProtectionCoordinator by lazy {
        ProtectionCoordinator(
            scope = coordinatorScope,
            clock = clock,
            settingsRepository = settingsRepository,
            activityRepository = activityRepository,
            volumeController = volumeController,
            spotifyBridge = spotifyBridge,
            permissionChecker = permissionChecker,
            onProtectionStateSideEffect = { protectionState, _ ->
                if (protectionState == ProtectionState.Stopped) {
                    ScifyForegroundService.stopService(appContext)
                } else {
                    ScifyForegroundService.startOrSync(appContext)
                }
                ScifyTileService.requestSync(appContext)
            },
        )
    }

    open val webPlayerController: WebPlayerController by lazy {
        WebPlayerController(
            appContext = appContext,
            scope = coordinatorScope,
            clock = clock,
            settingsRepository = settingsRepository,
            protectionCoordinator = protectionCoordinator,
            permissionChecker = permissionChecker,
        )
    }
}
