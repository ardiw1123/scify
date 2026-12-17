package io.github.ardiw1123.scify.ui.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.DiagnosticEntry
import io.github.ardiw1123.scify.domain.model.MuteStatistics
import io.github.ardiw1123.scify.ui.ScifyTestTags
import io.github.ardiw1123.scify.ui.components.PlaybackClassificationBadge
import io.github.ardiw1123.scify.ui.components.ScifyButtonVariant
import io.github.ardiw1123.scify.ui.components.ScifyCard
import io.github.ardiw1123.scify.ui.components.ScifyPillButton
import io.github.ardiw1123.scify.ui.components.SevenDayMuteChart
import io.github.ardiw1123.scify.ui.theme.ScifyShapes
import io.github.ardiw1123.scify.ui.theme.ScifyTheme
import io.github.ardiw1123.scify.ui.theme.TabularNumeralStyle
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityScreen(
    container: ScifyAppContainer,
    modifier: Modifier = Modifier,
) {
    val viewModel: ActivityViewModel = viewModel(
        factory = ActivityViewModel.factory(container),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showResetDialog by rememberSaveable { mutableStateOf(false) }
    var copiedFeedbackVisible by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedbackVisible) {
        if (copiedFeedbackVisible) {
            delay(3_500L)
            copiedFeedbackVisible = false
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag(ScifyTestTags.ACTIVITY_SCREEN),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "activity_header") {
            Text(
                text = stringResource(R.string.activity_title),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        when (val state = uiState) {
            ActivityScreenState.Loading -> {
                item(key = "activity_loading") {
                    ScifyCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.state_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            is ActivityScreenState.Error -> {
                item(key = "activity_error") {
                    val extended = ScifyTheme.extendedColors
                    ScifyCard(
                        containerColor = extended.errorContainer,
                        contentColor = extended.errorText,
                        borderColor = extended.errorText,
                    ) {
                        Text(
                            text = state.message.ifBlank {
                                stringResource(R.string.state_error_generic)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = extended.errorText,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        ScifyPillButton(
                            text = stringResource(R.string.action_retry),
                            onClick = viewModel::retry,
                            variant = ScifyButtonVariant.Secondary,
                        )
                    }
                }
            }

            is ActivityScreenState.Ready -> {
                item(key = "activity_stats") {
                    MuteStatisticsCard(
                        statistics = state.statistics,
                        onRequestReset = { showResetDialog = true },
                    )
                }

                item(key = "activity_chart") {
                    SevenDayMuteChart(
                        buckets = state.statistics.dailyBuckets,
                        modifier = Modifier.testTag(ScifyTestTags.ACTIVITY_CHART),
                    )
                }

                item(key = "activity_logs_header") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.activity_logs_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.activity_logs_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ScifyPillButton(
                                text = stringResource(R.string.activity_copy_logs_btn),
                                onClick = {
                                    val clipboard = context.getSystemService(
                                        Context.CLIPBOARD_SERVICE,
                                    ) as? ClipboardManager
                                    if (clipboard != null) {
                                        val formatted = viewModel.formatLogsForClipboard(
                                            state.diagnostics,
                                        )
                                        clipboard.setPrimaryClip(
                                            ClipData.newPlainText(
                                                "Scify Diagnostic Entries",
                                                formatted,
                                            ),
                                        )
                                        copiedFeedbackVisible = true
                                    }
                                },
                                variant = ScifyButtonVariant.Secondary,
                                enabled = state.diagnostics.isNotEmpty(),
                                modifier = Modifier.testTag(ScifyTestTags.ACTIVITY_COPY_LOGS_BTN),
                            )
                            ScifyPillButton(
                                text = stringResource(R.string.activity_clear_logs_btn),
                                onClick = {
                                    copiedFeedbackVisible = false
                                    viewModel.clearLogs()
                                },
                                variant = ScifyButtonVariant.Tonal,
                                enabled = state.diagnostics.isNotEmpty(),
                                modifier = Modifier.testTag(ScifyTestTags.ACTIVITY_CLEAR_LOGS_BTN),
                            )
                        }
                    }
                }

                if (copiedFeedbackVisible) {
                    item(key = "activity_logs_copied_feedback") {
                        val extended = ScifyTheme.extendedColors
                        ScifyCard(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            borderColor = extended.primaryText,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.activity_logs_copied),
                                style = MaterialTheme.typography.bodyMedium,
                                color = extended.primaryText,
                            )
                        }
                    }
                }

                if (state.diagnostics.isEmpty()) {
                    item(key = "activity_empty_logs") {
                        ScifyCard(
                            modifier = Modifier.testTag(ScifyTestTags.ACTIVITY_EMPTY_LOGS),
                        ) {
                            Text(
                                text = stringResource(R.string.activity_empty_logs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    item(key = "activity_log_list") {
                        val locale = LocalLocale.current.platformLocale
                        val timeFormatter = remember(locale) {
                            DateTimeFormatter.ofPattern("MMM d, HH:mm:ss", locale)
                                .withZone(ZoneId.systemDefault())
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(ScifyTestTags.ACTIVITY_LOG_LIST),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            state.diagnostics.forEach { entry ->
                                DiagnosticEntryCard(
                                    entry = entry,
                                    timeFormatter = timeFormatter,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            shape = ScifyShapes.StandardCard,
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = stringResource(R.string.activity_reset_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.activity_reset_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                ScifyPillButton(
                    text = stringResource(R.string.activity_reset_confirm_btn),
                    onClick = {
                        viewModel.resetStatistics()
                        showResetDialog = false
                    },
                    variant = ScifyButtonVariant.Danger,
                    modifier = Modifier.testTag(ScifyTestTags.ACTIVITY_CONFIRM_RESET_BTN),
                )
            },
            dismissButton = {
                ScifyPillButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = { showResetDialog = false },
                    variant = ScifyButtonVariant.Secondary,
                )
            },
        )
    }
}

@Composable
private fun MuteStatisticsCard(
    statistics: MuteStatistics,
    onRequestReset: () -> Unit,
) {
    ScifyCard(
        modifier = Modifier.testTag(ScifyTestTags.ACTIVITY_STATS_CARD),
    ) {
        Text(
            text = stringResource(R.string.activity_stats_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(12.dp))

        if (statistics.allTimeMutedSegments == 0) {
            Text(
                text = stringResource(R.string.activity_stats_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatTile(
                        label = stringResource(R.string.activity_stat_session),
                        value = statistics.sessionMutedSegments.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = stringResource(R.string.activity_stat_seven_days),
                        value = statistics.lastSevenDaysMutedSegments.toString(),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatTile(
                        label = stringResource(R.string.activity_stat_all_time),
                        value = statistics.allTimeMutedSegments.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = stringResource(R.string.activity_stat_minutes),
                        value = statistics.estimatedMutedMinutes.toString(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        ScifyPillButton(
            text = stringResource(R.string.activity_reset_stats_btn),
            onClick = onRequestReset,
            variant = ScifyButtonVariant.Secondary,
            enabled = statistics.allTimeMutedSegments > 0 || statistics.sessionMutedSegments > 0,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ScifyTestTags.ACTIVITY_RESET_STATS_BTN),
        )
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = ScifyShapes.InputOrChip,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                style = TabularNumeralStyle.copy(
                    fontSize = MaterialTheme.typography.headlineMedium.fontSize,
                    lineHeight = MaterialTheme.typography.headlineMedium.lineHeight,
                ),
                color = ScifyTheme.extendedColors.primaryText,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiagnosticEntryCard(
    entry: DiagnosticEntry,
    timeFormatter: DateTimeFormatter,
) {
    val formattedTime = remember(entry.timestampMs, timeFormatter) {
        timeFormatter.format(Instant.ofEpochMilli(entry.timestampMs))
    }
    val durationText = if (entry.durationMs > 0L) {
        stringResource(R.string.activity_log_duration_format, (entry.durationMs / 1000L).toInt())
    } else {
        stringResource(R.string.activity_log_duration_unknown)
    }
    val displayTitle = entry.title.ifBlank { stringResource(R.string.home_playback_unknown_title) }
    val displayArtist = entry.artist.ifBlank { stringResource(R.string.home_playback_unknown_artist) }

    ScifyCard(
        contentPadding = PaddingValues(14.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = formattedTime,
                style = TabularNumeralStyle.copy(
                    fontSize = MaterialTheme.typography.labelMedium.fontSize,
                    lineHeight = MaterialTheme.typography.labelMedium.lineHeight,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PlaybackClassificationBadge(classification = entry.classification)
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = displayTitle,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = displayArtist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(8.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${entry.reason.name} / ${entry.action.name}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = durationText,
                style = TabularNumeralStyle.copy(
                    fontSize = MaterialTheme.typography.labelMedium.fontSize,
                    lineHeight = MaterialTheme.typography.labelMedium.lineHeight,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
