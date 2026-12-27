package io.github.ardiw1123.scify.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.InterProcessCoordinator
import androidx.datastore.core.ReadScope
import androidx.datastore.core.Serializer
import androidx.datastore.core.Storage
import androidx.datastore.core.StorageConnection
import androidx.datastore.core.WriteScope
import androidx.datastore.core.createSingleProcessCoordinator
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import io.github.ardiw1123.scify.domain.clock.Clock
import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.DiagnosticAction
import io.github.ardiw1123.scify.domain.model.DiagnosticEntry
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.SignalSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.ZoneOffset

class ActivityRingBufferAndStatsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeClock(var nowMs: Long) : Clock {
        override fun nowEpochMs(): Long = nowMs
    }

    private fun entry(index: Int): DiagnosticEntry = DiagnosticEntry(
        id = "entry-$index",
        timestampMs = 1_700_000_000_000L + index * 1_000L,
        title = "Title $index",
        artist = if (index % 2 == 0) "" else "Spotify",
        durationMs = 30_000L,
        classification = PlaybackClassification.AdPlaying,
        reason = AdMatchReason.BuiltInTitleMarker,
        action = DiagnosticAction.Muted,
        source = SignalSource.MediaSession,
    )

    private fun utcTimestampForDay(epochDay: Long): Long =
        epochDay * 86_400_000L + 3_600_000L

    private fun createActivityDataStore(
        fileName: String,
        scope: CoroutineScope,
    ): DataStore<PersistedActivityData> {
        val file = File(tempFolder.root, fileName)
        return DataStoreFactory.create(
            storage = object : Storage<PersistedActivityData> {
                override fun createConnection(): StorageConnection<PersistedActivityData> {
                    val coordinator = createSingleProcessCoordinator(file)
                    return object : StorageConnection<PersistedActivityData> {
                        override val coordinator: InterProcessCoordinator = coordinator
                        override suspend fun <R> readScope(
                            block: suspend ReadScope<PersistedActivityData>.(locked: Boolean) -> R,
                        ): R {
                            val scopeObj = object : ReadScope<PersistedActivityData> {
                                override suspend fun readData(): PersistedActivityData {
                                    if (!file.exists()) return ActivitySerializer.defaultValue
                                    return file.inputStream().use { ActivitySerializer.readFrom(it) }
                                }
                                override fun close() {}
                            }
                            return scopeObj.block(false)
                        }
                        override suspend fun writeScope(
                            block: suspend WriteScope<PersistedActivityData>.() -> Unit,
                        ) {
                            val scopeObj = object : WriteScope<PersistedActivityData> {
                                override suspend fun readData(): PersistedActivityData {
                                    if (!file.exists()) return ActivitySerializer.defaultValue
                                    return file.inputStream().use { ActivitySerializer.readFrom(it) }
                                }
                                override suspend fun writeData(value: PersistedActivityData) {
                                    val bytes = ByteArrayOutputStream().also {
                                        ActivitySerializer.writeTo(value, it)
                                    }.toByteArray()
                                    val tmp = File(file.parentFile, "${file.name}.tmp")
                                    tmp.writeBytes(bytes)
                                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                                }
                                override fun close() {}
                            }
                            scopeObj.block()
                        }
                        override fun close() {}
                    }
                }
            },
            corruptionHandler = ReplaceFileCorruptionHandler { PersistedActivityData() },
            scope = scope,
        )
    }

    @Test
    fun diagnosticRingBuffer_capsAtFiftyAndEvictsOldestNewestFirst() = runTest {
        var persisted = PersistedActivityData()
        for (i in 0 until 60) {
            persisted = persisted.withAppendedDiagnostic(entry(i))
        }

        assertEquals(MAX_DIAGNOSTIC_ENTRIES, persisted.diagnostics.size)
        assertEquals("entry-59", persisted.diagnostics.first().id)
        assertEquals("entry-10", persisted.diagnostics.last().id)

        val clock = FakeClock(utcTimestampForDay(100L))
        val dataStore = createActivityDataStore("activity_ring.json", backgroundScope)
        val repository = ActivityRepository(dataStore, clock, ZoneOffset.UTC)

        for (i in 0 until 55) {
            repository.appendDiagnostic(entry(i))
        }

        val diagnostics = repository.diagnostics.first()
        assertEquals(50, diagnostics.size)
        assertEquals("entry-54", diagnostics.first().id)
        assertEquals("entry-5", diagnostics.last().id)
    }

    @Test
    fun rollingBuckets_pruneOlderThanSevenDaysAcrossDateRolloverWhilePreservingAllTime() {
        var persisted = PersistedActivityData()
        persisted = persisted.withRecordedAdMute(epochDay = 100L, estimatedDurationMs = 30_000L)
        persisted = persisted.withRecordedAdMute(epochDay = 100L, estimatedDurationMs = 15_000L)
        persisted = persisted.withRecordedAdMute(epochDay = 102L, estimatedDurationMs = 20_000L)
        persisted = persisted.withRecordedAdMute(epochDay = 107L, estimatedDurationMs = 25_000L)

        // Day 107 cutoff is 107 - 6 = 101, so day 100 bucket is pruned while all-time keeps all 4 mutes.
        assertEquals(4, persisted.allTimeMutedSegments)
        assertEquals(90_000L, persisted.allTimeEstimatedMutedMs)
        assertEquals(listOf(102L, 107L), persisted.dailyBuckets.map { it.epochDay })

        val rolling = persisted.rollingSevenDayBuckets(currentEpochDay = 107L)
        assertEquals(7, rolling.size)
        assertEquals((101L..107L).toList(), rolling.map { it.epochDay })
        assertEquals(0, rolling[0].mutedSegments) // day 101
        assertEquals(1, rolling[1].mutedSegments) // day 102
        assertEquals(20_000L, rolling[1].estimatedMutedMs)
        assertEquals(0, rolling[2].mutedSegments) // day 103
        assertEquals(1, rolling[6].mutedSegments) // day 107
        assertEquals(25_000L, rolling[6].estimatedMutedMs)
    }

    @Test
    fun statistics_calculatesEstimatedMinutesAndIgnoresNegativeDurations() = runTest {
        val day = 200L
        val clock = FakeClock(utcTimestampForDay(day))
        val dataStore = createActivityDataStore("activity_minutes.json", backgroundScope)
        val repository = ActivityRepository(dataStore, clock, ZoneOffset.UTC)

        repository.recordAdMuted(estimatedDurationMs = 90_000L, timestampMs = utcTimestampForDay(day))
        repository.recordAdMuted(estimatedDurationMs = 60_000L, timestampMs = utcTimestampForDay(day))
        repository.recordAdMuted(estimatedDurationMs = -10_000L, timestampMs = utcTimestampForDay(day))

        val stats = repository.statistics.first()
        assertEquals(3, stats.sessionMutedSegments)
        assertEquals(3, stats.lastSevenDaysMutedSegments)
        assertEquals(3, stats.allTimeMutedSegments)
        assertEquals(150_000L, stats.estimatedMutedMs)
        assertEquals(2L, stats.estimatedMutedMinutes)
    }

    @Test
    fun clearDiagnostics_and_resetStatistics_operateIndependently() = runTest {
        val day = 300L
        val clock = FakeClock(utcTimestampForDay(day))
        val dataStore = createActivityDataStore("activity_reset.json", backgroundScope)
        val repository = ActivityRepository(dataStore, clock, ZoneOffset.UTC)

        repository.recordAdMuted(estimatedDurationMs = 120_000L, timestampMs = utcTimestampForDay(day))
        repository.appendDiagnostic(entry(1))

        repository.clearDiagnostics()
        assertTrue(repository.diagnostics.first().isEmpty())
        assertEquals(1, repository.statistics.first().allTimeMutedSegments)
        assertEquals(1, repository.statistics.first().sessionMutedSegments)

        repository.appendDiagnostic(entry(2))
        repository.resetStatistics()

        val afterResetStats = repository.statistics.first()
        assertEquals(0, afterResetStats.sessionMutedSegments)
        assertEquals(0, afterResetStats.lastSevenDaysMutedSegments)
        assertEquals(0, afterResetStats.allTimeMutedSegments)
        assertEquals(0L, afterResetStats.estimatedMutedMs)
        assertTrue(afterResetStats.dailyBuckets.all { it.mutedSegments == 0 && it.estimatedMutedMs == 0L })

        val diagnosticsAfterReset = repository.diagnostics.first()
        assertEquals(1, diagnosticsAfterReset.size)
        assertEquals("entry-2", diagnosticsAfterReset.first().id)
    }

    @Test
    fun sessionCounter_resetsOnNewRepositoryInstanceWhilePersistedStatsRemain() = runTest {
        val day = 400L
        val clock = FakeClock(utcTimestampForDay(day))
        val dataStore = createActivityDataStore("activity_session.json", backgroundScope)

        val firstProcessRepo = ActivityRepository(dataStore, clock, ZoneOffset.UTC)
        firstProcessRepo.recordAdMuted(estimatedDurationMs = 60_000L, timestampMs = utcTimestampForDay(day))
        firstProcessRepo.recordAdMuted(estimatedDurationMs = 60_000L, timestampMs = utcTimestampForDay(day))
        assertEquals(2, firstProcessRepo.statistics.first().sessionMutedSegments)

        val secondProcessRepo = ActivityRepository(dataStore, clock, ZoneOffset.UTC)
        val secondStats = secondProcessRepo.statistics.first()
        assertEquals(0, secondStats.sessionMutedSegments)
        assertEquals(2, secondStats.lastSevenDaysMutedSegments)
        assertEquals(2, secondStats.allTimeMutedSegments)
        assertEquals(120_000L, secondStats.estimatedMutedMs)
    }

    @Test
    fun statisticsFlow_excludesExpiredBucketsWhenClockAdvancesWithoutNewMutes() = runTest {
        val clock = FakeClock(utcTimestampForDay(100L))
        val dataStore = createActivityDataStore("activity_rollover_read.json", backgroundScope)
        val repository = ActivityRepository(dataStore, clock, ZoneOffset.UTC)
        repository.recordAdMuted(estimatedDurationMs = 30_000L, timestampMs = utcTimestampForDay(100L))

        clock.nowMs = utcTimestampForDay(107L)
        val rolledOverStats = repository.statistics.first()
        assertEquals(1, rolledOverStats.allTimeMutedSegments)
        assertEquals(0, rolledOverStats.lastSevenDaysMutedSegments)
        assertEquals((101L..107L).toList(), rolledOverStats.dailyBuckets.map { it.epochDay })
    }

    @Test
    fun recordedAdMute_saturatesCountersAndCapsDuration() {
        val saturated = PersistedActivityData(
            allTimeMutedSegments = Int.MAX_VALUE,
            allTimeEstimatedMutedMs = Long.MAX_VALUE - 10L,
            dailyBuckets = listOf(
                DailyMuteBucketDto(
                    epochDay = 500L,
                    mutedSegments = Int.MAX_VALUE,
                    estimatedMutedMs = Long.MAX_VALUE - 10L,
                ),
            ),
        ).withRecordedAdMute(epochDay = 500L, estimatedDurationMs = Long.MAX_VALUE)

        assertEquals(Int.MAX_VALUE, saturated.allTimeMutedSegments)
        assertEquals(Long.MAX_VALUE, saturated.allTimeEstimatedMutedMs)
        assertEquals(Int.MAX_VALUE, saturated.dailyBuckets.single().mutedSegments)
        assertEquals(Long.MAX_VALUE, saturated.dailyBuckets.single().estimatedMutedMs)

        val capped = PersistedActivityData()
            .withRecordedAdMute(epochDay = 500L, estimatedDurationMs = Long.MAX_VALUE)
        assertEquals(MAX_MUTE_DURATION_MS, capped.allTimeEstimatedMutedMs)

        val longEntry = DiagnosticEntryDto.fromDomain(
            entry(1).copy(title = "T".repeat(400) + "\nbad", artist = "A".repeat(400) + "\r\u0000"),
        )
        assertEquals(MAX_DIAGNOSTIC_FIELD_LENGTH, longEntry.title.length)
        assertEquals(MAX_DIAGNOSTIC_FIELD_LENGTH, longEntry.artist.length)
        assertTrue(!longEntry.title.contains('\n'))
        assertTrue(!longEntry.artist.contains('\u0000'))
    }
}
