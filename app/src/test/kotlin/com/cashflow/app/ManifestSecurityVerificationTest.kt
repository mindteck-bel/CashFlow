package com.cashflow.app

import android.content.Context
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ManifestSecurityVerificationTest {

    private val forbiddenPermissions = setOf(
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.ACCESS_WIFI_STATE",
        "com.google.android.gms.permission.AD_ID",
        "android.permission.SYSTEM_ALERT_WINDOW",
        "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
        "android.permission.WAKE_LOCK",
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.RECEIVE_SMS",
    )

    @Test
    fun `merged debug AndroidManifest permits optional READ_SMS while stripping RECEIVE_SMS and network permissions and registering NotificationListenerService safely`() {
        val mergedManifest = locateMergedManifest()
        assertThat(mergedManifest.exists()).isTrue()

        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(mergedManifest)
        doc.documentElement.normalize()

        val permissions = mutableSetOf<String>()
        val permissionNodes = doc.getElementsByTagName("uses-permission")
        for (i in 0 until permissionNodes.length) {
            val name = permissionNodes.item(i).attributes.getNamedItem("android:name")?.nodeValue
            if (name != null) permissions += name
        }

        for (forbidden in forbiddenPermissions) {
            assertThat(permissions).doesNotContain(forbidden)
        }
        assertThat(permissions).contains("android.permission.READ_SMS")
        assertThat(permissions).contains("android.permission.POST_NOTIFICATIONS")
        assertThat(permissions).contains("android.permission.USE_BIOMETRIC")
        assertThat(permissions).contains("android.permission.RECEIVE_BOOT_COMPLETED")

        // Verify the ONLY custom CashFlow service is CashFlowNotificationListenerService,
        // strictly guarded by BIND_NOTIFICATION_LISTENER_SERVICE with zero foreground service attributes.
        val serviceNodes = doc.getElementsByTagName("service")
        var foundNotificationListener = false
        for (i in 0 until serviceNodes.length) {
            val node = serviceNodes.item(i)
            val attrs = node.attributes
            val name = attrs.getNamedItem("android:name")?.nodeValue.orEmpty()
            if (name.contains("com.cashflow.")) {
                assertThat(name).isEqualTo("com.cashflow.feature.sms.notification.CashFlowNotificationListenerService")
                assertThat(attrs.getNamedItem("android:permission")?.nodeValue)
                    .isEqualTo("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE")
                assertThat(attrs.getNamedItem("android:exported")?.nodeValue).isEqualTo("true")
                assertThat(attrs.getNamedItem("android:foregroundServiceType")).isNull()
                foundNotificationListener = true
            }
        }
        assertThat(foundNotificationListener).isTrue()

        val appNode = doc.getElementsByTagName("application").item(0)
        assertThat(appNode.attributes.getNamedItem("android:icon")?.nodeValue).isEqualTo("@mipmap/ic_launcher")
        assertThat(appNode.attributes.getNamedItem("android:roundIcon")?.nodeValue).isEqualTo("@mipmap/ic_launcher")
        assertThat(appNode.attributes.getNamedItem("android:allowBackup")?.nodeValue).isEqualTo("false")
        assertThat(appNode.attributes.getNamedItem("android:usesCleartextTraffic")?.nodeValue).isEqualTo("false")
        assertThat(appNode.attributes.getNamedItem("android:dataExtractionRules")?.nodeValue)
            .isEqualTo("@xml/data_extraction_rules")
        assertThat(appNode.attributes.getNamedItem("android:fullBackupContent")?.nodeValue)
            .isEqualTo("@xml/backup_rules")

        // Verify no custom CashFlow providers are exported
        val providerNodes = doc.getElementsByTagName("provider")
        for (i in 0 until providerNodes.length) {
            val attrs = providerNodes.item(i).attributes
            val exported = attrs.getNamedItem("android:exported")?.nodeValue
            assertThat(exported).isEqualTo("false")
        }

        // Verify SmsBroadcastReceiver is completely removed, ClarificationActionReceiver is non-exported,
        // and BootCompletedReschedulerReceiver exists
        val receiverNodes = doc.getElementsByTagName("receiver")
        var foundSmsReceiver = false
        var foundClarificationReceiver = false
        var foundBootReceiver = false
        for (i in 0 until receiverNodes.length) {
            val attrs = receiverNodes.item(i).attributes
            val name = attrs.getNamedItem("android:name")?.nodeValue.orEmpty()
            if (name.endsWith("SmsBroadcastReceiver")) {
                foundSmsReceiver = true
            }
            if (name.endsWith("ClarificationActionReceiver")) {
                foundClarificationReceiver = true
                assertThat(attrs.getNamedItem("android:exported")?.nodeValue)
                    .isEqualTo("false")
            }
            if (name.endsWith("BootCompletedReschedulerReceiver")) {
                foundBootReceiver = true
                assertThat(attrs.getNamedItem("android:exported")?.nodeValue)
                    .isEqualTo("true")
            }
        }
        assertThat(foundSmsReceiver).isFalse()
        assertThat(foundClarificationReceiver).isTrue()
        assertThat(foundBootReceiver).isTrue()
    }

    @Test
    fun `runtime PackageManager reports zero forbidden permissions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val requested = packageInfo.requestedPermissions?.toSet().orEmpty()
        for (forbidden in forbiddenPermissions) {
            assertThat(requested).doesNotContain(forbidden)
        }
    }

    @Test
    fun `MainActivity extends FragmentActivity and enforces FLAG_SECURE on window creation`() {
        assertThat(FragmentActivity::class.java.isAssignableFrom(MainActivity::class.java)).isTrue()
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val activity = controller.get()
        val flags = activity.window.attributes.flags
        assertThat(flags and WindowManager.LayoutParams.FLAG_SECURE).isNotEqualTo(0)
        controller.destroy()
    }

    @Test
    fun `backup_rules, data_extraction_rules, and proguard-rules enforce full exclusion and log stripping`() {
        val appRoot = locateAppModuleRoot()

        val backupRules = File(appRoot, "src/main/res/xml/backup_rules.xml").readText()
        assertThat(backupRules).contains("<exclude domain=\"root\" path=\".\"")
        assertThat(backupRules).contains("<exclude domain=\"database\" path=\".\"")
        assertThat(backupRules).contains("<exclude domain=\"sharedpref\" path=\".\"")
        assertThat(backupRules).contains("<exclude domain=\"file\" path=\".\"")

        val dataExtraction = File(appRoot, "src/main/res/xml/data_extraction_rules.xml").readText()
        assertThat(dataExtraction).contains("<cloud-backup>")
        assertThat(dataExtraction).contains("<device-transfer>")
        assertThat(dataExtraction).contains("<exclude domain=\"database\" path=\".\"")
        assertThat(dataExtraction).contains("<exclude domain=\"sharedpref\" path=\".\"")

        val proguard = File(appRoot, "proguard-rules.pro").readText()
        assertThat(proguard).contains("-assumenosideeffects class android.util.Log")
        assertThat(proguard).contains("-assumenosideeffects class kotlin.io.ConsoleKt")
        assertThat(proguard).contains("net.zetetic.database.sqlcipher.**")
        assertThat(proguard).contains("org.bouncycastle.crypto.generators.Argon2BytesGenerator")
    }

    @Test
    fun `BuildConfig version matches version_properties single source of truth`() {
        val repoRoot = locateAppModuleRoot().canonicalFile.parentFile
        val versionFile = File(repoRoot, "version.properties")
        assertThat(versionFile.exists()).isTrue()

        val props = versionFile.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .associate { line ->
                line.substringBefore('=').trim() to line.substringAfter('=').trim()
            }

        assertThat(BuildConfig.VERSION_NAME).isEqualTo(props["VERSION_NAME"])
        assertThat(BuildConfig.VERSION_CODE).isEqualTo(props["VERSION_CODE"]?.toInt())
        assertThat(BuildConfig.VERSION_CODE).isGreaterThan(10000)
    }

    private fun locateAppModuleRoot(): File {
        val candidates = listOf(File("."), File("app"))
        return candidates.firstOrNull { File(it, "proguard-rules.pro").exists() }
            ?: error("Could not locate :app module root from ${File(".").absolutePath}")
    }

    private fun locateMergedManifest(): File {
        val candidates = listOf(
            File("build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml"),
            File("app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml"),
            File("build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml"),
            File("app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate merged debug AndroidManifest.xml from ${File(".").absolutePath}")
    }
}
