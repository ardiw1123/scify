package io.github.ardiw1123.scify.e2e

import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ardiw1123.scify.MainActivity
import io.github.ardiw1123.scify.ScifyApplication
import io.github.ardiw1123.scify.ui.ScifyTestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PermissionGateE2ETest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        E2ETestHelpers.wakeAndDismissKeyguard(InstrumentationRegistry.getInstrumentation())
    }

    @After
    fun tearDown() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        runCatching {
            scenario?.close()
        }
        scenario = null
        E2ETestHelpers.grantRequiredPermissions(instrumentation)
        runCatching {
            val container = ScifyApplication.from(instrumentation.targetContext).container
            runBlocking {
                container.settingsRepository.setOnboardingCompleted(true)
                container.settingsRepository.settings.first { it.onboardingCompleted }
            }
        }
    }

    @Test
    fun firstLaunchShowsSetupChecklistAndPersistsContinue() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val container = ScifyApplication.from(instrumentation.targetContext).container
        E2ETestHelpers.grantRequiredPermissions(instrumentation)
        runBlocking {
            container.settingsRepository.setOnboardingCompleted(false)
            container.settingsRepository.settings.first { !it.onboardingCompleted }
        }

        val launched = ActivityScenario.launch(MainActivity::class.java)
        scenario = launched

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule
                .onAllNodesWithTag(ScifyTestTags.ONBOARDING_SCREEN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ScifyTestTags.PERM_SPOTIFY_BROADCAST_BTN).assertIsDisplayed()
        composeRule.onNodeWithTag(ScifyTestTags.ONBOARDING_CONTINUE_BTN)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule
                .onAllNodesWithTag(ScifyTestTags.HOME_SCREEN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        runBlocking {
            container.settingsRepository.settings.first { it.onboardingCompleted }
        }

        launched.close()
        scenario = null

        val relaunched = ActivityScenario.launch(MainActivity::class.java)
        scenario = relaunched
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule
                .onAllNodesWithTag(ScifyTestTags.HOME_SCREEN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ScifyTestTags.ONBOARDING_SCREEN).assertDoesNotExist()
    }

    @Test
    fun permissionGateBlocksHomeUntilRequiredPermissionsGranted() {
        assumeTrue(
            "POST_NOTIFICATIONS runtime gate requires Android 13+",
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetContext = instrumentation.targetContext
        val container = ScifyApplication.from(targetContext).container

        E2ETestHelpers.revokeNotificationPermission(instrumentation)
        E2ETestHelpers.waitUntil(timeoutMs = 3_000L) {
            !container.permissionChecker.checkStatus().postNotificationsGranted
        }

        val launched = ActivityScenario.launch(MainActivity::class.java)
        scenario = launched

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule
                .onAllNodesWithTag(ScifyTestTags.ONBOARDING_SCREEN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(ScifyTestTags.ONBOARDING_SCREEN).assertIsDisplayed()
        composeRule.onNodeWithTag(ScifyTestTags.ONBOARDING_CONTINUE_BTN)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeRule.onNodeWithTag(ScifyTestTags.HOME_SCREEN).assertDoesNotExist()

        E2ETestHelpers.grantRequiredPermissions(instrumentation)
        assertTrue(
            "Required permissions did not propagate in time",
            E2ETestHelpers.waitUntil(timeoutMs = 3_000L) {
                container.permissionChecker.checkStatus().allRequiredGranted
            },
        )

        launched.moveToState(Lifecycle.State.STARTED)
        launched.moveToState(Lifecycle.State.RESUMED)

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeRule.onNodeWithTag(ScifyTestTags.ONBOARDING_CONTINUE_BTN)
                    .performScrollTo()
                    .assertIsEnabled()
                true
            }.getOrDefault(false)
        }

        composeRule.onNodeWithTag(ScifyTestTags.ONBOARDING_CONTINUE_BTN)
            .performScrollTo()
            .performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule
                .onAllNodesWithTag(ScifyTestTags.HOME_SCREEN)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ScifyTestTags.HOME_SCREEN).assertIsDisplayed()
    }
}
