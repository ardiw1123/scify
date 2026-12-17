package io.github.ardiw1123.scify.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.DailyMuteBucket
import io.github.ardiw1123.scify.domain.model.DiagnosticAction
import io.github.ardiw1123.scify.domain.model.DiagnosticEntry
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.SignalSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId

const val MAX_DIAGNOSTIC_ENTRIES = 50
const val ROLLING_BUCKET_DAYS = 7

@Serializable
data class DiagnosticEntryDto(
    val id: String,
    val timestampMs: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val classification: String,
    val reason: String,
    val action: String,
    val source: String,
) {
    fun toDomain(): DiagnosticEntry = DiagnosticEntry(
        id = id,
        timestampMs = timestampMs,
        title = title,
        artist = artist,
        durationMs = durationMs,
        classification = runCatching { enumValueOf<PlaybackClassification>(classification) }
            .getOrDefault(PlaybackClassification.Idle),
        reason = runCatching { enumValueOf<AdMatchReason>(reason) }
            .getOrDefault(AdMatchReason.NotAnAd),
        action = runCatching { enumValueOf<DiagnosticAction>(action) }
            .getOrDefault(DiagnosticAction.ClassifiedIdle),
        source = runCatching { enumValueOf<SignalSource>(source) }
            .getOrDefault(SignalSource.MediaSession),
    )

    companion object {
        fun fromDomain(entry: DiagnosticEntry): DiagnosticEntryDto = DiagnosticEntryDto(
            id = entry.id,
            timestampMs = entry.timestampMs,
            title = entry.title,
            artist = entry.artist,
            durationMs = entry.durationMs,
            classification = entry.classification.name,
            reason = entry.reason.name,
            action = entry.action.name,
            source = entry.source.name,
        )
    }
}

@Serializable
data class DailyMuteBucketDto(
    val epochDay: Long,
    val mutedSegments: Int,
    val estimatedMutedMs: Long,
) {
    fun toDomain(): DailyMuteBucket = DailyMuteBucket(
        epochDay = epochDay,
        mutedSegments = mutedSegments,
        estimatedMutedMs = estimatedMutedMs,
    )
}

@Serializable
data class PersistedActivityData(
    val allTimeMutedSegments: Int = 0,
    val allTimeEstimatedMutedMs: Long = 0L,
    val dailyBuckets: List<DailyMuteBucketDto> = emptyList(),
    val diagnostics: List<DiagnosticEntryDto> = emptyList(),
)

fun PersistedActivityData.withAppendedDiagnostic(entry: DiagnosticEntry): PersistedActivityData {
    val updated = (listOf(DiagnosticEntryDto.fromDomain(entry)) + diagnostics)
        .take(MAX_DIAGNOSTIC_ENTRIES)
    return copy(diagnostics = updated)
}

fun PersistedActivityData.withRecordedAdMute(
    epochDay: Long,
    estimatedDurationMs: Long,
): PersistedActivityData {
    val safeDurationMs = estimatedDurationMs.coerceAtLeast(0L)
    val cutoffEpochDay = epochDay - (ROLLING_BUCKET_DAYS - 1L)

    var updatedExisting = false
    val nextBuckets = dailyBuckets
        .filter { it.epochDay >= cutoffEpochDay }
        .map { bucket ->
            if (bucket.epochDay == epochDay) {
                updatedExisting = true
                bucket.copy(
                    mutedSegments = bucket.mutedSegments + 1,
                    estimatedMutedMs = bucket.estimatedMutedMs + safeDurationMs,
                )
            } else {
                bucket
            }
        }
        .let { filtered ->
            if (updatedExisting) {
                filtered
            } else {
                filtered + DailyMuteBucketDto(
                    epochDay = epochDay,
                    mutedSegments = 1,
                    estimatedMutedMs = safeDurationMs,
                )
            }
        }
        .sortedBy { it.epochDay }

    return copy(
        allTimeMutedSegments = allTimeMutedSegments + 1,
        allTimeEstimatedMutedMs = allTimeEstimatedMutedMs + safeDurationMs,
        dailyBuckets = nextBuckets,
    )
}

fun PersistedActivityData.rollingSevenDayBuckets(currentEpochDay: Long): List<DailyMuteBucket> {
    val bucketsByDay = dailyBuckets.associateBy { it.epochDay }
    val startEpochDay = currentEpochDay - (ROLLING_BUCKET_DAYS - 1L)
    return (startEpochDay..currentEpochDay).map { day ->
        val existing = bucketsByDay[day]
        DailyMuteBucket(
            epochDay = day,
            mutedSegments = existing?.mutedSegments ?: 0,
            estimatedMutedMs = existing?.estimatedMutedMs ?: 0L,
        )
    }
}

fun epochDayForTimestamp(
    timestampMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): Long = Instant.ofEpochMilli(timestampMs).atZone(zoneId).toLocalDate().toEpochDay()

object ActivitySerializer : Serializer<PersistedActivityData> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val defaultValue: PersistedActivityData = PersistedActivityData()

    override suspend fun readFrom(input: InputStream): PersistedActivityData {
        val raw = input.readBytes().decodeToString()
        return try {
            json.decodeFromString(PersistedActivityData.serializer(), raw)
        } catch (exception: SerializationException) {
            throw CorruptionException("Cannot read PersistedActivityData.", exception)
        }
    }

    override suspend fun writeTo(t: PersistedActivityData, output: OutputStream) {
        val encoded = json.encodeToString(PersistedActivityData.serializer(), t)
        output.write(encoded.encodeToByteArray())
    }
}
