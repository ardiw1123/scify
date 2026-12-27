package io.github.ardiw1123.scify.runtime

import android.content.Intent
import androidx.datastore.core.DataStore
import io.github.ardiw1123.scify.data.ActivityRepository
import io.github.ardiw1123.scify.data.PersistedActivityData
import io.github.ardiw1123.scify.data.ScifySettings
import io.github.ardiw1123.scify.data.SettingsRepository
import io.github.ardiw1123.scify.domain.clock.Clock
import io.github.ardiw1123.scify.domain.detector.AdDetectorStateMachine
import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.DiagnosticAction
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.domain.model.SignalSource
import io.github.ardiw1123.scify.platform.audio.AndroidAudioVolumeController
import io.github.ardiw1123.scify.platform.audio.VolumeController
import io.github.ardiw1123.scify.platform.permission.PermissionChecker
import io.github.ardiw1123.scify.platform.permission.PermissionStatus
import io.github.ardiw1123.scify.platform.spotify.SpotifyBridge
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class ProtectionCoordinatorTest {

    private class FakeClock(var nowMs: Long = 100_000L) : Clock {
        override fun nowEpochMs(): Long = nowMs
    }

    private class InMemoryDataStore<T>(initialValue: T) : DataStore<T> {
        private val state = MutableStateFlow(initialValue)
        private val mutex = Mutex()

        override val data: Flow<T> = state

        override suspend fun updateData(transform: suspend (t: T) -> T): T = mutex.withLock {
            val next = transform(state.value)
            state.value = next
            next
        }
    }

    private class FakeVolumeController : VolumeController {
        var muted: Boolean = false
        var mediaAudioActive: Boolean = true
        var muteCalls: Int = 0
        var restoreCalls: Int = 0
        var lastMuteCompatFlag: Boolean? = null
        var lastRestoreCompatFlag: Boolean? = null
        var emergencyMuteCalls: Int = 0

        private val overrideFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

        override fun mute(useBluetoothCompat: Boolean) {
            muteCalls++
            lastMuteCompatFlag = useBluetoothCompat
            muted = true
        }

        override fun restore(useBluetoothCompat: Boolean) {
            restoreCalls++
            lastRestoreCompatFlag = useBluetoothCompat
            muted = false
        }

        override fun isCurrentlyMuted(useBluetoothCompat: Boolean): Boolean = muted

        override fun isMediaAudioActive(): Boolean = mediaAudioActive

        override fun observeManualOverride(): Flow<Unit> = overrideFlow

        override fun setEmergencyMute(muted: Boolean, useBluetoothCompat: Boolean) {
            emergencyMuteCalls++
            this.muted = muted
        }

        fun emitManualOverride() {
            muted = false
            overrideFlow.tryEmit(Unit)
        }
    }

    private class FakeSpotifyBridge : SpotifyBridge {
        var installed: Boolean = true
        var openSpotifyCalls: Int = 0

        override fun isSpotifyInstalled(): Boolean = installed

        override fun openSpotify(): Boolean {
            openSpotifyCalls++
            return installed
        }

        override fun skipToPrevious() = Unit

        override fun togglePlayPause() = Unit

        override fun skipToNext() = Unit
    }

    private class FakePermissionChecker(
        var postNotificationsGranted: Boolean = true,
        var batteryOptimizationIgnored: Boolean = true,
    ) : PermissionChecker {
        override fun checkStatus(): PermissionStatus = PermissionStatus(
            postNotificationsGranted = postNotificationsGranted,
            batteryOptimizationIgnored = batteryOptimizationIgnored,
        )

        override fun createAppNotificationSettingsIntent(): Intent =
            error("Not used in JVM unit tests")

        override fun createBatteryOptimizationIntent(): Intent =
            error("Not used in JVM unit tests")
    }

    private class TestHarness(scope: TestScope) {
        val clock = FakeClock(nowMs = 1_700_000_000_000L)
        val settingsRepository = SettingsRepository(InMemoryDataStore(ScifySettings()))
        val activityRepository = ActivityRepository(
            dataStore = InMemoryDataStore(PersistedActivityData()),
            clock = clock,
            zoneId = ZoneOffset.UTC,
        )
        val volumeController = FakeVolumeController()
        val spotifyBridge = FakeSpotifyBridge()
        val permissionChecker = FakePermissionChecker()
        val sideEffectStates = mutableListOf<ProtectionState>()

        private var diagSeq = 0
        val coordinator = ProtectionCoordinator(
            scope = scope.backgroundScope,
            clock = clock,
            settingsRepository = settingsRepository,
            activityRepository = activityRepository,
            volumeController = volumeController,
            spotifyBridge = spotifyBridge,
            permissionChecker = permissionChecker,
            onProtectionStateSideEffect = { state, _ -> sideEffectStates += state },
            stateMachine = AdDetectorStateMachine(idGenerator = { "diag-${++diagSeq}" }),
            webPlayerStateMachine = AdDetectorStateMachine(idGenerator = { "web-diag-${++diagSeq}" }),
        )
    }

    private fun adSignal(
        timestampMs: Long,
        source: SignalSource,
        title: String = "Advertisement",
        mediaId: String? = "spotify:ad:ad1",
        durationMs: Long = 30_000L,
    ) = PlaybackSignal(
        packageName = PlaybackSignal.SPOTIFY_PACKAGE,
        title = title,
        artist = "",
        album = "",
        mediaId = mediaId,
        durationMs = durationMs,
        isPlaying = true,
        timestampMs = timestampMs,
        source = source,
    )

    private fun trackSignal(
        timestampMs: Long,
        source: SignalSource = SignalSource.MediaSession,
        title: String = "Midnight City",
        artist: String = "M83",
    ) = PlaybackSignal(
        packageName = PlaybackSignal.SPOTIFY_PACKAGE,
        title = title,
        artist = artist,
        album = "Hurry Up, We're Dreaming",
        mediaId = "spotify:track:1",
        durationMs = 243_000L,
        isPlaying = true,
        timestampMs = timestampMs,
        source = source,
    )

    @Test
    fun parseBroadcastDurationMsSafelyHandlesIntLongStringAndNull() {
        assertEquals(30_000L, ProtectionCoordinator.parseBroadcastDurationMs(30_000))
        assertEquals(45_000L, ProtectionCoordinator.parseBroadcastDurationMs(45_000L))
        assertEquals(15_000L, ProtectionCoordinator.parseBroadcastDurationMs(15_000.7))
        assertEquals(22_500L, ProtectionCoordinator.parseBroadcastDurationMs("22500"))
        assertEquals(1_200L, ProtectionCoordinator.parseBroadcastDurationMs(" 1200 "))
        assertEquals(0L, ProtectionCoordinator.parseBroadcastDurationMs("not-a-number"))
        assertEquals(0L, ProtectionCoordinator.parseBroadcastDurationMs(-500))
        assertEquals(0L, ProtectionCoordinator.parseBroadcastDurationMs(-500L))
        assertEquals(0L, ProtectionCoordinator.parseBroadcastDurationMs(null))
    }

    @Test
    fun broadcastFallbackWithinPriorityWindowDoesNotDoubleCountOrOverwriteMediaSession() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.MediaSession, title = "Advertisement"),
        )
        runCurrent()

        assertEquals(PlaybackClassification.AdPlaying, harness.coordinator.uiState.value.classification)
        assertEquals(1, harness.volumeController.muteCalls)

        // Fallback arriving within 1500 ms must be ignored even if payload differs.
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = 11_500L, source = SignalSource.BroadcastFallback, title = "Stale Fallback Track"),
        )
        runCurrent()

        assertEquals(PlaybackClassification.AdPlaying, harness.coordinator.uiState.value.classification)
        assertEquals("Advertisement", harness.coordinator.uiState.value.currentTitle)
        assertEquals(1, harness.volumeController.muteCalls)
        assertEquals(0, harness.volumeController.restoreCalls)

        val statsBeforeGap = harness.activityRepository.statistics.first()
        assertEquals(1, statsBeforeGap.sessionMutedSegments)

        // Fallback arriving strictly after the 1500 ms priority window is accepted.
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = 11_501L, source = SignalSource.BroadcastFallback, title = "Fresh Fallback Track"),
        )
        runCurrent()

        assertEquals(PlaybackClassification.UnmutePending, harness.coordinator.uiState.value.classification)
        assertEquals("Fresh Fallback Track", harness.coordinator.uiState.value.currentTitle)
    }

    @Test
    fun broadcastFallbackWorksWhenNoRecentMediaSessionSignalExists() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 5_000L, source = SignalSource.BroadcastFallback),
        )
        runCurrent()

        assertEquals(PlaybackClassification.AdPlaying, harness.coordinator.uiState.value.classification)
        assertTrue(harness.coordinator.uiState.value.managedMuteActive)
        assertEquals(1, harness.volumeController.muteCalls)
    }

    @Test
    fun selfActionGuardVsRealManualOverride() = runTest(StandardTestDispatcher()) {
        // Pure helper checks for the 350 ms self-action guard window.
        assertFalse(
            AndroidAudioVolumeController.shouldTriggerManualOverride(
                nowMs = 1_350L,
                lastSelfActionMs = 1_000L,
                newVolume = 8,
                previousVolume = 5,
            ),
        )
        assertTrue(
            AndroidAudioVolumeController.shouldTriggerManualOverride(
                nowMs = 1_351L,
                lastSelfActionMs = 1_000L,
                newVolume = 8,
                previousVolume = 5,
            ),
        )
        assertFalse(
            AndroidAudioVolumeController.shouldTriggerManualOverride(
                nowMs = 2_000L,
                lastSelfActionMs = 1_000L,
                newVolume = 5,
                previousVolume = 5,
                wasMuted = false,
                isNowMuted = false,
            ),
        )
        assertTrue(
            AndroidAudioVolumeController.shouldTriggerManualOverride(
                nowMs = 2_000L,
                lastSelfActionMs = 1_000L,
                newVolume = 5,
                previousVolume = 5,
                wasMuted = true,
                isNowMuted = false,
            ),
        )

        // End-to-end ManualOverride behavior in ProtectionCoordinator.
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.MediaSession),
        )
        runCurrent()
        assertTrue(harness.coordinator.uiState.value.managedMuteActive)
        assertEquals(1, harness.volumeController.muteCalls)

        // User raises volume during AdSegment.
        harness.volumeController.emitManualOverride()
        runCurrent()

        assertTrue(harness.coordinator.uiState.value.manualOverrideActive)
        assertFalse(harness.coordinator.uiState.value.managedMuteActive)

        // Repeated signal for the same AdSegment must NOT re-mute.
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 12_000L, source = SignalSource.MediaSession),
        )
        runCurrent()
        assertEquals(1, harness.volumeController.muteCalls)
        assertTrue(harness.coordinator.uiState.value.manualOverrideActive)

        // Track resumes and debounce expires: ManualOverride resets.
        harness.coordinator.onPlaybackSignal(trackSignal(timestampMs = 15_000L))
        advanceTimeBy(400L)
        runCurrent()
        assertEquals(PlaybackClassification.TrackPlaying, harness.coordinator.uiState.value.classification)
        assertFalse(harness.coordinator.uiState.value.manualOverrideActive)
    }

    @Test
    fun permissionRevokedStopsProtectionRestoresAudioAndSetsErrorFlag() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.MediaSession),
        )
        runCurrent()
        assertTrue(harness.volumeController.muted)
        assertTrue(harness.coordinator.uiState.value.managedMuteActive)

        harness.coordinator.onPermissionRevoked()
        runCurrent()

        val state = harness.coordinator.uiState.value
        assertEquals(ProtectionState.Stopped, state.protectionState)
        assertEquals(PlaybackClassification.Idle, state.classification)
        assertFalse(state.managedMuteActive)
        assertTrue(state.permissionRevokedError)
        assertFalse(harness.volumeController.muted)
        assertEquals(1, harness.volumeController.restoreCalls)

        val diagnostics = harness.activityRepository.diagnostics.first()
        assertEquals(DiagnosticAction.PermissionRevoked, diagnostics.first().action)

        harness.coordinator.clearPermissionRevokedError()
        assertFalse(harness.coordinator.uiState.value.permissionRevokedError)

        // Attempting activate() while required permission is missing remains Stopped with error.
        harness.permissionChecker.postNotificationsGranted = false
        harness.coordinator.activate()
        runCurrent()
        assertEquals(ProtectionState.Stopped, harness.coordinator.uiState.value.protectionState)
        assertTrue(harness.coordinator.uiState.value.permissionRevokedError)
        assertEquals(0, harness.spotifyBridge.openSpotifyCalls)
    }

    @Test
    fun autoLaunchSpotifyOnActivateRespectsSetting() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        // Default is false.
        harness.coordinator.activate()
        runCurrent()
        assertEquals(ProtectionState.Active, harness.coordinator.uiState.value.protectionState)
        assertEquals(0, harness.spotifyBridge.openSpotifyCalls)

        harness.coordinator.stop()
        harness.settingsRepository.setAutoLaunchSpotifyOnActivate(true)
        runCurrent()

        harness.coordinator.activate()
        runCurrent()
        assertEquals(ProtectionState.Active, harness.coordinator.uiState.value.protectionState)
        assertEquals(1, harness.spotifyBridge.openSpotifyCalls)
    }

    @Test
    fun debounceOrchestrationRestoresAfterConfiguredDelayAndCancelsOnReAd() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        harness.settingsRepository.setUnmuteDebounceMs(500)
        harness.settingsRepository.setBluetoothCompatMode(true)
        runCurrent()

        harness.coordinator.activate()
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.MediaSession, mediaId = "spotify:ad:1"),
        )
        runCurrent()

        assertEquals(PlaybackClassification.AdPlaying, harness.coordinator.uiState.value.classification)
        assertEquals(1, harness.volumeController.muteCalls)
        assertEquals(true, harness.volumeController.lastMuteCompatFlag)
        assertEquals(0, harness.volumeController.restoreCalls)

        // Track begins: enters UnmutePending for 500 ms.
        harness.coordinator.onPlaybackSignal(trackSignal(timestampMs = 20_000L))
        runCurrent()
        assertEquals(PlaybackClassification.UnmutePending, harness.coordinator.uiState.value.classification)

        advanceTimeBy(499L)
        runCurrent()
        assertEquals(PlaybackClassification.UnmutePending, harness.coordinator.uiState.value.classification)
        assertEquals(0, harness.volumeController.restoreCalls)

        // Second ad arrives before 500 ms completes: debounce cancelled, stays muted.
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 20_499L, source = SignalSource.MediaSession, mediaId = "spotify:ad:2"),
        )
        advanceTimeBy(600L)
        runCurrent()
        assertEquals(PlaybackClassification.AdPlaying, harness.coordinator.uiState.value.classification)
        assertEquals(0, harness.volumeController.restoreCalls)

        // Track resumes again and full 500 ms elapses: volume restored with BT compat flag.
        harness.coordinator.onPlaybackSignal(trackSignal(timestampMs = 30_000L))
        runCurrent()
        advanceTimeBy(500L)
        runCurrent()

        assertEquals(PlaybackClassification.TrackPlaying, harness.coordinator.uiState.value.classification)
        assertFalse(harness.coordinator.uiState.value.managedMuteActive)
        assertEquals(1, harness.volumeController.restoreCalls)
        assertEquals(true, harness.volumeController.lastRestoreCompatFlag)
    }

    @Test
    fun emergencyMuteAndPreExistingMuteRespectUserVolume() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        // Pre-existing user mute must not be hijacked as ManagedMute or auto-unmuted.
        harness.volumeController.muted = true
        harness.coordinator.activate()
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.MediaSession),
        )
        runCurrent()

        assertEquals(PlaybackClassification.AdPlaying, harness.coordinator.uiState.value.classification)
        assertFalse(harness.coordinator.uiState.value.managedMuteActive)
        assertEquals(0, harness.volumeController.muteCalls)

        harness.coordinator.onPlaybackSignal(trackSignal(timestampMs = 20_000L))
        advanceTimeBy(400L)
        runCurrent()
        assertEquals(0, harness.volumeController.restoreCalls)
        assertTrue(harness.volumeController.muted)

        // Emergency mute toggles explicitly.
        harness.volumeController.muted = false
        harness.coordinator.toggleEmergencyMute()
        assertTrue(harness.coordinator.uiState.value.emergencyMuted)
        assertTrue(harness.volumeController.muted)

        harness.coordinator.toggleEmergencyMute()
        assertFalse(harness.coordinator.uiState.value.emergencyMuted)
        assertFalse(harness.volumeController.muted)
    }

    @Test
    fun permissionRevokedRestoresAudioCancelsDebounceAndTracksDurationInUiState() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.settingsRepository.setUnmuteDebounceMs(700)
        runCurrent()
        assertEquals(700, harness.coordinator.currentDetectionSettings().unmuteDebounceMs)

        harness.coordinator.activate()
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.MediaSession, durationMs = 25_000L),
        )
        runCurrent()

        assertEquals(25_000L, harness.coordinator.uiState.value.currentDurationMs)
        assertTrue(harness.volumeController.muted)

        harness.coordinator.onPermissionRevoked()
        runCurrent()

        assertEquals(ProtectionState.Stopped, harness.coordinator.uiState.value.protectionState)
        assertEquals(PlaybackClassification.Idle, harness.coordinator.uiState.value.classification)
        assertTrue(harness.coordinator.uiState.value.permissionRevokedError)
        assertFalse(harness.volumeController.muted)
    }

    @Test
    fun broadcastTrackBoundaryWithoutAdBroadcastMutesWhenMusicActiveAndUnmutesOnNextTrack() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.volumeController.mediaAudioActive = true

        val baseTime = harness.clock.nowMs
        harness.coordinator.onPlaybackSignal(
            trackSignal(
                timestampMs = baseTime,
                source = SignalSource.BroadcastFallback,
                title = "Ending Song",
                artist = "Band",
            ).copy(
                durationMs = 10_000L,
                playbackPositionMs = 8_000L,
                timeSentMs = baseTime,
            ),
        )
        runCurrent()
        assertFalse(harness.volumeController.muted)

        // Advance right up to 2,249 ms (remaining 2,000 + grace 250 = 2,250 ms)
        advanceTimeBy(2_249L)
        runCurrent()
        assertFalse(harness.volumeController.muted)

        // Cross boundary without a new broadcast while audio is still active -> boundary ad mute!
        advanceTimeBy(2L)
        runCurrent()
        assertTrue(harness.volumeController.muted)
        assertEquals(PlaybackClassification.AdPlaying, harness.coordinator.uiState.value.classification)
        assertEquals(AdMatchReason.TrackBoundaryAdSuspected, harness.coordinator.uiState.value.lastReason)
        assertEquals(1, harness.activityRepository.statistics.first().allTimeMutedSegments)

        // Next song arrives -> debounce -> unmute and schedule timer for the new song.
        val nextTrackTime = baseTime + 15_000L
        harness.clock.nowMs = nextTrackTime
        harness.coordinator.onPlaybackSignal(
            trackSignal(
                timestampMs = nextTrackTime,
                source = SignalSource.BroadcastFallback,
                title = "Next Song",
                artist = "Artist 2",
            ).copy(
                durationMs = 10_000L,
                playbackPositionMs = 0L,
                timeSentMs = nextTrackTime,
            ),
        )
        runCurrent()
        assertEquals(PlaybackClassification.UnmutePending, harness.coordinator.uiState.value.classification)

        advanceTimeBy(450L)
        runCurrent()
        assertFalse(harness.volumeController.muted)
        assertEquals(PlaybackClassification.TrackPlaying, harness.coordinator.uiState.value.classification)

        // Verify next song's boundary timer is also active when no subsequent track arrives.
        advanceTimeBy(9_900L)
        runCurrent()
        assertTrue(harness.volumeController.muted)
        assertEquals(AdMatchReason.TrackBoundaryAdSuspected, harness.coordinator.uiState.value.lastReason)
    }

    @Test
    fun broadcastTrackBoundaryDoesNotMuteWhenMusicStopsOrTrackPausedMidSong() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.volumeController.mediaAudioActive = false

        val baseTime = harness.clock.nowMs
        harness.coordinator.onPlaybackSignal(
            trackSignal(
                timestampMs = baseTime,
                source = SignalSource.BroadcastFallback,
            ).copy(
                durationMs = 10_000L,
                playbackPositionMs = 8_000L,
                timeSentMs = baseTime,
            ),
        )
        advanceTimeBy(5_000L)
        runCurrent()
        assertFalse(harness.volumeController.muted)

        // Mid-song pause should also cancel pending track boundary timer even if audio resumes externally.
        harness.volumeController.mediaAudioActive = true
        val t2 = baseTime + 6_000L
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = t2, source = SignalSource.BroadcastFallback).copy(
                durationMs = 180_000L,
                playbackPositionMs = 0L,
                timeSentMs = t2,
                isPlaying = true,
            ),
        )
        val t3 = t2 + 30_000L
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = t3, source = SignalSource.BroadcastFallback).copy(
                durationMs = 180_000L,
                playbackPositionMs = 30_000L,
                timeSentMs = t3,
                isPlaying = false,
            ),
        )
        advanceTimeBy(200_000L)
        runCurrent()
        assertFalse(harness.volumeController.muted)
    }

    @Test
    fun staleBroadcastDoesNotTriggerMuteAndEndOfTrackPauseTriggersIfAudioActive() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.volumeController.mediaAudioActive = true

        // Stale sticky broadcast from 10 minutes ago
        val now = harness.clock.nowMs
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = now, source = SignalSource.BroadcastFallback).copy(
                durationMs = 180_000L,
                playbackPositionMs = 179_000L,
                timeSentMs = now - 600_000L,
                isPlaying = true,
            ),
        )
        advanceTimeBy(5_000L)
        runCurrent()
        assertFalse(harness.volumeController.muted)

        // Fresh pause right at end of track while Spotify still plays audio -> ad!
        val t2 = now + 6_000L
        harness.clock.nowMs = t2
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = t2, source = SignalSource.BroadcastFallback).copy(
                durationMs = 180_000L,
                playbackPositionMs = 179_500L,
                timeSentMs = t2,
                isPlaying = false,
            ),
        )
        advanceTimeBy(800L)
        runCurrent()
        assertTrue(harness.volumeController.muted)
        assertEquals(AdMatchReason.TrackBoundaryAdSuspected, harness.coordinator.uiState.value.lastReason)

        // Continuous silence (3 x 2s = 6s) restores volume cleanly.
        harness.volumeController.mediaAudioActive = false
        advanceTimeBy(6_100L)
        runCurrent()
        assertFalse(harness.volumeController.muted)
        assertEquals(PlaybackClassification.Idle, harness.coordinator.uiState.value.classification)
    }

    @Test
    fun webPlayerAutoMuteDoesNotLaunchSpotifyOrTriggerHomeSideEffects() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        harness.settingsRepository.setAutoLaunchSpotifyOnActivate(true)
        runCurrent()

        harness.coordinator.setWebPlayerAutoMuteActive(true)
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = 10_000L, source = SignalSource.WebPlayer),
        )
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 12_000L, source = SignalSource.WebPlayer, mediaId = "spotify:ad:web"),
        )
        runCurrent()

        assertEquals(0, harness.spotifyBridge.openSpotifyCalls)
        assertEquals(0, harness.sideEffectStates.size)
        assertEquals(ProtectionState.Stopped, harness.coordinator.uiState.value.protectionState)
        assertEquals(1, harness.volumeController.muteCalls)
        assertTrue(harness.coordinator.webPlayerProtectionState.value.autoMuteEnabled)
        assertTrue(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)
        assertEquals(
            PlaybackClassification.AdPlaying,
            harness.coordinator.webPlayerProtectionState.value.classification,
        )
        assertEquals(
            AdMatchReason.SpotifyAdMediaId,
            harness.coordinator.webPlayerProtectionState.value.lastReason,
        )
        assertEquals(1, harness.activityRepository.statistics.first().sessionMutedSegments)
        assertTrue(
            harness.activityRepository.diagnostics.first().any {
                it.source == SignalSource.WebPlayer && it.action == DiagnosticAction.Muted
            },
        )
    }

    @Test
    fun webPlayerSignalsSuppressConflictingBroadcastFallbackWhileActive() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.coordinator.setWebPlayerAutoMuteActive(true)
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = 10_000L, source = SignalSource.WebPlayer),
        )
        runCurrent()

        // Broadcast fallback within 5_000 ms window must be ignored.
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 12_000L, source = SignalSource.BroadcastFallback),
        )
        runCurrent()
        assertEquals(0, harness.volumeController.muteCalls)

        // Exact boundary (5_000 ms) remains suppressed.
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 15_000L, source = SignalSource.BroadcastFallback),
        )
        runCurrent()
        assertEquals(0, harness.volumeController.muteCalls)

        // After the 5_000 ms window elapses, Home processes BroadcastFallback again.
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 16_000L, source = SignalSource.BroadcastFallback),
        )
        runCurrent()
        assertEquals(1, harness.volumeController.muteCalls)
        assertEquals(PlaybackClassification.AdPlaying, harness.coordinator.uiState.value.classification)
        assertTrue(harness.coordinator.uiState.value.managedMuteActive)
    }

    @Test
    fun homePauseAndStopDoNotDisableWebPlayerAutoMute() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.coordinator.setWebPlayerAutoMuteActive(true)
        runCurrent()

        harness.coordinator.pause()
        runCurrent()
        assertEquals(ProtectionState.Paused, harness.coordinator.uiState.value.protectionState)
        assertTrue(harness.coordinator.webPlayerProtectionState.value.autoMuteEnabled)

        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.WebPlayer, mediaId = "spotify:ad:web"),
        )
        runCurrent()
        assertEquals(1, harness.volumeController.muteCalls)
        assertTrue(harness.volumeController.muted)
        assertTrue(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)

        harness.coordinator.stop()
        runCurrent()
        assertEquals(ProtectionState.Stopped, harness.coordinator.uiState.value.protectionState)
        assertTrue(harness.coordinator.webPlayerProtectionState.value.autoMuteEnabled)
        assertTrue(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)
        assertTrue(harness.volumeController.muted)

        // WebPlayer continues restoring and muting new ads while Home is Stopped.
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = 15_000L, source = SignalSource.WebPlayer),
        )
        advanceTimeBy(400L)
        runCurrent()
        assertFalse(harness.volumeController.muted)
        assertEquals(1, harness.volumeController.restoreCalls)

        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 20_000L, source = SignalSource.WebPlayer, mediaId = "spotify:ad:web-2"),
        )
        runCurrent()
        assertEquals(2, harness.volumeController.muteCalls)
        assertTrue(harness.volumeController.muted)
        assertTrue(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)
    }

    @Test
    fun manualOverrideCancelsManagedMuteOnWebPlayerStateMachine() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.setWebPlayerAutoMuteActive(true)
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.WebPlayer, mediaId = "spotify:ad:web"),
        )
        runCurrent()
        assertTrue(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)
        assertEquals(1, harness.volumeController.muteCalls)

        harness.volumeController.emitManualOverride()
        runCurrent()
        assertTrue(harness.coordinator.webPlayerProtectionState.value.manualOverrideActive)
        assertFalse(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)
        assertFalse(harness.coordinator.uiState.value.manualOverrideActive)
        assertEquals(0, harness.sideEffectStates.size)

        // Repeated signal for the same ad segment must NOT re-mute.
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 12_000L, source = SignalSource.WebPlayer, mediaId = "spotify:ad:web"),
        )
        runCurrent()
        assertEquals(1, harness.volumeController.muteCalls)
        assertTrue(harness.coordinator.webPlayerProtectionState.value.manualOverrideActive)
        assertFalse(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)
    }

    @Test
    fun webPlayerAdRestoreUsesConfiguredDebounce() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        harness.settingsRepository.setUnmuteDebounceMs(500)
        harness.settingsRepository.setBluetoothCompatMode(true)
        runCurrent()

        harness.coordinator.setWebPlayerAutoMuteActive(true)
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.WebPlayer, mediaId = "spotify:ad:web"),
        )
        runCurrent()
        assertEquals(
            PlaybackClassification.AdPlaying,
            harness.coordinator.webPlayerProtectionState.value.classification,
        )
        assertEquals(1, harness.volumeController.muteCalls)
        assertEquals(true, harness.volumeController.lastMuteCompatFlag)
        assertEquals(0, harness.volumeController.restoreCalls)

        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = 20_000L, source = SignalSource.WebPlayer),
        )
        runCurrent()
        assertEquals(
            PlaybackClassification.UnmutePending,
            harness.coordinator.webPlayerProtectionState.value.classification,
        )

        advanceTimeBy(499L)
        runCurrent()
        assertEquals(
            PlaybackClassification.UnmutePending,
            harness.coordinator.webPlayerProtectionState.value.classification,
        )
        assertTrue(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)
        assertEquals(0, harness.volumeController.restoreCalls)
        assertTrue(harness.volumeController.muted)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(
            PlaybackClassification.TrackPlaying,
            harness.coordinator.webPlayerProtectionState.value.classification,
        )
        assertFalse(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)
        assertEquals(1, harness.volumeController.restoreCalls)
        assertEquals(true, harness.volumeController.lastRestoreCompatFlag)
        assertFalse(harness.volumeController.muted)
    }

    @Test
    fun permissionRevokedStopsWebPlayerAutoMuteAndCancelsPendingDebounce() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        harness.settingsRepository.setUnmuteDebounceMs(700)
        runCurrent()

        harness.coordinator.setWebPlayerAutoMuteActive(true)
        harness.coordinator.onPlaybackSignal(
            adSignal(timestampMs = 10_000L, source = SignalSource.WebPlayer, mediaId = "spotify:ad:web"),
        )
        harness.coordinator.onPlaybackSignal(
            trackSignal(timestampMs = 15_000L, source = SignalSource.WebPlayer),
        )
        runCurrent()
        assertEquals(
            PlaybackClassification.UnmutePending,
            harness.coordinator.webPlayerProtectionState.value.classification,
        )
        assertTrue(harness.volumeController.muted)

        harness.coordinator.onPermissionRevoked()
        runCurrent()
        assertFalse(harness.coordinator.webPlayerProtectionState.value.autoMuteEnabled)
        assertEquals(
            PlaybackClassification.Idle,
            harness.coordinator.webPlayerProtectionState.value.classification,
        )
        assertFalse(harness.coordinator.webPlayerProtectionState.value.managedMuteActive)
        assertFalse(harness.volumeController.muted)
        assertEquals(1, harness.volumeController.restoreCalls)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(1, harness.volumeController.restoreCalls)
    }

    @Test
    fun switchingToWebPlayerCancelsStaleBroadcastTrackBoundaryCheck() = runTest(StandardTestDispatcher()) {
        val harness = TestHarness(this)
        runCurrent()

        harness.coordinator.activate()
        harness.volumeController.mediaAudioActive = true

        val baseTime = harness.clock.nowMs
        harness.coordinator.onPlaybackSignal(
            trackSignal(
                timestampMs = baseTime,
                source = SignalSource.BroadcastFallback,
                title = "Ending Native Song",
                artist = "Band",
            ).copy(
                durationMs = 10_000L,
                playbackPositionMs = 8_000L,
                timeSentMs = baseTime,
            ),
        )
        runCurrent()
        assertEquals(0, harness.volumeController.muteCalls)

        val webStartTime = baseTime + 500L
        harness.clock.nowMs = webStartTime
        harness.coordinator.setWebPlayerAutoMuteActive(true)
        harness.coordinator.onPlaybackSignal(
            trackSignal(
                timestampMs = webStartTime,
                source = SignalSource.WebPlayer,
                title = "Web Song",
                artist = "Web Artist",
            ),
        )
        harness.coordinator.onPlaybackSignal(
            trackSignal(
                timestampMs = webStartTime + 200L,
                source = SignalSource.BroadcastFallback,
                title = "Ending Native Song",
                artist = "Band",
            ).copy(
                durationMs = 10_000L,
                playbackPositionMs = 8_700L,
                timeSentMs = webStartTime + 200L,
                isPlaying = false,
            ),
        )
        runCurrent()

        // Advance past the original track boundary and WebPlayer priority window.
        harness.clock.nowMs = baseTime + 10_000L
        advanceTimeBy(10_000L)
        runCurrent()

        assertEquals(0, harness.volumeController.muteCalls)
        assertFalse(harness.volumeController.muted)
        assertEquals(ProtectionState.Active, harness.coordinator.uiState.value.protectionState)
        assertEquals(
            PlaybackClassification.TrackPlaying,
            harness.coordinator.uiState.value.classification,
        )
    }

    @Test
    fun parseBroadcastDurationAndTimestampRejectOverflowAndInvalidValues() {
        assertEquals(0L, ProtectionCoordinator.parseBroadcastDurationMs(-100L))
        assertEquals(0L, ProtectionCoordinator.parseBroadcastDurationMs(Double.NaN))
        assertEquals(0L, ProtectionCoordinator.parseBroadcastDurationMs(Double.POSITIVE_INFINITY))
        assertEquals(
            ProtectionCoordinator.MAX_BROADCAST_DURATION_MS,
            ProtectionCoordinator.parseBroadcastDurationMs(Long.MAX_VALUE),
        )
        assertEquals(
            ProtectionCoordinator.MAX_BROADCAST_DURATION_MS,
            ProtectionCoordinator.parseBroadcastDurationMs("999999999999999"),
        )
        assertEquals(180_000L, ProtectionCoordinator.parseBroadcastDurationMs("180000"))

        val now = 1_700_000_000_000L
        assertEquals(now - 5_000L, ProtectionCoordinator.parseBroadcastTimestampMs(now - 5_000L, now))
        assertEquals(null, ProtectionCoordinator.parseBroadcastTimestampMs(0L, now))
        assertEquals(null, ProtectionCoordinator.parseBroadcastTimestampMs(-500L, now))
        assertEquals(null, ProtectionCoordinator.parseBroadcastTimestampMs(Long.MAX_VALUE, now))
    }
}
