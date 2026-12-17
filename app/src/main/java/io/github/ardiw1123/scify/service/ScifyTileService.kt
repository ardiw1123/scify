package io.github.ardiw1123.scify.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.ardiw1123.scify.MainActivity
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.domain.model.ProtectionState

class ScifyTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val action = Runnable { handleTileClick() }
        if (isLocked) {
            unlockAndRun(action)
        } else {
            action.run()
        }
    }

    private fun handleTileClick() {
        val container = ScifyApplication.from(this).container
        val permissions = container.permissionChecker.checkStatus()
        if (!permissions.allRequiredGranted) {
            openMainActivityAndCollapse()
            return
        }

        val coordinator = container.protectionCoordinator
        if (coordinator.uiState.value.protectionState == ProtectionState.Active) {
            coordinator.stop()
        } else {
            coordinator.activate()
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val container = ScifyApplication.from(this).container
        val permissions = container.permissionChecker.checkStatus()
        val protectionState = container.protectionCoordinator.uiState.value.protectionState

        tile.label = getString(R.string.tile_label)
        if (!permissions.allRequiredGranted) {
            tile.state = Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = getString(R.string.tile_subtitle_permission_needed)
            }
        } else {
            tile.state = if (protectionState == ProtectionState.Active) {
                Tile.STATE_ACTIVE
            } else {
                Tile.STATE_INACTIVE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = when (protectionState) {
                    ProtectionState.Active -> getString(R.string.tile_subtitle_active)
                    ProtectionState.Paused -> getString(R.string.tile_subtitle_paused)
                    ProtectionState.Stopped -> getString(R.string.tile_subtitle_stopped)
                }
            }
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openMainActivityAndCollapse() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                REQUEST_CODE_OPEN_APP,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val REQUEST_CODE_OPEN_APP = 201

        fun requestSync(context: Context) {
            runCatching {
                requestListeningState(
                    context,
                    ComponentName(context, ScifyTileService::class.java),
                )
            }
        }
    }
}
