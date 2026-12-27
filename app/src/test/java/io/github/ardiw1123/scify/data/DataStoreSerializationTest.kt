package io.github.ardiw1123.scify.data

import androidx.datastore.core.CorruptionException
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
import io.github.ardiw1123.scify.domain.model.CustomAdPattern
import io.github.ardiw1123.scify.domain.model.DetectionSettings
import io.github.ardiw1123.scify.domain.model.DiagnosticAction
import io.github.ardiw1123.scify.domain.model.DiagnosticEntry
import io.github.ardiw1123.scify.domain.model.PatternMatchMode
import io.github.ardiw1123.scify.domain.model.PlaybackClassification
import io.github.ardiw1123.scify.domain.model.SignalSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class DataStoreSerializationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun settingsSerializer_roundTripAndUnknownKeysIgnored() = runTest {
        val original = ScifySettings(
            unmuteDebounceMs = 750,
            bluetoothCompatMode = true,
            autoLaunchSpotifyOnActivate = true,
            themeMode = ThemeMode.Light,
            appLanguage = AppLanguage.Indonesian,
            customAdPatterns = listOf(
                CustomAdPatternDto(
                    id = "pat-1",
                    keyword = "Sponsored",
                    mode = PatternMatchMode.Exact.name,
                    enabled = true,
                ),
                CustomAdPatternDto(
                    id = "pat-2",
                    keyword = "Promo",
                    mode = PatternMatchMode.Contains.name,
                    enabled = false,
                ),
            ),
        )

        val output = ByteArrayOutputStream()
        SettingsSerializer.writeTo(original, output)

        val decoded = SettingsSerializer.readFrom(ByteArrayInputStream(output.toByteArray()))
        assertEquals(original, decoded)

        val detectionSettings = decoded.toDetectionSettings()
        assertEquals(750, detectionSettings.unmuteDebounceMs)
        assertTrue(detectionSettings.bluetoothCompatMode)
        assertTrue(detectionSettings.autoLaunchSpotifyOnActivate)
        assertEquals(2, detectionSettings.customAdPatterns.size)
        assertEquals(PatternMatchMode.Exact, detectionSettings.customAdPatterns[0].mode)
        assertFalse(detectionSettings.customAdPatterns[1].enabled)

        val withExtraField = """
            {"unmuteDebounceMs":500,"futureField":"ignored","themeMode":"System"}
        """.trimIndent()
        val decodedWithExtra = SettingsSerializer.readFrom(
            ByteArrayInputStream(withExtraField.encodeToByteArray()),
        )
        assertEquals(500, decodedWithExtra.unmuteDebounceMs)
        assertEquals(ThemeMode.System, decodedWithExtra.themeMode)
    }

    @Test
    fun activitySerializer_roundTripAndSafeEnumFallback() = runTest {
        val original = PersistedActivityData(
            allTimeMutedSegments = 12,
            allTimeEstimatedMutedMs = 360_000L,
            dailyBuckets = listOf(
                DailyMuteBucketDto(epochDay = 20_000L, mutedSegments = 4, estimatedMutedMs = 120_000L),
            ),
            diagnostics = listOf(
                DiagnosticEntryDto.fromDomain(
                    DiagnosticEntry(
                        id = "diag-1",
                        timestampMs = 1_700_000_000_000L,
                        title = "Advertisement",
                        artist = "",
                        durationMs = 30_000L,
                        classification = PlaybackClassification.AdPlaying,
                        reason = AdMatchReason.BuiltInTitleMarker,
                        action = DiagnosticAction.Muted,
                        source = SignalSource.MediaSession,
                    ),
                ),
            ),
        )

        val output = ByteArrayOutputStream()
        ActivitySerializer.writeTo(original, output)

        val decoded = ActivitySerializer.readFrom(ByteArrayInputStream(output.toByteArray()))
        assertEquals(original, decoded)

        val unknownEnumDto = DiagnosticEntryDto(
            id = "diag-unknown",
            timestampMs = 1000L,
            title = "Unknown",
            artist = "",
            durationMs = 0L,
            classification = "FutureClassification",
            reason = "FutureReason",
            action = "FutureAction",
            source = "FutureSource",
        ).toDomain()
        assertEquals(PlaybackClassification.Idle, unknownEnumDto.classification)
        assertEquals(AdMatchReason.NotAnAd, unknownEnumDto.reason)
        assertEquals(DiagnosticAction.ClassifiedIdle, unknownEnumDto.action)
        assertEquals(SignalSource.MediaSession, unknownEnumDto.source)
    }

    @Test(expected = CorruptionException::class)
    fun settingsSerializer_throwsCorruptionExceptionOnMalformedJson() = runTest {
        val malformed = "{ \"unmuteDebounceMs\": \"not-an-int\", \"themeMode\": ".encodeToByteArray()
        SettingsSerializer.readFrom(ByteArrayInputStream(malformed))
    }

    @Test(expected = CorruptionException::class)
    fun activitySerializer_throwsCorruptionExceptionOnTruncatedJson() = runTest {
        val truncated = "{ \"allTimeMutedSegments\": 5, \"dailyBuckets\": [".encodeToByteArray()
        ActivitySerializer.readFrom(ByteArrayInputStream(truncated))
    }

    @Test(expected = CorruptionException::class)
    fun activitySerializer_throwsCorruptionExceptionOnOversizedFile() = runTest {
        val oversized = ByteArray(MAX_ACTIVITY_FILE_BYTES + 16) { 'a'.code.toByte() }
        ActivitySerializer.readFrom(ByteArrayInputStream(oversized))
    }

    private fun <T> createDiskDataStore(
        file: File,
        serializer: Serializer<T>,
        defaultValue: T,
        scope: CoroutineScope,
    ): DataStore<T> = DataStoreFactory.create(
        storage = object : Storage<T> {
            override fun createConnection(): StorageConnection<T> {
                val coordinator = createSingleProcessCoordinator(file)
                return object : StorageConnection<T> {
                    override val coordinator: InterProcessCoordinator = coordinator
                    override suspend fun <R> readScope(
                        block: suspend ReadScope<T>.(locked: Boolean) -> R,
                    ): R {
                        val scopeObj = object : ReadScope<T> {
                            override suspend fun readData(): T {
                                if (!file.exists()) return serializer.defaultValue
                                return file.inputStream().use { serializer.readFrom(it) }
                            }
                            override fun close() {}
                        }
                        return scopeObj.block(false)
                    }
                    override suspend fun writeScope(
                        block: suspend WriteScope<T>.() -> Unit,
                    ) {
                        val scopeObj = object : WriteScope<T> {
                            override suspend fun readData(): T {
                                if (!file.exists()) return serializer.defaultValue
                                return file.inputStream().use { serializer.readFrom(it) }
                            }
                            override suspend fun writeData(value: T) {
                                val bytes = ByteArrayOutputStream().also {
                                    serializer.writeTo(value, it)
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
        corruptionHandler = ReplaceFileCorruptionHandler { defaultValue },
        scope = scope,
    )

    @Test
    fun settingsDataStore_recoversFromCorruptFileOnDisk() = runTest {
        val corruptFile = tempFolder.newFile("scify_settings.json")
        corruptFile.writeText("{corrupt_json_payload!!!")

        val dataStore = createDiskDataStore(
            file = corruptFile,
            serializer = SettingsSerializer,
            defaultValue = ScifySettings(),
            scope = backgroundScope,
        )
        val repository = SettingsRepository(dataStore)

        val recovered = repository.settings.first()
        assertEquals(ScifySettings(), recovered)

        // Verify mutations work normally after recovery.
        repository.setUnmuteDebounceMs(50)
        assertEquals(DetectionSettings.MIN_UNMUTE_DEBOUNCE_MS, repository.settings.first().unmuteDebounceMs)

        repository.setUnmuteDebounceMs(9_999)
        assertEquals(DetectionSettings.MAX_UNMUTE_DEBOUNCE_MS, repository.settings.first().unmuteDebounceMs)
    }

    @Test
    fun activityDataStore_recoversFromCorruptFileOnDisk() = runTest {
        val corruptFile = tempFolder.newFile("scify_activity.json")
        corruptFile.writeText("not json at all")

        val dataStore = createDiskDataStore(
            file = corruptFile,
            serializer = ActivitySerializer,
            defaultValue = PersistedActivityData(),
            scope = backgroundScope,
        )
        val clock = object : Clock {
            override fun nowEpochMs(): Long = 1_700_000_000_000L
        }
        val repository = ActivityRepository(dataStore, clock)

        val stats = repository.statistics.first()
        assertEquals(0, stats.allTimeMutedSegments)
        assertEquals(0, stats.lastSevenDaysMutedSegments)
        assertTrue(repository.diagnostics.first().isEmpty())
    }

    @Test
    fun settingsRepository_customPatternCrudAndWhitespaceTrimming() = runTest {
        val file = File(tempFolder.root, "settings_patterns.json")
        val dataStore = createDiskDataStore(
            file = file,
            serializer = SettingsSerializer,
            defaultValue = ScifySettings(),
            scope = backgroundScope,
        )
        val repository = SettingsRepository(dataStore)

        repository.upsertCustomPattern(
            CustomAdPattern(
                id = "blank-id",
                keyword = "   ",
                mode = PatternMatchMode.Contains,
                enabled = true,
            ),
        )
        assertTrue(repository.settings.first().customAdPatterns.isEmpty())

        repository.upsertCustomPattern(
            CustomAdPattern(
                id = "p1",
                keyword = "  Podcast Promo  ",
                mode = PatternMatchMode.Contains,
                enabled = true,
            ),
        )
        assertEquals("Podcast Promo", repository.settings.first().customAdPatterns.single().keyword)

        repository.upsertCustomPattern(
            CustomAdPattern(
                id = "p1",
                keyword = "Updated Promo",
                mode = PatternMatchMode.Exact,
                enabled = true,
            ),
        )
        val afterUpdate = repository.settings.first().customAdPatterns
        assertEquals(1, afterUpdate.size)
        assertEquals("Updated Promo", afterUpdate.single().keyword)
        assertEquals(PatternMatchMode.Exact.name, afterUpdate.single().mode)

        repository.toggleCustomPattern("p1", enabled = false)
        assertFalse(repository.settings.first().customAdPatterns.single().enabled)

        repository.deleteCustomPattern("p1")
        assertTrue(repository.settings.first().customAdPatterns.isEmpty())
    }

    @Test
    fun legacyV102SettingsJsonDefaultsNewWebPlayerFields() = runTest {
        val legacyJson = """
            {
                "unmuteDebounceMs": 600,
                "bluetoothCompatMode": true,
                "autoLaunchSpotifyOnActivate": false,
                "onboardingCompleted": true,
                "themeMode": "Dark",
                "appLanguage": "Indonesian",
                "customAdPatterns": []
            }
        """.trimIndent()

        val decoded = SettingsSerializer.readFrom(ByteArrayInputStream(legacyJson.encodeToByteArray()))
        assertEquals(600, decoded.unmuteDebounceMs)
        assertTrue(decoded.bluetoothCompatMode)
        assertEquals(2, decoded.defaultRepeatCount)
        assertFalse(decoded.webPlayerAutoMuteEnabled)
    }

    @Test
    fun settingsRepository_clampsDefaultRepeatCountAndPersistsAutoMute() = runTest {
        val file = File(tempFolder.root, "settings_web_player.json")
        val dataStore = createDiskDataStore(
            file = file,
            serializer = SettingsSerializer,
            defaultValue = ScifySettings(),
            scope = backgroundScope,
        )
        val repository = SettingsRepository(dataStore)

        repository.setDefaultRepeatCount(1)
        assertEquals(2, repository.settings.first().defaultRepeatCount)

        repository.setDefaultRepeatCount(150)
        assertEquals(99, repository.settings.first().defaultRepeatCount)

        repository.setDefaultRepeatCount(5)
        assertEquals(5, repository.settings.first().defaultRepeatCount)

        assertFalse(repository.settings.first().webPlayerAutoMuteEnabled)

        repository.setWebPlayerAutoMuteEnabled(true)
        assertTrue(repository.settings.first().webPlayerAutoMuteEnabled)

        repository.setWebPlayerAutoMuteEnabled(false)
        assertFalse(repository.settings.first().webPlayerAutoMuteEnabled)
    }
}
