package io.github.ardiw1123.scify.e2e

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.ardiw1123.scify.MainActivity
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.debug.SimulatedSpotifyBroadcastReceiver
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.service.ScifyForegroundService
import io.github.ardiw1123.scify.ui.ScifyTestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class ForegroundServicePersistenceE2ETest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context
    private lateinit var uiDevice: UiDevice
    private lateinit var audioManager: AudioManager
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        context = instrumentation.targetContext
        uiDevice = UiDevice.getInstance(instrumentation)
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        E2ETestHelpers.wakeAndDismissKeyguard(instrumentation)
        E2ETestHelpers.stopExternalSpotifyForSyntheticTest(instrumentation, audioManager)
        E2ETestHelpers.grantRequiredPermissions(instrumentation)
        ensureEnglishLocale()
        resetAudioAndProtection()
        waitUntilCondition(timeoutMs = 5_000L) {
            appContainer().permissionChecker.checkStatus().allRequiredGranted
        }
    }

    @After
    fun tearDown() {
        runCatching {
            scenario?.close()
        }
        scenario = null
        runCatching {
            appContainer().protectionCoordinator.stop()
        }
        restoreUnmutedAudio()
        runCatching {
            uiDevice.pressHome()
            uiDevice.waitForIdle()
        }
    }

    @Test
    fun foregroundServicePersistsAfterRecentsRemovalAndStopsFromNotificationAction() {
        val activeScenario = ActivityScenario.launch(MainActivity::class.java)
        scenario = activeScenario

        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag(ScifyTestTags.HOME_ACTIVATE_BTN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(ScifyTestTags.HOME_ACTIVATE_BTN).assertIsDisplayed()
        composeRule.onNodeWithTag(ScifyTestTags.HOME_ACTIVATE_BTN).performClick()

        val coordinator = appContainer().protectionCoordinator
        waitUntilCondition(timeoutMs = 5_000L) {
            coordinator.uiState.value.protectionState == ProtectionState.Active
        }

        verifyForegroundNotificationPendingIntents(
            expectedTitle = "Monitoring Spotify",
            expectedActions = listOf("Pause", "Stop"),
        )

        uiDevice.openNotification()
        val monitoringText = findNotificationHeader("Monitoring Spotify")
        assertNotNull("Expected Monitoring Spotify notification in shade", monitoringText)

        val pauseAction = findNotificationAction(
            headerText = "Monitoring Spotify",
            actionLabel = "Pause",
        )
        assertNotNull("Expected Pause action button in notification shade", pauseAction)
        assertTrue("Pause action must be clickable", pauseAction!!.isClickable)

        val stopAction = findNotificationAction(
            headerText = "Monitoring Spotify",
            actionLabel = "Stop",
        )
        assertNotNull("Expected Stop action button in notification shade", stopAction)
        assertTrue("Stop action must be clickable", stopAction!!.isClickable)

        uiDevice.pressHome()
        uiDevice.waitForIdle()

        activeScenario.onActivity { activity ->
            activity.finishAndRemoveTask()
        }
        activeScenario.close()
        scenario = null
        SystemClock.sleep(500L)

        assertTrue(
            "Foreground notification should remain posted after MainActivity task removal",
            hasActiveForegroundNotification(),
        )

        E2ETestHelpers.runShellCommand(
            InstrumentationRegistry.getInstrumentation(),
            "am broadcast -a ${SimulatedSpotifyBroadcastReceiver.ACTION_SIMULATE_SIGNAL} " +
                "-p ${E2ETestHelpers.PACKAGE_NAME} " +
                "--es title Advertisement " +
                "--es artist \"\" " +
                "--es media_id spotify:ad:recents1 " +
                "--el duration_ms 30000 " +
                "--ez is_playing true",
        )

        waitUntilCondition(timeoutMs = 5_000L) {
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        }
        assertTrue(
            "STREAM_MUSIC should be muted when ad arrives after task removal",
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC),
        )

        uiDevice.openNotification()
        val adMutedText = findNotificationHeader("Ad muted")
        assertNotNull("Expected Ad muted notification in shade", adMutedText)

        val stopDuringAd = findNotificationAction(
            headerText = "Ad muted",
            actionLabel = "Stop",
        )
        assertNotNull("Expected Stop action button on Ad muted notification", stopDuringAd)
        stopDuringAd!!.click()

        waitUntilCondition(timeoutMs = 5_000L) {
            coordinator.uiState.value.protectionState == ProtectionState.Stopped &&
                !audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        }

        uiDevice.pressHome()
        uiDevice.waitForIdle()

        assertFalse(
            "STREAM_MUSIC should be restored after tapping Stop notification action",
            audioManager.isStreamMute(AudioManager.STREAM_MUSIC),
        )
    }

    private fun findNotificationHeader(headerText: String): UiObject2? {
        uiDevice.wait(Until.findObject(By.text(headerText)), 4_000L)?.let { return it }
        val midX = uiDevice.displayWidth / 2
        val startY = (uiDevice.displayHeight * 0.70f).toInt()
        val endY = (uiDevice.displayHeight * 0.25f).toInt()
        for (attempt in 0 until 3) {
            uiDevice.swipe(midX, startY, midX, endY, 18)
            uiDevice.waitForIdle()
            uiDevice.wait(Until.findObject(By.text(headerText)), 2_000L)?.let { return it }
        }
        return null
    }

    private fun findNotificationAction(
        headerText: String,
        actionLabel: String,
    ): UiObject2? {
        val pattern = Pattern.compile(Pattern.quote(actionLabel), Pattern.CASE_INSENSITIVE)
        var header = findNotificationHeader(headerText) ?: return null
        val maxCardSpanPx = (uiDevice.displayHeight * 0.40f).toInt().coerceAtLeast(420)

        fun findScopedAction(anchor: UiObject2): UiObject2? {
            val anchorTop = anchor.visibleBounds.top - 40
            return uiDevice.findObjects(By.text(pattern)).firstOrNull { candidate ->
                val bounds = candidate.visibleBounds
                bounds.top >= anchorTop && bounds.bottom <= anchorTop + maxCardSpanPx
            }
        }

        findScopedAction(header)?.let { return it }

        // If Scify notification is near the bottom fold (above Clear All button), scroll the shade up first.
        if (header.visibleBounds.bottom > (uiDevice.displayHeight * 0.62f).toInt()) {
            val midX = uiDevice.displayWidth / 2
            uiDevice.swipe(
                midX,
                (uiDevice.displayHeight * 0.68f).toInt(),
                midX,
                (uiDevice.displayHeight * 0.30f).toInt(),
                18,
            )
            uiDevice.waitForIdle()
            header = uiDevice.findObject(By.text(headerText)) ?: return null
            findScopedAction(header)?.let { return it }
        }

        // Android 12+ SystemUI / HiOS shows an explicit android:id/expand_button on collapsed notifications.
        val headerBounds = header.visibleBounds
        val expandBtn = uiDevice.findObjects(By.res("android:id/expand_button")).firstOrNull { btn ->
            val btnCenterY = btn.visibleBounds.centerY()
            val desc = btn.contentDescription.orEmpty()
            btnCenterY >= headerBounds.top - 100 &&
                btnCenterY <= headerBounds.bottom + 120 &&
                !desc.contains("Collapse", ignoreCase = true)
        }
        if (expandBtn != null && expandBtn.isClickable) {
            expandBtn.click()
            SystemClock.sleep(350L)
            uiDevice.waitForIdle()
            header = uiDevice.findObject(By.text(headerText)) ?: return null
            findScopedAction(header)?.let { return it }

            // Scroll once more in case the expanded action row opened just below the shade viewport.
            val midX = uiDevice.displayWidth / 2
            uiDevice.swipe(
                midX,
                (uiDevice.displayHeight * 0.72f).toInt(),
                midX,
                (uiDevice.displayHeight * 0.35f).toInt(),
                18,
            )
            uiDevice.waitForIdle()
            header = uiDevice.findObject(By.text(headerText)) ?: return null
            findScopedAction(header)?.let { return it }
        }

        // Fallback swipe gesture directly on the notification row for OEM SystemUI variations.
        val bounds = header.visibleBounds
        uiDevice.swipe(
            bounds.centerX(),
            bounds.centerY(),
            bounds.centerX(),
            bounds.centerY() + 300,
            20,
        )
        uiDevice.waitForIdle()
        val refreshedHeader = uiDevice.findObject(By.text(headerText)) ?: return null
        return findScopedAction(refreshedHeader)
    }

    private fun verifyForegroundNotificationPendingIntents(
        expectedTitle: String,
        expectedActions: List<String>,
    ) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        waitUntilCondition(timeoutMs = 5_000L) {
            notificationManager.activeNotifications.any {
                it.id == ScifyForegroundService.NOTIFICATION_ID
            }
        }
        val statusBarNotification = notificationManager.activeNotifications.first {
            it.id == ScifyForegroundService.NOTIFICATION_ID
        }
        val notification = statusBarNotification.notification
        val postedTitle = notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)
            ?.toString()
        assertTrue(
            "Expected notification title '$expectedTitle' but was '$postedTitle'",
            postedTitle == expectedTitle,
        )
        assertNotNull("Content PendingIntent must be attached", notification.contentIntent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertTrue("Content PendingIntent must be immutable", notification.contentIntent.isImmutable)
        }

        val actions = notification.actions.orEmpty()
        val actionTitles = actions.mapNotNull { it.title?.toString() }
        for (expected in expectedActions) {
            assertTrue(
                "Expected notification action '$expected' in $actionTitles",
                actionTitles.any { it.equals(expected, ignoreCase = true) },
            )
        }
        for (action in actions) {
            assertNotNull("Notification action PendingIntent must exist", action.actionIntent)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                assertTrue(
                    "Notification action PendingIntent must use FLAG_IMMUTABLE",
                    action.actionIntent.isImmutable,
                )
            }
        }
    }

    private fun hasActiveForegroundNotification(): Boolean {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return notificationManager.activeNotifications.any {
            it.id == ScifyForegroundService.NOTIFICATION_ID
        }
    }

    private fun ensureEnglishLocale() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
        }
        runBlocking {
            appContainer().settingsRepository.setAppLanguage(
                io.github.ardiw1123.scify.data.AppLanguage.English,
            )
            appContainer().settingsRepository.setOnboardingCompleted(true)
            appContainer().settingsRepository.settings.first { it.onboardingCompleted }
        }
    }

    private fun resetAudioAndProtection() {
        appContainer().protectionCoordinator.stop()
        restoreUnmutedAudio()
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
