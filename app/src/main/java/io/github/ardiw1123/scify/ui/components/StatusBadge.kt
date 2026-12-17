package io.github.ardiw1123.scify.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.ui.theme.ScifyShapes
import io.github.ardiw1123.scify.ui.theme.ScifyTheme

enum class StatusBadgeIcon {
    ShieldCheck,
    PauseBars,
    StopSquare,
    IdleDash,
    TrackBars,
    MutedSpeaker,
    DebounceTimer,
    MissingAlert,
}

@Composable
fun ProtectionStateBadge(
    state: ProtectionState,
    modifier: Modifier = Modifier,
) {
    val extended = ScifyTheme.extendedColors
    when (state) {
        ProtectionState.Active -> StatusBadge(
            label = stringResource(R.string.protection_state_active),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = extended.primaryText,
            borderColor = extended.primaryText,
            icon = StatusBadgeIcon.ShieldCheck,
            modifier = modifier,
        )
        ProtectionState.Paused -> StatusBadge(
            label = stringResource(R.string.protection_state_paused),
            containerColor = extended.adAmberContainer,
            contentColor = extended.adAmberText,
            borderColor = extended.adAmberText,
            icon = StatusBadgeIcon.PauseBars,
            modifier = modifier,
        )
        ProtectionState.Stopped -> StatusBadge(
            label = stringResource(R.string.protection_state_stopped),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            borderColor = extended.outlineSubtle,
            icon = StatusBadgeIcon.StopSquare,
            modifier = modifier,
        )
    }
}

@Composable
fun PlaybackClassificationBadge(
    classification: PlaybackClassification,
    modifier: Modifier = Modifier,
) {
    val extended = ScifyTheme.extendedColors
    when (classification) {
        PlaybackClassification.Idle -> StatusBadge(
            label = stringResource(R.string.classification_idle),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            borderColor = extended.outlineSubtle,
            icon = StatusBadgeIcon.IdleDash,
            modifier = modifier,
        )
        PlaybackClassification.TrackPlaying -> StatusBadge(
            label = stringResource(R.string.classification_track_playing),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = extended.primaryText,
            borderColor = extended.primaryText,
            icon = StatusBadgeIcon.TrackBars,
            modifier = modifier,
        )
        PlaybackClassification.AdPlaying -> StatusBadge(
            label = stringResource(R.string.classification_ad_playing),
            containerColor = extended.adAmberContainer,
            contentColor = extended.adAmberText,
            borderColor = extended.adAmberText,
            icon = StatusBadgeIcon.MutedSpeaker,
            modifier = modifier,
        )
        PlaybackClassification.UnmutePending -> StatusBadge(
            label = stringResource(R.string.classification_unmute_pending),
            containerColor = extended.adAmberContainer,
            contentColor = extended.adAmberText,
            borderColor = extended.adAmberText,
            icon = StatusBadgeIcon.DebounceTimer,
            modifier = modifier,
        )
    }
}

@Composable
fun MissingPermissionBadge(
    modifier: Modifier = Modifier,
) {
    val extended = ScifyTheme.extendedColors
    StatusBadge(
        label = stringResource(R.string.status_missing_permission),
        containerColor = extended.errorContainer,
        contentColor = extended.errorText,
        borderColor = extended.errorText,
        icon = StatusBadgeIcon.MissingAlert,
        modifier = modifier,
    )
}

@Composable
fun StatusBadge(
    label: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    icon: StatusBadgeIcon,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = ScifyShapes.InputOrChip,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(width = 1.dp, color = borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StatusBadgeGlyph(
                icon = icon,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
            )
        }
    }
}

@Composable
private fun StatusBadgeGlyph(
    icon: StatusBadgeIcon,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.12f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (icon) {
            StatusBadgeIcon.ShieldCheck -> {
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
                val check = Path().apply {
                    moveTo(w * 0.34f, h * 0.52f)
                    lineTo(w * 0.46f, h * 0.64f)
                    lineTo(w * 0.68f, h * 0.40f)
                }
                drawPath(path = check, color = tint, style = stroke)
            }

            StatusBadgeIcon.PauseBars -> {
                val barW = w * 0.20f
                val barH = h * 0.64f
                val top = h * 0.18f
                val r = CornerRadius(w * 0.06f, w * 0.06f)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.22f, top),
                    size = Size(barW, barH),
                    cornerRadius = r,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.58f, top),
                    size = Size(barW, barH),
                    cornerRadius = r,
                )
            }

            StatusBadgeIcon.StopSquare -> {
                val boxSize = w * 0.56f
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.22f, h * 0.22f),
                    size = Size(boxSize, boxSize),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                )
            }

            StatusBadgeIcon.IdleDash -> {
                drawCircle(
                    color = tint,
                    radius = w * 0.38f,
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.32f, h * 0.50f),
                    end = Offset(w * 0.68f, h * 0.50f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }

            StatusBadgeIcon.TrackBars -> {
                drawLine(
                    color = tint,
                    start = Offset(w * 0.22f, h * 0.78f),
                    end = Offset(w * 0.22f, h * 0.44f),
                    strokeWidth = strokeWidth * 1.15f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.78f),
                    end = Offset(w * 0.50f, h * 0.20f),
                    strokeWidth = strokeWidth * 1.15f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.78f, h * 0.78f),
                    end = Offset(w * 0.78f, h * 0.36f),
                    strokeWidth = strokeWidth * 1.15f,
                    cap = StrokeCap.Round,
                )
            }

            StatusBadgeIcon.MutedSpeaker -> {
                val speaker = Path().apply {
                    moveTo(w * 0.14f, h * 0.40f)
                    lineTo(w * 0.32f, h * 0.40f)
                    lineTo(w * 0.52f, h * 0.22f)
                    lineTo(w * 0.52f, h * 0.78f)
                    lineTo(w * 0.32f, h * 0.60f)
                    lineTo(w * 0.14f, h * 0.60f)
                    close()
                }
                drawPath(path = speaker, color = tint, style = stroke)
                drawLine(
                    color = tint,
                    start = Offset(w * 0.66f, h * 0.34f),
                    end = Offset(w * 0.88f, h * 0.66f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.88f, h * 0.34f),
                    end = Offset(w * 0.66f, h * 0.66f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }

            StatusBadgeIcon.DebounceTimer -> {
                drawCircle(
                    color = tint,
                    radius = w * 0.38f,
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.28f),
                    end = Offset(w * 0.50f, h * 0.52f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.52f),
                    end = Offset(w * 0.68f, h * 0.62f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }

            StatusBadgeIcon.MissingAlert -> {
                val triangle = Path().apply {
                    moveTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.88f, h * 0.84f)
                    lineTo(w * 0.12f, h * 0.84f)
                    close()
                }
                drawPath(path = triangle, color = tint, style = stroke)
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.40f),
                    end = Offset(w * 0.50f, h * 0.58f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = tint,
                    radius = strokeWidth * 0.55f,
                    center = Offset(w * 0.50f, h * 0.72f),
                )
            }
        }
    }
}
