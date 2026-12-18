package io.github.ardiw1123.scify.e2e

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ardiw1123.scify.MainActivity
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.debug.SimulatedSpotifyHarness
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.ui.ScifyTestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdMutingAndAudioRestoreE2ETest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var targetContext: Context
    private lateinit var container: ScifyAppContainer
    private lateinit var audioManager: AudioManager
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        targetContext = instrumentation.targetContext
        container = ScifyApplication.from(targetContext).container
        audioManager = targetContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        E2ETestHelpers.wakeAndDismissKeyguard(instrumentation)
        E2ETestHelpers.stopExternalSpotifyForSyntheticTest(instrumentation, audioManager)
        E2ETestHelpers.grantRequiredPermissions(instrumentation)
        assertTrue(
            "Required permissions were not granted in setUp",
            E2ETestHelpers.waitUntil(timeoutMs = 3_000L) {
                container.permissionChecker.checkStatus().allRequiredGranted
            },
        )

        instrumentation.runOnMainSync {
            container.protectionCoordinator.stop()
        }

        runBlocking {
            container.settingsRepository.setUnmuteDebounceMs(400)
            container.settingsRepository.setBluetoothCompatMode(false)
            container.settingsRepository.setAutoLaunchSpotifyOnActivate(false)
            container.settingsRepository.setOnboardingCompleted(true)
            container.settingsRepository.settings.first { settings ->
                settings.unmuteDebounceMs == 400 &&
                    !settings.bluetoothCompatMode &&
                    !settings.autoLaunchSpotifyOnActivate &&
                    settings.onboardingCompleted
            }
        }
        assertTrue(
            "ProtectionCoordinator did not sync baseline settings",
            E2ETestHelpers.waitUntil(timeoutMs = 3_000L) {
                val synced = container.protectionCoordinator.currentDetectionSettings()
                synced.unmuteDebounceMs == 400 && !synced.bluetoothCompatMode
            },
        )
        instrumentation.waitForIdleSync()

        E2ETestHelpers.safeUnmuteAndBaselineMusicVolume(audioManager)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        runCatching {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                container.protectionCoordinator.stop()
            }
        }
        runCatching {
            E2ETestHelpers.safeUnmuteAndBaselineMusicVolume(audioManager)
        }
        runCatching {
            scenario?.close()
        }
        scenario = null
    }

    @Test
    fun adMuteOccursWithin500MsOfSignal() {
        activateProtectionFromHome()

        val startElapsedMs = SystemClock.elapsedRealtime()
        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:latency1",
        )

        val muted = E2ETestHelpers.waitUntil(timeoutMs = 500L, pollIntervalMs = 10L) {
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        }
        val elapsedMs = SystemClock.elapsedRealtime() - startElapsedMs

        assertTrue("STREAM_MUSIC was not muted within 500 ms (elapsed=$elapsedMs ms)", muted)
        assertTrue("Mute latency exceeded 500 ms: $elapsedMs ms", elapsedMs <= 500L)
    }

    @Test
    fun unmuteDebounceHoldsAcrossMultiAdBreakWithZeroLeaks() {
        runBlocking {
            container.settingsRepository.setUnmuteDebounceMs(600)
            container.settingsRepository.settings.first { it.unmuteDebounceMs == 600 }
        }
        assertTrue(
            "ProtectionCoordinator did not sync 600 ms UnmuteDebounce",
            E2ETestHelpers.waitUntil(timeoutMs = 3_000L) {
                container.protectionCoordinator.currentDetectionSettings().unmuteDebounceMs == 600
            },
        )
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()

        activateProtectionFromHome()

        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:a1",
        )
        assertTrue(
            "STREAM_MUSIC did not mute for first ad",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 10L) {
                audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            },
        )

        SimulatedSpotifyHarness.emitTrackPlaying(context = targetContext)
        SystemClock.sleep(250L)
        assertTrue(
            "STREAM_MUSIC unmuted before 600 ms UnmuteDebounce elapsed",
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC),
        )

        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:a2",
        )
        SystemClock.sleep(450L)
        assertTrue(
            "STREAM_MUSIC leaked audio during second ad inside AdBreak",
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC),
        )

        SimulatedSpotifyHarness.emitTrackPlaying(context = targetContext)
        val unmuted = waitUntilCondition(timeoutMs = 2_000L, pollIntervalMs = 20L) {
            !audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        }
        assertTrue("STREAM_MUSIC did not unmute after UnmuteDebounce completed", unmuted)
    }

    @Test
    fun preExistingUserMuteIsPreservedAfterAdAndTrack() {
        activateProtectionFromHome()

        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
        assertTrue(
            "Pre-existing user mute failed to apply",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
                audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            },
        )

        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:premute1",
        )
        assertTrue(
            "AdPlaying classification was not recorded",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
                container.protectionCoordinator.uiState.value.classification ==
                    PlaybackClassification.AdPlaying
            },
        )
        assertFalse(
            "Scify should not claim managedMuteActive on a pre-muted stream",
            container.protectionCoordinator.uiState.value.managedMuteActive,
        )

        SimulatedSpotifyHarness.emitTrackPlaying(context = targetContext)
        SystemClock.sleep(1_000L)

        assertTrue(
            "Scify auto-unmuted a stream that the user muted before the ad",
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC),
        )
    }

    @Test
    fun bluetoothCompatModeSavesAndRestoresNumericVolume() {
        runBlocking {
            container.settingsRepository.setBluetoothCompatMode(true)
            container.settingsRepository.settings.first { it.bluetoothCompatMode }
        }
        assertTrue(
            "ProtectionCoordinator did not sync BluetoothCompatibilityMode",
            E2ETestHelpers.waitUntil(timeoutMs = 3_000L) {
                container.protectionCoordinator.currentDetectionSettings().bluetoothCompatMode
            },
        )
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()

        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val targetVol = (maxVol / 3).coerceAtLeast(2).coerceAtMost(maxVol)
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
        assertTrue(
            "Target volume $targetVol was not applied",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == targetVol
            },
        )

        activateProtectionFromHome()

        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:bt1",
        )
        val zeroed = waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        }
        assertTrue("BluetoothCompatibilityMode did not drop volume to 0", zeroed)

        SimulatedSpotifyHarness.emitTrackPlaying(context = targetContext)
        val restored = waitUntilCondition(timeoutMs = 2_000L, pollIntervalMs = 20L) {
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == targetVol
        }
        assertTrue(
            "BluetoothCompatibilityMode did not restore saved volume $targetVol",
            restored,
        )
        assertEquals(targetVol, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun manualOverrideKeepsStreamUnmutedUntilNextTrack() {
        activateProtectionFromHome()

        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:a1",
        )
        assertTrue(
            "STREAM_MUSIC did not mute on initial ad",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
                audioManager.isStreamMute(AudioManager.STREAM_MUSIC) &&
                    container.protectionCoordinator.uiState.value.managedMuteActive
            },
        )

        // Wait past the 350 ms self-action guard before simulating user volume raise.
        SystemClock.sleep(450L)

        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val raisedVol = (currentVol + 1).coerceAtMost(maxVol)
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, raisedVol, 0)

        assertTrue(
            "ManualOverride was not detected from volume raise",
            waitUntilCondition(timeoutMs = 1_500L, pollIntervalMs = 20L) {
                container.protectionCoordinator.uiState.value.manualOverrideActive &&
                    !audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            },
        )

        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:a1",
        )
        SystemClock.sleep(250L)
        assertFalse(
            "Duplicate ad signal re-muted stream while ManualOverride was active",
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC),
        )
        assertTrue(container.protectionCoordinator.uiState.value.manualOverrideActive)

        SimulatedSpotifyHarness.emitTrackPlaying(context = targetContext)
        assertTrue(
            "ManualOverride did not clear after TrackPlaying and UnmuteDebounce",
            waitUntilCondition(timeoutMs = 2_000L, pollIntervalMs = 20L) {
                val state = container.protectionCoordinator.uiState.value
                state.classification == PlaybackClassification.TrackPlaying &&
                    !state.manualOverrideActive
            },
        )

        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:a3",
        )
        assertTrue(
            "Next ad after track did not mute again",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
                audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            },
        )
    }

    @Test
    fun pauseAndStopRestoreMediaVolumeDuringActiveAdMute() {
        activateProtectionFromHome()

        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:pause1",
        )
        assertTrue(
            "STREAM_MUSIC did not mute during ad before Pause",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
                audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            },
        )

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule
                .onAllNodesWithTag(ScifyTestTags.HOME_PAUSE_BTN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ScifyTestTags.HOME_PAUSE_BTN)
            .performScrollTo()
            .performClick()

        assertTrue(
            "STREAM_MUSIC did not restore when tapping Pause",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
                !audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            },
        )

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule
                .onAllNodesWithTag(ScifyTestTags.HOME_RESUME_BTN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ScifyTestTags.HOME_RESUME_BTN)
            .performScrollTo()
            .performClick()

        assertTrue(
            "Protection did not return to Active after Resume",
            waitUntilCondition(timeoutMs = 2_000L, pollIntervalMs = 20L) {
                container.protectionCoordinator.uiState.value.protectionState ==
                    ProtectionState.Active
            },
        )

        SimulatedSpotifyHarness.emitAdPlaying(
            context = targetContext,
            title = "Advertisement",
            artist = "",
            mediaId = "spotify:ad:stop1",
        )
        assertTrue(
            "STREAM_MUSIC did not mute during ad before Stop",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
                audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            },
        )

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule
                .onAllNodesWithTag(ScifyTestTags.HOME_STOP_BTN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ScifyTestTags.HOME_STOP_BTN)
            .performScrollTo()
            .performClick()

        assertTrue(
            "STREAM_MUSIC did not restore when tapping Stop",
            waitUntilCondition(timeoutMs = 1_000L, pollIntervalMs = 15L) {
                !audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            },
        )
    }

    private fun activateProtectionFromHome() {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule
                .onAllNodesWithTag(ScifyTestTags.HOME_ACTIVATE_BTN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ScifyTestTags.HOME_ACTIVATE_BTN)
            .performScrollTo()
            .performClick()

        assertTrue(
            "Protection did not become Active after tapping Activate",
            waitUntilCondition(timeoutMs = 3_000L, pollIntervalMs = 20L) {
                container.protectionCoordinator.uiState.value.protectionState ==
                    ProtectionState.Active
            },
        )
    }

    private fun waitUntilCondition(
        timeoutMs: Long,
        pollIntervalMs: Long = 20L,
        predicate: () -> Boolean,
    ): Boolean = E2ETestHelpers.waitUntil(timeoutMs, pollIntervalMs, predicate)
}
