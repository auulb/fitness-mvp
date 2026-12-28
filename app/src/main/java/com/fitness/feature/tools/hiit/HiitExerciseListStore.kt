package com.fitness.feature.tools.hiit

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 在不改动 Room v5 schema 的前提下，按模板 UUID 持久化 HIIT 动作名称列表。
 * 若本地未找到（如从旧 JSON 备份恢复），调用方自动回退为「动作 1..n」。
 */
@Singleton
class HiitExerciseListStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun saveExercises(templateUuid: String, exercises: List<String>) {
        if (templateUuid.isBlank()) return
        val cleaned = exercises.map { it.trim() }.filter { it.isNotEmpty() }
        prefs.edit()
            .putString(keyFor(templateUuid), json.encodeToString(cleaned))
            .apply()
    }

    fun loadExercises(templateUuid: String, fallbackCount: Int): List<String> {
        val raw = prefs.getString(keyFor(templateUuid), null)
        if (!raw.isNullOrBlank()) {
            val decoded = runCatching { json.decodeFromString<List<String>>(raw) }
                .getOrNull()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
            if (!decoded.isNullOrEmpty()) return decoded
        }
        return List(fallbackCount.coerceAtLeast(1)) { "动作 ${it + 1}" }
    }

    fun deleteExercises(templateUuid: String) {
        if (templateUuid.isBlank()) return
        prefs.edit().remove(keyFor(templateUuid)).apply()
    }

    private fun keyFor(uuid: String): String = "hiit_exercises_$uuid"

    companion object {
        private const val PREFS_NAME = "fitness_hiit_meta"
    }
}
