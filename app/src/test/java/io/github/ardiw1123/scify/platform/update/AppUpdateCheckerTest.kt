package io.github.ardiw1123.scify.platform.update

import org.junit.Assert.assertEquals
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
    fun parsesValidStatsJsonAndRejectsMalformedOrBlankVersion() {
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
        assertEquals("10.0 MB", AppUpdateChecker.formatSizeMb(10L * 1024L * 1024L))
    }
}
