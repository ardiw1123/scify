package io.github.ardiw1123.scify.platform.update

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.net.URL
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun comparesSemanticVersionsAcrossPrefixesAndLengths() {
        assertTrue(AppUpdateChecker.compareVersions("1.2.0", "1.0.2") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.2.0", "1.2.1") < 0)
        assertTrue(AppUpdateChecker.compareVersions("v1.10.0", "v1.2.0") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.2.0-beta.1", "1.2.0") == 0)
        assertEquals(0, AppUpdateChecker.compareVersions("1.2", "1.2.0"))
        assertEquals(0, AppUpdateChecker.compareVersions("v1.2.0", "1.2.0"))
    }

    @Test
    fun parsesValidStatsJsonAndRejectsMalformedBlankOrSpoofedVersion() {
        val raw = """
            {
              "downloads": 42,
              "version": "1.2.1",
              "fileName": "scify-v1.2.1.apk",
              "sizeBytes": 107250500,
              "updatedAt": 1734789000000
            }
        """.trimIndent()
        val parsed = AppUpdateChecker.parseStatsJson(raw)
        assertNotNull(parsed)
        assertEquals("1.2.1", parsed!!.version)
        assertEquals("scify-v1.2.1.apk", parsed.fileName)
        assertEquals(107_250_500L, parsed.sizeBytes)
        assertEquals(AppUpdateChecker.DEFAULT_DOWNLOAD_URL, parsed.downloadUrl)

        assertNull(AppUpdateChecker.parseStatsJson(""))
        assertNull(AppUpdateChecker.parseStatsJson("{bad json"))
        assertNull(AppUpdateChecker.parseStatsJson("""{"version":"   "}"""))
        assertNull(AppUpdateChecker.parseStatsJson("""{"version":"1.2.1-spoof\nInstall malware"}"""))
        assertNull(AppUpdateChecker.parseStatsJson("""{"version":"v1.2.1"}"""))
        assertNull(AppUpdateChecker.parseStatsJson("""{"version":"1.2.1+build"}"""))
    }

    @Test
    fun picksMatchingAbiAssetAndCapsOversizedSizeBytes() {
        val raw = """
            {
              "version": "1.3.0",
              "fileName": "scify-v1.3.0-arm64-v8a.apk",
              "sizeBytes": 107000000,
              "assets": {
                "x86_64": { "fileName": "scify-v1.3.0-x86_64.apk", "sizeBytes": 112000000 },
                "armeabi-v7a": { "fileName": "bad\nname.apk", "sizeBytes": 999999999999 }
              }
            }
        """.trimIndent()
        val x86 = AppUpdateChecker.parseStatsJson(
            raw,
            downloadUrl = AppUpdateChecker.buildDownloadUrlForAbi(
                AppUpdateChecker.DEFAULT_DOWNLOAD_URL,
                "x86_64",
            ),
            preferredAbi = "x86_64",
        )
        assertNotNull(x86)
        assertEquals("scify-v1.3.0-x86_64.apk", x86!!.fileName)
        assertEquals(112_000_000L, x86.sizeBytes)
        assertEquals("https://scify-download.my.id/download?abi=x86_64", x86.downloadUrl)

        val v7 = AppUpdateChecker.parseStatsJson(raw, preferredAbi = "armeabi-v7a")
        assertNotNull(v7)
        assertEquals("", v7!!.fileName)
        assertEquals(0L, v7.sizeBytes)
    }

    @Test
    fun evaluatesUpdateAvailableAndUpToDate() {
        val newerRelease = RemoteReleaseInfo(
            version = "1.3.0",
            fileName = "scify-v1.3.0.apk",
            sizeBytes = 104_857_600L,
            downloadUrl = AppUpdateChecker.DEFAULT_DOWNLOAD_URL,
        )
        val available = AppUpdateChecker.evaluateUpdate("1.2.0", newerRelease)
        assertTrue(available is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.3.0", (available as UpdateCheckResult.UpdateAvailable).release.version)

        val olderRelease = newerRelease.copy(version = "1.0.2")
        val upToDate = AppUpdateChecker.evaluateUpdate("1.2.0", olderRelease)
        assertTrue(upToDate is UpdateCheckResult.UpToDate)
        assertEquals("1.0.2", (upToDate as UpdateCheckResult.UpToDate).latestVersion)
    }

    @Test
    fun formatsSizeInMegabytes() {
        assertEquals("", AppUpdateChecker.formatSizeMb(0L))
        assertEquals("", AppUpdateChecker.formatSizeMb(-1L))
        assertEquals("", AppUpdateChecker.formatSizeMb(AppUpdateChecker.MAX_APK_SIZE_BYTES + 1L))
        assertEquals("10.0 MB", AppUpdateChecker.formatSizeMb(10L * 1024L * 1024L))
    }

    @Test
    fun readBoundedUtf8RejectsOversizedBodyAndIsAllowedStatsUrlBlocksPlainHttp() {
        val small = "hello".encodeToByteArray()
        assertEquals("hello", AppUpdateChecker.readBoundedUtf8(ByteArrayInputStream(small), 10))
        assertNull(AppUpdateChecker.readBoundedUtf8(ByteArrayInputStream(small), 4))

        assertTrue(AppUpdateChecker.isAllowedStatsUrl(URL("https://scify-download.my.id/api/stats")))
        assertTrue(AppUpdateChecker.isAllowedStatsUrl(URL("http://127.0.0.1:8080/api/stats")))
        assertFalse(AppUpdateChecker.isAllowedStatsUrl(URL("http://scify-download.my.id/api/stats")))
        assertFalse(AppUpdateChecker.isAllowedStatsUrl(URL("https://user@scify-download.my.id/api/stats")))
    }

    @Test
    fun checkForUpdateBlocksRedirectsBadContentTypeAndOversizedBodies() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/redirect") { ex ->
            ex.responseHeaders.add("Location", "http://127.0.0.1:$port/ok")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/html") { ex ->
            val bytes = "<html>nope</html>".encodeToByteArray()
            ex.responseHeaders.add("Content-Type", "text/html")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/huge") { ex ->
            val bytes = ByteArray(AppUpdateChecker.MAX_RESPONSE_BYTES + 64) { 'a'.code.toByte() }
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/ok") { ex ->
            val bytes = """{"version":"1.3.0","fileName":"scify-v1.3.0-x86_64.apk","sizeBytes":10485760}"""
                .encodeToByteArray()
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val redirectResult = AppUpdateChecker(
                statsUrl = "http://127.0.0.1:$port/redirect",
            ).checkForUpdate("1.2.0")
            assertEquals(UpdateCheckResult.Error("Redirect blocked"), redirectResult)

            val htmlResult = AppUpdateChecker(
                statsUrl = "http://127.0.0.1:$port/html",
            ).checkForUpdate("1.2.0")
            assertEquals(UpdateCheckResult.Error("Unexpected content type"), htmlResult)

            val hugeResult = AppUpdateChecker(
                statsUrl = "http://127.0.0.1:$port/huge",
            ).checkForUpdate("1.2.0")
            assertEquals(UpdateCheckResult.Error("Response too large"), hugeResult)

            val okResult = AppUpdateChecker(
                statsUrl = "http://127.0.0.1:$port/ok",
                downloadUrl = "https://scify-download.my.id/download",
                supportedAbisProvider = { arrayOf("x86_64") },
            ).checkForUpdate("1.2.0")
            assertTrue(okResult is UpdateCheckResult.UpdateAvailable)
            assertEquals(
                "https://scify-download.my.id/download?abi=x86_64",
                (okResult as UpdateCheckResult.UpdateAvailable).release.downloadUrl,
            )
        } finally {
            server.stop(0)
        }
    }
}
