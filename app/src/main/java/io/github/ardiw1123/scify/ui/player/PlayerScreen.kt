package io.github.ardiw1123.scify.ui.player

import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.TrackRepeatSnapshot
import io.github.ardiw1123.scify.domain.model.WebPlayerDisplayMode
import io.github.ardiw1123.scify.domain.model.WebPlayerUiState
import io.github.ardiw1123.scify.platform.webplayer.WebPlayerNavigationPolicy
import io.github.ardiw1123.scify.ui.ScifyTestTags
import io.github.ardiw1123.scify.ui.components.ScifyButtonVariant
import io.github.ardiw1123.scify.ui.components.ScifyCard
import io.github.ardiw1123.scify.ui.components.ScifyPillButton
import io.github.ardiw1123.scify.ui.components.StatusBadge
import io.github.ardiw1123.scify.ui.components.StatusBadgeIcon
import io.github.ardiw1123.scify.ui.theme.ScifyShapes
import io.github.ardiw1123.scify.ui.theme.ScifyTheme
import io.github.ardiw1123.scify.ui.theme.TabularNumeralStyle
import org.mozilla.geckoview.GeckoView

@Composable
fun PlayerScreen(
    container: ScifyAppContainer,
    modifier: Modifier = Modifier,
) {
    val viewModel: PlayerViewModel = viewModel(
        factory = PlayerViewModel.factory(container),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val geckoView = remember(context) {
        GeckoView(context).apply {
            setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
            setAutofillEnabled(true)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }

    LaunchedEffect(Unit) {
        viewModel.ensureInitialized()
    }

    val isInitialized = uiState.initialized
    DisposableEffect(geckoView, isInitialized) {
        if (isInitialized) {
            viewModel.attachView(geckoView)
        }
        onDispose {
            if (isInitialized) {
                viewModel.detachView(geckoView)
            }
        }
    }

    val showBrowser = uiState.displayMode == WebPlayerDisplayMode.LoginWebView ||
        uiState.displayMode == WebPlayerDisplayMode.ManualWebView

    LaunchedEffect(showBrowser) {
        if (showBrowser) {
            viewModel.onBrowserVisibilityChanged(true)
        }
    }

    BackHandler(enabled = showBrowser) {
        if (!viewModel.goBack()) {
            if (uiState.displayMode == WebPlayerDisplayMode.LoginWebView) {
                viewModel.closeLoginWebView()
            } else {
                viewModel.hideManualWebView()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag(ScifyTestTags.PLAYER_SCREEN),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(if (showBrowser) 2f else 0f),
        ) {
            if (showBrowser) {
                val isLoginOverlay = uiState.displayMode == WebPlayerDisplayMode.LoginWebView
                BrowserOverlayHeader(
                    title = stringResource(
                        if (isLoginOverlay) {
                            R.string.player_login_header
                        } else {
                            R.string.player_manual_web_header
                        },
                    ),
                    pageUrl = uiState.pageUrl,
                    isSecureConnection = uiState.isSecureConnection,
                    actionLabel = stringResource(
                        if (isLoginOverlay) {
                            R.string.player_login_cancel_btn
                        } else {
                            R.string.player_hide_web_btn
                        },
                    ),
                    actionTestTag = if (isLoginOverlay) {
                        ScifyTestTags.PLAYER_LOGIN_CANCEL_BTN
                    } else {
                        ScifyTestTags.PLAYER_TOGGLE_WEB_BTN
                    },
                    onAction = if (isLoginOverlay) {
                        viewModel::closeLoginWebView
                    } else {
                        viewModel::hideManualWebView
                    },
                    loading = uiState.pageLoading,
                    onReload = viewModel::reload,
                )

                val errorMessage = uiState.errorMessage
                if (!errorMessage.isNullOrBlank()) {
                    ErrorBanner(message = errorMessage)
                }
            }

            key("scify_geckoview_host") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    AndroidView(
                        factory = { geckoView },
                        update = { view ->
                            // Keep full alpha behind the opaque Compose overlay so TextureView stays composited.
                            view.alpha = 1f
                            view.isEnabled = showBrowser
                            view.isClickable = showBrowser
                            view.isFocusable = showBrowser
                            view.isFocusableInTouchMode = showBrowser
                            view.importantForAccessibility = if (showBrowser) {
                                View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                            } else {
                                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(ScifyTestTags.PLAYER_GECKOVIEW),
                    )

                    if (showBrowser && uiState.pageLoading) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .align(Alignment.TopCenter),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                    }
                }
            }
        }

        if (!showBrowser) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1f),
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                when (uiState.displayMode) {
                    WebPlayerDisplayMode.NativeDashboard -> NativeDashboardContent(
                        uiState = uiState,
                        spotifyInstalled = viewModel.isSpotifyInstalled,
                        onToggleAutoMute = viewModel::toggleAutoMute,
                        onReload = viewModel::reload,
                        onPrevious = viewModel::skipPrevious,
                        onPlayPause = viewModel::playPause,
                        onNext = viewModel::skipNext,
                        onToggleShuffle = viewModel::toggleShuffle,
                        onToggleRepeat = viewModel::toggleRepeat,
                        onDecrementRepeat = viewModel::decrementRepeatTarget,
                        onIncrementRepeat = viewModel::incrementRepeatTarget,
                        onSetRepeatTarget = viewModel::setRepeatTarget,
                        onResetRepeat = viewModel::resetRepeatTarget,
                        onOpenSpotify = viewModel::openSpotify,
                        onShowManualWebView = viewModel::showManualWebView,
                        onReconnect = viewModel::reconnectSession,
                        onLogout = viewModel::logout,
                    )

                    WebPlayerDisplayMode.AuthGate,
                    WebPlayerDisplayMode.LoginWebView,
                    WebPlayerDisplayMode.ManualWebView,
                    -> AuthGateContent(
                        uiState = uiState,
                        onToggleAutoMute = viewModel::toggleAutoMute,
                        onOpenLogin = viewModel::openLoginWebView,
                        onShowManualWebView = viewModel::showManualWebView,
                        onReconnect = viewModel::reconnectSession,
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowserOverlayHeader(
    title: String,
    pageUrl: String,
    isSecureConnection: Boolean,
    actionLabel: String,
    actionTestTag: String,
    onAction: () -> Unit,
    loading: Boolean,
    onReload: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    val displayAddress = remember(pageUrl) {
        WebPlayerNavigationPolicy.formatDisplayAddress(pageUrl)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeaderActionPill(
                    label = actionLabel,
                    onClick = onAction,
                    modifier = Modifier.testTag(actionTestTag),
                )

                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                ReloadIconButton(loading = loading, onClick = onReload)
            }

            if (displayAddress.label.isNotBlank()) {
                val isSecure = displayAddress.isHttps && isSecureConnection
                val lockTint = if (isSecure) {
                    extended.primaryText
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                val httpsCd = stringResource(R.string.player_address_https_cd)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ScifyTestTags.PLAYER_ADDRESS_BAR),
                    shape = ScifyShapes.InputOrChip,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSecure) extended.primaryText else extended.outlineSubtle,
                    ),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LockGlyph(
                            tint = lockTint,
                            closed = isSecure,
                            modifier = Modifier
                                .size(14.dp)
                                .then(
                                    if (isSecure) {
                                        Modifier.semantics { contentDescription = httpsCd }
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                        Text(
                            text = displayAddress.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = extended.outlineSubtle)
}

@Composable
private fun LockGlyph(
    tint: Color,
    closed: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.13f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = tint,
            startAngle = if (closed) 180f else 200f,
            sweepAngle = if (closed) 180f else 130f,
            useCenter = false,
            topLeft = Offset(w * 0.26f, h * 0.10f),
            size = Size(w * 0.48f, h * 0.50f),
            style = stroke,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.42f),
            size = Size(w * 0.68f, h * 0.48f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
        )
    }
}

@Composable
private fun AuthGateContent(
    uiState: WebPlayerUiState,
    onToggleAutoMute: () -> Unit,
    onOpenLogin: () -> Unit,
    onShowManualWebView: () -> Unit,
    onReconnect: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag(ScifyTestTags.PLAYER_AUTH_GATE),
    ) {
        PlayerTopHeaderBar(
            autoMuteEnabled = uiState.autoMuteEnabled,
            adMuted = uiState.adMuted,
            loading = uiState.pageLoading,
            onToggleAutoMute = onToggleAutoMute,
            onReload = null,
        )

        if (uiState.pageLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
        }

        val errorMessage = uiState.errorMessage
        if (!errorMessage.isNullOrBlank()) {
            ErrorBanner(message = errorMessage)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScifyCard {
                Text(
                    text = stringResource(R.string.player_auth_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.player_auth_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.player_auth_optional_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = extended.primaryText,
                )

                if (!uiState.initialized) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.player_session_stopped_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.adAmberText,
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))
                ScifyPillButton(
                    text = stringResource(R.string.player_login_btn),
                    onClick = onOpenLogin,
                    variant = ScifyButtonVariant.Primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ScifyTestTags.PLAYER_LOGIN_BTN),
                )

                if (!uiState.initialized) {
                    Spacer(modifier = Modifier.height(10.dp))
                    ScifyPillButton(
                        text = stringResource(R.string.player_reconnect_btn),
                        onClick = onReconnect,
                        variant = ScifyButtonVariant.Tonal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(ScifyTestTags.PLAYER_RECONNECT_BTN),
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                ScifyPillButton(
                    text = stringResource(R.string.player_show_web_btn),
                    onClick = onShowManualWebView,
                    variant = ScifyButtonVariant.Secondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ScifyTestTags.PLAYER_TOGGLE_WEB_BTN),
                )
            }

            ScifyCard {
                Text(
                    text = stringResource(R.string.player_auth_otp_tip_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.player_auth_otp_tip_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ScifyCard {
                Text(
                    text = stringResource(R.string.player_auth_privacy_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.player_auth_privacy_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NativeDashboardContent(
    uiState: WebPlayerUiState,
    spotifyInstalled: Boolean,
    onToggleAutoMute: () -> Unit,
    onReload: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onDecrementRepeat: () -> Unit,
    onIncrementRepeat: () -> Unit,
    onSetRepeatTarget: (Int) -> Unit,
    onResetRepeat: () -> Unit,
    onOpenSpotify: () -> Boolean,
    onShowManualWebView: () -> Unit,
    onReconnect: () -> Unit,
    onLogout: () -> Unit,
) {
    var openSpotifyFailed by rememberSaveable { mutableStateOf(false) }
    var showLogoutDialog by rememberSaveable { mutableStateOf(false) }
    var showRepeatInputDialog by rememberSaveable { mutableStateOf(false) }
    val extended = ScifyTheme.extendedColors
    val transportEnabled = uiState.controlsAvailable || uiState.isPlaying
    val shuffleEnabledControl = uiState.controlsAvailable && uiState.shuffleControlAvailable
    val repeatEnabledControl = uiState.controlsAvailable && (
        uiState.repeatControlAvailable || uiState.durationMs > 0L
        )
    val showRemoteDeviceHint = uiState.isRemoteConnectPlayback ||
        (uiState.controlsAvailable && !uiState.shuffleControlAvailable)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag(ScifyTestTags.PLAYER_DASHBOARD),
    ) {
        PlayerTopHeaderBar(
            autoMuteEnabled = uiState.autoMuteEnabled,
            adMuted = uiState.adMuted,
            loading = uiState.pageLoading,
            onToggleAutoMute = onToggleAutoMute,
            onReload = onReload,
        )

        if (uiState.pageLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
        }

        val errorMessage = uiState.errorMessage
        if (!errorMessage.isNullOrBlank()) {
            ErrorBanner(message = errorMessage)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Now Playing card
            ScifyCard(
                modifier = Modifier.testTag(ScifyTestTags.PLAYER_NOW_PLAYING_CARD),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.player_now_playing_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (uiState.adMuted || uiState.isAd) {
                        StatusBadge(
                            label = stringResource(R.string.player_ad_muted),
                            containerColor = extended.adAmberContainer,
                            contentColor = extended.adAmberText,
                            borderColor = extended.adAmberText,
                            icon = StatusBadgeIcon.MutedSpeaker,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (uiState.title.isNotBlank()) {
                    Text(
                        text = uiState.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (uiState.artist.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = uiState.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.player_now_playing_waiting),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerTransportButton(
                        kind = PlayerTransportKind.Previous,
                        contentDescription = stringResource(R.string.player_prev_cd),
                        enabled = transportEnabled,
                        onClick = onPrevious,
                        testTag = ScifyTestTags.PLAYER_PREV_BTN,
                    )
                    PlayerTransportButton(
                        kind = if (uiState.isPlaying) {
                            PlayerTransportKind.Pause
                        } else {
                            PlayerTransportKind.Play
                        },
                        contentDescription = stringResource(R.string.player_play_pause_cd),
                        enabled = transportEnabled,
                        onClick = onPlayPause,
                        testTag = ScifyTestTags.PLAYER_PLAY_PAUSE_BTN,
                    )
                    PlayerTransportButton(
                        kind = PlayerTransportKind.Next,
                        contentDescription = stringResource(R.string.player_next_cd),
                        enabled = transportEnabled,
                        onClick = onNext,
                        testTag = ScifyTestTags.PLAYER_NEXT_BTN,
                    )
                }
            }

            // Shuffle & Repeat-N card
            ScifyCard {
                Text(
                    text = stringResource(R.string.player_controls_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(12.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ControlTogglePill(
                        label = stringResource(
                            if (uiState.shuffleEnabled) {
                                R.string.player_shuffle_on
                            } else {
                                R.string.player_shuffle_off
                            },
                        ),
                        active = uiState.shuffleEnabled,
                        enabled = shuffleEnabledControl,
                        onClick = onToggleShuffle,
                        modifier = Modifier.testTag(ScifyTestTags.PLAYER_SHUFFLE_BTN),
                    )

                    RepeatControlGroup(
                        repeatEnabled = uiState.repeatEnabled,
                        controlsAvailable = repeatEnabledControl,
                        currentPlayIndex = uiState.repeatCurrentPlayIndex,
                        targetCount = uiState.repeatTargetCount,
                        onToggleRepeat = onToggleRepeat,
                        onOpenRepeatInput = { showRepeatInputDialog = true },
                        onDecrement = onDecrementRepeat,
                        onIncrement = onIncrementRepeat,
                        onReset = onResetRepeat,
                    )
                }

                if (showRemoteDeviceHint) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.player_remote_device_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.adAmberText,
                        modifier = Modifier.testTag(ScifyTestTags.PLAYER_REMOTE_DEVICE_HINT),
                    )
                }
            }

            // Spotify Connect instructions card
            ScifyCard(
                modifier = Modifier.testTag(ScifyTestTags.PLAYER_CONNECT_HINT),
            ) {
                Text(
                    text = stringResource(R.string.player_connect_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.player_connect_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(14.dp))
                ScifyPillButton(
                    text = stringResource(R.string.player_open_spotify_btn),
                    onClick = {
                        openSpotifyFailed = !onOpenSpotify()
                    },
                    variant = ScifyButtonVariant.Tonal,
                    modifier = Modifier.testTag(ScifyTestTags.PLAYER_OPEN_SPOTIFY_BTN),
                )
                if (!spotifyInstalled || openSpotifyFailed) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.player_spotify_not_installed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Secondary browser toggle, logout, & reconnect actions
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScifyPillButton(
                    text = stringResource(R.string.player_show_web_btn),
                    onClick = onShowManualWebView,
                    variant = ScifyButtonVariant.Secondary,
                    modifier = Modifier.testTag(ScifyTestTags.PLAYER_TOGGLE_WEB_BTN),
                )

                ScifyPillButton(
                    text = stringResource(R.string.player_logout_btn),
                    onClick = { showLogoutDialog = true },
                    variant = ScifyButtonVariant.Secondary,
                    modifier = Modifier.testTag(ScifyTestTags.PLAYER_LOGOUT_BTN),
                )

                if (!uiState.initialized) {
                    ScifyPillButton(
                        text = stringResource(R.string.player_reconnect_btn),
                        onClick = onReconnect,
                        variant = ScifyButtonVariant.Primary,
                        modifier = Modifier.testTag(ScifyTestTags.PLAYER_RECONNECT_BTN),
                    )
                }
            }
        }
    }

    if (showRepeatInputDialog) {
        RepeatCountInputDialog(
            currentTargetCount = uiState.repeatTargetCount,
            onDismiss = { showRepeatInputDialog = false },
            onReset = {
                showRepeatInputDialog = false
                onResetRepeat()
            },
            onSave = { count ->
                showRepeatInputDialog = false
                onSetRepeatTarget(count)
            },
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = stringResource(R.string.player_logout_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.player_logout_dialog_desc),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        onLogout()
                    },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag(ScifyTestTags.PLAYER_LOGOUT_CONFIRM_BTN),
                ) {
                    Text(
                        text = stringResource(R.string.player_logout_confirm_btn),
                        color = extended.errorText,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showLogoutDialog = false },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.player_logout_cancel_btn),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
        )
    }
}

@Composable
private fun PlayerTopHeaderBar(
    autoMuteEnabled: Boolean,
    adMuted: Boolean,
    loading: Boolean,
    onToggleAutoMute: () -> Unit,
    onReload: (() -> Unit)?,
) {
    val extended = ScifyTheme.extendedColors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.player_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            AutoMuteStatusPill(
                autoMuteEnabled = autoMuteEnabled,
                adMuted = adMuted,
                onClick = onToggleAutoMute,
            )

            if (onReload != null) {
                ReloadIconButton(loading = loading, onClick = onReload)
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = extended.outlineSubtle)
}

@Composable
private fun ErrorBanner(message: String) {
    val extended = ScifyTheme.extendedColors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = extended.errorContainer,
        contentColor = extended.errorText,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = extended.errorText,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
    HorizontalDivider(thickness = 1.dp, color = extended.errorText)
}

@Composable
private fun HeaderActionPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = ScifyTheme.extendedColors
    Surface(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        shape = ScifyShapes.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(width = 1.dp, color = extended.outlinePrimary),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

private enum class PlayerTransportKind {
    Previous,
    Play,
    Pause,
    Next,
}

@Composable
private fun PlayerTransportButton(
    kind: PlayerTransportKind,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val extended = ScifyTheme.extendedColors
    val iconColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (enabled) extended.outlinePrimary else extended.outlineSubtle

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(48.dp)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
        shape = ScifyShapes.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = iconColor,
        border = BorderStroke(width = 1.dp, color = borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        PlayerTransportGlyph(
            kind = kind,
            tint = iconColor,
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
        )
    }
}

@Composable
private fun PlayerTransportGlyph(
    kind: PlayerTransportKind,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (kind) {
            PlayerTransportKind.Previous -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.18f),
                    size = Size(w * 0.14f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
                )
                val triangle = Path().apply {
                    moveTo(w * 0.84f, h * 0.18f)
                    lineTo(w * 0.34f, h * 0.50f)
                    lineTo(w * 0.84f, h * 0.82f)
                    close()
                }
                drawPath(path = triangle, color = tint)
            }

            PlayerTransportKind.Play -> {
                val triangle = Path().apply {
                    moveTo(w * 0.24f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.50f)
                    lineTo(w * 0.24f, h * 0.84f)
                    close()
                }
                drawPath(path = triangle, color = tint)
            }

            PlayerTransportKind.Pause -> {
                val barW = w * 0.22f
                val corner = CornerRadius(w * 0.06f, w * 0.06f)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.20f, h * 0.16f),
                    size = Size(barW, h * 0.68f),
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.58f, h * 0.16f),
                    size = Size(barW, h * 0.68f),
                    cornerRadius = corner,
                )
            }

            PlayerTransportKind.Next -> {
                val triangle = Path().apply {
                    moveTo(w * 0.16f, h * 0.18f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.16f, h * 0.82f)
                    close()
                }
                drawPath(path = triangle, color = tint)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.72f, h * 0.18f),
                    size = Size(w * 0.14f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
                )
            }
        }
    }
}

@Composable
private fun AutoMuteStatusPill(
    autoMuteEnabled: Boolean,
    adMuted: Boolean,
    onClick: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    val containerColor = when {
        adMuted -> extended.adAmberContainer
        autoMuteEnabled -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.surface
    }
    val contentColor = when {
        adMuted -> extended.adAmberText
        autoMuteEnabled -> extended.primaryText
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = when {
        adMuted -> extended.adAmberText
        autoMuteEnabled -> extended.primaryText
        else -> extended.outlineSubtle
    }
    val borderWidth = if (adMuted || autoMuteEnabled) 1.5.dp else 1.dp
    val label = stringResource(
        when {
            adMuted -> R.string.player_ad_muted
            autoMuteEnabled -> R.string.player_automute_on
            else -> R.string.player_automute_off
        },
    )

    Surface(
        onClick = onClick,
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .testTag(ScifyTestTags.PLAYER_AUTOMUTE_BTN),
        shape = ScifyShapes.Pill,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(width = borderWidth, color = borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ControlTogglePill(
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = ScifyTheme.extendedColors
    val containerColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh
        active -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        active -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderColor = when {
        !enabled -> extended.outlineSubtle
        active -> if (extended.isDark) MaterialTheme.colorScheme.primary else extended.outlinePrimary
        else -> extended.outlinePrimary
    }
    val borderWidth = if (enabled && (!active || !extended.isDark)) 1.5.dp else 1.dp

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        shape = ScifyShapes.Pill,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(width = borderWidth, color = borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepeatControlGroup(
    repeatEnabled: Boolean,
    controlsAvailable: Boolean,
    currentPlayIndex: Int,
    targetCount: Int,
    onToggleRepeat: () -> Unit,
    onOpenRepeatInput: () -> Unit,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onReset: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    val isActive = controlsAvailable && repeatEnabled
    val containerColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        !controlsAvailable -> MaterialTheme.colorScheme.onSurfaceVariant
        repeatEnabled -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderColor = when {
        !controlsAvailable -> extended.outlineSubtle
        repeatEnabled -> if (extended.isDark) MaterialTheme.colorScheme.primary else extended.outlinePrimary
        else -> extended.outlinePrimary
    }
    val dividerColor = when {
        isActive -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.28f)
        else -> extended.outlineSubtle
    }
    val progressText = if (repeatEnabled) {
        stringResource(R.string.player_repeat_progress_format, currentPlayIndex, targetCount)
    } else {
        targetCount.toString()
    }
    val editRepeatCd = stringResource(R.string.player_repeat_edit_cd)

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = ScifyShapes.Pill,
            color = containerColor,
            contentColor = contentColor,
            border = BorderStroke(
                width = if (controlsAvailable && (!repeatEnabled || !extended.isDark)) 1.5.dp else 1.dp,
                color = borderColor,
            ),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(48.dp)
                    .clip(ScifyShapes.Pill),
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable(
                            enabled = controlsAvailable,
                            role = Role.Button,
                            onClick = onToggleRepeat,
                        )
                        .testTag(ScifyTestTags.PLAYER_REPEAT_BTN)
                        .padding(start = 14.dp, end = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(
                            if (repeatEnabled) R.string.player_repeat_on else R.string.player_repeat_off,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor,
                        maxLines = 1,
                    )
                }

                VerticalDivider(
                    modifier = Modifier.height(22.dp),
                    thickness = 1.dp,
                    color = dividerColor,
                )

                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable(
                            role = Role.Button,
                            onClick = onOpenRepeatInput,
                        )
                        .semantics { contentDescription = editRepeatCd }
                        .testTag(ScifyTestTags.PLAYER_REPEAT_PROGRESS)
                        .padding(start = 10.dp, end = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = progressText,
                        style = TabularNumeralStyle.copy(fontSize = 13.sp, lineHeight = 16.sp),
                        color = contentColor,
                        maxLines = 1,
                    )
                }
            }
        }

        StepperCircleButton(
            symbol = "-",
            contentDescription = stringResource(R.string.player_repeat_dec_cd),
            enabled = targetCount > TrackRepeatSnapshot.MIN_REPEAT_COUNT,
            onClick = onDecrement,
            testTag = ScifyTestTags.PLAYER_REPEAT_DECREMENT_BTN,
        )

        StepperCircleButton(
            symbol = "+",
            contentDescription = stringResource(R.string.player_repeat_inc_cd),
            enabled = targetCount < TrackRepeatSnapshot.MAX_REPEAT_COUNT,
            onClick = onIncrement,
            testTag = ScifyTestTags.PLAYER_REPEAT_INCREMENT_BTN,
        )

        ResetRepeatPillButton(
            enabled = targetCount != TrackRepeatSnapshot.DEFAULT_REPEAT_COUNT || repeatEnabled,
            onClick = onReset,
        )
    }
}

@Composable
private fun ResetRepeatPillButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    val resetCd = stringResource(R.string.player_repeat_reset_cd)
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (enabled) extended.outlinePrimary else extended.outlineSubtle

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { contentDescription = resetCd }
            .testTag(ScifyTestTags.PLAYER_REPEAT_RESET_BTN),
        shape = ScifyShapes.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = contentColor,
        border = BorderStroke(width = 1.dp, color = borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.player_repeat_reset_btn),
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun StepperCircleButton(
    symbol: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val extended = ScifyTheme.extendedColors
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (enabled) extended.outlinePrimary else extended.outlineSubtle

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(48.dp)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
        shape = ScifyShapes.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = contentColor,
        border = BorderStroke(width = 1.dp, color = borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = symbol,
                style = TabularNumeralStyle.copy(fontSize = 18.sp, lineHeight = 20.sp),
                color = contentColor,
            )
        }
    }
}

@Composable
private fun ReloadIconButton(
    loading: Boolean = false,
    onClick: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    val iconColor = MaterialTheme.colorScheme.onSurface
    val reloadCd = stringResource(R.string.player_reload_cd)

    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = reloadCd }
            .testTag(ScifyTestTags.PLAYER_RELOAD_BTN),
        shape = ScifyShapes.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = iconColor,
        border = BorderStroke(width = 1.dp, color = extended.outlinePrimary),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        if (loading) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            ReloadGlyph(
                tint = iconColor,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(13.dp),
            )
        }
    }
}

@Composable
private fun ReloadGlyph(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.11f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val arcPadding = w * 0.14f
        drawArc(
            color = tint,
            startAngle = -45f,
            sweepAngle = 285f,
            useCenter = false,
            topLeft = Offset(arcPadding, arcPadding),
            size = Size(w - arcPadding * 2f, h - arcPadding * 2f),
            style = stroke,
        )
        val arrowHead = Path().apply {
            moveTo(w * 0.64f, h * 0.10f)
            lineTo(w * 0.86f, h * 0.24f)
            lineTo(w * 0.68f, h * 0.36f)
        }
        drawPath(path = arrowHead, color = tint, style = stroke)
    }
}
