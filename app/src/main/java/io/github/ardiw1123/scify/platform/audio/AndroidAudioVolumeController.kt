package io.github.ardiw1123.scify.platform.audio

import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import io.github.ardiw1123.scify.domain.clock.Clock
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

class AndroidAudioVolumeController(
    private val context: Context,
    private val clock: Clock,
) : VolumeController {

    private val audioManager: AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val lock = Any()
    private var savedBluetoothVolume: Int? = null
    private var lastSelfActionTimestampMs: Long = Long.MIN_VALUE / 4
    private var lastObservedVolume: Int = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    private var lastObservedMuted: Boolean = audioManager.isStreamMute(AudioManager.STREAM_MUSIC)

    private val audioInfoOverrides = MutableSharedFlow<Unit>(extraBufferCapacity = 16)

    override fun mute(useBluetoothCompat: Boolean) {
        synchronized(lock) {
            lastSelfActionTimestampMs = clock.nowEpochMs()
            var adjustedStandardMute = false
            if (useBluetoothCompat) {
                val currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (currentVolume > 0 && savedBluetoothVolume == null) {
                    savedBluetoothVolume = currentVolume
                }
                setStreamVolumeSafe(0)
            } else {
                adjustedStandardMute = adjustStreamVolumeSafe(AudioManager.ADJUST_MUTE)
            }
            lastObservedVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            lastObservedMuted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC) || adjustedStandardMute
        }
    }

    override fun restore(useBluetoothCompat: Boolean) {
        synchronized(lock) {
            lastSelfActionTimestampMs = clock.nowEpochMs()
            val levelToRestore = savedBluetoothVolume
            savedBluetoothVolume = null
            if (levelToRestore != null && levelToRestore > 0) {
                val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                setStreamVolumeSafe(levelToRestore.coerceAtMost(maxVolume))
                if (audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) {
                    adjustStreamVolumeSafe(AudioManager.ADJUST_UNMUTE)
                }
            } else if (useBluetoothCompat) {
                if (audioManager.isStreamMute(AudioManager.STREAM_MUSIC)) {
                    adjustStreamVolumeSafe(AudioManager.ADJUST_UNMUTE)
                }
            } else {
                adjustStreamVolumeSafe(AudioManager.ADJUST_UNMUTE)
            }
            lastObservedVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            lastObservedMuted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        }
    }

    override fun isCurrentlyMuted(useBluetoothCompat: Boolean): Boolean {
        return audioManager.isStreamMute(AudioManager.STREAM_MUSIC) ||
            (useBluetoothCompat && audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0)
    }

    override fun setEmergencyMute(muted: Boolean, useBluetoothCompat: Boolean) {
        if (muted) {
            mute(useBluetoothCompat)
        } else {
            restore(useBluetoothCompat)
        }
    }

    fun notifyAudioInfoChanged(@Suppress("UNUSED_PARAMETER") currentVolume: Int) {
        val localVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val isNowMuted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        handleObservedVolumeChange(localVolume, isNowMuted)
    }

    private fun setStreamVolumeSafe(volume: Int): Boolean = try {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
        true
    } catch (_: SecurityException) {
        false
    }

    private fun adjustStreamVolumeSafe(direction: Int): Boolean = try {
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        true
    } catch (_: SecurityException) {
        false
    }

    override fun observeManualOverride(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                val currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                val isNowMuted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
                handleObservedVolumeChange(currentVolume, isNowMuted)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.System.CONTENT_URI,
            true,
            observer,
        )
        val relayJob = launch {
            audioInfoOverrides.collect {
                trySend(Unit)
            }
        }
        awaitClose {
            relayJob.cancel()
            context.contentResolver.unregisterContentObserver(observer)
        }
    }

    private fun handleObservedVolumeChange(newVolume: Int, isNowMuted: Boolean) {
        val shouldEmit = synchronized(lock) {
            val previousVolume = lastObservedVolume
            val wasMuted = lastObservedMuted
            lastObservedVolume = newVolume
            lastObservedMuted = isNowMuted
            shouldTriggerManualOverride(
                nowMs = clock.nowEpochMs(),
                lastSelfActionMs = lastSelfActionTimestampMs,
                newVolume = newVolume,
                previousVolume = previousVolume,
                guardWindowMs = SELF_ACTION_GUARD_MS,
                wasMuted = wasMuted,
                isNowMuted = isNowMuted,
            )
        }
        if (shouldEmit) {
            audioInfoOverrides.tryEmit(Unit)
        }
    }

    companion object {
        const val SELF_ACTION_GUARD_MS = 350L

        fun shouldTriggerManualOverride(
            nowMs: Long,
            lastSelfActionMs: Long,
            newVolume: Int,
            previousVolume: Int,
            guardWindowMs: Long = SELF_ACTION_GUARD_MS,
            wasMuted: Boolean = false,
            isNowMuted: Boolean = false,
        ): Boolean {
            if (nowMs - lastSelfActionMs <= guardWindowMs) {
                return false
            }
            return newVolume > previousVolume || (wasMuted && !isNowMuted)
        }
    }
}
