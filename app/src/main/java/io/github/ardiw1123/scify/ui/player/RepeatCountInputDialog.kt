package io.github.ardiw1123.scify.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.domain.model.TrackRepeatSnapshot
import io.github.ardiw1123.scify.ui.ScifyTestTags
import io.github.ardiw1123.scify.ui.components.ScifyButtonVariant
import io.github.ardiw1123.scify.ui.components.ScifyPillButton
import io.github.ardiw1123.scify.ui.theme.ScifyShapes
import io.github.ardiw1123.scify.ui.theme.ScifyTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RepeatCountInputDialog(
    currentTargetCount: Int,
    onDismiss: () -> Unit,
    onReset: () -> Unit,
    onSave: (Int) -> Unit,
) {
    var inputText by rememberSaveable(currentTargetCount) {
        mutableStateOf(currentTargetCount.toString())
    }
    var showError by rememberSaveable { mutableStateOf(false) }

    val extended = ScifyTheme.extendedColors

    fun submit() {
        val parsed = inputText.trim().toIntOrNull()
        if (parsed != null && parsed in TrackRepeatSnapshot.MIN_REPEAT_COUNT..TrackRepeatSnapshot.MAX_REPEAT_COUNT) {
            onSave(parsed)
        } else {
            showError = true
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .imePadding()
                .testTag(ScifyTestTags.PLAYER_REPEAT_INPUT_DIALOG),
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
                    text = stringResource(R.string.player_repeat_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Text(
                    text = stringResource(
                        R.string.player_repeat_dialog_desc,
                        TrackRepeatSnapshot.MIN_REPEAT_COUNT,
                        TrackRepeatSnapshot.MAX_REPEAT_COUNT,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { updated ->
                        inputText = updated.filter(Char::isDigit).take(3)
                        showError = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ScifyTestTags.PLAYER_REPEAT_INPUT_FIELD),
                    label = {
                        Text(text = stringResource(R.string.player_repeat_input_label))
                    },
                    singleLine = true,
                    shape = ScifyShapes.InputOrChip,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { submit() },
                    ),
                    isError = showError,
                    supportingText = if (showError) {
                        {
                            Text(
                                text = stringResource(
                                    R.string.player_repeat_input_error,
                                    TrackRepeatSnapshot.MIN_REPEAT_COUNT,
                                    TrackRepeatSnapshot.MAX_REPEAT_COUNT,
                                ),
                                color = extended.errorText,
                            )
                        }
                    } else {
                        null
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = extended.outlinePrimary,
                        errorBorderColor = extended.errorText,
                        focusedLabelColor = extended.primaryText,
                        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )

                Spacer(modifier = Modifier.height(2.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ScifyPillButton(
                        text = stringResource(R.string.player_repeat_reset_btn),
                        onClick = onReset,
                        variant = ScifyButtonVariant.Secondary,
                        modifier = Modifier.testTag(ScifyTestTags.PLAYER_REPEAT_DIALOG_RESET_BTN),
                    )
                    ScifyPillButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = onDismiss,
                        variant = ScifyButtonVariant.Secondary,
                    )
                    ScifyPillButton(
                        text = stringResource(R.string.action_save),
                        onClick = { submit() },
                        variant = ScifyButtonVariant.Primary,
                        modifier = Modifier.testTag(ScifyTestTags.PLAYER_REPEAT_DIALOG_SAVE_BTN),
                    )
                }
            }
        }
    }
}
