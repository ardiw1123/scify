package io.github.ardiw1123.scify.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.domain.model.DailyMuteBucket
import io.github.ardiw1123.scify.ui.theme.ScifyTheme
import io.github.ardiw1123.scify.ui.theme.TabularNumeralStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun SevenDayMuteChart(
    buckets: List<DailyMuteBucket>,
    modifier: Modifier = Modifier,
) {
    val displayBuckets = remember(buckets) {
        buckets.sortedBy { it.epochDay }.takeLast(7)
    }
    val hasData = displayBuckets.any { it.mutedSegments > 0 }
    val chartTitle = stringResource(R.string.activity_chart_title)
    val emptyMessage = stringResource(R.string.activity_chart_empty)

    val locale = LocalLocale.current.platformLocale
    val dayFormatter = remember(locale) {
        DateTimeFormatter.ofPattern("EEE", locale)
    }
    val dayLabels = remember(displayBuckets, dayFormatter) {
        displayBuckets.map { bucket ->
            LocalDate.ofEpochDay(bucket.epochDay).format(dayFormatter)
        }
    }

    val accessibilitySummary = if (!hasData) {
        "$chartTitle. $emptyMessage"
    } else {
        val breakdown = displayBuckets.zip(dayLabels).joinToString(", ") { (bucket, day) ->
            "$day: ${bucket.mutedSegments}"
        }
        "$chartTitle. $breakdown"
    }

    val extended = ScifyTheme.extendedColors
    val barColor = if (extended.isDark) {
        MaterialTheme.colorScheme.primary
    } else {
        extended.primaryText
    }
    val baselineColor = extended.outlineSubtle

    ScifyCard(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = accessibilitySummary
        },
    ) {
        Text(
            text = chartTitle,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(12.dp))

        if (!hasData) {
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val maxValue = displayBuckets.maxOf { it.mutedSegments }.coerceAtLeast(1)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                displayBuckets.forEach { bucket ->
                    Text(
                        text = bucket.mutedSegments.toString(),
                        style = TabularNumeralStyle.copy(
                            fontSize = MaterialTheme.typography.labelMedium.fontSize,
                            lineHeight = MaterialTheme.typography.labelMedium.lineHeight,
                        ),
                        color = if (bucket.mutedSegments > 0) {
                            extended.primaryText
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
            ) {
                val count = displayBuckets.size
                if (count == 0) return@Canvas

                val spacingPx = 8.dp.toPx()
                val totalSpacing = spacingPx * (count - 1).coerceAtLeast(0)
                val slotWidth = ((size.width - totalSpacing) / count).coerceAtLeast(1f)
                val barWidth = (slotWidth * 0.62f).coerceAtLeast(4.dp.toPx())
                val baselineY = size.height - 2.dp.toPx()
                val usableHeight = (baselineY - 4.dp.toPx()).coerceAtLeast(1f)
                val cornerPx = 6.dp.toPx()

                drawLine(
                    color = baselineColor,
                    start = Offset(0f, baselineY),
                    end = Offset(size.width, baselineY),
                    strokeWidth = 1.5.dp.toPx(),
                )

                displayBuckets.forEachIndexed { index, bucket ->
                    val slotLeft = index * (slotWidth + spacingPx)
                    val barLeft = slotLeft + (slotWidth - barWidth) / 2f

                    if (bucket.mutedSegments > 0) {
                        val ratio = bucket.mutedSegments.toFloat() / maxValue.toFloat()
                        val barHeight = (usableHeight * ratio).coerceAtLeast(6.dp.toPx())
                        val topY = baselineY - barHeight
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(barLeft, topY),
                            size = Size(barWidth, barHeight),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                        )
                    } else {
                        val stubHeight = 3.dp.toPx()
                        drawRoundRect(
                            color = baselineColor,
                            topLeft = Offset(barLeft, baselineY - stubHeight),
                            size = Size(barWidth, stubHeight),
                            cornerRadius = CornerRadius(stubHeight / 2f, stubHeight / 2f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                dayLabels.forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
