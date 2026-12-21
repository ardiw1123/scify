package io.github.ardiw1123.scify.ui.player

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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.TrackRepeatSnapshot
import io.github.ardiw1123.scify.domain.model.WebPlayerUiState
import io.github.ardiw1123.scify.ui.ScifyTestTags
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

    BackHandler(enabled = uiState.canGoBack) {
        viewModel.goBack()
    }

    val extended = ScifyTheme.extendedColors

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag(ScifyTestTags.PLAYER_SCREEN),
    ) {
        PlayerControlBar(
            uiState = uiState,
            onToggleAutoMute = viewModel::toggleAutoMute,
            onReload = viewModel::reload,
            onToggleShuffle = viewModel::toggleShuffle,
            onToggleRepeat = viewModel::toggleRepeat,
            onDecrementRepeat = viewModel::decrementRepeatTarget,
            onIncrementRepeat = viewModel::incrementRepeatTarget,
        )

        if (!uiState.controlsAvailable) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ScifyTestTags.PLAYER_LOGIN_HINT),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                Text(
                    text = stringResource(R.string.player_login_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
            HorizontalDivider(thickness = 1.dp, color = extended.outlineSubtle)
        }

        val errorMessage = uiState.errorMessage
        if (!errorMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = extended.errorContainer,
                contentColor = extended.errorText,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = extended.errorText,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
            HorizontalDivider(thickness = 1.dp, color = extended.errorText)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            AndroidView(
                factory = { geckoView },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(ScifyTestTags.PLAYER_GECKOVIEW),
            )

            if (uiState.pageLoading) {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerControlBar(
    uiState: WebPlayerUiState,
    onToggleAutoMute: () -> Unit,
    onReload: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onDecrementRepeat: () -> Unit,
    onIncrementRepeat: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors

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
                Text(
                    text = stringResource(R.string.player_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                AutoMuteStatusPill(
                    autoMuteEnabled = uiState.autoMuteEnabled,
                    adMuted = uiState.adMuted,
                    onClick = onToggleAutoMute,
                )

                ReloadIconButton(onClick = onReload)
            }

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
                    enabled = uiState.controlsAvailable,
                    onClick = onToggleShuffle,
                    modifier = Modifier.testTag(ScifyTestTags.PLAYER_SHUFFLE_BTN),
                )

                RepeatControlGroup(
                    repeatEnabled = uiState.repeatEnabled,
                    controlsAvailable = uiState.controlsAvailable,
                    currentPlayIndex = uiState.repeatCurrentPlayIndex,
                    targetCount = uiState.repeatTargetCount,
                    onToggleRepeat = onToggleRepeat,
                    onDecrement = onDecrementRepeat,
                    onIncrement = onIncrementRepeat,
                )
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = extended.outlineSubtle)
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

@Composable
private fun RepeatControlGroup(
    repeatEnabled: Boolean,
    controlsAvailable: Boolean,
    currentPlayIndex: Int,
    targetCount: Int,
    onToggleRepeat: () -> Unit,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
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

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    modifier = Modifier.padding(start = 10.dp, end = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = progressText,
                        style = TabularNumeralStyle.copy(fontSize = 13.sp, lineHeight = 16.sp),
                        color = contentColor,
                        maxLines = 1,
                        modifier = Modifier.testTag(ScifyTestTags.PLAYER_REPEAT_PROGRESS),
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
        ReloadGlyph(
            tint = iconColor,
            modifier = Modifier
                .fillMaxSize()
                .padding(13.dp),
        )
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
