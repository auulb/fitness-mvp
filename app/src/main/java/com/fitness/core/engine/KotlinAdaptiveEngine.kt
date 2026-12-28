package com.fitness.core.engine

import kotlin.math.floor

/**
 * Kotlin 参考实现：固定 seed 确定性输出。
 * 与 engine/rust 中 Rust 实现共享完全相同的约束规则与 SplitMix64 伪随机序列，
 * 保证同 seed 同输入两端结构一致。
 */
class KotlinAdaptiveEngine(
    private val tag: String = "kotlin",
) : AdaptiveEngine {

    override fun generatePlan(request: AdaptivePlanRequest, seed: Long): AdaptivePlan {
        val candidates = validateAndFilter(request)
        val weekPlans = (1..request.weeks).map { weekIndex ->
            buildWeek(request, candidates, weekIndex = weekIndex, intensityMultiplier = 1.0, setsDelta = 0, seed = seed)
        }
        return AdaptivePlan(
            weeks = request.weeks,
            daysPerWeek = request.daysPerWeek,
            goal = request.goal,
            summary = buildSummary(request, weeksCount = request.weeks, prefix = "初始周期计划"),
            weekPlans = weekPlans,
            adjustmentReason = null,
            engineTag = tag,
        )
    }

    override fun adjustNextWeek(
        request: AdaptivePlanRequest,
        lastWeek: WeekCompletionSummary,
        currentPlan: AdaptivePlan,
        seed: Long,
    ): AdaptivePlan {
        val candidates = validateAndFilter(request)
        if (!lastWeek.completionRate.isFinite() || lastWeek.completionRate !in 0.0..1.0) {
            throw EngineException("完成率必须在 0.0 到 1.0 之间，当前为 ${lastWeek.completionRate}")
        }
        if (!lastWeek.averageRpe.isFinite() || lastWeek.averageRpe !in 0.0..10.0) {
            throw EngineException("主观 RPE 必须在 0 到 10 之间，当前为 ${lastWeek.averageRpe}")
        }
        val refWeek = currentPlan.weekPlans.firstOrNull { it.weekIndex == lastWeek.weekIndex }
            ?: currentPlan.weekPlans.lastOrNull()
            ?: throw EngineException("当前计划缺少可调整的训练周数据")

        val (factor, setsDelta, reason) = when {
            lastWeek.completionRate >= 0.9 && lastWeek.averageRpe <= 7.5 -> Triple(
                1.05,
                1,
                "上周完成率 ${formatPercent(lastWeek.completionRate)}，主观强度 RPE ${formatRpe(lastWeek.averageRpe)} 状态良好：下周强度上调 5%，组数适度递增",
            )
            lastWeek.completionRate < 0.6 || lastWeek.averageRpe >= 9.0 -> Triple(
                0.92,
                -1,
                "上周完成率 ${formatPercent(lastWeek.completionRate)} 或疲劳度偏高（RPE ${formatRpe(lastWeek.averageRpe)}）：下周强度下调 8%，减少组数促进恢复",
            )
            else -> Triple(
                1.0,
                0,
                "上周完成率 ${formatPercent(lastWeek.completionRate)}，RPE ${formatRpe(lastWeek.averageRpe)} 负荷适中：维持当前强度与训练容量",
            )
        }

        val nextMultiplier = round4((refWeek.intensityMultiplier * factor).coerceIn(0.6, 1.6))
        val startWeek = lastWeek.weekIndex + 1
        val endWeek = maxOf(startWeek, request.weeks)
        val weekPlans = (startWeek..endWeek).map { weekIndex ->
            buildWeek(request, candidates, weekIndex = weekIndex, intensityMultiplier = nextMultiplier, setsDelta = setsDelta, seed = seed)
        }
        return AdaptivePlan(
            weeks = weekPlans.size,
            daysPerWeek = request.daysPerWeek,
            goal = request.goal,
            summary = buildSummary(request, weeksCount = weekPlans.size, prefix = "周度动态调训后计划"),
            weekPlans = weekPlans,
            adjustmentReason = reason,
            engineTag = tag,
        )
    }

    private fun validateAndFilter(request: AdaptivePlanRequest): List<ExerciseSummary> {
        if (request.daysPerWeek !in 1..7) {
            throw EngineException("每周训练天数必须在 1 到 7 天之间，当前为 ${request.daysPerWeek}")
        }
        if (request.sessionMinutes <= 0) {
            throw EngineException("单次训练时长必须大于 0 分钟，当前为 ${request.sessionMinutes}")
        }
        if (request.weeks !in 1..12) {
            throw EngineException("周期周数必须在 1 到 12 周之间，当前为 ${request.weeks}")
        }
        if (request.availableEquipment.isEmpty()) {
            throw EngineException("可用器械列表不能为空")
        }
        if (request.exercises.isEmpty()) {
            throw EngineException("可用动作库摘要不能为空")
        }
        val equipmentSet = request.availableEquipment.toSet()
        val activeInjuries = InjuryContraindication.parseInjuryCodes(request.injuryTags)
        val equipFiltered = request.exercises
            .filter { it.equipment in equipmentSet }
            .distinctBy { it.id }
        if (equipFiltered.isEmpty()) {
            throw EngineException("所选可用器械下没有可训练动作，请至少补充一类器械")
        }

        val whitelistSet = request.selectedMainExerciseIds.toSet()
        val basePool = if (whitelistSet.isNotEmpty()) {
            val matched = equipFiltered.filter { it.id in whitelistSet }
            if (matched.isNotEmpty()) matched else request.exercises.filter { it.id in whitelistSet }.distinctBy { it.id }
        } else {
            equipFiltered
        }

        val safePool = if (activeInjuries.isNotEmpty()) {
            basePool.filter { ex ->
                InjuryContraindication.conflictsWith(
                    activeInjuries = activeInjuries,
                    exerciseName = ex.nameZh,
                    bodyPart = ex.bodyPart,
                    equipment = ex.equipment,
                    explicitTags = ex.injuryTags,
                ).isEmpty()
            }
        } else {
            basePool
        }
        if (safePool.isEmpty()) {
            val tagsText = activeInjuries.joinToString("/") { it.displayName }
            throw EngineException("当前伤痛避坑（$tagsText）与器械条件下没有可用动作，请调整动作包或器械")
        }
        return safePool.sortedBy { it.id }
    }

    private fun buildWeek(
        request: AdaptivePlanRequest,
        candidates: List<ExerciseSummary>,
        weekIndex: Int,
        intensityMultiplier: Double,
        setsDelta: Int,
        seed: Long,
    ): WeekPlan {
        val template = splitTemplate(request.daysPerWeek)
        val budgetSeconds = request.sessionMinutes * 60L
        val targetCount = (request.sessionMinutes / 12).coerceIn(3, 6)
        val activeInjuries = InjuryContraindication.parseInjuryCodes(request.injuryTags)
        val focusParts = request.focusBodyParts.filter { it.isNotBlank() }.distinct()
        val shouldAttachWarmups = request.warmupExerciseIds.isNotEmpty() ||
            activeInjuries.isNotEmpty() ||
            focusParts.isNotEmpty() ||
            request.scene.isNotBlank() ||
            request.selectedMainExerciseIds.isNotEmpty()

        val days = (1..request.daysPerWeek).map { dayIndex ->
            val spec = template[(dayIndex - 1) % template.size]
            val priority = if (focusParts.isNotEmpty()) {
                (focusParts + spec.second).distinct()
            } else {
                spec.second
            }
            val chosen = selectExercisesForDay(candidates, priority, targetCount, seed, dayIndex)
            val planned = ArrayList<PlannedExercise>()
            var usedSeconds = 0L
            for (ex in chosen) {
                val sets = computeSets(ex, request.goal, intensityMultiplier, setsDelta)
                val rest = computeRestSeconds(ex, request.goal)
                val estSeconds = sets.toLong() * (40L + rest)
                if (planned.isNotEmpty() && usedSeconds + estSeconds > budgetSeconds) {
                    continue
                }
                usedSeconds += estSeconds
                planned.add(
                    PlannedExercise(
                        exerciseId = ex.id,
                        nameZh = ex.nameZh,
                        sets = sets,
                        reps = computeReps(ex, request.goal),
                        restSeconds = rest,
                        rpe = computeRpe(ex, request.goal, request.experienceLevel, intensityMultiplier),
                        equipment = ex.equipment,
                        bodyPart = ex.bodyPart,
                    ),
                )
            }
            val warmups = if (shouldAttachWarmups) {
                selectWarmupsForDay(request, activeInjuries, seed, dayIndex)
            } else {
                emptyList()
            }
            TrainingDayPlan(
                dayIndex = dayIndex,
                focusLabel = spec.first,
                exercises = planned,
                warmupExercises = warmups,
            )
        }
        return WeekPlan(
            weekIndex = weekIndex,
            days = days,
            weeklyTotalSets = days.sumOf { d -> d.exercises.sumOf { it.sets } },
            intensityMultiplier = intensityMultiplier,
        )
    }

    private fun selectExercisesForDay(
        candidates: List<ExerciseSummary>,
        musclePriority: List<String>,
        targetCount: Int,
        seed: Long,
        dayIndex: Int,
    ): List<ExerciseSummary> {
        val usedIds = mutableSetOf<Int>()
        val result = mutableListOf<ExerciseSummary>()
        var slot = 0L

        fun drawFrom(pool: List<ExerciseSummary>) {
            val fresh = pool.filter { it.id !in usedIds }
            val source = fresh.ifEmpty { pool }
            if (source.isEmpty()) return
            val rng = SplitMix64(seed xor (dayIndex * 1000003L) xor (slot * 7919L) xor 0x5DEECE66L)
            val picked = source[rng.nextInt(source.size)]
            usedIds.add(picked.id)
            result.add(picked)
        }

        for (muscle in musclePriority) {
            if (result.size >= targetCount) break
            val bucket = candidates.filter { it.bodyPart == muscle }
            if (bucket.isNotEmpty()) drawFrom(bucket)
            slot++
        }
        if (result.size < targetCount) {
            val fillCount = minOf(targetCount, maxOf(candidates.size, 1), maxOf(result.size, 3))
            while (result.size < fillCount) {
                val fresh = candidates.filter { it.id !in usedIds }
                if (fresh.isEmpty() && candidates.size >= targetCount) break
                drawFrom(if (fresh.isNotEmpty()) fresh else candidates)
                slot++
            }
        }
        return result
    }

    private fun computeSets(ex: ExerciseSummary, goal: AdaptiveGoal, multiplier: Double, delta: Int): Int {
        val base = ex.defaultSets.coerceIn(2, 8)
        val scaled = floor(base * multiplier + 0.5).toInt()
        val goalBonus = if (goal == AdaptiveGoal.STRENGTH && base < 5) 1 else 0
        return (scaled + goalBonus + delta).coerceIn(2, 20)
    }

    private fun computeReps(ex: ExerciseSummary, goal: AdaptiveGoal): Int = when (goal) {
        AdaptiveGoal.STRENGTH -> floor(ex.defaultReps * 0.6 + 0.5).toInt().coerceIn(5, 10)
        AdaptiveGoal.MUSCLE_GAIN -> ex.defaultReps.coerceIn(8, 12)
        AdaptiveGoal.FAT_LOSS -> (ex.defaultReps + 2).coerceIn(10, 20)
        AdaptiveGoal.SHAPE -> ex.defaultReps.coerceIn(10, 15)
        AdaptiveGoal.ENDURANCE -> (ex.defaultReps + 4).coerceIn(12, 25)
    }

    private fun computeRestSeconds(ex: ExerciseSummary, goal: AdaptiveGoal): Int {
        val delta = when (goal) {
            AdaptiveGoal.STRENGTH -> 20
            AdaptiveGoal.FAT_LOSS -> -15
            else -> 0
        }
        return (ex.restSeconds + delta).coerceIn(30, 180)
    }

    private fun computeRpe(ex: ExerciseSummary, goal: AdaptiveGoal, exp: ExperienceLevel, multiplier: Double): Double {
        val base = (if (exp == ExperienceLevel.BEGINNER) 6.5 else 7.2) + (ex.difficulty - 1) * 0.2 +
            (if (goal == AdaptiveGoal.STRENGTH) 0.3 else 0.0)
        return round1((base * multiplier).coerceIn(5.0, 9.8))
    }

    private fun splitTemplate(daysPerWeek: Int): List<Pair<String, List<String>>> = when (daysPerWeek) {
        1 -> listOf("全身综合" to listOf("腿臀", "胸", "背", "肩", "核心", "手臂"))
        2 -> listOf(
            "上肢推拉" to listOf("胸", "背", "肩", "手臂"),
            "下肢与核心" to listOf("腿臀", "核心"),
        )
        3 -> listOf(
            "推日（胸肩臂）" to listOf("胸", "肩", "手臂"),
            "拉日（背部手臂）" to listOf("背", "手臂"),
            "腿臀日" to listOf("腿臀", "核心"),
        )
        4 -> listOf(
            "推日（胸肩臂）" to listOf("胸", "肩", "手臂"),
            "拉日（背部手臂）" to listOf("背", "手臂"),
            "下肢腿臀日" to listOf("腿臀", "核心"),
            "上肢核心强化" to listOf("胸", "背", "肩", "核心"),
        )
        5 -> listOf(
            "胸部与手臂" to listOf("胸", "手臂"),
            "背部与手臂" to listOf("背", "手臂"),
            "肩部专项" to listOf("肩", "核心"),
            "腿臀日" to listOf("腿臀", "核心"),
            "全身循环" to listOf("腿臀", "胸", "背", "核心"),
        )
        6 -> listOf(
            "推日 A" to listOf("胸", "肩", "手臂"),
            "拉日 A" to listOf("背", "手臂"),
            "腿部 A" to listOf("腿臀", "核心"),
            "推日 B" to listOf("胸", "肩", "手臂"),
            "拉日 B" to listOf("背", "手臂"),
            "腿臀与核心 B" to listOf("腿臀", "核心"),
        )
        else -> listOf(
            "推日 A" to listOf("胸", "肩", "手臂"),
            "拉日 A" to listOf("背", "手臂"),
            "腿部 A" to listOf("腿臀", "核心"),
            "推日 B" to listOf("胸", "肩", "手臂"),
            "拉日 B" to listOf("背", "手臂"),
            "腿臀强化" to listOf("腿臀", "核心"),
            "核心与肩恢复" to listOf("核心", "肩"),
        )
    }

    private fun selectWarmupsForDay(
        request: AdaptivePlanRequest,
        activeInjuries: Set<InjuryRegion>,
        seed: Long,
        dayIndex: Int,
    ): List<PlannedExercise> {
        val requestedWarmupIds = request.warmupExerciseIds.toSet()
        val rawPool = if (requestedWarmupIds.isNotEmpty()) {
            request.exercises.filter { it.id in requestedWarmupIds }
        } else {
            request.exercises.filter { InjuryContraindication.isWarmupCandidate(it) }
        }
        val safeWarmups = rawPool
            .distinctBy { it.id }
            .filter { ex ->
                InjuryContraindication.conflictsWith(
                    activeInjuries = activeInjuries,
                    exerciseName = ex.nameZh,
                    bodyPart = ex.bodyPart,
                    equipment = ex.equipment,
                    explicitTags = ex.injuryTags,
                ).isEmpty()
            }
            .sortedBy { it.id }

        if (safeWarmups.isEmpty()) return emptyList()
        val pickTarget = minOf(3, maxOf(2, safeWarmups.size).coerceAtMost(safeWarmups.size))
        val remaining = safeWarmups.toMutableList()
        val picked = mutableListOf<PlannedExercise>()
        var slot = 0L
        while (picked.size < pickTarget && remaining.isNotEmpty()) {
            val rng = SplitMix64(seed xor (dayIndex * 99991L) xor (slot * 12289L) xor 0x3C6EF372L)
            val chosen = remaining.removeAt(rng.nextInt(remaining.size))
            picked.add(
                PlannedExercise(
                    exerciseId = chosen.id,
                    nameZh = chosen.nameZh,
                    sets = 2,
                    reps = chosen.defaultReps.coerceIn(10, 15),
                    restSeconds = 30,
                    rpe = 4.0,
                    equipment = chosen.equipment,
                    bodyPart = chosen.bodyPart,
                ),
            )
            slot++
        }
        return picked
    }

    private fun buildSummary(request: AdaptivePlanRequest, weeksCount: Int, prefix: String): String {
        val injuries = InjuryContraindication.parseInjuryCodes(request.injuryTags)
        val injuryNote = if (injuries.isNotEmpty()) " · 避坑:${injuries.joinToString("/") { it.displayName }}" else ""
        val focusNote = if (request.focusBodyParts.isNotEmpty()) " · 重点:${request.focusBodyParts.joinToString("/")}" else ""
        val sceneNote = if (request.scene.isNotBlank()) " · ${request.scene}" else ""
        return "${request.goal.label} · ${request.experienceLevel.label}$sceneNote · 每周 ${request.daysPerWeek} 练 · 单次约 ${request.sessionMinutes} 分钟 · 共 $weeksCount 周$injuryNote$focusNote（$prefix）"
    }

    private fun formatPercent(rate: Double): String = "${floor(rate * 100 + 0.5).toInt()}%"

    private fun formatRpe(rpe: Double): String = ((floor(rpe * 10 + 0.5).toInt()) / 10.0).toString()

    private fun round4(v: Double): Double = floor(v * 10000 + 0.5) / 10000.0
    private fun round1(v: Double): Double = floor(v * 10 + 0.5) / 10.0

    /** 与 Rust 完全一致的 SplitMix64，保证跨语言确定性抽样。 */
    internal class SplitMix64(private var state: Long) {
        fun nextLong(): Long {
            state += 0x9E3779B97F4A7C15UL.toLong()
            var z = state
            z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
            z = (z xor (z ushr 27)) * 0x94D049BB133111EBUL.toLong()
            return z xor (z ushr 31)
        }

        fun nextInt(bound: Int): Int {
            return ((nextLong() ushr 1) % bound.toLong()).toInt()
        }
    }
}
