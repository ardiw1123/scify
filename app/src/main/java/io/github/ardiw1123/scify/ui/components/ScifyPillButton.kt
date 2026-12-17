package io.github.ardiw1123.scify.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ardiw1123.scify.ui.theme.ScifyShapes
import io.github.ardiw1123.scify.ui.theme.ScifyTheme

enum class ScifyButtonVariant {
    Primary,
    Secondary,
    Tonal,
    Danger,
}

@Composable
fun ScifyPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ScifyButtonVariant = ScifyButtonVariant.Primary,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val extended = ScifyTheme.extendedColors
    val containerColor = when (variant) {
        ScifyButtonVariant.Primary -> MaterialTheme.colorScheme.primary
        ScifyButtonVariant.Secondary -> MaterialTheme.colorScheme.surface
        ScifyButtonVariant.Tonal -> MaterialTheme.colorScheme.surfaceContainerHigh
        ScifyButtonVariant.Danger -> extended.errorFill
    }
    val contentColor = when (variant) {
        ScifyButtonVariant.Primary -> MaterialTheme.colorScheme.onPrimary
        ScifyButtonVariant.Secondary -> MaterialTheme.colorScheme.onSurface
        ScifyButtonVariant.Tonal -> MaterialTheme.colorScheme.onSurface
        ScifyButtonVariant.Danger -> extended.onError
    }
    val borderColor = when (variant) {
        ScifyButtonVariant.Primary -> if (extended.isDark) {
            MaterialTheme.colorScheme.primary
        } else {
            extended.outlinePrimary
        }
        ScifyButtonVariant.Secondary -> extended.outlinePrimary
        ScifyButtonVariant.Tonal -> extended.outlineSubtle
        ScifyButtonVariant.Danger -> if (extended.isDark) {
            extended.errorFill
        } else {
            extended.outlinePrimary
        }
    }
    val borderWidth = when (variant) {
        ScifyButtonVariant.Secondary -> 1.5.dp
        ScifyButtonVariant.Primary, ScifyButtonVariant.Danger -> if (extended.isDark) 1.dp else 1.5.dp
        ScifyButtonVariant.Tonal -> 1.dp
    }

    val disabledContainer = MaterialTheme.colorScheme.surfaceContainerHigh
    val disabledContent = MaterialTheme.colorScheme.onSurfaceVariant
    val activeBorder = if (enabled) borderColor else extended.outlineSubtle

    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        shape = ScifyShapes.Pill,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = disabledContainer,
            disabledContentColor = disabledContent,
        ),
        border = BorderStroke(width = borderWidth, color = activeBorder),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
            disabledElevation = 0.dp,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (leadingIcon != null) {
                leadingIcon()
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
            )
        }
    }
}
