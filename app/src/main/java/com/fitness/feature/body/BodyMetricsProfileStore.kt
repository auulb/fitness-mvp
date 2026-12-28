package com.fitness.feature.body

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 身体数据模块轻量本地档案存储（仅存储可选身高/年龄/性别/活动系数/默认单位）。
 * 与 Room 表及 LocalPreferencesStore 解耦，避免跨模块修改冲突。
 */
@Singleton
class BodyMetricsProfileStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun readUnit(): BodyWeightUnit =
        BodyWeightUnit.fromNameOrDefault(prefs.getString(KEY_UNIT, null))

    fun writeUnit(unit: BodyWeightUnit) {
        prefs.edit().putString(KEY_UNIT, unit.name).apply()
    }

    fun readProfile(): BodyProfile {
        val height = prefs.getString(KEY_HEIGHT_CM, null)?.toDoubleOrNull()?.takeIf { it > 0.0 }
        val age = prefs.getInt(KEY_AGE_YEARS, -1).takeIf { it > 0 }
        val sex = Sex.fromNameOrNull(prefs.getString(KEY_SEX, null))
        val activity = ActivityLevel.fromNameOrDefault(prefs.getString(KEY_ACTIVITY, null))
        return BodyProfile(
            heightCm = height,
            ageYears = age,
            sex = sex,
            activityLevel = activity,
        )
    }

    fun writeProfile(profile: BodyProfile) {
        prefs.edit()
            .apply {
                if (profile.heightCm != null && profile.heightCm > 0.0) {
                    putString(KEY_HEIGHT_CM, profile.heightCm.toString())
                } else {
                    remove(KEY_HEIGHT_CM)
                }
                if (profile.ageYears != null && profile.ageYears > 0) {
                    putInt(KEY_AGE_YEARS, profile.ageYears)
                } else {
                    remove(KEY_AGE_YEARS)
                }
                if (profile.sex != null) {
                    putString(KEY_SEX, profile.sex.name)
                } else {
                    remove(KEY_SEX)
                }
                putString(KEY_ACTIVITY, profile.activityLevel.name)
            }
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "fitness_body_profile"
        private const val KEY_UNIT = "body_weight_unit"
        private const val KEY_HEIGHT_CM = "height_cm"
        private const val KEY_AGE_YEARS = "age_years"
        private const val KEY_SEX = "sex"
        private const val KEY_ACTIVITY = "activity_level"
    }
}
