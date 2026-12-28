package com.fitness.feature.workout.ui.session

import android.content.Context
import androidx.core.content.edit
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** 单个动作索引上的「换动作 / 自定义组次」覆盖值（不依赖 Room 表结构变更）。 */
@kotlinx.serialization.Serializable
data class SessionExerciseOverride(
    val exerciseId: Int,
    val sets: Int,
    val reps: Int,
    val restSeconds: Int,
)

/**
 * 会话自定义覆盖持久化存储：进程退出恢复后合并到对应 planId+dayIndex 会话，
 * 在「放弃本次」或「完成打卡」时清理对应 key。
 */
interface SessionOverridesStore {
    fun getOverrides(sessionKey: String): Map<Int, SessionExerciseOverride>
    fun saveOverrides(sessionKey: String, overrides: Map<Int, SessionExerciseOverride>)
}

@Singleton
class SharedPreferencesSessionOverridesStore @Inject constructor(
    @ApplicationContext context: Context,
) : SessionOverridesStore {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mapSerializer = MapSerializer(Int.serializer(), SessionExerciseOverride.serializer())

    override fun getOverrides(sessionKey: String): Map<Int, SessionExerciseOverride> {
        val raw = prefs.getString(sessionKey, null) ?: return emptyMap()
        return runCatching { json.decodeFromString(mapSerializer, raw) }.getOrDefault(emptyMap())
    }

    override fun saveOverrides(sessionKey: String, overrides: Map<Int, SessionExerciseOverride>) {
        prefs.edit {
            if (overrides.isEmpty()) {
                remove(sessionKey)
            } else {
                putString(sessionKey, json.encodeToString(mapSerializer, overrides))
            }
        }
    }

    companion object {
        const val PREFS_NAME: String = "session_overrides"

        fun sessionKey(planId: Int, dayIndex: Int): String = "draft:$planId:$dayIndex"
    }
}

/** 纯 JVM 单元测试或不注入持久化存储时的内存默认实现。 */
class InMemorySessionOverridesStore : SessionOverridesStore {
    private val data = mutableMapOf<String, Map<Int, SessionExerciseOverride>>()
    override fun getOverrides(sessionKey: String): Map<Int, SessionExerciseOverride> = data[sessionKey].orEmpty()
    override fun saveOverrides(sessionKey: String, overrides: Map<Int, SessionExerciseOverride>) {
        data[sessionKey] = overrides.toMap()
    }
}

@Module
@InstallIn(SingletonComponent::class)
object SessionOverridesModule {
    @Provides
    @Singleton
    fun provideSessionOverridesStore(
        @ApplicationContext context: Context,
    ): SessionOverridesStore = SharedPreferencesSessionOverridesStore(context)
}
