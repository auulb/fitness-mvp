package com.fitness.app

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.04a 发版配置、CI 兼容性与 Room Schema 锁定测试。
 * 与 ManifestPermissionsTest 配合守住发版前静态基线。
 */
class ReleaseConfigAndCiTest {

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("无法定位 $relativePath，当前目录=${File(".").absolutePath}")
    }

    @Test
    fun `ci workflow 保留 Groovy DSL 的 ci-repositories_gradle 且支持 v0_04a tag 触发与发布`() {
        val ciYml = resolveRepoFile(".github/workflows/ci.yml").readText()

        assertTrue(
            "CI 必须保留 Groovy DSL init script ci-repositories.gradle",
            ciYml.contains("ci-repositories.gradle"),
        )
        assertFalse(
            "禁止将 ci-repositories.gradle 回退为 Kotlin DSL (.gradle.kts)",
            ciYml.contains("ci-repositories.gradle.kts"),
        )

        val tagsMatch = Regex("""tags:\s*\[\s*'([^']+)'\s*]""").find(ciYml)
        assertNotNull("CI 必须配置 push.tags 触发规则", tagsMatch)
        val tagPattern = tagsMatch!!.groupValues[1]
        val tagRegex = Regex("^" + tagPattern.split("*").joinToString(".*") { Regex.escape(it) } + "$")
        assertTrue(
            "CI tag 触发规则 '$tagPattern' 必须匹配 'v0.04a'",
            tagRegex.matches("v0.04a"),
        )

        assertTrue(
            "CI 发布步骤必须基于 refs/tags/ 条件触发",
            ciYml.contains("startsWith(github.ref, 'refs/tags/')"),
        )
    }

    @Test
    fun `app_build_gradle_kts 声明 versionCode=5 与 versionName=0_04a 且兼容 CI sed 提取`() {
        val gradleText = resolveRepoFile("app/build.gradle.kts").readText()

        val codeMatch = Regex("""versionCode\s*=\s*(\d+)""").find(gradleText)
        assertNotNull("app/build.gradle.kts 必须声明 versionCode", codeMatch)
        val versionCode = codeMatch!!.groupValues[1].toInt()
        assertTrue("versionCode 必须大于 v0.04 的 4，实际=$versionCode", versionCode > 4)
        assertEquals(5, versionCode)

        // 与 .github/workflows/ci.yml 第 105 行 sed 正则保持完全一致
        val ciSedRegex = Regex(""".*versionName = "([^"]*)".*""")
        val extractedVersion = gradleText.lineSequence()
            .mapNotNull { ciSedRegex.find(it)?.groupValues?.get(1) }
            .firstOrNull()
        assertEquals("CI sed 必须能准确提取 versionName = \"0.04a\"", "0.04a", extractedVersion)
    }

    @Test
    fun `Room schema 5_json 已锁定且与 FitnessDatabase 版本 5 一致`() {
        val schemaFile = resolveRepoFile("app/schemas/com.fitness.core.database.FitnessDatabase/5.json")
        val schemaJson = Json.parseToJsonElement(schemaFile.readText()).jsonObject
        val schemaVersion = schemaJson["database"]!!.jsonObject["version"]!!.jsonPrimitive.int

        val dbSource = resolveRepoFile("app/src/main/java/com/fitness/core/database/FitnessDatabase.kt").readText()
        val versionMatch = Regex("""@Database\([\s\S]*?\bversion\s*=\s*(\d+)""").find(dbSource)
        assertNotNull("FitnessDatabase.kt 必须声明 @Database(version = ...)", versionMatch)
        val annotationVersion = versionMatch!!.groupValues[1].toInt()
        assertEquals(5, annotationVersion)
        assertEquals(annotationVersion, schemaVersion)
    }
}
