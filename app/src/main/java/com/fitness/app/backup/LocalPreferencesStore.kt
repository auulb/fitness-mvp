package com.fitness.app.backup

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 纯本地偏好设置存储（无网络、无账号）。
 * PR2 先承接备份恢复中的 preferences 字段，PR4 完整接入训练设置界面。
 */
@Singleton
class LocalPreferencesStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(): BackupPreferences = BackupPreferences(
        hideAnimations = prefs.getBoolean(KEY_HIDE_ANIMATIONS, false),
        keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true),
        vibrateOnButton = prefs.getBoolean(KEY_VIBRATE, true),
        inputColumnOrder = prefs.getString(KEY_INPUT_ORDER, "KG_REPS") ?: "KG_REPS",
        buttonSize = prefs.getString(KEY_BUTTON_SIZE, "STANDARD") ?: "STANDARD",
        restTimerMode = prefs.getString(KEY_TIMER_MODE, "COUNTDOWN") ?: "COUNTDOWN",
    )

    fun write(value: BackupPreferences) {
        prefs.edit()
            .putBoolean(KEY_HIDE_ANIMATIONS, value.hideAnimations)
            .putBoolean(KEY_KEEP_SCREEN_ON, value.keepScreenOn)
            .putBoolean(KEY_VIBRATE, value.vibrateOnButton)
            .putString(KEY_INPUT_ORDER, value.inputColumnOrder)
            .putString(KEY_BUTTON_SIZE, value.buttonSize)
            .putString(KEY_TIMER_MODE, value.restTimerMode)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "fitness_local_prefs"
        private const val KEY_HIDE_ANIMATIONS = "hide_animations"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_VIBRATE = "vibrate_on_button"
        private const val KEY_INPUT_ORDER = "input_column_order"
        private const val KEY_BUTTON_SIZE = "button_size"
        private const val KEY_TIMER_MODE = "rest_timer_mode"
    }
}
