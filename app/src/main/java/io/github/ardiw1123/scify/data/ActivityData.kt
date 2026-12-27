package io.github.ardiw1123.scify.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import io.github.ardiw1123.scify.domain.model.AdMatchReason
import io.github.ardiw1123.scify.domain.model.DailyMuteBucket
import io.github.ardiw1123.scify.domain.model.DiagnosticAction
import io.github.ardiw1123.scify.domain.model.DiagnosticEntry
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.SignalSource
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

const val MAX_DIAGNOSTIC_ENTRIES = 50
const val ROLLING_BUCKET_DAYS = 7
const val MAX_DIAGNOSTIC_FIELD_LENGTH = 256
const val MAX_MUTE_DURATION_MS = 86_400_000L
const val MAX_ACTIVITY_FILE_BYTES = 512 * 1024

internal fun sanitizeActivityText(raw: String, maxLen: Int = MAX_DIAGNOSTIC_FIELD_LENGTH): String =
    raw
        .replace('\r', ' ')
        .replace('\n', ' ')
        .replace('\u0000', ' ')
        .trim()
        .take(maxLen)

internal fun saturatingAddLong(a: Long, b: Long): Long {
    if (a < 0L) return b.coerceAtLeast(0L)
    if (b <= 0L) return a
    return if (Long.MAX_VALUE - a < b) Long.MAX_VALUE else a + b
}

internal fun saturatingAddInt(a: Int, b: Int): Int {
    if (a < 0) return b.coerceAtLeast(0)
    if (b <= 0) return a
    return if (Int.MAX_VALUE - a < b) Int.MAX_VALUE else a + b
}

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
        title = sanitizeActivityText(title),
        artist = sanitizeActivityText(artist),
        durationMs = durationMs.coerceIn(0L, MAX_MUTE_DURATION_MS),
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
            title = sanitizeActivityText(entry.title),
            artist = sanitizeActivityText(entry.artist),
            durationMs = entry.durationMs.coerceIn(0L, MAX_MUTE_DURATION_MS),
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
    val safeDurationMs = estimatedDurationMs.coerceIn(0L, MAX_MUTE_DURATION_MS)
    val cutoffEpochDay = epochDay - (ROLLING_BUCKET_DAYS - 1L)

    var updatedExisting = false
    val nextBuckets = dailyBuckets
        .filter { it.epochDay >= cutoffEpochDay }
        .map { bucket ->
            if (bucket.epochDay == epochDay) {
                updatedExisting = true
                bucket.copy(
                    mutedSegments = saturatingAddInt(bucket.mutedSegments, 1),
                    estimatedMutedMs = saturatingAddLong(bucket.estimatedMutedMs, safeDurationMs),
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
        allTimeMutedSegments = saturatingAddInt(allTimeMutedSegments, 1),
        allTimeEstimatedMutedMs = saturatingAddLong(allTimeEstimatedMutedMs, safeDurationMs),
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
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > MAX_ACTIVITY_FILE_BYTES) {
                throw CorruptionException("Activity file exceeds maximum allowed size.")
            }
            output.write(buffer, 0, read)
        }
        val raw = output.toByteArray().decodeToString()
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
