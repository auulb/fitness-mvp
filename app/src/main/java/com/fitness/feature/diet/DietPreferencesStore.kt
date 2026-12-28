package com.fitness.feature.diet

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 饮食模块轻量本地偏好存储（仅存储每日饮水目标 ml）。
 * 饮食条目、常用食物、饮水记录与碳循环激活态均保存在 Room 中，以便 Ticket 11 全量 JSON 备份同步。
 */
@Singleton
class DietPreferencesStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun readDailyWaterTargetMl(): Int =
        prefs.getInt(KEY_WATER_TARGET_ML, WaterProgress.DEFAULT_WATER_TARGET_ML)
            .coerceIn(MIN_WATER_TARGET_ML, MAX_WATER_TARGET_ML)

    fun writeDailyWaterTargetMl(targetMl: Int) {
        val safe = targetMl.coerceIn(MIN_WATER_TARGET_ML, MAX_WATER_TARGET_ML)
        prefs.edit().putInt(KEY_WATER_TARGET_ML, safe).apply()
    }

    companion object {
        private const val PREFS_NAME = "fitness_diet_prefs"
        private const val KEY_WATER_TARGET_ML = "daily_water_target_ml"
        const val MIN_WATER_TARGET_ML = 500
        const val MAX_WATER_TARGET_ML = 10000
    }
}
