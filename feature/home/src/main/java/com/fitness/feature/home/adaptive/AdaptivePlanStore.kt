package com.fitness.feature.home.adaptive

import android.content.Context
import androidx.core.content.edit
import com.fitness.core.engine.AdaptivePlan
import com.fitness.core.engine.AdaptivePlanJson
import com.fitness.core.engine.AdaptivePlanRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class CachedAdaptivePlanRecord(
    val plan: AdaptivePlan,
    val request: AdaptivePlanRequest,
    val generatedAtEpochMs: Long,
)

/**
 * 最近一份自适应计划本地缓存（SharedPreferences 存 JSON 与生成时间戳）。
 * 不新增 Room entity、不改数据库版本；Max 到期后仍保留最近一份供只读展示。
 */
@Singleton
class AdaptivePlanStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = AdaptivePlanJson.json
    private val _record = MutableStateFlow(load())
    val record: StateFlow<CachedAdaptivePlanRecord?> = _record.asStateFlow()

    fun load(): CachedAdaptivePlanRecord? {
        val raw = prefs.getString(KEY_RECORD, null) ?: return null
        return runCatching {
            json.decodeFromString(CachedAdaptivePlanRecord.serializer(), raw)
        }.getOrNull()
    }

    fun save(plan: AdaptivePlan, request: AdaptivePlanRequest, nowEpochMs: Long = System.currentTimeMillis()) {
        val record = CachedAdaptivePlanRecord(plan = plan, request = request, generatedAtEpochMs = nowEpochMs)
        prefs.edit { putString(KEY_RECORD, json.encodeToString(CachedAdaptivePlanRecord.serializer(), record)) }
        _record.value = record
    }

    fun clear() {
        prefs.edit { remove(KEY_RECORD) }
        _record.value = null
    }

    private companion object {
        const val PREFS_NAME = "fitness_adaptive_plan_store"
        const val KEY_RECORD = "latest_adaptive_plan_record"
    }
}
