package io.github.ardiw1123.scify.runtime

import io.github.ardiw1123.scify.data.ActivityRepository
import io.github.ardiw1123.scify.data.ScifySettings
import io.github.ardiw1123.scify.data.SettingsRepository
import io.github.ardiw1123.scify.data.toDetectionSettings
import io.github.ardiw1123.scify.domain.clock.Clock
import io.github.ardiw1123.scify.domain.detector.AdDetectorStateMachine
import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.DetectionSettings
import io.github.ardiw1123.scify.domain.model.DetectorCommand
import io.github.ardiw1123.scify.domain.model.DetectorSnapshot
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.domain.model.SignalSource
import io.github.ardiw1123.scify.platform.audio.VolumeController
import io.github.ardiw1123.scify.platform.permission.PermissionChecker
import io.github.ardiw1123.scify.platform.spotify.SpotifyBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ProtectionUiState(
    val protectionState: ProtectionState = ProtectionState.Stopped,
    val classification: PlaybackClassification = PlaybackClassification.Idle,
    val managedMuteActive: Boolean = false,
    val manualOverrideActive: Boolean = false,
    val emergencyMuted: Boolean = false,
    val currentTitle: String = "",
    val currentArtist: String = "",
    val currentAlbum: String = "",
    val currentDurationMs: Long = 0L,
    val isSpotifyPlaying: Boolean = false,
    val lastReason: AdMatchReason = AdMatchReason.PlaybackInactive,
    val permissionRevokedError: Boolean = false,
)

class ProtectionCoordinator(
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val settingsRepository: SettingsRepository,
    private val activityRepository: ActivityRepository,
    private val volumeController: VolumeController,
    private val spotifyBridge: SpotifyBridge,
    private val permissionChecker: PermissionChecker,
    private val onProtectionStateSideEffect: (ProtectionState, ProtectionUiState) -> Unit = { _, _ -> },
    private val stateMachine: AdDetectorStateMachine = AdDetectorStateMachine(),
) {
    private val stateLock = Any()
    private var debounceJob: Job? = null
    private var lastMediaSessionSignalMs: Long = Long.MIN_VALUE / 4

    private val latestSettings: StateFlow<ScifySettings> = settingsRepository.settings.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = ScifySettings(),
    )

    private val persistenceChannel = Channel<DetectorCommand>(Channel.UNLIMITED)

    private val _uiState = MutableStateFlow(ProtectionUiState())
    val uiState: StateFlow<ProtectionUiState> = _uiState.asStateFlow()

    fun currentDetectionSettings(): DetectionSettings = latestSettings.value.toDetectionSettings()

    init {
        scope.launch {
            for (command in persistenceChannel) {
                when (command) {
                    is DetectorCommand.LogDiagnostic -> {
                        activityRepository.appendDiagnostic(command.entry)
                    }
                    is DetectorCommand.RecordMutedAd -> {
                        activityRepository.recordAdMuted(
                            estimatedDurationMs = command.estimatedDurationMs,
                            timestampMs = command.timestampMs,
                        )
                    }
                    else -> Unit
                }
            }
        }
        scope.launch {
            volumeController.observeManualOverride().collect {
                onManualOverrideDetected()
            }
        }
    }

    fun activate() {
        val status = permissionChecker.checkStatus()
        if (!status.allRequiredGranted) {
            onPermissionRevoked()
            return
        }

        val currentSettings = latestSettings.value
        val updatedState = synchronized(stateLock) {
            val output = stateMachine.onProtectionStateChanged(
                newState = ProtectionState.Active,
                settings = currentSettings.toDetectionSettings(),
                timestampMs = clock.nowEpochMs(),
            )
            executeCommandsLocked(output.commands)
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = _uiState.value.emergencyMuted,
                permissionRevokedError = false,
            )
            _uiState.value = next
            next
        }

        if (currentSettings.autoLaunchSpotifyOnActivate) {
            spotifyBridge.openSpotify()
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun pause() {
        val currentSettings = latestSettings.value.toDetectionSettings()
        val updatedState = synchronized(stateLock) {
            cancelDebounceLocked()
            lastMediaSessionSignalMs = Long.MIN_VALUE / 4
            val output = stateMachine.onProtectionStateChanged(
                newState = ProtectionState.Paused,
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            val restored = executeCommandsLocked(output.commands)
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored) false else _uiState.value.emergencyMuted,
                permissionRevokedError = _uiState.value.permissionRevokedError,
            )
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun resume() {
        val status = permissionChecker.checkStatus()
        if (!status.allRequiredGranted) {
            onPermissionRevoked()
            return
        }

        val currentSettings = latestSettings.value.toDetectionSettings()
        val updatedState = synchronized(stateLock) {
            val output = stateMachine.onProtectionStateChanged(
                newState = ProtectionState.Active,
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            executeCommandsLocked(output.commands)
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = _uiState.value.emergencyMuted,
                permissionRevokedError = false,
            )
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun stop() {
        val currentSettings = latestSettings.value.toDetectionSettings()
        val updatedState = synchronized(stateLock) {
            cancelDebounceLocked()
            lastMediaSessionSignalMs = Long.MIN_VALUE / 4
            val output = stateMachine.onProtectionStateChanged(
                newState = ProtectionState.Stopped,
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            val restored = executeCommandsLocked(output.commands)
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored) false else _uiState.value.emergencyMuted,
                permissionRevokedError = false,
            )
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun toggleEmergencyMute() {
        val useBtCompat = latestSettings.value.bluetoothCompatMode
        val updatedState = synchronized(stateLock) {
            val targetMuted = !_uiState.value.emergencyMuted
            volumeController.setEmergencyMute(targetMuted, useBtCompat)
            val next = _uiState.value.copy(emergencyMuted = targetMuted)
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun onPlaybackSignal(signal: PlaybackSignal) {
        if (signal.packageName != PlaybackSignal.SPOTIFY_PACKAGE) {
            return
        }

        val currentSettings = latestSettings.value.toDetectionSettings()
        var sideEffectState: ProtectionUiState? = null

        synchronized(stateLock) {
            if (stateMachine.snapshot.protectionState != ProtectionState.Active) {
                return
            }
            if (signal.source == SignalSource.MediaSession) {
                lastMediaSessionSignalMs = signal.timestampMs
            } else if (signal.source == SignalSource.BroadcastFallback) {
                if (signal.timestampMs - lastMediaSessionSignalMs <= MEDIA_SESSION_PRIORITY_WINDOW_MS) {
                    return
                }
            }

            val isAlreadyMuted = volumeController.isCurrentlyMuted(currentSettings.bluetoothCompatMode)
            val output = stateMachine.onPlaybackSignal(
                signal = signal,
                settings = currentSettings,
                isStreamAlreadyMuted = isAlreadyMuted,
            )
            val restored = executeCommandsLocked(output.commands)
            val previous = _uiState.value
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored) false else previous.emergencyMuted,
                permissionRevokedError = previous.permissionRevokedError,
            )
            _uiState.value = next
            if (hasNotificationRelevantChange(previous, next)) {
                sideEffectState = next
            }
        }

        sideEffectState?.let { updated ->
            onProtectionStateSideEffect(updated.protectionState, updated)
        }
    }

    fun onManualOverrideDetected() {
        var sideEffectState: ProtectionUiState? = null
        synchronized(stateLock) {
            val output = stateMachine.onManualOverride(clock.nowEpochMs())
            if (output.commands.isEmpty() && output.snapshot == stateMachine.snapshot &&
                !_uiState.value.managedMuteActive
            ) {
                return
            }
            executeCommandsLocked(output.commands)
            val previous = _uiState.value
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = previous.emergencyMuted,
                permissionRevokedError = previous.permissionRevokedError,
            )
            _uiState.value = next
            if (hasNotificationRelevantChange(previous, next)) {
                sideEffectState = next
            }
        }

        sideEffectState?.let { updated ->
            onProtectionStateSideEffect(updated.protectionState, updated)
        }
    }

    fun onPermissionRevoked() {
        val currentSettings = latestSettings.value.toDetectionSettings()
        val updatedState = synchronized(stateLock) {
            cancelDebounceLocked()
            lastMediaSessionSignalMs = Long.MIN_VALUE / 4
            val output = stateMachine.onPermissionRevoked(
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            val restored = executeCommandsLocked(output.commands)
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored) false else _uiState.value.emergencyMuted,
                permissionRevokedError = true,
            )
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    fun clearPermissionRevokedError() {
        val updatedState = synchronized(stateLock) {
            val next = _uiState.value.copy(permissionRevokedError = false)
            _uiState.value = next
            next
        }
        onProtectionStateSideEffect(updatedState.protectionState, updatedState)
    }

    private fun onDebounceElapsed() {
        val currentSettings = latestSettings.value.toDetectionSettings()
        var sideEffectState: ProtectionUiState? = null

        synchronized(stateLock) {
            debounceJob = null
            val output = stateMachine.onDebounceElapsed(
                settings = currentSettings,
                timestampMs = clock.nowEpochMs(),
            )
            if (output.commands.isEmpty()) {
                return
            }
            val restored = executeCommandsLocked(output.commands)
            val previous = _uiState.value
            val next = buildUiState(
                snapshot = output.snapshot,
                emergencyMuted = if (restored) false else previous.emergencyMuted,
                permissionRevokedError = previous.permissionRevokedError,
            )
            _uiState.value = next
            if (hasNotificationRelevantChange(previous, next)) {
                sideEffectState = next
            }
        }

        sideEffectState?.let { updated ->
            onProtectionStateSideEffect(updated.protectionState, updated)
        }
    }

    private fun executeCommandsLocked(commands: List<DetectorCommand>): Boolean {
        var didRestoreAudio = false
        for (command in commands) {
            when (command) {
                is DetectorCommand.MuteAudio -> {
                    volumeController.mute(command.useBluetoothCompat)
                }
                is DetectorCommand.RestoreAudio -> {
                    volumeController.restore(command.useBluetoothCompat)
                    didRestoreAudio = true
                }
                is DetectorCommand.ScheduleDebounce -> {
                    cancelDebounceLocked()
                    debounceJob = scope.launch {
                        delay(command.delayMs)
                        if (isActive) {
                            onDebounceElapsed()
                        }
                    }
                }
                is DetectorCommand.CancelDebounce -> {
                    cancelDebounceLocked()
                }
                is DetectorCommand.LogDiagnostic,
                is DetectorCommand.RecordMutedAd,
                -> {
                    persistenceChannel.trySend(command)
                }
            }
        }
        return didRestoreAudio
    }

    private fun cancelDebounceLocked() {
        debounceJob?.cancel()
        debounceJob = null
    }

    private fun buildUiState(
        snapshot: DetectorSnapshot,
        emergencyMuted: Boolean,
        permissionRevokedError: Boolean,
    ): ProtectionUiState {
        val showPlayback = snapshot.protectionState == ProtectionState.Active
        val lastSignal = if (showPlayback) snapshot.lastSignal else null
        return ProtectionUiState(
            protectionState = snapshot.protectionState,
            classification = snapshot.classification,
            managedMuteActive = snapshot.managedMuteActive,
            manualOverrideActive = snapshot.manualOverrideActive,
            emergencyMuted = emergencyMuted,
            currentTitle = lastSignal?.title?.trim().orEmpty(),
            currentArtist = lastSignal?.artist?.trim().orEmpty(),
            currentAlbum = lastSignal?.album?.trim().orEmpty(),
            currentDurationMs = lastSignal?.durationMs?.coerceAtLeast(0L) ?: 0L,
            isSpotifyPlaying = lastSignal?.isPlaying == true,
            lastReason = snapshot.lastReason,
            permissionRevokedError = permissionRevokedError,
        )
    }

    private fun hasNotificationRelevantChange(
        previous: ProtectionUiState,
        next: ProtectionUiState,
    ): Boolean {
        return previous.protectionState != next.protectionState ||
            previous.classification != next.classification ||
            previous.managedMuteActive != next.managedMuteActive ||
            previous.manualOverrideActive != next.manualOverrideActive ||
            previous.permissionRevokedError != next.permissionRevokedError
    }

    companion object {
        const val MEDIA_SESSION_PRIORITY_WINDOW_MS = 1500L

        fun parseBroadcastDurationMs(rawLength: Any?): Long = when (rawLength) {
            is Long -> rawLength.coerceAtLeast(0L)
            is Int -> rawLength.toLong().coerceAtLeast(0L)
            is Number -> rawLength.toLong().coerceAtLeast(0L)
            is String -> rawLength.trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            else -> 0L
        }
    }
}
