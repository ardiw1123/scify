package io.github.ardiw1123.scify.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ardiw1123.scify.R
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.ProtectionState
import io.github.ardiw1123.scify.runtime.ProtectionUiState
import io.github.ardiw1123.scify.ui.ScifyTestTags
import io.github.ardiw1123.scify.ui.components.PlaybackClassificationBadge
import io.github.ardiw1123.scify.ui.components.ProtectionStateBadge
import io.github.ardiw1123.scify.ui.components.ScifyButtonVariant
import io.github.ardiw1123.scify.ui.components.ScifyCard
import io.github.ardiw1123.scify.ui.components.ScifyPillButton
import io.github.ardiw1123.scify.ui.theme.ScifyShapes
import io.github.ardiw1123.scify.ui.theme.ScifyTheme
import io.github.ardiw1123.scify.ui.theme.TabularNumeralStyle

@Composable
fun HomeScreen(
    container: ScifyAppContainer,
    onNavigateToPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(container),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .testTag(ScifyTestTags.HOME_SCREEN),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.home_title),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
        )

        when (val state = uiState) {
            HomeScreenState.Loading -> {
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

            is HomeScreenState.Error -> {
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

            is HomeScreenState.Ready -> {
                val protection = state.protection

                if (protection.permissionRevokedError) {
                    PermissionRevokedBanner(
                        onOpenPermissions = {
                            viewModel.clearPermissionError()
                            onNavigateToPermissions()
                        },
                    )
                }

                HeroProtectionCard(
                    protection = protection,
                    webPlayerAutoMuteActive = state.webPlayerAutoMuteActive,
                    onActivate = viewModel::activate,
                    onPause = viewModel::pause,
                    onResume = viewModel::resume,
                    onStop = viewModel::stop,
                )

                SessionCounterAndEmergencyCard(
                    sessionMutedSegments = state.stats.sessionMutedSegments,
                    protection = protection,
                    onToggleEmergencyMute = viewModel::toggleEmergencyMute,
                )

                PlaybackSignalCard(
                    protection = protection,
                    spotifyInstalled = state.spotifyInstalled,
                    onPrevious = viewModel::skipPrevious,
                    onPlayPause = viewModel::togglePlayPause,
                    onNext = viewModel::skipNext,
                    onOpenSpotify = viewModel::openSpotify,
                )
            }
        }
    }
}

@Composable
private fun PermissionRevokedBanner(
    onOpenPermissions: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    ScifyCard(
        containerColor = extended.errorContainer,
        contentColor = extended.errorText,
        borderColor = extended.errorText,
        borderWidth = 1.5.dp,
    ) {
        Text(
            text = stringResource(R.string.home_permission_revoked_banner),
            style = MaterialTheme.typography.bodyMedium,
            color = extended.errorText,
        )
        Spacer(modifier = Modifier.height(12.dp))
        ScifyPillButton(
            text = stringResource(R.string.home_open_permissions_btn),
            onClick = onOpenPermissions,
            variant = ScifyButtonVariant.Danger,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroProtectionCard(
    protection: ProtectionUiState,
    webPlayerAutoMuteActive: Boolean,
    onActivate: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    val borderColor = when (protection.protectionState) {
        ProtectionState.Active -> extended.primaryText
        ProtectionState.Paused -> extended.adAmberText
        ProtectionState.Stopped -> extended.outlineSubtle
    }
    val statusTitle = when (protection.protectionState) {
        ProtectionState.Active -> stringResource(R.string.protection_state_active)
        ProtectionState.Paused -> stringResource(R.string.protection_state_paused)
        ProtectionState.Stopped -> stringResource(R.string.protection_state_stopped)
    }
    val statusDescription = when (protection.protectionState) {
        ProtectionState.Active -> stringResource(R.string.home_state_active_desc)
        ProtectionState.Paused -> stringResource(R.string.home_state_paused_desc)
        ProtectionState.Stopped -> stringResource(R.string.home_state_stopped_desc)
    }

    ScifyCard(
        modifier = Modifier.testTag(ScifyTestTags.HOME_HERO_CARD),
        shape = ScifyShapes.HeroCard,
        borderColor = borderColor,
        borderWidth = 1.5.dp,
        contentPadding = PaddingValues(20.dp),
    ) {
        ProtectionStateBadge(
            state = protection.protectionState,
            modifier = Modifier.testTag(ScifyTestTags.HOME_STATUS_BADGE),
        )

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = statusTitle,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = statusDescription,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (protection.protectionState == ProtectionState.Stopped && webPlayerAutoMuteActive) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.home_web_automute_active_note),
                style = MaterialTheme.typography.bodySmall,
                color = extended.adAmberText,
                modifier = Modifier.testTag(ScifyTestTags.HOME_WEB_AUTOMUTE_NOTE),
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (protection.protectionState) {
                ProtectionState.Stopped -> {
                    ScifyPillButton(
                        text = stringResource(R.string.action_activate),
                        onClick = onActivate,
                        variant = ScifyButtonVariant.Primary,
                        modifier = Modifier.testTag(ScifyTestTags.HOME_ACTIVATE_BTN),
                    )
                }

                ProtectionState.Active -> {
                    ScifyPillButton(
                        text = stringResource(R.string.action_pause),
                        onClick = onPause,
                        variant = ScifyButtonVariant.Secondary,
                        modifier = Modifier.testTag(ScifyTestTags.HOME_PAUSE_BTN),
                    )
                    ScifyPillButton(
                        text = stringResource(R.string.action_stop),
                        onClick = onStop,
                        variant = ScifyButtonVariant.Tonal,
                        modifier = Modifier.testTag(ScifyTestTags.HOME_STOP_BTN),
                    )
                }

                ProtectionState.Paused -> {
                    ScifyPillButton(
                        text = stringResource(R.string.action_resume),
                        onClick = onResume,
                        variant = ScifyButtonVariant.Primary,
                        modifier = Modifier.testTag(ScifyTestTags.HOME_RESUME_BTN),
                    )
                    ScifyPillButton(
                        text = stringResource(R.string.action_stop),
                        onClick = onStop,
                        variant = ScifyButtonVariant.Tonal,
                        modifier = Modifier.testTag(ScifyTestTags.HOME_STOP_BTN),
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionCounterAndEmergencyCard(
    sessionMutedSegments: Int,
    protection: ProtectionUiState,
    onToggleEmergencyMute: () -> Unit,
) {
    val extended = ScifyTheme.extendedColors
    ScifyCard {
        Text(
            text = stringResource(R.string.home_session_counter_label),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (sessionMutedSegments > 0) {
            Text(
                text = sessionMutedSegments.toString(),
                style = TabularNumeralStyle.copy(fontSize = 32.sp, lineHeight = 36.sp),
                color = extended.primaryText,
                modifier = Modifier.testTag(ScifyTestTags.HOME_SESSION_COUNT),
            )
        } else {
            Text(
                text = stringResource(R.string.home_session_counter_idle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(ScifyTestTags.HOME_SESSION_COUNT),
            )
        }

        if (protection.managedMuteActive) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.home_managed_mute_note),
                style = MaterialTheme.typography.bodySmall,
                color = extended.adAmberText,
            )
        }

        if (protection.manualOverrideActive) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.home_manual_override_note),
                style = MaterialTheme.typography.bodySmall,
                color = extended.adAmberText,
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        ScifyPillButton(
            text = stringResource(
                if (protection.emergencyMuted) {
                    R.string.home_emergency_restore_btn
                } else {
                    R.string.home_emergency_mute_btn
                },
            ),
            onClick = onToggleEmergencyMute,
            variant = if (protection.emergencyMuted) {
                ScifyButtonVariant.Primary
            } else {
                ScifyButtonVariant.Secondary
            },
            modifier = Modifier.testTag(ScifyTestTags.HOME_EMERGENCY_MUTE_BTN),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackSignalCard(
    protection: ProtectionUiState,
    spotifyInstalled: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onOpenSpotify: () -> Boolean,
) {
    var openSpotifyFailed by rememberSaveable { mutableStateOf(false) }

    val hasActiveSignal = protection.protectionState == ProtectionState.Active && (
        protection.classification != PlaybackClassification.Idle ||
            protection.currentTitle.isNotBlank() ||
            protection.currentArtist.isNotBlank() ||
            protection.isSpotifyPlaying
        )

    ScifyCard(
        modifier = Modifier.testTag(ScifyTestTags.HOME_PLAYBACK_CARD),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.home_playback_card_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            PlaybackClassificationBadge(classification = protection.classification)
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (hasActiveSignal) {
            Text(
                text = protection.currentTitle.ifBlank {
                    stringResource(R.string.home_playback_unknown_title)
                },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = protection.currentArtist.ifBlank {
                    stringResource(R.string.home_playback_unknown_artist)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val emptyMessage = if (protection.protectionState == ProtectionState.Stopped) {
                stringResource(R.string.home_playback_empty_stopped)
            } else {
                stringResource(R.string.home_playback_empty_active)
            }
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TransportCircleButton(
                kind = TransportIconKind.Previous,
                contentDescription = stringResource(R.string.home_playback_prev_cd),
                onClick = onPrevious,
                testTag = ScifyTestTags.HOME_PREV_BTN,
            )
            TransportCircleButton(
                kind = if (protection.isSpotifyPlaying) {
                    TransportIconKind.Pause
                } else {
                    TransportIconKind.Play
                },
                contentDescription = stringResource(R.string.home_playback_play_pause_cd),
                onClick = onPlayPause,
                testTag = ScifyTestTags.HOME_PLAY_PAUSE_BTN,
            )
            TransportCircleButton(
                kind = TransportIconKind.Next,
                contentDescription = stringResource(R.string.home_playback_next_cd),
                onClick = onNext,
                testTag = ScifyTestTags.HOME_NEXT_BTN,
            )

            ScifyPillButton(
                text = stringResource(R.string.home_open_spotify_btn),
                onClick = {
                    openSpotifyFailed = !onOpenSpotify()
                },
                variant = ScifyButtonVariant.Tonal,
                modifier = Modifier.testTag(ScifyTestTags.HOME_OPEN_SPOTIFY_BTN),
            )
        }

        if (!spotifyInstalled || openSpotifyFailed) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.home_spotify_not_installed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private enum class TransportIconKind {
    Previous,
    Play,
    Pause,
    Next,
}

@Composable
private fun TransportCircleButton(
    kind: TransportIconKind,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String,
) {
    val extended = ScifyTheme.extendedColors
    val iconColor = MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
        shape = ScifyShapes.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = iconColor,
        border = BorderStroke(width = 1.dp, color = extended.outlinePrimary),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        TransportGlyph(
            kind = kind,
            tint = iconColor,
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
        )
    }
}

@Composable
private fun TransportGlyph(
    kind: TransportIconKind,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (kind) {
            TransportIconKind.Previous -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.16f),
                    size = Size(w * 0.14f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
                )
                val triangle = Path().apply {
                    moveTo(w * 0.84f, h * 0.16f)
                    lineTo(w * 0.34f, h * 0.50f)
                    lineTo(w * 0.84f, h * 0.84f)
                    close()
                }
                drawPath(path = triangle, color = tint)
            }

            TransportIconKind.Play -> {
                val triangle = Path().apply {
                    moveTo(w * 0.24f, h * 0.14f)
                    lineTo(w * 0.86f, h * 0.50f)
                    lineTo(w * 0.24f, h * 0.86f)
                    close()
                }
                drawPath(path = triangle, color = tint)
            }

            TransportIconKind.Pause -> {
                val barW = w * 0.22f
                val barH = h * 0.68f
                val top = h * 0.16f
                val corner = CornerRadius(w * 0.05f, w * 0.05f)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.20f, top),
                    size = Size(barW, barH),
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.58f, top),
                    size = Size(barW, barH),
                    cornerRadius = corner,
                )
            }

            TransportIconKind.Next -> {
                val triangle = Path().apply {
                    moveTo(w * 0.16f, h * 0.16f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.16f, h * 0.84f)
                    close()
                }
                drawPath(path = triangle, color = tint)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.72f, h * 0.16f),
                    size = Size(w * 0.14f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
                )
            }
        }
    }
}
