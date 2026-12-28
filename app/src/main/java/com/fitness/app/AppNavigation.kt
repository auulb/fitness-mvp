package com.fitness.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.graphics.vector.ImageVector
import com.fitness.app.backup.AppPreferences

object FitnessRoutes {
    const val HOME = "home"
    const val EXERCISE_LIBRARY = "exercise_library"
    const val HISTORY = "history"
    const val SETTINGS = "settings"

    const val PLAN_LIBRARY = "plan_library"
    const val ADAPTIVE_PLAN = "adaptive_plan"
    const val BODY_METRICS = "body_metrics"
    const val DIET = "diet"
    const val HIIT_TIMER = "hiit_timer"
    const val CARDIO_LOG = "cardio_log"
    const val RM_CALCULATOR = "rm_calculator"
    const val MEMOS = "memos"
    const val DATA_GOVERNANCE = "data_governance"

    const val ARG_GOAL = "goal"
    const val PLAN_LIBRARY_PATTERN = "$PLAN_LIBRARY?$ARG_GOAL={$ARG_GOAL}"
    fun planLibrary(goal: String? = null): String =
        if (goal.isNullOrBlank()) PLAN_LIBRARY else "$PLAN_LIBRARY?$ARG_GOAL=${android.net.Uri.encode(goal)}"

    const val PLAN_DETAIL = "plan_detail"
    const val ARG_PLAN_ID = "planId"
    const val PLAN_DETAIL_PATTERN = "$PLAN_DETAIL/{$ARG_PLAN_ID}"
    fun planDetail(planId: Int): String = "$PLAN_DETAIL/$planId"

    const val WORKOUT_SESSION = "workout_session"
    const val ARG_DAY_INDEX = "dayIndex"
    const val WORKOUT_SESSION_PATTERN = "$WORKOUT_SESSION/{$ARG_PLAN_ID}/{$ARG_DAY_INDEX}"
    fun workoutSession(planId: Int, dayIndex: Int): String = "$WORKOUT_SESSION/$planId/$dayIndex"

    const val STATS = "stats"
    const val ARG_RECORD_ID = "recordId"
    const val STATS_PATTERN = "$STATS?$ARG_RECORD_ID={$ARG_RECORD_ID}"
    fun stats(recordId: Long? = null): String = if (recordId != null) "$STATS?$ARG_RECORD_ID=$recordId" else STATS
}

data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

enum class QuickStartAction {
    TODAY_PLAN,
    FREE_STRENGTH,
    CARDIO,
    HIIT,
    REST_DAY,
    BODY_METRICS,
    DIET,
    PERIOD_TRACKING,
}

data class QuickStartSlot(
    val action: QuickStartAction,
    val label: String,
    val subtitle: String,
    val isOptionalModule: Boolean = false,
)

enum class OverflowToolAction {
    PLAN_LIBRARY,
    ANALYTICS,
    SMART_WIZARD,
    RM_CALCULATOR,
    MEMOS,
}

data class OverflowToolEntry(
    val action: OverflowToolAction,
    val label: String,
)

/**
 * v0.04a 导航契约单一真实源：
 * - 固定 4 Tab（训练 / 动作 / 历史 / 我的），无挑战 Tab；
 * - 全局唯一「开始记录」浮球（5 项核心 + 按偏好动态挂载可选扩展模块）；
 * - 首页低频工具单一溢出菜单（与浮球入口零重复）。
 */
object AppNavigationSpec {
    val bottomTabs: List<BottomTab> = listOf(
        BottomTab(FitnessRoutes.HOME, "训练", Icons.Filled.FitnessCenter),
        BottomTab(FitnessRoutes.EXERCISE_LIBRARY, "动作", Icons.AutoMirrored.Filled.ViewList),
        BottomTab(FitnessRoutes.HISTORY, "历史", Icons.Filled.DateRange),
        BottomTab(FitnessRoutes.SETTINGS, "我的", Icons.Filled.Person),
    )

    val homeOverflowTools: List<OverflowToolEntry> = listOf(
        OverflowToolEntry(OverflowToolAction.PLAN_LIBRARY, "计划库"),
        OverflowToolEntry(OverflowToolAction.ANALYTICS, "统计看板"),
        OverflowToolEntry(OverflowToolAction.SMART_WIZARD, "智能向导"),
        OverflowToolEntry(OverflowToolAction.RM_CALCULATOR, "RM计算器"),
        OverflowToolEntry(OverflowToolAction.MEMOS, "备忘录"),
    )

    fun buildFabLaunchSlots(prefs: AppPreferences): List<QuickStartSlot> = buildList {
        add(QuickStartSlot(QuickStartAction.TODAY_PLAN, "今日计划", "按当前计划继续训练"))
        add(QuickStartSlot(QuickStartAction.FREE_STRENGTH, "自由力量", "空白自由力量训练草稿"))
        add(QuickStartSlot(QuickStartAction.CARDIO, "有氧", "记录匀速或变速有氧"))
        add(QuickStartSlot(QuickStartAction.HIIT, "HIIT", "间歇计时器与模板"))
        add(QuickStartSlot(QuickStartAction.REST_DAY, "休息日", "标记今天为恢复休息日"))
        if (prefs.bodyMetricsEnabled) {
            add(QuickStartSlot(QuickStartAction.BODY_METRICS, "身体数据", "记录体重、体脂与围度", isOptionalModule = true))
        }
        if (prefs.dietEnabled) {
            add(QuickStartSlot(QuickStartAction.DIET, "饮食", "快速记录三大营养素与饮水", isOptionalModule = true))
        }
        if (prefs.periodTrackingEnabled) {
            add(QuickStartSlot(QuickStartAction.PERIOD_TRACKING, "经期预留位", "后续版本启用经期记录", isOptionalModule = true))
        }
    }
}
