package com.cashflow.core.security.hardening

import android.os.Build
import android.os.Debug
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class IntegrityIndicator(val code: String, val description: String) {
    SU_BINARY_PRESENT("SU_BINARY", "Root su binary detected in system path"),
    TEST_KEYS_BUILD("TEST_KEYS", "Device firmware signed with test-keys"),
    MAGISK_ARTIFACT("MAGISK_ARTIFACT", "Magisk/root framework artifact detected"),
    WRITABLE_SYSTEM_PARTITION("WRITABLE_SYSTEM", "System partition appears writable"),
    DEBUGGER_ATTACHED("DEBUGGER_ATTACHED", "Active debugger attached to process"),
}

data class EnvironmentIntegrityReport(
    val isCompromised: Boolean,
    val indicators: List<IntegrityIndicator>,
    val advisoryMessage: String?,
)

interface EnvironmentProbe {
    fun fileExists(path: String): Boolean
    fun isPathWritable(path: String): Boolean
    fun buildTags(): String?
    fun isDebuggerConnected(): Boolean
}

class AndroidEnvironmentProbe : EnvironmentProbe {
    override fun fileExists(path: String): Boolean = runCatching { File(path).exists() }.getOrDefault(false)
    override fun isPathWritable(path: String): Boolean = runCatching { File(path).canWrite() }.getOrDefault(false)
    override fun buildTags(): String? = Build.TAGS
    override fun isDebuggerConnected(): Boolean = Debug.isDebuggerConnected() || Debug.waitingForDebugger()
}

/**
 * Layered advisory detector for rooted or instrumented environments.
 *
 * Explicitly advisory: informs the user clearly that elevated/rooted privileges reduce
 * Android sandbox isolation and local key guarantees without ever claiming invulnerability.
 */
@Singleton
class EnvironmentIntegrityChecker(
    private val probe: EnvironmentProbe,
    private val ignoreDebuggerInDebugBuild: Boolean,
) {
    @Inject
    constructor() : this(
        probe = AndroidEnvironmentProbe(),
        ignoreDebuggerInDebugBuild = com.cashflow.core.security.BuildConfig.DEBUG,
    )

    fun evaluate(): EnvironmentIntegrityReport {
        val detected = mutableListOf<IntegrityIndicator>()

        if (SU_PATHS.any { probe.fileExists(it) }) {
            detected += IntegrityIndicator.SU_BINARY_PRESENT
        }
        if (probe.buildTags()?.contains("test-keys", ignoreCase = true) == true) {
            detected += IntegrityIndicator.TEST_KEYS_BUILD
        }
        if (MAGISK_PATHS.any { probe.fileExists(it) }) {
            detected += IntegrityIndicator.MAGISK_ARTIFACT
        }
        if (probe.isPathWritable("/system") || probe.isPathWritable("/system/bin")) {
            detected += IntegrityIndicator.WRITABLE_SYSTEM_PARTITION
        }
        if (!ignoreDebuggerInDebugBuild && probe.isDebuggerConnected()) {
            detected += IntegrityIndicator.DEBUGGER_ATTACHED
        }

        val compromised = detected.isNotEmpty()
        val message = if (compromised) {
            "This device shows signs of root access or modified system integrity. " +
                "Local encryption remains active, but privileged apps on a rooted device may weaken sandbox protection."
        } else {
            null
        }
        return EnvironmentIntegrityReport(
            isCompromised = compromised,
            indicators = detected,
            advisoryMessage = message,
        )
    }

    companion object {
        private val SU_PATHS = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/system/sd/xbin/su",
            "/data/local/su",
            "/data/local/bin/su",
            "/data/local/xbin/su",
            "/vendor/bin/su",
        )
        private val MAGISK_PATHS = listOf(
            "/sbin/.magisk",
            "/data/adb/magisk",
            "/data/adb/modules",
        )
    }
}
