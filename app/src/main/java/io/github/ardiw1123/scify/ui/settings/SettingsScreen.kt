package io.github.ardiw1123.scify.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ardiw1123.scify.BuildConfig
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.data.AppLanguage
import io.github.ardiw1123.scify.data.ThemeMode
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.CustomAdPattern
import io.github.ardiw1123.scify.domain.model.DetectionSettings
import io.github.ardiw1123.scify.domain.model.PatternMatchMode
import io.github.ardiw1123.scify.platform.security.ApkSignatureStatus
import io.github.ardiw1123.scify.platform.security.ApkSignatureVerifier
import io.github.ardiw1123.scify.platform.update.AppUpdateChecker
import io.github.ardiw1123.scify.ui.ScifyTestTags
import io.github.ardiw1123.scify.ui.components.ScifyButtonVariant
import io.github.ardiw1123.scify.ui.components.ScifyCard
import io.github.ardiw1123.scify.ui.components.ScifyPillButton
import io.github.ardiw1123.scify.ui.theme.ScifyShapes
import io.github.ardiw1123.scify.ui.theme.ScifyTheme
import io.github.ardiw1123.scify.ui.theme.TabularNumeralStyle
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    container: ScifyAppContainer,
    onOpenPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(container),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val contextForUpdate = LocalContext.current
    val signatureStatus = remember(contextForUpdate) {
        ApkSignatureVerifier.verify(contextForUpdate)
    }

    var showPatternDialog by rememberSaveable { mutableStateOf(false) }
    var editingPatternId by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag(ScifyTestTags.SETTINGS_SCREEN),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "settings_header") {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        when (val state = uiState) {
            SettingsScreenState.Loading -> {
                item(key = "settings_loading") {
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

            is SettingsScreenState.Error -> {
                item(key = "settings_error") {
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

            is SettingsScreenState.Ready -> {
                val settings = state.settings

                item(key = "section_detection_header") {
                    SectionHeading(text = stringResource(R.string.settings_detection_section))
                }

                item(key = "debounce_card") {
                    DebounceSettingCard(
                        debounceMs = settings.unmuteDebounceMs,
                        onCommitDebounceMs = viewModel::setUnmuteDebounceMs,
                    )
                }

                item(key = "bt_compat_card") {
                    SwitchSettingCard(
                        title = stringResource(R.string.settings_bt_compat_title),
                        description = stringResource(R.string.settings_bt_compat_desc),
                        checked = settings.bluetoothCompatMode,
                        onCheckedChange = viewModel::setBluetoothCompatMode,
                        switchTag = ScifyTestTags.SETTINGS_BT_COMPAT_SWITCH,
                    )
                }

                item(key = "autolaunch_card") {
                    SwitchSettingCard(
                        title = stringResource(R.string.settings_autolaunch_title),
                        description = stringResource(R.string.settings_autolaunch_desc),
                        checked = settings.autoLaunchSpotifyOnActivate,
                        onCheckedChange = viewModel::setAutoLaunchSpotify,
                        switchTag = ScifyTestTags.SETTINGS_AUTOLAUNCH_SWITCH,
                    )
                }

                item(key = "section_patterns_header") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SectionHeading(text = stringResource(R.string.settings_patterns_title))
                        Text(
                            text = stringResource(R.string.settings_patterns_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ScifyPillButton(
                            text = stringResource(R.string.settings_add_pattern_btn),
                            onClick = {
                                editingPatternId = null
                                showPatternDialog = true
                            },
                            variant = ScifyButtonVariant.Primary,
                            modifier = Modifier.testTag(ScifyTestTags.SETTINGS_ADD_PATTERN_BTN),
                        )
                    }
                }

                if (state.patterns.isEmpty()) {
                    item(key = "patterns_empty") {
                        ScifyCard {
                            Text(
                                text = stringResource(R.string.settings_patterns_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    item(key = "patterns_list") {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            state.patterns.forEach { pattern ->
                                CustomPatternCard(
                                    pattern = pattern,
                                    onEdit = {
                                        editingPatternId = pattern.id
                                        showPatternDialog = true
                                    },
                                    onToggle = { enabled ->
                                        viewModel.togglePattern(pattern.id, enabled)
                                    },
                                    onDelete = {
                                        viewModel.deletePattern(pattern.id)
                                    },
                                )
                            }
                        }
                    }
                }

                item(key = "section_permissions") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SectionHeading(text = stringResource(R.string.settings_permissions_section))
                        ScifyCard {
                            Text(
                                text = stringResource(R.string.settings_oem_battery_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ScifyPillButton(
                                    text = stringResource(R.string.settings_oem_battery_btn),
                                    onClick = {
                                        container.oemBatteryIntents.openBatterySettings()
                                    },
                                    variant = ScifyButtonVariant.Secondary,
                                    modifier = Modifier.testTag(
                                        ScifyTestTags.SETTINGS_OEM_BATTERY_BTN,
                                    ),
                                )
                                ScifyPillButton(
                                    text = stringResource(R.string.settings_review_permissions_btn),
                                    onClick = onOpenPermissions,
                                    variant = ScifyButtonVariant.Tonal,
                                )
                            }
                        }
                    }
                }

                item(key = "section_appearance") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SectionHeading(text = stringResource(R.string.settings_appearance_section))
                        ScifyCard {
                            Text(
                                text = stringResource(R.string.settings_theme_label),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SelectableOptionPill(
                                    label = stringResource(R.string.settings_theme_dark),
                                    selected = settings.themeMode == ThemeMode.Dark,
                                    onSelect = { viewModel.setThemeMode(ThemeMode.Dark) },
                                    modifier = Modifier.testTag(ScifyTestTags.SETTINGS_THEME_DARK),
                                )
                                SelectableOptionPill(
                                    label = stringResource(R.string.settings_theme_light),
                                    selected = settings.themeMode == ThemeMode.Light,
                                    onSelect = { viewModel.setThemeMode(ThemeMode.Light) },
                                    modifier = Modifier.testTag(ScifyTestTags.SETTINGS_THEME_LIGHT),
                                )
                                SelectableOptionPill(
                                    label = stringResource(R.string.settings_theme_system),
                                    selected = settings.themeMode == ThemeMode.System,
                                    onSelect = { viewModel.setThemeMode(ThemeMode.System) },
                                    modifier = Modifier.testTag(ScifyTestTags.SETTINGS_THEME_SYSTEM),
                                )
                            }

                            Spacer(modifier = Modifier.height(18.dp))

                            Text(
                                text = stringResource(R.string.settings_language_label),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val selectLanguage: (AppLanguage) -> Unit = { lang ->
                                    viewModel.selectAppLanguage(lang) {
                                        val locales = if (lang.tag.isEmpty()) {
                                            LocaleListCompat.getEmptyLocaleList()
                                        } else {
                                            LocaleListCompat.forLanguageTags(lang.tag)
                                        }
                                        AppCompatDelegate.setApplicationLocales(locales)
                                    }
                                }
                                SelectableOptionPill(
                                    label = stringResource(R.string.settings_language_system),
                                    selected = settings.appLanguage == AppLanguage.System,
                                    onSelect = { selectLanguage(AppLanguage.System) },
                                    modifier = Modifier.testTag(ScifyTestTags.SETTINGS_LANG_SYSTEM),
                                )
                                SelectableOptionPill(
                                    label = stringResource(R.string.settings_language_id),
                                    selected = settings.appLanguage == AppLanguage.Indonesian,
                                    onSelect = { selectLanguage(AppLanguage.Indonesian) },
                                    modifier = Modifier.testTag(ScifyTestTags.SETTINGS_LANG_ID),
                                )
                                SelectableOptionPill(
                                    label = stringResource(R.string.settings_language_en),
                                    selected = settings.appLanguage == AppLanguage.English,
                                    onSelect = { selectLanguage(AppLanguage.English) },
                                    modifier = Modifier.testTag(ScifyTestTags.SETTINGS_LANG_EN),
                                )
                            }
                        }
                    }
                }

                item(key = "section_about") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SectionHeading(text = stringResource(R.string.settings_about_section))
                        ScifyCard {
                            Text(
                                text = stringResource(
                                    R.string.settings_version_format,
                                    BuildConfig.VERSION_NAME,
                                ),
                                style = TabularNumeralStyle.copy(
                                    fontSize = MaterialTheme.typography.titleSmall.fontSize,
                                    lineHeight = MaterialTheme.typography.titleSmall.lineHeight,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.settings_created_by),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag(ScifyTestTags.SETTINGS_CREATED_BY),
                            )
                            if (signatureStatus == ApkSignatureStatus.Unofficial) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.settings_unofficial_build_warning),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScifyTheme.extendedColors.errorText,
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ScifyPillButton(
                                    text = stringResource(R.string.settings_check_update_btn),
                                    onClick = { viewModel.checkForUpdate(BuildConfig.VERSION_NAME) },
                                    enabled = updateState !is UpdateUiState.Checking,
                                    variant = ScifyButtonVariant.Primary,
                                    modifier = Modifier.testTag(ScifyTestTags.SETTINGS_CHECK_UPDATE_BTN),
                                )
                            }

                            val extended = ScifyTheme.extendedColors
                            when (val currentUpdate = updateState) {
                                UpdateUiState.Checking -> {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = stringResource(R.string.settings_update_checking),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag(ScifyTestTags.SETTINGS_UPDATE_STATUS),
                                    )
                                }
                                is UpdateUiState.UpToDate -> {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = stringResource(
                                            R.string.settings_update_up_to_date_format,
                                            currentUpdate.currentVersion,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extended.primaryText,
                                        modifier = Modifier.testTag(ScifyTestTags.SETTINGS_UPDATE_STATUS),
                                    )
                                }
                                is UpdateUiState.Error -> {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = stringResource(
                                            R.string.settings_update_error_format,
                                            currentUpdate.message,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extended.errorText,
                                        modifier = Modifier.testTag(ScifyTestTags.SETTINGS_UPDATE_STATUS),
                                    )
                                }
                                UpdateUiState.Idle,
                                is UpdateUiState.UpdateAvailable,
                                -> Unit
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPatternDialog) {
        val readyState = uiState as? SettingsScreenState.Ready
        val existingPatterns = readyState?.patterns.orEmpty()
        val existingPattern = editingPatternId?.let { id ->
            existingPatterns.firstOrNull { it.id == id }
        }
        CustomAdPatternEditorDialog(
            existingPattern = existingPattern,
            existingPatterns = existingPatterns,
            onDismiss = {
                showPatternDialog = false
                editingPatternId = null
            },
            onSave = { keyword, mode ->
                viewModel.upsertPattern(
                    id = existingPattern?.id,
                    keyword = keyword,
                    mode = mode,
                )
                showPatternDialog = false
                editingPatternId = null
            },
        )
    }

    val availableUpdate = updateState as? UpdateUiState.UpdateAvailable
    if (availableUpdate != null) {
        val sizeText = AppUpdateChecker.formatSizeMb(availableUpdate.release.sizeBytes)
        val sizeSuffix = if (sizeText.isNotEmpty()) " ($sizeText)" else ""
        AlertDialog(
            onDismissRequest = viewModel::dismissUpdateDialog,
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = stringResource(R.string.settings_update_available_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.settings_update_available_desc_format,
                        availableUpdate.release.version,
                        availableUpdate.currentVersion,
                        sizeSuffix,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissUpdateDialog()
                        val launched = runCatching {
                            contextForUpdate.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(availableUpdate.release.downloadUrl),
                                )
                                    .addCategory(Intent.CATEGORY_BROWSABLE)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                        if (launched.isFailure) {
                            viewModel.reportUpdateError("No browser available")
                        }
                    },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag(ScifyTestTags.SETTINGS_DOWNLOAD_UPDATE_BTN),
                ) {
                    Text(
                        text = stringResource(R.string.settings_update_download_btn),
                        color = ScifyTheme.extendedColors.primaryText,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissUpdateDialog,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_update_later_btn),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
        )
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DebounceSettingCard(
    debounceMs: Int,
    onCommitDebounceMs: (Int) -> Unit,
) {
    val clampedInitial = debounceMs.coerceIn(
        DetectionSettings.MIN_UNMUTE_DEBOUNCE_MS,
        DetectionSettings.MAX_UNMUTE_DEBOUNCE_MS,
    )
    var sliderMs by remember(clampedInitial) { mutableIntStateOf(clampedInitial) }
    val extended = ScifyTheme.extendedColors

    ScifyCard {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_debounce_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Surface(
                shape = ScifyShapes.InputOrChip,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = extended.primaryText,
                border = BorderStroke(width = 1.dp, color = extended.primaryText),
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                Text(
                    text = stringResource(R.string.settings_debounce_value_format, sliderMs),
                    style = TabularNumeralStyle.copy(
                        fontSize = MaterialTheme.typography.labelLarge.fontSize,
                        lineHeight = MaterialTheme.typography.labelLarge.lineHeight,
                    ),
                    color = extended.primaryText,
                    modifier = Modifier
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag(ScifyTestTags.SETTINGS_DEBOUNCE_VALUE),
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.settings_debounce_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(10.dp))

        Slider(
            value = sliderMs.toFloat(),
            onValueChange = { raw ->
                val min = DetectionSettings.MIN_UNMUTE_DEBOUNCE_MS
                val max = DetectionSettings.MAX_UNMUTE_DEBOUNCE_MS
                val step = 50
                val snapped = (((raw - min) / step.toFloat()).roundToInt() * step) + min
                sliderMs = snapped.coerceIn(min, max)
            },
            onValueChangeFinished = {
                onCommitDebounceMs(sliderMs)
            },
            valueRange = DetectionSettings.MIN_UNMUTE_DEBOUNCE_MS.toFloat()..
                DetectionSettings.MAX_UNMUTE_DEBOUNCE_MS.toFloat(),
            steps = 25,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ScifyTestTags.SETTINGS_DEBOUNCE_SLIDER),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                activeTickColor = MaterialTheme.colorScheme.onPrimary,
                inactiveTickColor = extended.outlineSubtle,
            ),
        )

        Text(
            text = stringResource(R.string.settings_debounce_range),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchSettingCard(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTag: String,
) {
    val extended = ScifyTheme.extendedColors
    ScifyCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(switchTag),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedBorderColor = extended.outlinePrimary,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    uncheckedBorderColor = extended.outlinePrimary,
                ),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomPatternCard(
    pattern: CustomAdPattern,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    val toggleCd = stringResource(R.string.settings_pattern_toggle_cd)
    val deleteCd = stringResource(R.string.settings_pattern_delete_cd)
    val modeLabel = stringResource(
        when (pattern.mode) {
            PatternMatchMode.Exact -> R.string.settings_pattern_mode_exact
            PatternMatchMode.Contains -> R.string.settings_pattern_mode_contains
        },
    )

    ScifyCard(
        onClick = onEdit,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = pattern.keyword,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        shape = ScifyShapes.InputOrChip,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        border = BorderStroke(width = 1.dp, color = extended.outlineSubtle),
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                    ) {
                        Text(
                            text = modeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Switch(
                checked = pattern.enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics {
                    contentDescription = toggleCd
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedBorderColor = extended.outlinePrimary,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    uncheckedBorderColor = extended.outlinePrimary,
                ),
            )

            IconButton(
                onClick = onDelete,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                DeleteTrashGlyph(
                    tint = extended.errorText,
                    contentDescription = deleteCd,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun DeleteTrashGlyph(
    tint: Color,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier.semantics {
            this.contentDescription = contentDescription
        },
    ) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.10f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)

        drawLine(
            color = tint,
            start = Offset(w * 0.16f, h * 0.26f),
            end = Offset(w * 0.84f, h * 0.26f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        val handle = Path().apply {
            moveTo(w * 0.36f, h * 0.26f)
            lineTo(w * 0.36f, h * 0.14f)
            lineTo(w * 0.64f, h * 0.14f)
            lineTo(w * 0.64f, h * 0.26f)
        }
        drawPath(path = handle, color = tint, style = stroke)

        val body = Path().apply {
            moveTo(w * 0.24f, h * 0.26f)
            lineTo(w * 0.30f, h * 0.86f)
            lineTo(w * 0.70f, h * 0.86f)
            lineTo(w * 0.76f, h * 0.26f)
        }
        drawPath(path = body, color = tint, style = stroke)

        drawLine(
            color = tint,
            start = Offset(w * 0.42f, h * 0.42f),
            end = Offset(w * 0.44f, h * 0.72f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.58f, h * 0.42f),
            end = Offset(w * 0.56f, h * 0.72f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun SelectableOptionPill(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = ScifyTheme.extendedColors
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (selected) {
        if (extended.isDark) MaterialTheme.colorScheme.primary else extended.outlinePrimary
    } else {
        extended.outlineSubtle
    }

    Surface(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .selectable(
                selected = selected,
                onClick = onSelect,
                role = Role.RadioButton,
            ),
        shape = ScifyShapes.Pill,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(width = if (selected) 1.5.dp else 1.dp, color = borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
            )
        }
    }
}
