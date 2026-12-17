package io.github.ardiw1123.scify.ui.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.ardiw1123.scify.data.ActivityRepository
import io.github.ardiw1123.scify.di.ScifyAppContainer
import io.github.ardiw1123.scify.domain.model.DiagnosticEntry
import io.github.ardiw1123.scify.domain.model.MuteStatistics
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface ActivityScreenState {
    data object Loading : ActivityScreenState
    data class Ready(
        val statistics: MuteStatistics,
        val diagnostics: List<DiagnosticEntry>,
    ) : ActivityScreenState
    data class Error(val message: String) : ActivityScreenState
}

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModel(
    private val activityRepository: ActivityRepository,
) : ViewModel() {

    private val retryTrigger = MutableStateFlow(0)

    val uiState: StateFlow<ActivityScreenState> = retryTrigger
        .flatMapLatest {
            combine(
                activityRepository.statistics,
                activityRepository.diagnostics,
            ) { statistics, diagnostics ->
                ActivityScreenState.Ready(
                    statistics = statistics,
                    diagnostics = diagnostics,
                ) as ActivityScreenState
            }
                .onStart { emit(ActivityScreenState.Loading) }
                .catch { throwable ->
                    emit(ActivityScreenState.Error(throwable.message.orEmpty()))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = ActivityScreenState.Loading,
        )

    fun retry() {
        retryTrigger.update { it + 1 }
    }

    fun clearLogs() {
        viewModelScope.launch {
            activityRepository.clearDiagnostics()
        }
    }

    fun resetStatistics() {
        viewModelScope.launch {
            activityRepository.resetStatistics()
        }
    }

    fun formatLogsForClipboard(entries: List<DiagnosticEntry>): String {
        if (entries.isEmpty()) return ""
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
            .withZone(ZoneId.systemDefault())
        return entries.joinToString(separator = "\n") { entry ->
            val timestamp = formatter.format(Instant.ofEpochMilli(entry.timestampMs))
            val durationLabel = if (entry.durationMs > 0L) {
                "${entry.durationMs / 1000L}s"
            } else {
                "unknown"
            }
            val title = entry.title.ifBlank { "(blank)" }
            val artist = entry.artist.ifBlank { "(blank)" }
            "[$timestamp] ${entry.classification.name} | ${entry.action.name} | " +
                "reason=${entry.reason.name} | source=${entry.source.name} | " +
                "title=\"$title\" | artist=\"$artist\" | duration=$durationLabel"
        }
    }

    companion object {
        fun factory(container: ScifyAppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ActivityViewModel(container.activityRepository) as T
                }
            }
    }
}
