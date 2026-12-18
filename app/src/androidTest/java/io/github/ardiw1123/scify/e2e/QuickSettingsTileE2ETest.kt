package io.github.ardiw1123.scify.e2e

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.ardiw1123.scify.MainActivity
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.data.AppLanguage
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.service.ScifyTileService
import io.github.ardiw1123.scify.ui.ScifyTestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class QuickSettingsTileE2ETest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context
    private lateinit var uiDevice: UiDevice
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        context = instrumentation.targetContext
        uiDevice = UiDevice.getInstance(instrumentation)

        E2ETestHelpers.wakeAndDismissKeyguard(instrumentation)
        E2ETestHelpers.grantRequiredPermissions(instrumentation)
        ensureEnglishLocale()
        appContainer().protectionCoordinator.stop()
        waitUntilCondition(timeoutMs = 5_000L) {
            appContainer().permissionChecker.checkStatus().allRequiredGranted
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                E2ETestHelpers.runShellCommand(
                    instrumentation,
                    "cmd statusbar add-tile ${E2ETestHelpers.TILE_COMPONENT}",
                )
            }
        }
        SystemClock.sleep(600L)
        ScifyTileService.requestSync(context)
    }

    @After
    fun tearDown() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        runCatching {
            scenario?.close()
        }
        scenario = null
        runCatching {
            appContainer().protectionCoordinator.stop()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                E2ETestHelpers.runShellCommand(
                    instrumentation,
                    "cmd statusbar remove-tile ${E2ETestHelpers.TILE_COMPONENT}",
                )
            }
        }
        runCatching {
            E2ETestHelpers.grantRequiredPermissions(instrumentation)
            SystemClock.sleep(400L)
        }
        runCatching {
            uiDevice.pressHome()
            uiDevice.waitForIdle()
        }
    }

    @Test
    fun tileTogglesProtectionStateWhenPermissionsGranted() {
        // Keep MainActivity in background when toggling the Quick Settings tile so Android 12+ background FGS rules are exercised.
        uiDevice.pressHome()
        uiDevice.waitForIdle()

        val coordinator = appContainer().protectionCoordinator
        assertEquals(ProtectionState.Stopped, coordinator.uiState.value.protectionState)
        ScifyTileService.requestSync(context)
        SystemClock.sleep(400L)

        clickTileUntilCondition(timeoutMs = 6_000L) {
            coordinator.uiState.value.protectionState == ProtectionState.Active
        }
        assertEquals(ProtectionState.Active, coordinator.uiState.value.protectionState)

        clickTileUntilCondition(timeoutMs = 6_000L) {
            coordinator.uiState.value.protectionState == ProtectionState.Stopped
        }
        assertEquals(ProtectionState.Stopped, coordinator.uiState.value.protectionState)
    }

    @Test
    fun tileOpensPermissionGateWithoutCrashWhenPermissionsMissing() {
        assumeTrue(
            "POST_NOTIFICATIONS runtime gate requires Android 13+",
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        uiDevice.pressHome()
        uiDevice.waitForIdle()

        E2ETestHelpers.revokeNotificationPermission(instrumentation)
        waitUntilCondition(timeoutMs = 5_000L) {
            !appContainer().permissionChecker.checkStatus().postNotificationsGranted
        }
        assertFalse(appContainer().permissionChecker.checkStatus().allRequiredGranted)

        ScifyTileService.requestSync(context)
        SystemClock.sleep(400L)

        clickTileUntilCondition(timeoutMs = 8_000L) {
            uiDevice.hasObject(By.pkg(E2ETestHelpers.PACKAGE_NAME))
        }

        val appWindow = uiDevice.wait(Until.findObject(By.pkg(E2ETestHelpers.PACKAGE_NAME)), 5_000L)
        assertNotNull("Expected Scify MainActivity window to open from Quick Settings tile", appWindow)

        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithTag(ScifyTestTags.ONBOARDING_SCREEN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ScifyTestTags.ONBOARDING_SCREEN).assertIsDisplayed()
        composeRule.onNodeWithTag(ScifyTestTags.PERM_POST_NOTIFICATIONS_BTN).assertIsDisplayed()
        assertEquals(
            ProtectionState.Stopped,
            appContainer().protectionCoordinator.uiState.value.protectionState,
        )
    }

    private fun clickTileUntilCondition(
        timeoutMs: Long,
        condition: () -> Boolean,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val output = runCatching {
                E2ETestHelpers.runShellCommand(
                    instrumentation,
                    "cmd statusbar click-tile ${E2ETestHelpers.TILE_COMPONENT}",
                )
            }.getOrDefault("error")

            val shellSucceeded = !output.contains("Unknown", ignoreCase = true) &&
                !output.contains("Exception", ignoreCase = true) &&
                !output.contains("Error", ignoreCase = true)

            if (shellSucceeded && pollCondition(timeoutMs = 3_000L, condition = condition)) {
                return
            }
        }

        uiDevice.openQuickSettings()
        uiDevice.waitForIdle()

        val tilePattern = Pattern.compile("Scify.*", Pattern.CASE_INSENSITIVE)
        var tileObj = uiDevice.wait(Until.findObject(By.text(tilePattern)), 3_000L)
        var swipeAttempts = 0
        while (tileObj == null && swipeAttempts < 4) {
            val width = uiDevice.displayWidth
            val y = (uiDevice.displayHeight * 0.30f).toInt()
            uiDevice.swipe((width * 0.85f).toInt(), y, (width * 0.15f).toInt(), y, 15)
            tileObj = uiDevice.wait(Until.findObject(By.text(tilePattern)), 2_000L)
            swipeAttempts++
        }
        assertNotNull("Could not locate Scify Quick Settings tile", tileObj)
        tileObj!!.click()

        waitUntilCondition(timeoutMs = timeoutMs, condition = condition)
        uiDevice.pressHome()
        uiDevice.waitForIdle()
    }

    private fun ensureEnglishLocale() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
        }
        runBlocking {
            appContainer().settingsRepository.setAppLanguage(AppLanguage.English)
            appContainer().settingsRepository.setOnboardingCompleted(true)
            appContainer().settingsRepository.settings.first { it.onboardingCompleted }
        }
    }

    private fun appContainer() = ScifyApplication.from(context).container

    private fun pollCondition(timeoutMs: Long, condition: () -> Boolean): Boolean {
        return E2ETestHelpers.waitUntil(timeoutMs = timeoutMs, pollIntervalMs = 50L, predicate = condition)
    }

    private fun waitUntilCondition(timeoutMs: Long, condition: () -> Boolean) {
        assertTrue(
            "Condition was not satisfied within $timeoutMs ms",
            pollCondition(timeoutMs = timeoutMs, condition = condition),
        )
    }
}
