package io.github.ardiw1123.scify.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.domain.model.CustomAdPattern
import io.github.ardiw1123.scify.domain.model.PatternMatchMode
import io.github.ardiw1123.scify.ui.ScifyTestTags
import io.github.ardiw1123.scify.ui.components.ScifyButtonVariant
import io.github.ardiw1123.scify.ui.components.ScifyPillButton
import io.github.ardiw1123.scify.ui.theme.ScifyShapes
import io.github.ardiw1123.scify.ui.theme.ScifyTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomAdPatternEditorDialog(
    existingPattern: CustomAdPattern?,
    existingPatterns: List<CustomAdPattern>,
    onDismiss: () -> Unit,
    onSave: (keyword: String, mode: PatternMatchMode) -> Unit,
) {
    var keyword by rememberSaveable(existingPattern?.id) {
        mutableStateOf(existingPattern?.keyword.orEmpty())
    }
    var selectedMode by rememberSaveable(existingPattern?.id) {
        mutableStateOf(existingPattern?.mode ?: PatternMatchMode.Contains)
    }
    var errorResId by rememberSaveable { mutableStateOf<Int?>(null) }

    val extended = ScifyTheme.extendedColors

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .imePadding()
                .testTag(ScifyTestTags.PATTERN_DIALOG),
            shape = ScifyShapes.StandardCard,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(width = 1.5.dp, color = extended.outlinePrimary),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(
                        if (existingPattern == null) {
                            R.string.pattern_dialog_add_title
                        } else {
                            R.string.pattern_dialog_edit_title
                        },
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                OutlinedTextField(
                    value = keyword,
                    onValueChange = { updated ->
                        keyword = updated
                        errorResId = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ScifyTestTags.PATTERN_KEYWORD_INPUT),
                    label = {
                        Text(text = stringResource(R.string.pattern_keyword_label))
                    },
                    placeholder = {
                        Text(text = stringResource(R.string.pattern_keyword_placeholder))
                    },
                    singleLine = true,
                    shape = ScifyShapes.InputOrChip,
                    isError = errorResId != null,
                    supportingText = errorResId?.let { resId ->
                        {
                            Text(
                                text = stringResource(resId),
                                color = extended.errorText,
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = extended.outlinePrimary,
                        errorBorderColor = extended.errorText,
                        focusedLabelColor = extended.primaryText,
                        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.pattern_mode_label),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    PatternModeOption(
                        title = stringResource(R.string.settings_pattern_mode_exact),
                        description = stringResource(R.string.pattern_mode_exact_desc),
                        selected = selectedMode == PatternMatchMode.Exact,
                        onSelect = {
                            selectedMode = PatternMatchMode.Exact
                            errorResId = null
                        },
                        modifier = Modifier.testTag(ScifyTestTags.PATTERN_MODE_EXACT),
                    )

                    PatternModeOption(
                        title = stringResource(R.string.settings_pattern_mode_contains),
                        description = stringResource(R.string.pattern_mode_contains_desc),
                        selected = selectedMode == PatternMatchMode.Contains,
                        onSelect = {
                            selectedMode = PatternMatchMode.Contains
                            errorResId = null
                        },
                        modifier = Modifier.testTag(ScifyTestTags.PATTERN_MODE_CONTAINS),
                    )
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ScifyShapes.InputOrChip,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    border = BorderStroke(width = 1.dp, color = extended.outlineSubtle),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Text(
                        text = stringResource(R.string.pattern_safe_guard_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ScifyPillButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = onDismiss,
                        variant = ScifyButtonVariant.Secondary,
                    )
                    ScifyPillButton(
                        text = stringResource(R.string.action_save),
                        onClick = {
                            val trimmed = keyword.trim()
                            if (trimmed.isEmpty()) {
                                errorResId = R.string.pattern_error_blank
                                return@ScifyPillButton
                            }
                            val isDuplicate = existingPatterns.any { item ->
                                item.id != existingPattern?.id &&
                                    item.mode == selectedMode &&
                                    item.keyword.trim().equals(trimmed, ignoreCase = true)
                            }
                            if (isDuplicate) {
                                errorResId = R.string.pattern_error_duplicate
                                return@ScifyPillButton
                            }
                            onSave(trimmed, selectedMode)
                        },
                        variant = ScifyButtonVariant.Primary,
                        modifier = Modifier.testTag(ScifyTestTags.PATTERN_SAVE_BTN),
                    )
                }
            }
        }
    }
}

@Composable
private fun PatternModeOption(
    title: String,
    description: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = ScifyTheme.extendedColors
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surface
    }
    val borderColor = if (selected) {
        extended.primaryText
    } else {
        extended.outlineSubtle
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .selectable(
                selected = selected,
                onClick = onSelect,
                role = Role.RadioButton,
            ),
        shape = ScifyShapes.InputOrChip,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(width = if (selected) 1.5.dp else 1.dp, color = borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                colors = RadioButtonDefaults.colors(
                    selectedColor = extended.primaryText,
                    unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
