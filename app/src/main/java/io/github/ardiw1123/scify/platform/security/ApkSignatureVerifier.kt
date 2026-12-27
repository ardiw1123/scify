package io.github.ardiw1123.scify.platform.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.ardiw1123.scify.BuildConfig
import java.security.MessageDigest
import java.util.Locale

enum class ApkSignatureStatus {
    Official,
    Unofficial,
    Skipped,
}

object ApkSignatureVerifier {

    fun verify(context: Context): ApkSignatureStatus {
        if (!BuildConfig.VERIFY_OFFICIAL_CERT || BuildConfig.OFFICIAL_CERT_SHA256.isBlank()) {
            return ApkSignatureStatus.Skipped
        }
        val digests = readSigningCertSha256Digests(context)
        return if (matchesExpectedDigest(digests, BuildConfig.OFFICIAL_CERT_SHA256)) {
            ApkSignatureStatus.Official
        } else {
            ApkSignatureStatus.Unofficial
        }
    }

    internal fun matchesExpectedDigest(
        actualDigests: List<String>,
        expectedHex: String,
    ): Boolean {
        val normalizedExpected = expectedHex.trim().lowercase(Locale.US).replace(":", "")
        if (normalizedExpected.isEmpty() || actualDigests.isEmpty()) {
            return false
        }
        return actualDigests.any { actual ->
            actual.trim().lowercase(Locale.US).replace(":", "") == normalizedExpected
        }
    }

    private fun readSigningCertSha256Digests(context: Context): List<String> {
        val pm = context.packageManager
        val pkgName = context.packageName
        return runCatching {
            val certs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo ?: return emptyList()
                if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures
            }
            certs.orEmpty().map { sig -> sha256Hex(sig.toByteArray()) }
        }.getOrDefault(emptyList())
    }

    internal fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val chars = CharArray(digest.size * 2)
        val hex = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}
