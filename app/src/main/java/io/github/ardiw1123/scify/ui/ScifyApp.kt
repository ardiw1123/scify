package io.github.ardiw1123.scify.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.data.ThemeMode
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.ui.activity.ActivityScreen
import io.github.ardiw1123.scify.ui.home.HomeScreen
import io.github.ardiw1123.scify.ui.onboarding.OnboardingScreen
import io.github.ardiw1123.scify.ui.player.PlayerScreen
import io.github.ardiw1123.scify.ui.settings.SettingsScreen
import io.github.ardiw1123.scify.ui.theme.ScifyTheme
import kotlinx.coroutines.launch

private enum class ScifyTab {
    Home,
    Player,
    Activity,
    Settings,
}

@Composable
fun ScifyApp(
    container: ScifyAppContainer,
    modifier: Modifier = Modifier,
) {
    val loadedSettings by container.settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = null,
    )
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    var permissionStatus by remember {
        mutableStateOf(container.permissionChecker.checkStatus())
    }
    var userRequestedPermissionGate by rememberSaveable {
        mutableStateOf(false)
    }
    var currentTab by rememberSaveable {
        mutableStateOf(ScifyTab.Home)
    }

    DisposableEffect(lifecycleOwner, container.permissionChecker) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = container.permissionChecker.checkStatus()
                permissionStatus = updated
                if (!updated.allRequiredGranted) {
                    val webPlayerInitialized = container.webPlayerController.uiState.value.initialized
                    if (container.protectionCoordinator.uiState.value.protectionState != ProtectionState.Stopped ||
                        container.protectionCoordinator.webPlayerProtectionState.value.autoMuteEnabled ||
                        webPlayerInitialized
                    ) {
                        container.protectionCoordinator.onPermissionRevoked()
                    }
                    if (webPlayerInitialized) {
                        container.webPlayerController.stopSession()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val settings = loadedSettings
    if (settings == null) {
        ScifyTheme(themeMode = ThemeMode.Dark) {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            )
        }
        return
    }

    val showOnboarding = !settings.onboardingCompleted ||
        !permissionStatus.allRequiredGranted ||
        userRequestedPermissionGate

    BackHandler(
        enabled = userRequestedPermissionGate &&
            settings.onboardingCompleted &&
            permissionStatus.allRequiredGranted,
    ) {
        userRequestedPermissionGate = false
    }

    ScifyTheme(themeMode = settings.themeMode) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!showOnboarding) {
                    ScifyBottomNavigationBar(
                        currentTab = currentTab,
                        onSelectTab = { currentTab = it },
                    )
                }
            },
        ) { innerPadding ->
            if (showOnboarding) {
                OnboardingScreen(
                    permissionChecker = container.permissionChecker,
                    oemBatteryIntents = container.oemBatteryIntents,
                    spotifyBridge = container.spotifyBridge,
                    onContinueToHome = {
                        val latest = container.permissionChecker.checkStatus()
                        permissionStatus = latest
                        if (latest.allRequiredGranted) {
                            userRequestedPermissionGate = false
                            coroutineScope.launch {
                                container.settingsRepository.setOnboardingCompleted(true)
                            }
                        }
                    },
                    modifier = Modifier.padding(innerPadding),
                )
            } else {
                val contentModifier = Modifier.padding(innerPadding)
                when (currentTab) {
                    ScifyTab.Home -> HomeScreen(
                        container = container,
                        onNavigateToPermissions = {
                            userRequestedPermissionGate = true
                        },
                        modifier = contentModifier,
                    )

                    ScifyTab.Player -> PlayerScreen(
                        container = container,
                        modifier = contentModifier,
                    )

                    ScifyTab.Activity -> ActivityScreen(
                        container = container,
                        modifier = contentModifier,
                    )

                    ScifyTab.Settings -> SettingsScreen(
                        container = container,
                        onOpenPermissions = {
                            userRequestedPermissionGate = true
                        },
                        modifier = contentModifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScifyBottomNavigationBar(
    currentTab: ScifyTab,
    onSelectTab: (ScifyTab) -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    Column {
        HorizontalDivider(
            thickness = 1.dp,
            color = extended.outlineSubtle,
        )
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
        ) {
            val itemColors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                selectedTextColor = extended.primaryText,
                indicatorColor = MaterialTheme.colorScheme.primary,
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            NavigationBarItem(
                selected = currentTab == ScifyTab.Home,
                onClick = { onSelectTab(ScifyTab.Home) },
                icon = {
                    val tint = if (currentTab == ScifyTab.Home) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    NavTabIcon(tab = ScifyTab.Home, tint = tint)
                },
                label = {
                    Text(
                        text = stringResource(R.string.nav_home),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = itemColors,
                modifier = Modifier.testTag(ScifyTestTags.NAV_HOME),
            )

            NavigationBarItem(
                selected = currentTab == ScifyTab.Player,
                onClick = { onSelectTab(ScifyTab.Player) },
                icon = {
                    val tint = if (currentTab == ScifyTab.Player) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    NavTabIcon(tab = ScifyTab.Player, tint = tint)
                },
                label = {
                    Text(
                        text = stringResource(R.string.nav_player),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = itemColors,
                modifier = Modifier.testTag(ScifyTestTags.NAV_PLAYER),
            )

            NavigationBarItem(
                selected = currentTab == ScifyTab.Activity,
                onClick = { onSelectTab(ScifyTab.Activity) },
                icon = {
                    val tint = if (currentTab == ScifyTab.Activity) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    NavTabIcon(tab = ScifyTab.Activity, tint = tint)
                },
                label = {
                    Text(
                        text = stringResource(R.string.nav_activity),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = itemColors,
                modifier = Modifier.testTag(ScifyTestTags.NAV_ACTIVITY),
            )

            NavigationBarItem(
                selected = currentTab == ScifyTab.Settings,
                onClick = { onSelectTab(ScifyTab.Settings) },
                icon = {
                    val tint = if (currentTab == ScifyTab.Settings) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    NavTabIcon(tab = ScifyTab.Settings, tint = tint)
                },
                label = {
                    Text(
                        text = stringResource(R.string.nav_settings),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = itemColors,
                modifier = Modifier.testTag(ScifyTestTags.NAV_SETTINGS),
            )
        }
    }
}

@Composable
private fun NavTabIcon(
    tab: ScifyTab,
    tint: Color,
) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.10f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (tab) {
            ScifyTab.Home -> {
                val shield = Path().apply {
                    moveTo(w * 0.50f, h * 0.08f)
                    lineTo(w * 0.86f, h * 0.22f)
                    lineTo(w * 0.86f, h * 0.52f)
                    cubicTo(w * 0.86f, h * 0.74f, w * 0.68f, h * 0.88f, w * 0.50f, h * 0.94f)
                    cubicTo(w * 0.32f, h * 0.88f, w * 0.14f, h * 0.74f, w * 0.14f, h * 0.52f)
                    lineTo(w * 0.14f, h * 0.22f)
                    close()
                }
                drawPath(path = shield, color = tint, style = stroke)
                drawLine(
                    color = tint,
                    start = Offset(w * 0.34f, h * 0.52f),
                    end = Offset(w * 0.46f, h * 0.64f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.46f, h * 0.64f),
                    end = Offset(w * 0.68f, h * 0.40f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }

            ScifyTab.Player -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.12f, h * 0.14f),
                    size = Size(w * 0.76f, h * 0.72f),
                    cornerRadius = CornerRadius(w * 0.18f, w * 0.18f),
                    style = stroke,
                )
                val playTriangle = Path().apply {
                    moveTo(w * 0.40f, h * 0.34f)
                    lineTo(w * 0.68f, h * 0.50f)
                    lineTo(w * 0.40f, h * 0.66f)
                    close()
                }
                drawPath(path = playTriangle, color = tint)
            }

            ScifyTab.Activity -> {
                val barW = w * 0.18f
                val corner = CornerRadius(w * 0.05f, w * 0.05f)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.52f),
                    size = Size(barW, h * 0.34f),
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.41f, h * 0.20f),
                    size = Size(barW, h * 0.66f),
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.68f, h * 0.36f),
                    size = Size(barW, h * 0.50f),
                    cornerRadius = corner,
                )
            }

            ScifyTab.Settings -> {
                val trackStroke = strokeWidth
                drawLine(
                    color = tint,
                    start = Offset(w * 0.12f, h * 0.28f),
                    end = Offset(w * 0.88f, h * 0.28f),
                    strokeWidth = trackStroke,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.11f,
                    center = Offset(w * 0.34f, h * 0.28f),
                )

                drawLine(
                    color = tint,
                    start = Offset(w * 0.12f, h * 0.52f),
                    end = Offset(w * 0.88f, h * 0.52f),
                    strokeWidth = trackStroke,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.11f,
                    center = Offset(w * 0.68f, h * 0.52f),
                )

                drawLine(
                    color = tint,
                    start = Offset(w * 0.12f, h * 0.76f),
                    end = Offset(w * 0.88f, h * 0.76f),
                    strokeWidth = trackStroke,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.11f,
                    center = Offset(w * 0.46f, h * 0.76f),
                )
            }
        }
    }
}
