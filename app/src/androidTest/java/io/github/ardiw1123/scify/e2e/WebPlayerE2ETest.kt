package io.github.ardiw1123.scify.e2e

import android.app.ActivityManager
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ardiw1123.scify.MainActivity
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.DiagnosticAction
import io.github.ardiw1123.scify.domain.model.SignalSource
import io.github.ardiw1123.scify.domain.model.WebPlayerDisplayMode
import io.github.ardiw1123.scify.service.ScifyForegroundService
import io.github.ardiw1123.scify.service.WebPlayerForegroundService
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
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class WebPlayerE2ETest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var targetContext: Context
    private lateinit var container: ScifyAppContainer
    private lateinit var audioManager: AudioManager
    private lateinit var mockServer: MockSpotifyWebPlayerServer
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

        instrumentation.runOnMainSync {
            container.webPlayerController.stopSession()
            container.protectionCoordinator.stop()
        }

        runBlocking {
            container.settingsRepository.setOnboardingCompleted(true)
            container.settingsRepository.setDefaultRepeatCount(2)
            container.settingsRepository.setWebPlayerAutoMuteEnabled(true)
            container.settingsRepository.setUnmuteDebounceMs(400)
            container.settingsRepository.setBluetoothCompatMode(false)
            container.settingsRepository.setAutoLaunchSpotifyOnActivate(false)
            container.settingsRepository.settings.first { settings ->
                settings.onboardingCompleted &&
                    settings.defaultRepeatCount == 2 &&
                    settings.webPlayerAutoMuteEnabled &&
                    settings.unmuteDebounceMs == 400 &&
                    !settings.bluetoothCompatMode &&
                    !settings.autoLaunchSpotifyOnActivate
            }
        }
        assertTrue(
            "ProtectionCoordinator did not sync baseline settings",
            E2ETestHelpers.waitUntil(timeoutMs = 3_000L) {
                val synced = container.protectionCoordinator.currentDetectionSettings()
                synced.unmuteDebounceMs == 400 && !synced.bluetoothCompatMode
            },
        )

        E2ETestHelpers.safeUnmuteAndBaselineMusicVolume(audioManager)

        val fixtureHtml = instrumentation.context.assets
            .open(MOCK_PLAYER_ASSET)
            .bufferedReader(StandardCharsets.UTF_8)
            .use { it.readText() }
        mockServer = MockSpotifyWebPlayerServer(fixtureHtml).also { it.start() }

        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        runCatching {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                container.webPlayerController.stopSession()
                container.protectionCoordinator.stop()
            }
        }
        runCatching {
            E2ETestHelpers.waitUntil(timeoutMs = 2_000L, pollIntervalMs = 50L) {
                !isServiceRunning(WebPlayerForegroundService::class.java.name)
            }
        }
        runCatching {
            if (::mockServer.isInitialized) {
                mockServer.close()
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
    fun webPlayerBridgeShuffleRepeatAdMuteAndNavigationPersistence() {
        val controller = container.webPlayerController

        // Scenario 1: Open Player tab, load unauthenticated mock page, verify AuthGate.
        waitForTag(ScifyTestTags.NAV_PLAYER, timeoutMs = 10_000L)
        composeRule.onNodeWithTag(ScifyTestTags.NAV_PLAYER).performClick()
        waitForTag(ScifyTestTags.PLAYER_SCREEN, timeoutMs = 10_000L)
        waitForTag(ScifyTestTags.PLAYER_AUTH_GATE, timeoutMs = 10_000L)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_AUTH_GATE).assertIsDisplayed()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            controller.loadCustomUrlForTest(mockServer.playerUrl)
        }

        assertTrue(
            "Timed out waiting for bridgeConnected == true; state=${controller.uiState.value}, mock=${mockServer.currentState()}",
            E2ETestHelpers.waitUntil(timeoutMs = 30_000L, pollIntervalMs = 50L) {
                controller.uiState.value.bridgeConnected && mockServer.currentState().seq >= 1L
            },
        )
        assertEquals(WebPlayerDisplayMode.AuthGate, controller.uiState.value.displayMode)
        assertFalse(controller.uiState.value.isLoggedIn)
        assertFalse(controller.uiState.value.controlsAvailable)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_AUTH_GATE).assertIsDisplayed()

        // Scenario 2: Tap Login CTA -> LoginWebView opens with read-only address bar -> mock login auto-transitions to NativeDashboard.
        waitForTag(ScifyTestTags.PLAYER_LOGIN_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_LOGIN_BTN).performScrollTo().performClick()
        assertTrue(
            "Expected displayMode == LoginWebView; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.displayMode == WebPlayerDisplayMode.LoginWebView
            },
        )
        waitForTag(ScifyTestTags.PLAYER_LOGIN_CANCEL_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_LOGIN_CANCEL_BTN).assertIsDisplayed()
        waitForTag(ScifyTestTags.PLAYER_ADDRESS_BAR)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_ADDRESS_BAR).assertIsDisplayed()

        mockServer.enqueueCommand("login")
        assertTrue(
            "Timed out waiting for auto-transition to NativeDashboard after login; state=${controller.uiState.value}, mock=${mockServer.currentState()}",
            E2ETestHelpers.waitUntil(timeoutMs = 10_000L, pollIntervalMs = 50L) {
                val state = controller.uiState.value
                state.displayMode == WebPlayerDisplayMode.NativeDashboard &&
                    state.isLoggedIn &&
                    state.controlsAvailable &&
                    state.title == "Track 1" &&
                    state.isPlaying
            },
        )
        waitForTag(ScifyTestTags.PLAYER_DASHBOARD)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_DASHBOARD).assertIsDisplayed()
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_NOW_PLAYING_CARD).assertIsDisplayed()
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_CONNECT_HINT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_OPEN_SPOTIFY_BTN).performScrollTo().assertIsDisplayed()

        // Scenario 3: Shuffle toggle ON -> OFF while GeckoView is hidden.
        assertFalse(
            "Expected shuffle to start disabled",
            controller.uiState.value.shuffleEnabled,
        )
        waitForTag(ScifyTestTags.PLAYER_SHUFFLE_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_SHUFFLE_BTN).performScrollTo().performClick()
        assertTrue(
            "Shuffle did not turn ON; state=${controller.uiState.value}, mock=${mockServer.currentState()}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.shuffleEnabled
            },
        )

        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_SHUFFLE_BTN).performScrollTo().performClick()
        assertTrue(
            "Shuffle did not turn OFF; state=${controller.uiState.value}, mock=${mockServer.currentState()}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                !controller.uiState.value.shuffleEnabled
            },
        )

        // Scenario 4: Repeat count 2 -> 3, play 1/3 -> wrap 2/3 -> wrap 3/3 -> Track 2 & repeatEnabled == false.
        assertTrue(
            "Expected initial repeatTargetCount == 2; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.repeatTargetCount == 2
            },
        )

        waitForTag(ScifyTestTags.PLAYER_REPEAT_INCREMENT_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REPEAT_INCREMENT_BTN).performScrollTo().performClick()
        assertTrue(
            "repeatTargetCount did not increment to 3; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.repeatTargetCount == 3
            },
        )

        waitForTag(ScifyTestTags.PLAYER_REPEAT_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REPEAT_BTN).performScrollTo().performClick()
        assertTrue(
            "Repeat did not reach 1/3 with DOM repeat-track enabled; state=${controller.uiState.value}, mock=${mockServer.currentState()}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                val state = controller.uiState.value
                state.repeatEnabled &&
                    state.repeatCurrentPlayIndex == 1 &&
                    state.repeatTargetCount == 3 &&
                    mockServer.currentState().repeatAriaChecked == "mixed"
            },
        )
        waitForTag(ScifyTestTags.PLAYER_REPEAT_PROGRESS)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REPEAT_PROGRESS).performScrollTo().assertIsDisplayed()

        // End of play 1/3 -> wraps to Track 1 (2/3) while DOM repeat stays "mixed".
        simulateEndOfTrack(controller, expectedNearEndMs = 175_000L)
        assertTrue(
            "Repeat did not advance to 2/3 after first wrap; state=${controller.uiState.value}, mock=${mockServer.currentState()}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                val state = controller.uiState.value
                state.title == "Track 1" &&
                    state.repeatEnabled &&
                    state.repeatCurrentPlayIndex == 2 &&
                    state.repeatTargetCount == 3 &&
                    mockServer.currentState().repeatAriaChecked == "mixed"
            },
        )
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REPEAT_PROGRESS).performScrollTo().assertIsDisplayed()

        // End of play 2/3 -> wraps to Track 1 (3/3) and switches DOM repeat back to "false" (off).
        simulateEndOfTrack(controller, expectedNearEndMs = 175_000L)
        assertTrue(
            "Repeat did not advance to 3/3 with DOM repeat turned off; state=${controller.uiState.value}, mock=${mockServer.currentState()}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                val state = controller.uiState.value
                state.title == "Track 1" &&
                    state.repeatEnabled &&
                    state.repeatCurrentPlayIndex == 3 &&
                    state.repeatTargetCount == 3 &&
                    mockServer.currentState().repeatAriaChecked == "false"
            },
        )
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REPEAT_PROGRESS).performScrollTo().assertIsDisplayed()

        // End of play 3/3 -> advances to Track 2 and clears repeatEnabled.
        simulateEndOfTrack(controller, expectedNearEndMs = 175_000L)
        assertTrue(
            "Third track end did not advance to Track 2 with repeat disabled; state=${controller.uiState.value}, mock=${mockServer.currentState()}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                val state = controller.uiState.value
                state.title == "Track 2" && !state.repeatEnabled
            },
        )
        assertEquals("Track 2", controller.uiState.value.title)
        assertFalse(controller.uiState.value.repeatEnabled)

        // Scenario 4b: Direct repeat input dialog sets target to 50, Reset pill returns target to 2 and disables repeat.
        waitForTag(ScifyTestTags.PLAYER_REPEAT_PROGRESS)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REPEAT_PROGRESS).performScrollTo().performClick()
        waitForTag(ScifyTestTags.PLAYER_REPEAT_INPUT_DIALOG)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REPEAT_INPUT_FIELD).performTextReplacement("50")
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REPEAT_DIALOG_SAVE_BTN).performClick()
        assertTrue(
            "repeatTargetCount did not update to 50 via dialog; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.repeatTargetCount == 50
            },
        )
        waitForTag(ScifyTestTags.PLAYER_REPEAT_RESET_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REPEAT_RESET_BTN).performScrollTo().performClick()
        assertTrue(
            "repeatTargetCount did not reset to 2 with repeatEnabled == false; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.repeatTargetCount == 2 &&
                    !controller.uiState.value.repeatEnabled
            },
        )

        // Scenario 5: Ad mute <= 500 ms, audio restore <= 2000 ms, diagnostic logged with SignalSource.WebPlayer while hidden.
        waitForTag(ScifyTestTags.PLAYER_AUTOMUTE_BTN)
        assertTrue(
            "WebPlayer auto-mute must be enabled; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 3_000L, pollIntervalMs = 40L) {
                controller.uiState.value.autoMuteEnabled
            },
        )
        E2ETestHelpers.safeUnmuteAndBaselineMusicVolume(audioManager)
        val initialDiagnosticIds = runBlocking {
            container.activityRepository.diagnostics.first().map { it.id }.toSet()
        }

        val adStartElapsedMs = SystemClock.elapsedRealtime()
        mockServer.enqueueCommand("adOn")
        val mutedInTime = E2ETestHelpers.waitUntil(timeoutMs = 500L, pollIntervalMs = 10L) {
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        }
        val muteLatencyMs = SystemClock.elapsedRealtime() - adStartElapsedMs
        assertTrue(
            "STREAM_MUSIC was not muted within 500 ms (elapsed=$muteLatencyMs ms, state=${controller.uiState.value}, mock=${mockServer.currentState()})",
            mutedInTime && muteLatencyMs <= 500L,
        )
        assertTrue(
            "WebPlayerUiState did not report isAd == true; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 1_500L, pollIntervalMs = 20L) {
                controller.uiState.value.isAd
            },
        )

        val restoreStartElapsedMs = SystemClock.elapsedRealtime()
        mockServer.enqueueCommand("adOff")
        val restoredInTime = E2ETestHelpers.waitUntil(timeoutMs = 2_000L, pollIntervalMs = 20L) {
            !audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        }
        val restoreLatencyMs = SystemClock.elapsedRealtime() - restoreStartElapsedMs
        assertTrue(
            "STREAM_MUSIC did not restore within 2000 ms (elapsed=$restoreLatencyMs ms, state=${controller.uiState.value}, mock=${mockServer.currentState()})",
            restoredInTime && restoreLatencyMs <= 2_000L,
        )
        assertTrue(
            "ActivityRepository did not record new SignalSource.WebPlayer Muted and Restored diagnostic entries",
            E2ETestHelpers.waitUntil(timeoutMs = 3_000L, pollIntervalMs = 50L) {
                runBlocking {
                    val newWebPlayerEntries = container.activityRepository.diagnostics.first().filter { entry ->
                        entry.id !in initialDiagnosticIds && entry.source == SignalSource.WebPlayer
                    }
                    newWebPlayerEntries.any { it.action == DiagnosticAction.Muted } &&
                        newWebPlayerEntries.any { it.action == DiagnosticAction.Restored }
                }
            },
        )

        // Scenario 5b: Remote Spotify Connect hint appears on remoteOn and clears on remoteOff.
        mockServer.enqueueCommand("remoteOn")
        assertTrue(
            "Expected isRemoteConnectPlayback == true; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.isRemoteConnectPlayback
            },
        )
        waitForTag(ScifyTestTags.PLAYER_REMOTE_DEVICE_HINT)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_REMOTE_DEVICE_HINT).performScrollTo().assertIsDisplayed()
        mockServer.enqueueCommand("remoteOff")
        assertTrue(
            "Expected isRemoteConnectPlayback == false; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                !controller.uiState.value.isRemoteConnectPlayback
            },
        )

        // Scenario 6: Toggle ManualWebView ON and OFF without disconnecting bridge.
        waitForTag(ScifyTestTags.PLAYER_TOGGLE_WEB_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_TOGGLE_WEB_BTN).performScrollTo().performClick()
        assertTrue(
            "Expected displayMode == ManualWebView with bridge connected; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.displayMode == WebPlayerDisplayMode.ManualWebView &&
                    controller.uiState.value.bridgeConnected
            },
        )
        waitForTag(ScifyTestTags.PLAYER_TOGGLE_WEB_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_TOGGLE_WEB_BTN).performClick()
        assertTrue(
            "Expected return to NativeDashboard with bridge connected; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.displayMode == WebPlayerDisplayMode.NativeDashboard &&
                    controller.uiState.value.bridgeConnected
            },
        )

        // Scenario 7: Navigate Player -> Home -> Player and verify bridge and service lifecycle.
        waitForTag(ScifyTestTags.NAV_HOME)
        composeRule.onNodeWithTag(ScifyTestTags.NAV_HOME).performClick()
        waitForTag(ScifyTestTags.HOME_SCREEN)

        assertTrue(
            "WebPlayer bridge disconnected while visiting Home; state=${controller.uiState.value}",
            controller.uiState.value.bridgeConnected,
        )
        assertEquals(WebPlayerDisplayMode.NativeDashboard, controller.uiState.value.displayMode)
        assertTrue(
            "WebPlayerForegroundService should remain running while on Home",
            E2ETestHelpers.waitUntil(timeoutMs = 3_000L, pollIntervalMs = 50L) {
                isServiceRunning(WebPlayerForegroundService::class.java.name)
            },
        )
        assertFalse(
            "ScifyForegroundService must not start automatically from Web Player usage",
            isServiceRunning(ScifyForegroundService::class.java.name),
        )

        waitForTag(ScifyTestTags.NAV_PLAYER)
        composeRule.onNodeWithTag(ScifyTestTags.NAV_PLAYER).performClick()
        waitForTag(ScifyTestTags.PLAYER_DASHBOARD)

        assertTrue(
            "WebPlayer bridge disconnected after returning to Player; state=${controller.uiState.value}",
            controller.uiState.value.bridgeConnected,
        )
        assertEquals(WebPlayerDisplayMode.NativeDashboard, controller.uiState.value.displayMode)
        assertTrue(
            "WebPlayerForegroundService should still be running after returning to Player",
            isServiceRunning(WebPlayerForegroundService::class.java.name),
        )
        assertFalse(
            "ScifyForegroundService must not start automatically after returning to Player",
            isServiceRunning(ScifyForegroundService::class.java.name),
        )

        // Scenario 8: Log out and clear session returns cleanly to AuthGate.
        waitForTag(ScifyTestTags.PLAYER_LOGOUT_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_LOGOUT_BTN).performScrollTo().performClick()
        waitForTag(ScifyTestTags.PLAYER_LOGOUT_CONFIRM_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_LOGOUT_CONFIRM_BTN).performClick()
        assertTrue(
            "Expected logout to return to AuthGate; state=${controller.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 40L) {
                controller.uiState.value.displayMode == WebPlayerDisplayMode.AuthGate &&
                    !controller.uiState.value.isLoggedIn &&
                    !controller.uiState.value.initialized
            },
        )
        waitForTag(ScifyTestTags.PLAYER_AUTH_GATE)
        composeRule.onNodeWithTag(ScifyTestTags.PLAYER_AUTH_GATE).assertIsDisplayed()
    }

    private fun simulateEndOfTrack(
        controller: io.github.ardiw1123.scify.platform.webplayer.WebPlayerController,
        expectedNearEndMs: Long,
    ) {
        mockServer.enqueueCommand("seekNearEnd")
        assertTrue(
            "Controller did not observe near-end position >= $expectedNearEndMs ms; state=${controller.uiState.value}, mock=${mockServer.currentState()}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 30L) {
                controller.uiState.value.positionMs >= expectedNearEndMs
            },
        )
        mockServer.enqueueCommand("finishTrack")
    }

    private fun waitForTag(tag: String, timeoutMs: Long = 5_000L) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithTag(tag)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    @Suppress("DEPRECATION")
    private fun isServiceRunning(serviceClassName: String): Boolean {
        val manager = targetContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        return manager.getRunningServices(Int.MAX_VALUE).any { info ->
            info.service.className == serviceClassName
        }
    }

    private data class MockPlayerState(
        val seq: Long = 0L,
        val loggedIn: Boolean = false,
        val repeatAriaChecked: String = "false",
        val shuffleEnabled: Boolean = false,
        val title: String = "",
        val artist: String = "",
        val positionSec: Int = 0,
        val isAd: Boolean = false,
        val isPlaying: Boolean = false,
    )

    private class MockSpotifyWebPlayerServer(
        private val fixtureHtml: String,
    ) : AutoCloseable {

        private val running = AtomicBoolean(false)
        private val commands = LinkedBlockingQueue<String>()
        private val stateRef = AtomicReference(MockPlayerState())
        private val executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "mock-spotify-http").apply { isDaemon = true }
        }
        private var serverSocket: ServerSocket? = null

        val playerUrl: String
            get() {
                val port = requireNotNull(serverSocket).localPort
                return "http://127.0.0.1:$port/$MOCK_PLAYER_PATH"
            }

        fun start() {
            check(running.compareAndSet(false, true)) { "Server already started" }
            val socket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            executor.execute {
                while (running.get()) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    executor.execute {
                        handleClient(client)
                    }
                }
            }
        }

        fun enqueueCommand(cmd: String) {
            commands.offer(cmd)
        }

        fun currentState(): MockPlayerState = stateRef.get()

        override fun close() {
            running.set(false)
            runCatching { serverSocket?.close() }
            serverSocket = null
            executor.shutdownNow()
        }

        private fun handleClient(socket: Socket) {
            try {
                socket.use { client ->
                    client.soTimeout = 5_000
                    val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
                    val requestLine = reader.readLine() ?: return
                    while (true) {
                        val headerLine = reader.readLine() ?: break
                        if (headerLine.isEmpty()) break
                    }

                    val parts = requestLine.split(' ')
                    if (parts.size < 2) {
                        writeResponse(client, "400 Bad Request", "text/plain; charset=utf-8", "Bad request")
                        return
                    }
                    val rawTarget = parts[1]
                    val queryIndex = rawTarget.indexOf('?')
                    val path = if (queryIndex >= 0) rawTarget.substring(0, queryIndex) else rawTarget
                    val query = if (queryIndex >= 0) rawTarget.substring(queryIndex + 1) else ""

                    when (path) {
                        "/", "/$MOCK_PLAYER_PATH" -> {
                            writeResponse(client, "200 OK", "text/html; charset=utf-8", fixtureHtml)
                        }
                        "/cmd" -> {
                            val nextCmd = try {
                                commands.poll(LONG_POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                            } catch (_: InterruptedException) {
                                null
                            }
                            if (nextCmd != null) {
                                writeResponse(
                                    client,
                                    "200 OK",
                                    "application/json; charset=utf-8",
                                    """{"cmd":"$nextCmd"}""",
                                )
                            } else {
                                writeNoContent(client)
                            }
                        }
                        "/report" -> {
                            updateStateFromQuery(query)
                            writeNoContent(client)
                        }
                        "/favicon.ico" -> {
                            writeNoContent(client)
                        }
                        else -> {
                            writeResponse(client, "404 Not Found", "text/plain; charset=utf-8", "Not found")
                        }
                    }
                }
            } catch (_: IOException) {
                // Ignore TCP resets or broken pipes when GeckoSession closes mid-request.
            } finally {
                runCatching { socket.close() }
            }
        }

        private fun updateStateFromQuery(query: String) {
            if (query.isEmpty()) return
            val params = mutableMapOf<String, String>()
            for (pair in query.split('&')) {
                val eqIndex = pair.indexOf('=')
                if (eqIndex <= 0) continue
                val key = URLDecoder.decode(pair.substring(0, eqIndex), StandardCharsets.UTF_8.name())
                val value = URLDecoder.decode(pair.substring(eqIndex + 1), StandardCharsets.UTF_8.name())
                params[key] = value
            }
            val incoming = MockPlayerState(
                seq = params["seq"]?.toLongOrNull() ?: 0L,
                loggedIn = params["loggedIn"].toBoolean(),
                repeatAriaChecked = params["repeat"] ?: "false",
                shuffleEnabled = params["shuffle"].toBoolean(),
                title = params["title"].orEmpty(),
                artist = params["artist"].orEmpty(),
                positionSec = params["pos"]?.toIntOrNull() ?: 0,
                isAd = params["ad"].toBoolean(),
                isPlaying = params["playing"].toBoolean(),
            )
            stateRef.updateAndGet { current ->
                if (incoming.seq >= current.seq) incoming else current
            }
        }

        private fun writeResponse(
            socket: Socket,
            status: String,
            contentType: String,
            body: String,
        ) {
            val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
            val headers = buildString {
                append("HTTP/1.1 ").append(status).append("\r\n")
                append("Content-Type: ").append(contentType).append("\r\n")
                append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                append("Cache-Control: no-store\r\n")
                append("Connection: close\r\n")
                append("\r\n")
            }
            val output = socket.getOutputStream()
            output.write(headers.toByteArray(StandardCharsets.US_ASCII))
            output.write(bodyBytes)
            output.flush()
        }

        private fun writeNoContent(socket: Socket) {
            val headers = buildString {
                append("HTTP/1.1 204 No Content\r\n")
                append("Content-Length: 0\r\n")
                append("Cache-Control: no-store\r\n")
                append("Connection: close\r\n")
                append("\r\n")
            }
            val output = socket.getOutputStream()
            output.write(headers.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
        }

        private companion object {
            const val MOCK_PLAYER_PATH = "mock_spotify_web_player.html"
            const val LONG_POLL_TIMEOUT_MS = 500L
        }
    }

    private companion object {
        const val MOCK_PLAYER_ASSET = "mock_spotify_web_player.html"
    }
}
