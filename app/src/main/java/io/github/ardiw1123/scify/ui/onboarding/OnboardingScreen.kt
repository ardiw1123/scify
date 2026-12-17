package io.github.ardiw1123.scify.ui.onboarding

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.platform.oem.OemBatteryIntents
import io.github.ardiw1123.scify.platform.permission.PermissionChecker
import io.github.ardiw1123.scify.platform.spotify.SpotifyBridge
import io.github.ardiw1123.scify.ui.ScifyTestTags
import io.github.ardiw1123.scify.ui.components.ScifyButtonVariant
import io.github.ardiw1123.scify.ui.components.ScifyCard
import io.github.ardiw1123.scify.ui.components.ScifyPillButton
import io.github.ardiw1123.scify.ui.theme.ScifyShapes
import io.github.ardiw1123.scify.ui.theme.ScifyTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    permissionChecker: PermissionChecker,
    oemBatteryIntents: OemBatteryIntents,
    spotifyBridge: SpotifyBridge,
    onContinueToHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    var status by remember { mutableStateOf(permissionChecker.checkStatus()) }
    var requestedPostNotifications by rememberSaveable { mutableStateOf(false) }
    var hadRationaleBeforeRequest by remember { mutableStateOf(false) }
    var spotifyMissingFeedback by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        status = permissionChecker.checkStatus()
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shouldShowRationaleNow = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(
                    it,
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            } ?: false
            if (!hadRationaleBeforeRequest && !shouldShowRationaleNow) {
                launchIntentSafely(context, permissionChecker.createAppNotificationSettingsIntent())
            }
        }
    }

    DisposableEffect(lifecycleOwner, permissionChecker) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                status = permissionChecker.checkStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val requiresPostNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .testTag(ScifyTestTags.ONBOARDING_SCREEN),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = stringResource(R.string.onboarding_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        ScifyCard(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            borderColor = ScifyTheme.extendedColors.outlineSubtle,
        ) {
            Text(
                text = stringResource(R.string.onboarding_offline_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        PermissionChecklistCard(
            title = stringResource(R.string.perm_notification_access_title),
            description = stringResource(R.string.perm_notification_access_desc),
            importanceLabel = stringResource(R.string.onboarding_badge_required),
            statusLabel = stringResource(
                if (status.notificationAccessGranted) {
                    R.string.onboarding_status_granted
                } else {
                    R.string.onboarding_status_missing
                },
            ),
            isPositiveStatus = status.notificationAccessGranted,
            isNeutralStatus = false,
            buttonLabel = stringResource(R.string.perm_notification_access_btn),
            buttonVariant = if (status.notificationAccessGranted) {
                ScifyButtonVariant.Tonal
            } else {
                ScifyButtonVariant.Secondary
            },
            buttonTag = ScifyTestTags.PERM_NOTIFICATION_ACCESS_BTN,
            onActionClick = {
                launchIntentSafely(context, permissionChecker.createNotificationAccessIntent())
            },
        )

        PermissionChecklistCard(
            title = stringResource(R.string.perm_post_notifications_title),
            description = stringResource(R.string.perm_post_notifications_desc),
            importanceLabel = stringResource(
                if (requiresPostNotifications) {
                    R.string.onboarding_badge_required
                } else {
                    R.string.onboarding_status_not_required
                },
            ),
            statusLabel = when {
                !requiresPostNotifications -> stringResource(R.string.onboarding_status_not_required)
                status.postNotificationsGranted -> stringResource(R.string.onboarding_status_granted)
                else -> stringResource(R.string.onboarding_status_missing)
            },
            isPositiveStatus = requiresPostNotifications && status.postNotificationsGranted,
            isNeutralStatus = !requiresPostNotifications,
            buttonLabel = stringResource(R.string.perm_post_notifications_btn),
            buttonVariant = if (status.postNotificationsGranted) {
                ScifyButtonVariant.Tonal
            } else {
                ScifyButtonVariant.Secondary
            },
            buttonTag = ScifyTestTags.PERM_POST_NOTIFICATIONS_BTN,
            onActionClick = {
                if (!requiresPostNotifications) {
                    launchIntentSafely(
                        context,
                        permissionChecker.createAppNotificationSettingsIntent(),
                    )
                } else {
                    val shouldShowRationale = activity?.let {
                        ActivityCompat.shouldShowRequestPermissionRationale(
                            it,
                            Manifest.permission.POST_NOTIFICATIONS,
                        )
                    } ?: false
                    if (!requestedPostNotifications || shouldShowRationale) {
                        hadRationaleBeforeRequest = shouldShowRationale
                        requestedPostNotifications = true
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        launchIntentSafely(
                            context,
                            permissionChecker.createAppNotificationSettingsIntent(),
                        )
                    }
                }
            },
        )

        PermissionChecklistCard(
            title = stringResource(R.string.perm_battery_title),
            description = stringResource(R.string.perm_battery_desc),
            importanceLabel = stringResource(R.string.onboarding_badge_recommended),
            statusLabel = stringResource(
                if (status.batteryOptimizationIgnored) {
                    R.string.onboarding_status_granted
                } else {
                    R.string.onboarding_status_missing
                },
            ),
            isPositiveStatus = status.batteryOptimizationIgnored,
            isNeutralStatus = false,
            buttonLabel = stringResource(R.string.perm_battery_btn),
            buttonVariant = ScifyButtonVariant.Tonal,
            buttonTag = ScifyTestTags.PERM_BATTERY_BTN,
            onActionClick = {
                if (!oemBatteryIntents.openBatterySettings()) {
                    launchIntentSafely(
                        context,
                        permissionChecker.createBatteryOptimizationIntent(),
                    )
                }
            },
        )

        PermissionChecklistCard(
            title = stringResource(R.string.perm_spotify_broadcast_title),
            description = stringResource(R.string.perm_spotify_broadcast_desc),
            importanceLabel = stringResource(R.string.onboarding_badge_optional),
            statusLabel = null,
            isPositiveStatus = false,
            isNeutralStatus = true,
            buttonLabel = stringResource(R.string.perm_spotify_broadcast_btn),
            buttonVariant = ScifyButtonVariant.Tonal,
            buttonTag = ScifyTestTags.PERM_SPOTIFY_BROADCAST_BTN,
            extraNote = if (spotifyMissingFeedback) {
                stringResource(R.string.home_spotify_not_installed)
            } else {
                null
            },
            onActionClick = {
                spotifyMissingFeedback = !spotifyBridge.openSpotify()
            },
        )

        Spacer(modifier = Modifier.height(4.dp))

        if (!status.allRequiredGranted) {
            Text(
                text = stringResource(R.string.onboarding_locked_hint),
                style = MaterialTheme.typography.bodySmall,
                color = ScifyTheme.extendedColors.adAmberText,
            )
        }

        ScifyPillButton(
            text = stringResource(R.string.onboarding_continue_btn),
            onClick = onContinueToHome,
            enabled = status.allRequiredGranted,
            variant = ScifyButtonVariant.Primary,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ScifyTestTags.ONBOARDING_CONTINUE_BTN),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PermissionChecklistCard(
    title: String,
    description: String,
    importanceLabel: String,
    statusLabel: String?,
    isPositiveStatus: Boolean,
    isNeutralStatus: Boolean,
    buttonLabel: String,
    buttonVariant: ScifyButtonVariant,
    buttonTag: String,
    onActionClick: () -> Unit,
    extraNote: String? = null,
) {
    val extended = ScifyTheme.extendedColors
    ScifyCard {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            InlineTagChip(
                text = importanceLabel,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (statusLabel != null) {
                val chipContainer = when {
                    isPositiveStatus -> MaterialTheme.colorScheme.surfaceContainerHigh
                    isNeutralStatus -> MaterialTheme.colorScheme.surfaceContainerHigh
                    else -> extended.adAmberContainer
                }
                val chipContent = when {
                    isPositiveStatus -> extended.primaryText
                    isNeutralStatus -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> extended.adAmberText
                }
                InlineTagChip(
                    text = statusLabel,
                    containerColor = chipContainer,
                    contentColor = chipContent,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (extraNote != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = extraNote,
                style = MaterialTheme.typography.bodySmall,
                color = extended.errorText,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        ScifyPillButton(
            text = buttonLabel,
            onClick = onActionClick,
            variant = buttonVariant,
            modifier = Modifier.testTag(buttonTag),
        )
    }
}

@Composable
private fun InlineTagChip(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Surface(
        shape = ScifyShapes.InputOrChip,
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

private fun launchIntentSafely(context: Context, intent: Intent) {
    runCatching {
        context.startActivity(intent)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
