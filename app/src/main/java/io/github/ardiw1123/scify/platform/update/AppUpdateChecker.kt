package io.github.ardiw1123.scify.platform.update

import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
    private val supportedAbisProvider: () -> Array<String> = {
        runCatching { Build.SUPPORTED_ABIS }.getOrNull() ?: emptyArray()
    },
) {
    open suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            try {
                withTimeout(TOTAL_TIMEOUT_MS) {
                    val parsedUrl = try {
                        URL(statsUrl)
                    } catch (_: MalformedURLException) {
                        return@withTimeout UpdateCheckResult.Error("Invalid URL")
                    }
                    if (!isAllowedStatsUrl(parsedUrl)) {
                        return@withTimeout UpdateCheckResult.Error("Blocked URL")
                    }

                    var connection: HttpURLConnection? = null
                    try {
                        connection = (parsedUrl.openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            instanceFollowRedirects = false
                            connectTimeout = TIMEOUT_MS
                            readTimeout = TIMEOUT_MS
                            setRequestProperty("Accept", "application/json")
                            setRequestProperty("User-Agent", "Scify-Android/$currentVersion")
                        }
                        val code = connection.responseCode
                        if (code in 300..399) {
                            return@withTimeout UpdateCheckResult.Error("Redirect blocked")
                        }
                        if (code !in 200..299) {
                            return@withTimeout UpdateCheckResult.Error("HTTP $code")
                        }
                        val contentType = connection.contentType?.trim()?.lowercase(Locale.US).orEmpty()
                        if (!contentType.startsWith("application/json")) {
                            return@withTimeout UpdateCheckResult.Error("Unexpected content type")
                        }
                        val rawBody = connection.inputStream.use { stream ->
                            readBoundedUtf8(stream, MAX_RESPONSE_BYTES)
                        } ?: return@withTimeout UpdateCheckResult.Error("Response too large")
                        val deviceAbi = resolveDeviceAbi(supportedAbisProvider())
                        val abiDownloadUrl = buildDownloadUrlForAbi(downloadUrl, deviceAbi)
                        val release = parseStatsJson(rawBody, abiDownloadUrl, deviceAbi)
                            ?: return@withTimeout UpdateCheckResult.Error("Invalid response")
                        evaluateUpdate(currentVersion, release)
                    } finally {
                        connection?.disconnect()
                    }
                }
            } catch (_: TimeoutCancellationException) {
                UpdateCheckResult.Error("Request timed out")
            } catch (err: IOException) {
                UpdateCheckResult.Error(err.message ?: "Network error")
            } catch (err: SecurityException) {
                UpdateCheckResult.Error(err.message ?: "Network blocked")
            }
        }

    @Serializable
    private data class AssetDto(
        val fileName: String = "",
        val sizeBytes: Long = 0L,
    )

    @Serializable
    private data class StatsResponseDto(
        val version: String = "",
        val fileName: String = "",
        val sizeBytes: Long = 0L,
        val assets: Map<String, AssetDto> = emptyMap(),
    )

    companion object {
        const val DEFAULT_STATS_URL = "https://scify-download.my.id/api/stats"
        const val DEFAULT_DOWNLOAD_URL = "https://scify-download.my.id/download"
        const val MAX_RESPONSE_BYTES = 16 * 1024
        const val MAX_APK_SIZE_BYTES = 500L * 1024L * 1024L
        private const val TIMEOUT_MS = 8_000
        private const val TOTAL_TIMEOUT_MS = 10_000L

        private val SUPPORTED_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        private val STRICT_SEMVER_REGEX = Regex("^\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}$")
        private val SAFE_FILE_NAME_REGEX = Regex("^[a-zA-Z0-9._-]{1,128}\\.apk$")

        private val json = Json {
            ignoreUnknownKeys = true
        }

        fun resolveDeviceAbi(abis: Array<String>): String {
            return abis.firstOrNull { it in SUPPORTED_ABIS } ?: SUPPORTED_ABIS.first()
        }

        fun buildDownloadUrlForAbi(baseUrl: String, abi: String): String {
            val safeAbi = if (abi in SUPPORTED_ABIS) abi else SUPPORTED_ABIS.first()
            val separator = if (baseUrl.contains('?')) '&' else '?'
            return "$baseUrl${separator}abi=$safeAbi"
        }

        internal fun isAllowedStatsUrl(url: URL): Boolean {
            val protocol = url.protocol.lowercase(Locale.US)
            if (url.userInfo != null) return false
            if (protocol == "https") return true
            return protocol == "http" && url.host == "127.0.0.1"
        }

        internal fun readBoundedUtf8(stream: InputStream, maxBytes: Int): String? {
            val buffer = ByteArray(4096)
            val output = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    return null
                }
                output.write(buffer, 0, read)
            }
            return output.toString(Charsets.UTF_8.name())
        }

        fun parseStatsJson(
            rawJson: String,
            downloadUrl: String = DEFAULT_DOWNLOAD_URL,
            preferredAbi: String = SUPPORTED_ABIS.first(),
        ): RemoteReleaseInfo? {
            if (rawJson.isBlank() || rawJson.length > MAX_RESPONSE_BYTES) {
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
            if (!STRICT_SEMVER_REGEX.matches(cleanVersion)) {
                return null
            }
            val abiAsset = dto.assets[preferredAbi]
            val rawFileName = (abiAsset?.fileName?.takeIf { it.isNotBlank() } ?: dto.fileName).trim()
            val safeFileName = if (rawFileName.isEmpty() || SAFE_FILE_NAME_REGEX.matches(rawFileName)) {
                rawFileName
            } else {
                ""
            }
            val rawSize = if (abiAsset != null && abiAsset.sizeBytes > 0L) {
                abiAsset.sizeBytes
            } else {
                dto.sizeBytes
            }
            val safeSize = if (rawSize in 1L..MAX_APK_SIZE_BYTES) rawSize else 0L
            return RemoteReleaseInfo(
                version = cleanVersion,
                fileName = safeFileName,
                sizeBytes = safeSize,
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
            if (sizeBytes !in 1L..MAX_APK_SIZE_BYTES) {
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
