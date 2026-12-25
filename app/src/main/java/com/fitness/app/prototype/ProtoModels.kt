// PROTOTYPE (throwaway): 训记净室逆向跟练交互原型共享模型，非生产代码，内存态不落库。
package com.fitness.app.prototype

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ProtoSetType(val label: String, val short: String) {
    WARM_UP("热身组", "热"),
    WORKING("正式组", "正"),
    DROP_SET("递减组", "减"),
}

enum class ProtoTimerMode(val label: String) {
    COUNTDOWN("休息倒计时"),
    STOPWATCH("正计时"),
}

data class ProtoDropSegment(
    val weightKg: Double,
    val reps: Int,
)

data class ProtoSet(
    val index: Int,
    val type: ProtoSetType,
    val weightKg: Double,
    val reps: Int,
    val rpe: Float?,
    val done: Boolean,
    val comment: String,
    val showCommentInput: Boolean = false,
    val drops: List<ProtoDropSegment> = emptyList(),
)

data class ProtoExercise(
    val name: String,
    val targetLabel: String,
    val lottieAsset: String,
    val thumbnailAsset: String,
    val restSeconds: Int,
    val sets: List<ProtoSet>,
)

class ProtoSessionState {
    var exercises by mutableStateOf(
        listOf(
            ProtoExercise(
                name = "杠铃卧推",
                targetLabel = "目标 4 组 × 8 次 · 休息 120s",
                lottieAsset = "lottie/barbell_bench_press.json",
                thumbnailAsset = "thumbnails/barbell_bench_press.webp",
                restSeconds = 120,
                sets = listOf(
                    ProtoSet(0, ProtoSetType.WARM_UP, 40.0, 12, 6.0f, true, "手腕活动开，肩胛收紧"),
                    ProtoSet(1, ProtoSetType.WORKING, 80.0, 8, 8.0f, true, "最后一组稍慢"),
                    ProtoSet(2, ProtoSetType.WORKING, 80.0, 8, null, false, "", false),
                    ProtoSet(3, ProtoSetType.WORKING, 80.0, 8, null, false, "", false),
                ),
            ),
            ProtoExercise(
                name = "上斜哑铃卧推",
                targetLabel = "目标 3 组 × 10 次 · 休息 90s",
                lottieAsset = "lottie/dumbbell_incline_press.json",
                thumbnailAsset = "thumbnails/dumbbell_incline_press.webp",
                restSeconds = 90,
                sets = listOf(
                    ProtoSet(0, ProtoSetType.WORKING, 26.0, 10, null, false, ""),
                    ProtoSet(1, ProtoSetType.WORKING, 26.0, 10, null, false, ""),
                    ProtoSet(2, ProtoSetType.WORKING, 26.0, 10, null, false, ""),
                ),
            ),
            ProtoExercise(
                name = "绳索下压",
                targetLabel = "目标 3 组 × 12 次 · 休息 60s",
                lottieAsset = "lottie/triceps_pushdown.json",
                thumbnailAsset = "thumbnails/triceps_pushdown.webp",
                restSeconds = 60,
                sets = listOf(
                    ProtoSet(0, ProtoSetType.WORKING, 30.0, 12, null, false, ""),
                    ProtoSet(1, ProtoSetType.WORKING, 30.0, 12, null, false, ""),
                    ProtoSet(2, ProtoSetType.WORKING, 30.0, 12, null, false, ""),
                ),
            ),
        )
    )
    var currentExerciseIndex by mutableStateOf(0)
    var selectedSetIndex by mutableStateOf(2)

    // 计时器状态（原型用简单状态演示手感；正式实现走 elapsedRealtime 锚点）
    var timerMode by mutableStateOf(ProtoTimerMode.COUNTDOWN)
    var timerRunning by mutableStateOf(true)
    var restRemainingSec by mutableStateOf(72)
    var restTotalSec by mutableStateOf(120)
    var stopwatchSec by mutableStateOf(38)
    var stopwatchAlertSec by mutableStateOf(90)

    // 最小化与悬浮
    var minimized by mutableStateOf(false)
    var showFloatingBallPreview by mutableStateOf(false)
    var showPlateSheet by mutableStateOf(false)
    var showToolSheet by mutableStateOf(false)
    var plateTargetKg by mutableStateOf(100.0)
    var barWeightKg by mutableStateOf(20.0)

    // 预览视角（验证 #30 跟练中不弹付费窗，只做轻提示）
    var previewProUnlocked by mutableStateOf(true)
    var inlineNotice by mutableStateOf<String?>("原型预览：点组类型/备注/计时按钮均可真实交互；底部黄黑条切换 A/B/C 布局")

    val currentExercise: ProtoExercise
        get() = exercises[currentExerciseIndex]

    val currentSet: ProtoSet
        get() = currentExercise.sets.getOrElse(selectedSetIndex) { currentExercise.sets.first() }

    fun updateCurrentSet(transform: (ProtoSet) -> ProtoSet) {
        updateSet(currentExerciseIndex, selectedSetIndex, transform)
    }

    fun updateSet(exIdx: Int, setIdx: Int, transform: (ProtoSet) -> ProtoSet) {
        exercises = exercises.mapIndexed { ei, ex ->
            if (ei != exIdx) ex else ex.copy(
                sets = ex.sets.mapIndexed { si, s -> if (si == setIdx) transform(s) else s }
            )
        }
    }

    fun selectSet(exIdx: Int, setIdx: Int) {
        currentExerciseIndex = exIdx
        selectedSetIndex = setIdx
    }

    fun cycleSetType(set: ProtoSet) {
        val next = when (set.type) {
            ProtoSetType.WARM_UP -> ProtoSetType.WORKING
            ProtoSetType.WORKING -> ProtoSetType.DROP_SET
            ProtoSetType.DROP_SET -> ProtoSetType.WARM_UP
        }
        if (next == ProtoSetType.DROP_SET && !previewProUnlocked) {
            inlineNotice = "Pro 预览提示：递减组为 Pro 权益。正式版在动作开始前编排解锁，跟练中不弹付费窗（当前已为你开启 Free 预览限制，可在顶部切到 Pro 视角解锁）"
            return
        }
        val drops = if (next == ProtoSetType.DROP_SET && set.drops.isEmpty()) {
            listOf(ProtoDropSegment(set.weightKg * 0.75, maxOf(6, set.reps - 2)))
        } else set.drops
        updateCurrentSet { it.copy(type = next, drops = drops) }
    }

    fun cycleRpe(current: Float?): Float? {
        val steps = listOf<Float?>(null, 6.0f, 6.5f, 7.0f, 7.5f, 8.0f, 8.5f, 9.0f, 9.5f, 10.0f)
        val idx = steps.indexOf(current)
        return steps[(idx + 1) % steps.size]
    }

    fun setRpeValue(rpe: Float?) {
        if (!previewProUnlocked) {
            inlineNotice = "Pro 预览提示：RPE 强度记录为 Pro 权益（切顶部「Pro 视角」即可试填）"
            return
        }
        updateCurrentSet { it.copy(rpe = rpe) }
    }

    fun completeSelectedSet() {
        val target = currentSet
        if (target.done) {
            updateCurrentSet { it.copy(done = false) }
            inlineNotice = "已取消勾选本组（容量与进度实时回退）"
        } else {
            updateCurrentSet { it.copy(done = true) }
            if (target.type != ProtoSetType.WARM_UP) {
                timerMode = ProtoTimerMode.COUNTDOWN
                restTotalSec = currentExercise.restSeconds
                restRemainingSec = currentExercise.restSeconds
                timerRunning = true
            }
            val nextUndone = currentExercise.sets.indexOfFirst { !it.done && it.index > target.index }
                .takeIf { it >= 0 }
                ?: currentExercise.sets.indexOfFirst { !it.done }
            if (nextUndone >= 0) selectedSetIndex = nextUndone
            inlineNotice = "已完成第 ${target.index + 1} 组${if (target.type != ProtoSetType.WARM_UP) "，自动开启组间休息倒计时" else "（热身组不触发自动休息）"}"
        }
    }

    /** 按 #31 统一口径：只算 done && type != WARM_UP 的工作重量（含递减子段），纯自重不虚算。 */
    fun liveVolumeKg(): Int {
        var total = 0.0
        exercises.forEach { ex ->
            ex.sets.forEach { s ->
                if (s.done && s.type != ProtoSetType.WARM_UP) {
                    total += s.weightKg * s.reps
                    s.drops.forEach { d -> total += d.weightKg * d.reps }
                }
            }
        }
        return total.toInt()
    }

    fun brzycki1rm(kg: Double, reps: Int): Double {
        if (reps <= 1) return kg
        val r = reps.coerceAtMost(15)
        return kg * 36.0 / (37.0 - r)
    }

    fun totalDoneSets(): Int = exercises.sumOf { ex -> ex.sets.count { it.done } }
    fun totalSets(): Int = exercises.sumOf { it.sets.size }

    companion object {
        val RPE_PRESETS = listOf(6.0f, 6.5f, 7.0f, 7.5f, 8.0f, 8.5f, 9.0f, 9.5f, 10.0f)

        /** 净室 0/1 子集和 DP：求单侧目标重量下「片数最少」的一种组合。 */
        fun solvePlatesPerSide(targetTotalKg: Double, barKg: Double): Pair<List<Double>, Double> {
            // 内部放大 4 倍（支持 1.25kg 最小片）转为整数避免浮点误差
            val sideUnits = (((targetTotalKg - barKg) / 2.0).coerceAtLeast(0.0)) * 4.0
            val roundedUnits = Math.round(sideUnits).toInt()
            val plateKgList = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)
            val plateKgTimes4 = listOf(100, 80, 60, 40, 20, 10, 5)
            // dp[w] = 达到重量 w 所需的最少片数
            val dp = IntArray(roundedUnits + 1) { Int.MAX_VALUE / 2 }
            val choice = IntArray(roundedUnits + 1) { -1 }
            dp[0] = 0
            for (u in 1..roundedUnits) {
                for (i in plateKgList.indices) {
                    val p = plateKgTimes4[i]
                    if (u >= p && dp[u - p] + 1 < dp[u]) {
                        dp[u] = dp[u - p] + 1
                        choice[u] = i
                    }
                }
            }
            val used = mutableListOf<Double>()
            var cur = roundedUnits
            while (cur > 0 && choice[cur] >= 0) {
                val i = choice[cur]
                used.add(plateKgList[i])
                cur -= plateKgTimes4[i]
            }
            val achievedKg = used.sum() * 2.0 + barKg
            return used.sortedDescending() to achievedKg
        }
    }
}
