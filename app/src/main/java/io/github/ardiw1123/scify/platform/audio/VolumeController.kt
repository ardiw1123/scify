package io.github.ardiw1123.scify.platform.audio

import kotlinx.coroutines.flow.Flow

interface VolumeController {
    fun mute(useBluetoothCompat: Boolean)
    fun restore(useBluetoothCompat: Boolean)
    fun isCurrentlyMuted(useBluetoothCompat: Boolean = false): Boolean
    fun isMediaAudioActive(): Boolean = true
    fun observeManualOverride(): Flow<Unit>
    fun setEmergencyMute(muted: Boolean, useBluetoothCompat: Boolean)
}
