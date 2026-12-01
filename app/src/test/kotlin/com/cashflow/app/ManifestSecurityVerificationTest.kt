package com.cashflow.app

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.view.WindowManager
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
    )

    @Test
    fun `merged AndroidManifest contains zero forbidden network, overlay, or battery-exemption permissions`() {
        val mergedManifest = locateMergedManifest()
        assertThat(mergedManifest.exists()).isTrue()

        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(mergedManifest)

        val permissionNodes = doc.getElementsByTagName("uses-permission")
        val declaredPermissions = mutableSetOf<String>()
        for (i in 0 until permissionNodes.length) {
            val nameAttr = permissionNodes.item(i).attributes
                ?.getNamedItemNS("http://schemas.android.com/apk/res/android", "name")
                ?.nodeValue
            if (nameAttr != null) {
                declaredPermissions += nameAttr
            }
        }

        val violations = declaredPermissions.intersect(forbiddenPermissions)
        assertThat(violations).isEmpty()
        assertThat(declaredPermissions).contains("android.permission.RECEIVE_SMS")
        assertThat(declaredPermissions).contains("android.permission.READ_SMS")
        assertThat(declaredPermissions).contains("android.permission.USE_BIOMETRIC")

        val appNode = doc.getElementsByTagName("application").item(0)
        val allowBackup = appNode.attributes
            .getNamedItemNS("http://schemas.android.com/apk/res/android", "allowBackup")
            ?.nodeValue
        val cleartext = appNode.attributes
            .getNamedItemNS("http://schemas.android.com/apk/res/android", "usesCleartextTraffic")
            ?.nodeValue

        assertThat(allowBackup).isEqualTo("false")
        assertThat(cleartext).isEqualTo("false")
    }

    @Test
    fun `runtime package info enforces allowBackup false and omits forbidden permissions`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertThat(requested.intersect(forbiddenPermissions)).isEmpty()

        val appInfo = pkgInfo.applicationInfo
        assertThat(appInfo).isNotNull()
        assertThat(appInfo!!.flags and ApplicationInfo.FLAG_ALLOW_BACKUP).isEqualTo(0)
    }

    @Test
    fun `MainActivity sets FLAG_SECURE to prevent screenshots and recent-app previews`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val flags = activity.window.attributes.flags
        assertThat(flags and WindowManager.LayoutParams.FLAG_SECURE)
            .isEqualTo(WindowManager.LayoutParams.FLAG_SECURE)
        controller.pause().stop().destroy()
    }

    private fun locateMergedManifest(): File {
        val candidates = listOf(
            File("build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml"),
            File("app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Merged debug AndroidManifest.xml not found in ${candidates.map { it.absolutePath }}")
    }
}
