package com.cashflow.core.security.hardening

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SignatureCheckResult {
    data class Verified(val sha256Fingerprints: List<String>) : SignatureCheckResult
    data class Mismatch(val observedFingerprints: List<String>) : SignatureCheckResult
    data class Unavailable(val reason: String) : SignatureCheckResult
}

/**
 * Verifies the APK signing certificate SHA-256 fingerprint via PackageManager.
 * When [expectedSha256Fingerprints] is empty (e.g. local debug/personal builds),
 * verifies a valid signing certificate exists and returns its SHA-256 fingerprint.
 * Release builds can pin expected release signing certificate SHA-256 digests.
 */
@Singleton
class SignatureIntegrityChecker @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun verifySigningCertificate(
        expectedSha256Fingerprints: Set<String> = emptySet(),
    ): SignatureCheckResult {
        return try {
            val pm = context.packageManager
            val fingerprints = extractSha256Fingerprints(pm, context.packageName)
            if (fingerprints.isEmpty()) {
                return SignatureCheckResult.Unavailable("No signing certificates found")
            }
            if (expectedSha256Fingerprints.isEmpty()) {
                return SignatureCheckResult.Verified(fingerprints)
            }
            val normalizedExpected = expectedSha256Fingerprints.map { it.lowercase().replace(":", "") }.toSet()
            val matched = fingerprints.any { it in normalizedExpected }
            if (matched) {
                SignatureCheckResult.Verified(fingerprints)
            } else {
                SignatureCheckResult.Mismatch(fingerprints)
            }
        } catch (t: Throwable) {
            SignatureCheckResult.Unavailable(t.message ?: "Unable to read signing certificate")
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSha256Fingerprints(pm: PackageManager, packageName: String): List<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = info.signingInfo ?: return emptyList()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners.toList()
            } else {
                signingInfo.signingCertificateHistory.toList()
            }
        } else {
            val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            info.signatures?.toList().orEmpty()
        }

        val sha256 = MessageDigest.getInstance("SHA-256")
        return signatures.map { sig ->
            sha256.digest(sig.toByteArray()).joinToString(separator = "") { b -> "%02x".format(b) }
        }
    }
}
