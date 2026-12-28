package com.fitness.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 静态权限边界测试：确保纯本地离线铁律不被破坏。
 * AndroidManifest.xml 仅允许声明 android.permission.VIBRATE。
 */
class ManifestPermissionsTest {

    private fun resolveManifestFile(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("无法定位 AndroidManifest.xml，当前目录=${File(".").absolutePath}")
    }

    @Test
    fun `AndroidManifest仅声明VIBRATE权限且不含联网悬浮窗定位蓝牙相机存储或通知权限`() {
        val manifest = resolveManifestFile()
        val doc = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(manifest)

        val permissionNodes = doc.getElementsByTagName("uses-permission")
        val sdkPermissionNodes = doc.getElementsByTagName("uses-permission-sdk-23")

        val declared = mutableListOf<String>()
        for (i in 0 until permissionNodes.length) {
            val name = permissionNodes.item(i).attributes.getNamedItem("android:name")?.nodeValue
            if (!name.isNullOrBlank()) declared.add(name)
        }
        for (i in 0 until sdkPermissionNodes.length) {
            val name = sdkPermissionNodes.item(i).attributes.getNamedItem("android:name")?.nodeValue
            if (!name.isNullOrBlank()) declared.add(name)
        }

        assertEquals(
            "AndroidManifest.xml 仅允许声明 android.permission.VIBRATE，实际=$declared",
            listOf("android.permission.VIBRATE"),
            declared,
        )

        val forbidden = listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.BLUETOOTH",
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.CAMERA",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
        )
        forbidden.forEach { perm ->
            assertTrue("禁止声明权限: $perm", perm !in declared)
        }
    }
}
