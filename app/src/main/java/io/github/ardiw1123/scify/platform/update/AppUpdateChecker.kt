package io.github.ardiw1123.scify.platform.update

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

data class RemoteReleaseInfo(
    val version: String,
    val fileName: String,
    val sizeBytes: Long,
    val downloadUrl: String,
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(
        val currentVersion: String,
        val release: RemoteReleaseInfo,
    ) : UpdateCheckResult

    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String,
    ) : UpdateCheckResult

    data class Error(
        val message: String,
    ) : UpdateCheckResult
}

open class AppUpdateChecker(
    private val statsUrl: String = DEFAULT_STATS_URL,
    private val downloadUrl: String = DEFAULT_DOWNLOAD_URL,
) {
    open suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(statsUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "Scify-Android/$currentVersion")
                }
                val code = connection.responseCode
                if (code !in 200..299) {
                    return@withContext UpdateCheckResult.Error("HTTP $code")
                }
                val rawBody = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val release = parseStatsJson(rawBody, downloadUrl)
                    ?: return@withContext UpdateCheckResult.Error("Invalid response")
                evaluateUpdate(currentVersion, release)
            } catch (err: IOException) {
                UpdateCheckResult.Error(err.message ?: "Network error")
            } catch (err: SecurityException) {
                UpdateCheckResult.Error(err.message ?: "Network blocked")
            } finally {
                connection?.disconnect()
            }
        }

    @Serializable
    private data class StatsResponseDto(
        val version: String = "",
        val fileName: String = "",
        val sizeBytes: Long = 0L,
    )

    companion object {
        const val DEFAULT_STATS_URL = "https://scify-download.my.id/api/stats"
        const val DEFAULT_DOWNLOAD_URL = "https://scify-download.my.id/download"
        private const val TIMEOUT_MS = 8_000

        private val json = Json {
            ignoreUnknownKeys = true
        }

        fun parseStatsJson(
            rawJson: String,
            downloadUrl: String = DEFAULT_DOWNLOAD_URL,
        ): RemoteReleaseInfo? {
            if (rawJson.isBlank()) {
                return null
            }
            val dto = try {
                json.decodeFromString(StatsResponseDto.serializer(), rawJson)
            } catch (_: SerializationException) {
                return null
            } catch (_: IllegalArgumentException) {
                return null
            }
            val cleanVersion = dto.version.trim()
            if (cleanVersion.isEmpty()) {
                return null
            }
            return RemoteReleaseInfo(
                version = cleanVersion,
                fileName = dto.fileName.trim(),
                sizeBytes = dto.sizeBytes.coerceAtLeast(0L),
                downloadUrl = downloadUrl,
            )
        }

        fun compareVersions(a: String, b: String): Int {
            val partsA = normalizeVersionParts(a)
            val partsB = normalizeVersionParts(b)
            val maxLen = maxOf(partsA.size, partsB.size)
            for (i in 0 until maxLen) {
                val segA = partsA.getOrElse(i) { 0 }
                val segB = partsB.getOrElse(i) { 0 }
                if (segA != segB) {
                    return segA.compareTo(segB)
                }
            }
            return 0
        }

        fun evaluateUpdate(
            currentVersion: String,
            release: RemoteReleaseInfo,
        ): UpdateCheckResult {
            return if (compareVersions(release.version, currentVersion) > 0) {
                UpdateCheckResult.UpdateAvailable(
                    currentVersion = currentVersion,
                    release = release,
                )
            } else {
                UpdateCheckResult.UpToDate(
                    currentVersion = currentVersion,
                    latestVersion = release.version,
                )
            }
        }

        fun formatSizeMb(sizeBytes: Long): String {
            if (sizeBytes <= 0L) {
                return ""
            }
            val mb = sizeBytes / (1024.0 * 1024.0)
            return String.format(Locale.US, "%.1f MB", mb)
        }

        private fun normalizeVersionParts(raw: String): List<Int> {
            val stripped = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            if (stripped.isEmpty()) {
                return listOf(0)
            }
            return stripped.split('.').map { segment ->
                segment.trim().toIntOrNull() ?: 0
            }
        }
    }
}
