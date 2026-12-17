package io.github.ardiw1123.scify.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import io.github.ardiw1123.scify.domain.clock.Clock
import io.github.ardiw1123.scify.domain.model.DiagnosticEntry
import io.github.ardiw1123.scify.domain.model.MuteStatistics
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.ZoneId

class ActivityRepository(
    private val dataStore: DataStore<PersistedActivityData>,
    private val clock: Clock,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    private val sessionMutedSegments = MutableStateFlow(0)

    val diagnostics: Flow<List<DiagnosticEntry>> = dataStore.data.map { persisted ->
        persisted.diagnostics.map { it.toDomain() }
    }

    val statistics: Flow<MuteStatistics> = combine(
        dataStore.data,
        sessionMutedSegments,
    ) { persisted, sessionCount ->
        val currentEpochDay = epochDayForTimestamp(clock.nowEpochMs(), zoneId)
        val buckets = persisted.rollingSevenDayBuckets(currentEpochDay)
        MuteStatistics(
            sessionMutedSegments = sessionCount,
            lastSevenDaysMutedSegments = buckets.sumOf { it.mutedSegments },
            allTimeMutedSegments = persisted.allTimeMutedSegments,
            estimatedMutedMs = persisted.allTimeEstimatedMutedMs,
            dailyBuckets = buckets,
        )
    }

    suspend fun recordAdMuted(estimatedDurationMs: Long, timestampMs: Long) {
        val epochDay = epochDayForTimestamp(timestampMs, zoneId)
        dataStore.updateData { current ->
            current.withRecordedAdMute(
                epochDay = epochDay,
                estimatedDurationMs = estimatedDurationMs,
            )
        }
        sessionMutedSegments.update { it + 1 }
    }

    suspend fun appendDiagnostic(entry: DiagnosticEntry) {
        dataStore.updateData { current ->
            current.withAppendedDiagnostic(entry)
        }
    }

    suspend fun clearDiagnostics() {
        dataStore.updateData { current ->
            current.copy(diagnostics = emptyList())
        }
    }

    suspend fun resetStatistics() {
        dataStore.updateData { current ->
            current.copy(
                allTimeMutedSegments = 0,
                allTimeEstimatedMutedMs = 0L,
                dailyBuckets = emptyList(),
            )
        }
        sessionMutedSegments.value = 0
    }

    companion object {
        private const val ACTIVITY_FILE_NAME = "scify_activity.json"

        fun create(context: Context, clock: Clock): ActivityRepository {
            val dataStore = DataStoreFactory.create(
                serializer = ActivitySerializer,
                corruptionHandler = ReplaceFileCorruptionHandler { PersistedActivityData() },
                produceFile = { context.dataStoreFile(ACTIVITY_FILE_NAME) },
            )
            return ActivityRepository(dataStore = dataStore, clock = clock)
        }
    }
}
