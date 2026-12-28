package com.fitness.app.backup

import android.content.Context
import android.content.SharedPreferences
import com.fitness.core.ui.theme.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ButtonSize(val displayName: String) {
    STANDARD("标准"),
    LARGE("大"),
    XLARGE("特大"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): ButtonSize =
            entries.firstOrNull { it.name == raw } ?: STANDARD
    }
}

enum class InputColumnOrder(val displayName: String) {
    KG_REPS("左重右次"),
    REPS_KG("左次右重"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): InputColumnOrder =
            entries.firstOrNull { it.name == raw } ?: KG_REPS
    }
}

enum class PrefillMode(val displayName: String) {
    GRAY_PLACEHOLDER("灰字参考"),
    DIRECT_VALUE("直接填实值"),
    NONE("不回填"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): PrefillMode =
            entries.firstOrNull { it.name == raw } ?: GRAY_PLACEHOLDER
    }
}

enum class WeekStartDay(val displayName: String) {
    MONDAY("周一"),
    SUNDAY("周日"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): WeekStartDay =
            entries.firstOrNull { it.name == raw } ?: MONDAY
    }
}

enum class RestTimerMode(val displayName: String) {
    COUNTDOWN("倒计时"),
    STOPWATCH("正计时"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): RestTimerMode =
            entries.firstOrNull { it.name == raw } ?: COUNTDOWN
    }
}

enum class RestVolumeLevel(val displayName: String) {
    MUTE("静音"),
    MEDIUM("适中"),
    LOUD("响亮"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): RestVolumeLevel =
            entries.firstOrNull { it.name == raw } ?: MEDIUM
    }
}

enum class InjuryTag(val displayName: String) {
    SHOULDER("肩"),
    LOWER_BACK("腰"),
    KNEE("膝"),
    ;

    companion object {
        fun fromNameOrNull(raw: String?): InjuryTag? =
            entries.firstOrNull { it.name == raw }
    }
}

/**
 * v0.04a 响应式全量本地偏好模型（不含敏感信息，可选扩展模块默认关闭）。
 */
data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val buttonSize: ButtonSize = ButtonSize.STANDARD,
    val bigTextMode: Boolean = false,
    val hideImages: Boolean = false,
    val hideAnimations: Boolean = false,
    val vibrateOnButton: Boolean = true,
    val keepScreenOn: Boolean = true,
    val showVolume: Boolean = true,
    val showPrBadges: Boolean = true,
    val inputColumnOrder: InputColumnOrder = InputColumnOrder.KG_REPS,
    val prefillMode: PrefillMode = PrefillMode.GRAY_PLACEHOLDER,
    val copySetNotes: Boolean = false,
    val weekStartDay: WeekStartDay = WeekStartDay.MONDAY,
    val restTimerMode: RestTimerMode = RestTimerMode.COUNTDOWN,
    val restAutoStart: Boolean = true,
    val restAdjustUpdatesDefault: Boolean = false,
    val restVolumeLevel: RestVolumeLevel = RestVolumeLevel.MEDIUM,
    val bodyMetricsEnabled: Boolean = false,
    val dietEnabled: Boolean = false,
    val periodTrackingEnabled: Boolean = false,
    val injuryTags: Set<InjuryTag> = emptySet(),
    val analyticsCardOrder: List<String> = DEFAULT_ANALYTICS_CARD_ORDER,
    val lastBackupEpochMs: Long = 0L,
    val workoutsSinceBackup: Int = 0,
    val backupReminderDays: Int = 7,
    val backupReminderWorkouts: Int = 5,
) {
    fun toBackupPreferences(): BackupPreferences = BackupPreferences(
        hideAnimations = hideAnimations,
        keepScreenOn = keepScreenOn,
        vibrateOnButton = vibrateOnButton,
        inputColumnOrder = inputColumnOrder.name,
        buttonSize = buttonSize.name,
        restTimerMode = restTimerMode.name,
    )

    companion object {
        val DEFAULT_ANALYTICS_CARD_ORDER = listOf("summary", "duration", "volume", "muscles", "load", "pr")
    }
}

/**
 * 纯本地响应式偏好设置存储（SharedPreferences + StateFlow，零额外依赖）。
 * 保留 read() / write(BackupPreferences) 向后兼容 v1 备份恢复引擎。
 */
@Singleton
class LocalPreferencesStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(readFromDisk())
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    fun readAppPreferences(): AppPreferences = _preferences.value

    fun writeAppPreferences(value: AppPreferences) {
        persistToDisk(value)
        _preferences.value = value
    }

    fun update(transform: (AppPreferences) -> AppPreferences) {
        val updated = transform(_preferences.value)
        writeAppPreferences(updated)
    }

    /** 每次完成真实训练（力量 / HIIT / 有氧）后递增本地备份提醒计数。 */
    fun incrementWorkoutsSinceBackup() {
        update { it.copy(workoutsSinceBackup = it.workoutsSinceBackup + 1) }
    }

    fun read(): BackupPreferences = _preferences.value.toBackupPreferences()

    fun write(value: BackupPreferences) {
        val merged = _preferences.value.copy(
            hideAnimations = value.hideAnimations,
            keepScreenOn = value.keepScreenOn,
            vibrateOnButton = value.vibrateOnButton,
            inputColumnOrder = InputColumnOrder.fromNameOrDefault(value.inputColumnOrder),
            buttonSize = ButtonSize.fromNameOrDefault(value.buttonSize),
            restTimerMode = RestTimerMode.fromNameOrDefault(value.restTimerMode),
        )
        writeAppPreferences(merged)
    }

    private fun readFromDisk(): AppPreferences {
        val injuryRaw = prefs.getString(KEY_INJURY_TAGS, "").orEmpty()
        val injuries = injuryRaw
            .split(',')
            .mapNotNull { InjuryTag.fromNameOrNull(it.trim()) }
            .toSet()

        val cardOrderRaw = prefs.getString(KEY_ANALYTICS_CARD_ORDER, "").orEmpty()
        val cardOrder = cardOrderRaw
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { AppPreferences.DEFAULT_ANALYTICS_CARD_ORDER }

        return AppPreferences(
            themeMode = ThemeMode.fromNameOrDefault(prefs.getString(KEY_THEME_MODE, null)),
            buttonSize = ButtonSize.fromNameOrDefault(prefs.getString(KEY_BUTTON_SIZE, null)),
            bigTextMode = prefs.getBoolean(KEY_BIG_TEXT_MODE, false),
            hideImages = prefs.getBoolean(KEY_HIDE_IMAGES, false),
            hideAnimations = prefs.getBoolean(KEY_HIDE_ANIMATIONS, false),
            vibrateOnButton = prefs.getBoolean(KEY_VIBRATE, true),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true),
            showVolume = prefs.getBoolean(KEY_SHOW_VOLUME, true),
            showPrBadges = prefs.getBoolean(KEY_SHOW_PR_BADGES, true),
            inputColumnOrder = InputColumnOrder.fromNameOrDefault(prefs.getString(KEY_INPUT_ORDER, null)),
            prefillMode = PrefillMode.fromNameOrDefault(prefs.getString(KEY_PREFILL_MODE, null)),
            copySetNotes = prefs.getBoolean(KEY_COPY_SET_NOTES, false),
            weekStartDay = WeekStartDay.fromNameOrDefault(prefs.getString(KEY_WEEK_START_DAY, null)),
            restTimerMode = RestTimerMode.fromNameOrDefault(prefs.getString(KEY_TIMER_MODE, null)),
            restAutoStart = prefs.getBoolean(KEY_REST_AUTO_START, true),
            restAdjustUpdatesDefault = prefs.getBoolean(KEY_REST_ADJUST_UPDATES_DEFAULT, false),
            restVolumeLevel = RestVolumeLevel.fromNameOrDefault(prefs.getString(KEY_REST_VOLUME_LEVEL, null)),
            bodyMetricsEnabled = prefs.getBoolean(KEY_BODY_METRICS_ENABLED, false),
            dietEnabled = prefs.getBoolean(KEY_DIET_ENABLED, false),
            periodTrackingEnabled = prefs.getBoolean(KEY_PERIOD_TRACKING_ENABLED, false),
            injuryTags = injuries,
            analyticsCardOrder = cardOrder,
            lastBackupEpochMs = prefs.getLong(KEY_LAST_BACKUP_EPOCH_MS, 0L),
            workoutsSinceBackup = prefs.getInt(KEY_WORKOUTS_SINCE_BACKUP, 0),
            backupReminderDays = prefs.getInt(KEY_BACKUP_REMINDER_DAYS, 7),
            backupReminderWorkouts = prefs.getInt(KEY_BACKUP_REMINDER_WORKOUTS, 5),
        )
    }

    private fun persistToDisk(value: AppPreferences) {
        prefs.edit()
            .putString(KEY_THEME_MODE, value.themeMode.name)
            .putString(KEY_BUTTON_SIZE, value.buttonSize.name)
            .putBoolean(KEY_BIG_TEXT_MODE, value.bigTextMode)
            .putBoolean(KEY_HIDE_IMAGES, value.hideImages)
            .putBoolean(KEY_HIDE_ANIMATIONS, value.hideAnimations)
            .putBoolean(KEY_VIBRATE, value.vibrateOnButton)
            .putBoolean(KEY_KEEP_SCREEN_ON, value.keepScreenOn)
            .putBoolean(KEY_SHOW_VOLUME, value.showVolume)
            .putBoolean(KEY_SHOW_PR_BADGES, value.showPrBadges)
            .putString(KEY_INPUT_ORDER, value.inputColumnOrder.name)
            .putString(KEY_PREFILL_MODE, value.prefillMode.name)
            .putBoolean(KEY_COPY_SET_NOTES, value.copySetNotes)
            .putString(KEY_WEEK_START_DAY, value.weekStartDay.name)
            .putString(KEY_TIMER_MODE, value.restTimerMode.name)
            .putBoolean(KEY_REST_AUTO_START, value.restAutoStart)
            .putBoolean(KEY_REST_ADJUST_UPDATES_DEFAULT, value.restAdjustUpdatesDefault)
            .putString(KEY_REST_VOLUME_LEVEL, value.restVolumeLevel.name)
            .putBoolean(KEY_BODY_METRICS_ENABLED, value.bodyMetricsEnabled)
            .putBoolean(KEY_DIET_ENABLED, value.dietEnabled)
            .putBoolean(KEY_PERIOD_TRACKING_ENABLED, value.periodTrackingEnabled)
            .putString(KEY_INJURY_TAGS, value.injuryTags.joinToString(",") { it.name })
            .putString(KEY_ANALYTICS_CARD_ORDER, value.analyticsCardOrder.joinToString(","))
            .putLong(KEY_LAST_BACKUP_EPOCH_MS, value.lastBackupEpochMs)
            .putInt(KEY_WORKOUTS_SINCE_BACKUP, value.workoutsSinceBackup)
            .putInt(KEY_BACKUP_REMINDER_DAYS, value.backupReminderDays)
            .putInt(KEY_BACKUP_REMINDER_WORKOUTS, value.backupReminderWorkouts)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "fitness_local_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_BUTTON_SIZE = "button_size"
        private const val KEY_BIG_TEXT_MODE = "big_text_mode"
        private const val KEY_HIDE_IMAGES = "hide_images"
        private const val KEY_HIDE_ANIMATIONS = "hide_animations"
        private const val KEY_VIBRATE = "vibrate_on_button"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_SHOW_VOLUME = "show_volume"
        private const val KEY_SHOW_PR_BADGES = "show_pr_badges"
        private const val KEY_INPUT_ORDER = "input_column_order"
        private const val KEY_PREFILL_MODE = "prefill_mode"
        private const val KEY_COPY_SET_NOTES = "copy_set_notes"
        private const val KEY_WEEK_START_DAY = "week_start_day"
        private const val KEY_TIMER_MODE = "rest_timer_mode"
        private const val KEY_REST_AUTO_START = "rest_auto_start"
        private const val KEY_REST_ADJUST_UPDATES_DEFAULT = "rest_adjust_updates_default"
        private const val KEY_REST_VOLUME_LEVEL = "rest_volume_level"
        private const val KEY_BODY_METRICS_ENABLED = "body_metrics_enabled"
        private const val KEY_DIET_ENABLED = "diet_enabled"
        private const val KEY_PERIOD_TRACKING_ENABLED = "period_tracking_enabled"
        private const val KEY_INJURY_TAGS = "injury_tags"
        private const val KEY_ANALYTICS_CARD_ORDER = "analytics_card_order"
        private const val KEY_LAST_BACKUP_EPOCH_MS = "last_backup_epoch_ms"
        private const val KEY_WORKOUTS_SINCE_BACKUP = "workouts_since_backup"
        private const val KEY_BACKUP_REMINDER_DAYS = "backup_reminder_days"
        private const val KEY_BACKUP_REMINDER_WORKOUTS = "backup_reminder_workouts"
    }
}
