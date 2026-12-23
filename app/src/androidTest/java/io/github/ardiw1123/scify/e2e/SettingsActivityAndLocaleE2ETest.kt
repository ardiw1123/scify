package io.github.ardiw1123.scify.e2e

import android.content.ClipboardManager
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ardiw1123.scify.MainActivity
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.data.AppLanguage
import io.github.ardiw1123.scify.data.ThemeMode
import io.github.ardiw1123.scify.debug.SimulatedSpotifyHarness
import io.github.ardiw1123.scify.domain.detector.AdClassifier
import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.DetectionSettings
import io.github.ardiw1123.scify.domain.model.PatternMatchMode
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.PlaybackSignal
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.domain.model.SignalSource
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
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class SettingsActivityAndLocaleE2ETest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context
    private lateinit var audioManager: AudioManager
    private var scenario: ActivityScenario<MainActivity>? = null
    private var initialFontScale: Float = 1.0f

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        context = instrumentation.targetContext
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        initialFontScale = Settings.System.getFloat(
            context.contentResolver,
            Settings.System.FONT_SCALE,
            1.0f,
        )

        E2ETestHelpers.wakeAndDismissKeyguard(instrumentation)
        E2ETestHelpers.stopExternalSpotifyForSyntheticTest(instrumentation, audioManager)
        E2ETestHelpers.grantRequiredPermissions(instrumentation)
        resetAppState()
        waitUntilCondition(timeoutMs = 5_000L) {
            appContainer().permissionChecker.checkStatus().allRequiredGranted
        }
    }

    @After
    fun tearDown() {
        runCatching {
            E2ETestHelpers.runShellCommand(
                InstrumentationRegistry.getInstrumentation(),
                "settings put system font_scale $initialFontScale",
            )
        }
        runCatching {
            scenario?.close()
        }
        scenario = null
        runCatching {
            appContainer().protectionCoordinator.stop()
        }
        restoreUnmutedAudio()
        runCatching {
            resetAppState()
        }
    }

    @Test
    fun settingsThemePatternsTogglesLocaleActivityAndFontScale() {
        scenario = ActivityScenario.launch(MainActivity::class.java)

        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag(ScifyTestTags.NAV_SETTINGS)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Navigate to Settings
        composeRule.onNodeWithTag(ScifyTestTags.NAV_SETTINGS).performClick()
        waitForSettingsReady()

        // 1. Theme switching
        scrollSettingsTo(ScifyTestTags.SETTINGS_THEME_LIGHT)
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_THEME_LIGHT).performClick()
        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                appContainer().settingsRepository.settings.first().themeMode == ThemeMode.Light
            }
        }

        scrollSettingsTo(ScifyTestTags.SETTINGS_THEME_DARK)
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_THEME_DARK).performClick()
        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                appContainer().settingsRepository.settings.first().themeMode == ThemeMode.Dark
            }
        }

        // 2. Custom Ad Pattern safe-mode CRUD
        scrollSettingsTo(ScifyTestTags.SETTINGS_ADD_PATTERN_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_ADD_PATTERN_BTN).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ScifyTestTags.PATTERN_KEYWORD_INPUT)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(ScifyTestTags.PATTERN_KEYWORD_INPUT).performTextInput("Sponsor Test")
        composeRule.onNodeWithTag(ScifyTestTags.PATTERN_MODE_EXACT).performClick()
        composeRule.onNodeWithTag(ScifyTestTags.PATTERN_SAVE_BTN).performClick()

        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                appContainer().settingsRepository.settings.first().customAdPatterns.any {
                    it.keyword == "Sponsor Test" && it.mode == PatternMatchMode.Exact.name
                }
            }
        }

        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_SCREEN)
            .performScrollToNode(hasText("Sponsor Test"))
        composeRule.onNodeWithText("Sponsor Test").assertIsDisplayed()

        verifyCustomPatternSafeMode()

        // 3. Debounce slider and toggles
        scrollSettingsTo(ScifyTestTags.SETTINGS_DEBOUNCE_SLIDER)
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_DEBOUNCE_SLIDER).performTouchInput {
            click(Offset(x = width * 0.85f, y = centerY))
        }
        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                appContainer().settingsRepository.settings.first().unmuteDebounceMs >
                    DetectionSettings.DEFAULT_UNMUTE_DEBOUNCE_MS
            }
        }
        runBlocking {
            appContainer().settingsRepository.setUnmuteDebounceMs(
                DetectionSettings.DEFAULT_UNMUTE_DEBOUNCE_MS,
            )
        }
        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                appContainer().settingsRepository.settings.first().unmuteDebounceMs ==
                    DetectionSettings.DEFAULT_UNMUTE_DEBOUNCE_MS
            }
        }

        scrollSettingsTo(ScifyTestTags.SETTINGS_BT_COMPAT_SWITCH)
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_BT_COMPAT_SWITCH).performClick()
        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                appContainer().settingsRepository.settings.first().bluetoothCompatMode
            }
        }
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_BT_COMPAT_SWITCH).performClick()
        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                !appContainer().settingsRepository.settings.first().bluetoothCompatMode
            }
        }

        scrollSettingsTo(ScifyTestTags.SETTINGS_AUTOLAUNCH_SWITCH)
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_AUTOLAUNCH_SWITCH).performClick()
        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                appContainer().settingsRepository.settings.first().autoLaunchSpotifyOnActivate
            }
        }
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_AUTOLAUNCH_SWITCH).performClick()
        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                !appContainer().settingsRepository.settings.first().autoLaunchSpotifyOnActivate
            }
        }

        // 4. Runtime EN/ID locale switching and persistence across Activity recreation
        scrollSettingsTo(ScifyTestTags.SETTINGS_LANG_ID)
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_LANG_ID).performClick()

        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                appContainer().settingsRepository.settings.first().appLanguage == AppLanguage.Indonesian
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            runCatching {
                composeRule.onAllNodesWithText("Pengaturan").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("Beranda").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("Aktivitas").fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        scenario?.recreate()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            runCatching {
                composeRule.onAllNodesWithText("Pengaturan").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("Beranda").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("Aktivitas").fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        composeRule.onAllNodesWithText("Pengaturan").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Beranda").assertIsDisplayed()
        composeRule.onNodeWithText("Aktivitas").assertIsDisplayed()

        composeRule.onNodeWithTag(ScifyTestTags.NAV_SETTINGS).performClick()
        scrollSettingsTo(ScifyTestTags.SETTINGS_LANG_EN)
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_LANG_EN).performClick()

        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                appContainer().settingsRepository.settings.first().appLanguage == AppLanguage.English
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            runCatching {
                composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("Home").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("Activity").fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        composeRule.onAllNodesWithText("Settings").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Home").assertIsDisplayed()
        composeRule.onNodeWithText("Activity").assertIsDisplayed()

        // 4b. Creator credit visible inside About Scify card
        scrollSettingsTo(ScifyTestTags.SETTINGS_CREATED_BY)
        composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_CREATED_BY).assertIsDisplayed()

        // 5. Activity screen verification
        ensureActivityRecordExists()

        composeRule.onNodeWithTag(ScifyTestTags.NAV_ACTIVITY).performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag(ScifyTestTags.ACTIVITY_STATS_CARD)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_STATS_CARD).assertIsDisplayed()
        scrollActivityTo(ScifyTestTags.ACTIVITY_CHART)
        composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_CHART).assertIsDisplayed()

        scrollActivityTo(ScifyTestTags.ACTIVITY_LOG_LIST)
        composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_LOG_LIST).assertIsDisplayed()

        scrollActivityTo(ScifyTestTags.ACTIVITY_COPY_LOGS_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_COPY_LOGS_BTN).performClick()
        composeRule.waitForIdle()
        waitUntilCondition(timeoutMs = 5_000L) {
            readClipboardText().isNotBlank()
        }

        scrollActivityTo(ScifyTestTags.ACTIVITY_CLEAR_LOGS_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_CLEAR_LOGS_BTN).performClick()
        scrollActivityTo(ScifyTestTags.ACTIVITY_EMPTY_LOGS)
        composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_EMPTY_LOGS).assertIsDisplayed()

        scrollActivityTo(ScifyTestTags.ACTIVITY_RESET_STATS_BTN)
        composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_RESET_STATS_BTN).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ScifyTestTags.ACTIVITY_CONFIRM_RESET_BTN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_CONFIRM_RESET_BTN).performClick()

        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                val stats = appContainer().activityRepository.statistics.first()
                stats.allTimeMutedSegments == 0 && stats.sessionMutedSegments == 0
            }
        }

        // 6. 200% font scale stability check across all three tabs
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            E2ETestHelpers.runShellCommand(instrumentation, "settings put system font_scale 2.0")
            composeRule.waitForIdle()
            assertTrue(
                "font_scale did not apply 2.0x",
                E2ETestHelpers.waitUntil(timeoutMs = 3_000L) {
                    Settings.System.getFloat(context.contentResolver, Settings.System.FONT_SCALE, 1.0f) >= 1.99f
                },
            )

            composeRule.onNodeWithTag(ScifyTestTags.NAV_HOME).performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithTag(ScifyTestTags.HOME_ACTIVATE_BTN)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            composeRule.onNodeWithTag(ScifyTestTags.HOME_SCREEN).assertIsDisplayed()
            composeRule.onNodeWithTag(ScifyTestTags.HOME_ACTIVATE_BTN)
                .performScrollTo()
                .assertIsDisplayed()

            composeRule.onNodeWithTag(ScifyTestTags.NAV_ACTIVITY).performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithTag(ScifyTestTags.ACTIVITY_STATS_CARD)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_SCREEN).assertIsDisplayed()
            composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_STATS_CARD).assertIsDisplayed()

            composeRule.onNodeWithTag(ScifyTestTags.NAV_SETTINGS).performClick()
            waitForSettingsReady()
            composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_SCREEN).assertIsDisplayed()
            scrollSettingsTo(ScifyTestTags.SETTINGS_ADD_PATTERN_BTN)
            composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_ADD_PATTERN_BTN).assertIsDisplayed()
        } finally {
            E2ETestHelpers.runShellCommand(
                instrumentation,
                "settings put system font_scale $initialFontScale",
            )
            composeRule.waitForIdle()
        }
    }

    private fun verifyCustomPatternSafeMode() {
        val container = appContainer()
        val persistedPatterns = runBlocking {
            container.settingsRepository.settings.first().customAdPatterns.map { it.toDomain() }
        }

        val blankArtistResult = AdClassifier.classify(
            signal = PlaybackSignal(
                packageName = PlaybackSignal.SPOTIFY_PACKAGE,
                title = "Sponsor Test",
                artist = "",
                album = "",
                mediaId = null,
                durationMs = 180_000L,
                isPlaying = true,
                timestampMs = 1_000L,
                source = SignalSource.Simulated,
            ),
            previous = PlaybackClassification.Idle,
            patterns = persistedPatterns,
        )
        assertEquals(PlaybackClassification.AdPlaying, blankArtistResult.classification)
        assertEquals(AdMatchReason.CustomAdPattern, blankArtistResult.reason)

        val realArtistResult = AdClassifier.classify(
            signal = PlaybackSignal(
                packageName = PlaybackSignal.SPOTIFY_PACKAGE,
                title = "Sponsor Test",
                artist = "Coldplay",
                album = "Parachutes",
                mediaId = null,
                durationMs = 180_000L,
                isPlaying = true,
                timestampMs = 2_000L,
                source = SignalSource.Simulated,
            ),
            previous = PlaybackClassification.Idle,
            patterns = persistedPatterns,
        )
        assertEquals(PlaybackClassification.TrackPlaying, realArtistResult.classification)
        assertEquals(AdMatchReason.NotAnAd, realArtistResult.reason)

        val coordinator = container.protectionCoordinator
        coordinator.activate()
        assertTrue(
            "ProtectionState did not become Active: ${coordinator.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 25L) {
                coordinator.uiState.value.protectionState == ProtectionState.Active
            },
        )

        // Allow any pending NotificationListener bind from prior tests to settle before synthetic emissions.
        android.os.SystemClock.sleep(300L)
        E2ETestHelpers.stopExternalSpotifyForSyntheticTest(
            InstrumentationRegistry.getInstrumentation(),
            audioManager,
        )

        SimulatedSpotifyHarness.emitTrackPlaying(
            context,
            title = "Sponsor Test",
            artist = "Coldplay",
            album = "Parachutes",
            durationMs = 180_000L,
            source = SignalSource.Simulated,
        )
        assertTrue(
            "Track signal did not stick; actual uiState=${coordinator.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 25L) {
                coordinator.uiState.value.currentTitle == "Sponsor Test" &&
                    coordinator.uiState.value.currentArtist == "Coldplay"
            },
        )
        assertEquals(PlaybackClassification.TrackPlaying, coordinator.uiState.value.classification)
        assertFalse(audioManager.isStreamMute(AudioManager.STREAM_MUSIC))

        SimulatedSpotifyHarness.emitTrackPlaying(
            context,
            title = "Sponsor Test",
            artist = "",
            album = "",
            durationMs = 180_000L,
            source = SignalSource.Simulated,
        )
        assertTrue(
            "Ad mute did not trigger; actual uiState=${coordinator.uiState.value}",
            E2ETestHelpers.waitUntil(timeoutMs = 5_000L, pollIntervalMs = 25L) {
                coordinator.uiState.value.classification == PlaybackClassification.AdPlaying &&
                    audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
            },
        )
        assertEquals(AdMatchReason.CustomAdPattern, coordinator.uiState.value.lastReason)

        coordinator.stop()
        waitUntilCondition(timeoutMs = 5_000L) {
            coordinator.uiState.value.protectionState == ProtectionState.Stopped &&
                !audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        }
    }

    private fun ensureActivityRecordExists() {
        val container = appContainer()
        val hasExisting = runBlocking {
            container.activityRepository.diagnostics.first().isNotEmpty() &&
                container.activityRepository.statistics.first().allTimeMutedSegments > 0
        }
        if (hasExisting) return

        val coordinator = container.protectionCoordinator
        coordinator.activate()
        waitUntilCondition(timeoutMs = 5_000L) {
            coordinator.uiState.value.protectionState == ProtectionState.Active
        }

        SimulatedSpotifyHarness.emitAdPlaying(
            context,
            title = "Advertisement",
            artist = "",
            album = "",
            mediaId = "spotify:ad:settings_e2e_1",
            durationMs = 30_000L,
            source = SignalSource.Simulated,
        )
        waitUntilCondition(timeoutMs = 5_000L) {
            runBlocking {
                container.activityRepository.diagnostics.first().isNotEmpty() &&
                    container.activityRepository.statistics.first().allTimeMutedSegments > 0
            }
        }

        coordinator.stop()
        waitUntilCondition(timeoutMs = 5_000L) {
            coordinator.uiState.value.protectionState == ProtectionState.Stopped &&
                !audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        }
    }

    private fun waitForSettingsReady() {
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            runCatching {
                composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_SCREEN)
                    .performScrollToNode(hasTestTag(ScifyTestTags.SETTINGS_DEBOUNCE_SLIDER))
                true
            }.getOrDefault(false)
        }
    }

    private fun scrollSettingsTo(tag: String) {
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            runCatching {
                composeRule.onNodeWithTag(ScifyTestTags.SETTINGS_SCREEN)
                    .performScrollToNode(hasTestTag(tag))
                true
            }.getOrDefault(false)
        }
        runCatching {
            composeRule.onNodeWithTag(tag).performScrollTo()
        }
    }

    private fun scrollActivityTo(tag: String) {
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            runCatching {
                composeRule.onNodeWithTag(ScifyTestTags.ACTIVITY_SCREEN)
                    .performScrollToNode(hasTestTag(tag))
                true
            }.getOrDefault(false)
        }
        runCatching {
            composeRule.onNodeWithTag(tag).performScrollTo()
        }
    }

    private fun readClipboardText(): String {
        val result = AtomicReference("")
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip
            val itemText = if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
            } else {
                ""
            }
            result.set(itemText)
        }
        return result.get()
    }

    private fun resetAppState() {
        val container = appContainer()
        container.protectionCoordinator.stop()
        restoreUnmutedAudio()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
        }

        runBlocking {
            val settingsRepo = container.settingsRepository
            settingsRepo.setThemeMode(ThemeMode.Dark)
            settingsRepo.setAppLanguage(AppLanguage.English)
            settingsRepo.setUnmuteDebounceMs(DetectionSettings.DEFAULT_UNMUTE_DEBOUNCE_MS)
            settingsRepo.setBluetoothCompatMode(false)
            settingsRepo.setAutoLaunchSpotifyOnActivate(false)
            settingsRepo.setOnboardingCompleted(true)
            val existingPatterns = settingsRepo.settings.first().customAdPatterns
            existingPatterns.forEach { pattern ->
                settingsRepo.deleteCustomPattern(pattern.id)
            }
            settingsRepo.settings.first { s ->
                s.themeMode == ThemeMode.Dark &&
                    s.appLanguage == AppLanguage.English &&
                    s.unmuteDebounceMs == DetectionSettings.DEFAULT_UNMUTE_DEBOUNCE_MS &&
                    !s.bluetoothCompatMode &&
                    !s.autoLaunchSpotifyOnActivate &&
                    s.onboardingCompleted &&
                    s.customAdPatterns.isEmpty()
            }
        }
        waitUntilCondition(timeoutMs = 3_000L) {
            val synced = container.protectionCoordinator.currentDetectionSettings()
            synced.unmuteDebounceMs == DetectionSettings.DEFAULT_UNMUTE_DEBOUNCE_MS &&
                !synced.bluetoothCompatMode &&
                synced.customAdPatterns.isEmpty()
        }
    }

    private fun restoreUnmutedAudio() {
        E2ETestHelpers.safeUnmuteAndBaselineMusicVolume(audioManager)
    }

    private fun appContainer() = ScifyApplication.from(context).container

    private fun waitUntilCondition(timeoutMs: Long, condition: () -> Boolean) {
        assertTrue(
            "Condition was not satisfied within $timeoutMs ms",
            E2ETestHelpers.waitUntil(timeoutMs = timeoutMs, pollIntervalMs = 50L, predicate = condition),
        )
    }
}
