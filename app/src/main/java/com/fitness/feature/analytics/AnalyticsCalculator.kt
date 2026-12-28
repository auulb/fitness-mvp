package com.fitness.feature.analytics

import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.stats.BodyweightVolumeCalculator
import com.fitness.core.database.stats.VolumeResult
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * 纯 JVM 统计看板与离线月报/年报计算器（零 Android/Room/图表依赖）。
 * - 自动过滤草稿会话 (`isDraft`) 与休息日 (`sessionType == "REST"`)；
 * - 复用 [BodyweightVolumeCalculator] 计算严谨容量，绝不编造默认体重；
 * - 所有环比上期指标在上期 ≤ 0 时返回 `null`（避免 NaN/Infinity）。
 */
object AnalyticsCalculator {

    val STANDARD_BODY_PARTS: List<String> = listOf("胸", "背", "肩", "腿臀", "手臂", "核心")

    const val PRIMARY_LOAD_WEIGHT: Double = 1.0
    const val SECONDARY_LOAD_WEIGHT: Double = 0.5

    private val shortDateFormatter = DateTimeFormatter.ofPattern("M/d")

    private val secondaryMuscleMap: Map<String, String> = mapOf(
        // 胸
        "胸" to "胸", "上胸" to "胸", "胸大肌" to "胸", "胸大肌上束" to "胸",
        // 背
        "背" to "背", "斜方肌" to "背", "竖脊肌" to "背", "背阔肌" to "背", "菱形肌" to "背", "肩背肌群" to "背",
        // 肩
        "肩" to "肩", "三角肌上束" to "肩", "三角肌前束" to "肩", "三角肌后束" to "肩", "肩部" to "肩", "肩部稳定肌" to "肩",
        // 腿臀
        "腿臀" to "腿臀", "内收肌" to "腿臀", "股内侧肌" to "腿臀", "股四头肌" to "腿臀", "股直肌" to "腿臀",
        "腘绳肌" to "腿臀", "臀中肌" to "腿臀", "臀大肌" to "腿臀", "髂腰肌" to "腿臀", "髋屈肌" to "腿臀",
        // 手臂
        "手臂" to "手臂", "前臂肌群" to "手臂", "肱三头肌" to "手臂", "肱二头肌" to "手臂", "肱桡肌" to "手臂", "肱肌" to "手臂",
        // 核心
        "核心" to "核心", "下腹" to "核心", "腰方肌" to "核心", "腹内外斜肌" to "核心", "腹斜肌" to "核心",
        "腹横肌" to "核心", "腹直肌" to "核心",
    )

    fun mapSecondaryMuscleToBodyPart(raw: String): String? {
        val trimmed = raw.trim()
        secondaryMuscleMap[trimmed]?.let { return it }
        return when {
            trimmed.contains("胸") -> "胸"
            trimmed.contains("背") || trimmed.contains("斜方") || trimmed.contains("竖脊") || trimmed.contains("菱形") -> "背"
            trimmed.contains("三角肌") || trimmed.contains("肩") -> "肩"
            trimmed.contains("腿") || trimmed.contains("臀") || trimmed.contains("股") || trimmed.contains("腘") || trimmed.contains("髋") || trimmed.contains("内收") -> "腿臀"
            trimmed.contains("肱") || trimmed.contains("臂") || trimmed.contains("二头") || trimmed.contains("三头") -> "手臂"
            trimmed.contains("腹") || trimmed.contains("核心") || trimmed.contains("腰方") -> "核心"
            else -> null
        }
    }

    fun isCardioSession(session: WorkoutSessionEntity): Boolean =
        session.sessionType.equals("CARDIO", ignoreCase = true)

    fun isRestSession(session: WorkoutSessionEntity): Boolean =
        session.sessionType.equals("REST", ignoreCase = true)

    fun startOfWeek(date: LocalDate, weekStartDay: WeekStartDay): LocalDate {
        val firstDay = if (weekStartDay == WeekStartDay.SUNDAY) DayOfWeek.SUNDAY else DayOfWeek.MONDAY
        return date.with(TemporalAdjusters.previousOrSame(firstDay))
    }

    /** 计算当前周期与紧邻的上一对照周期（支持跨年）。 */
    fun resolveRanges(
        granularity: AnalyticsGranularity,
        anchorDate: LocalDate,
        weekStartDay: WeekStartDay,
        customRange: DateRange?,
    ): Pair<DateRange, DateRange> {
        return when (granularity) {
            AnalyticsGranularity.WEEK -> {
                val start = startOfWeek(anchorDate, weekStartDay)
                val end = start.plusDays(6)
                DateRange(start, end) to DateRange(start.minusDays(7), start.minusDays(1))
            }
            AnalyticsGranularity.MONTH -> {
                val ym = YearMonth.from(anchorDate)
                val prevYm = ym.minusMonths(1)
                DateRange(ym.atDay(1), ym.atEndOfMonth()) to DateRange(prevYm.atDay(1), prevYm.atEndOfMonth())
            }
            AnalyticsGranularity.YEAR -> {
                val year = anchorDate.year
                DateRange(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)) to
                    DateRange(LocalDate.of(year - 1, 1, 1), LocalDate.of(year - 1, 12, 31))
            }
            AnalyticsGranularity.CUSTOM -> {
                val fallback = DateRange(anchorDate.minusDays(29), anchorDate)
                val normalized = if (customRange != null) {
                    if (customRange.start.isAfter(customRange.end)) {
                        DateRange(customRange.end, customRange.start)
                    } else {
                        customRange
                    }
                } else {
                    fallback
                }
                val days = normalized.dayCount
                val prevEnd = normalized.start.minusDays(1)
                val prevStart = prevEnd.minusDays(days - 1)
                normalized to DateRange(prevStart, prevEnd)
            }
        }
    }

    /** 环比上期变化率，严格防止除零。 */
    fun computePeriodDelta(current: Double, previous: Double): PeriodDelta {
        val percent = if (previous > 0.0 && current.isFinite() && previous.isFinite()) {
            (current - previous) / previous
        } else {
            null
        }
        return PeriodDelta(current = current, previous = previous, percentChange = percent)
    }

    /** 尾随滑动均值线。 */
    fun computeMovingAverage(values: List<Double>, windowSize: Int = 3): List<Double> {
        if (values.isEmpty()) return emptyList()
        val safeWindow = windowSize.coerceAtLeast(1)
        return values.indices.map { idx ->
            val from = (idx - safeWindow + 1).coerceAtLeast(0)
            var sum = 0.0
            for (i in from..idx) sum += values[i]
            sum / (idx - from + 1)
        }
    }

    fun computeDashboard(
        sessions: List<WorkoutSessionEntity>,
        workoutExercises: List<WorkoutExerciseEntity>,
        sets: List<WorkoutSetEntity>,
        exercisesById: Map<Int, ExerciseEntity>,
        prSnapshots: List<ExercisePrSnapshotEntity>,
        bodyweightHistory: List<BodyMetricEntity>,
        granularity: AnalyticsGranularity,
        anchorDate: LocalDate,
        weekStartDay: WeekStartDay,
        customRange: DateRange?,
        includeCardio: Boolean,
        selectedVolumeMuscle: String?,
        zoneId: ZoneId,
        pastWeeksCount: Int = 8,
    ): AnalyticsDashboardData {
        val (currentRange, prevRange) = resolveRanges(granularity, anchorDate, weekStartDay, customRange)
        val completedSessions = sessions.filter { !it.isDraft && !isRestSession(it) }
        val filteredSessions = if (includeCardio) completedSessions else completedSessions.filter { !isCardioSession(it) }

        val weBySession = workoutExercises.groupBy { it.sessionId }
        val setsByWe = sets.groupBy { it.workoutExerciseId }
        val sortedBw = bodyweightHistory
            .filter { BodyweightVolumeCalculator.isValidBodyweight(it.weightKg) }
            .sortedBy { it.recordedAtEpochMs }

        val sessionMetrics = filteredSessions.map { s ->
            val epochMs = s.finishedAtEpochMs ?: s.startedAtEpochMs
            val date = Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
            val bwKg = sortedBw.lastOrNull { it.recordedAtEpochMs <= epochMs }?.weightKg
            val wes = weBySession[s.id].orEmpty()
            var totalVol = 0.0
            var workingSets = 0
            var hasUnavailable = false
            val muscleVolume = mutableMapOf<String, Double>()
            val muscleWorkingSets = mutableMapOf<String, Double>()
            val musclePrimaryLoad = mutableMapOf<String, Double>()
            val muscleSecondaryLoad = mutableMapOf<String, Double>()

            for (we in wes) {
                val ex = exercisesById[we.exerciseId]
                val primaryPart = ex?.bodyPart?.takeIf { it in STANDARD_BODY_PARTS }
                val secondaryParts = ex?.let { entity ->
                    runCatching { entity.secondaryMuscles }.getOrDefault(emptyList())
                        .mapNotNull { mapSecondaryMuscleToBodyPart(it) }
                        .distinct()
                        .filter { it != primaryPart }
                }.orEmpty()

                val type = MeasurementType.fromNameOrDefault(we.measurementType)
                for (set in setsByWe[we.id].orEmpty()) {
                    val eval = BodyweightVolumeCalculator.evaluate(type, set, bwKg)
                    val countsAsWorking = when (eval) {
                        is VolumeResult.Computed -> {
                            totalVol += eval.volumeKg
                            if (primaryPart != null) {
                                muscleVolume[primaryPart] = (muscleVolume[primaryPart] ?: 0.0) + eval.volumeKg
                            }
                            true
                        }
                        is VolumeResult.NeedsBodyweight -> {
                            hasUnavailable = true
                            true
                        }
                        VolumeResult.NotApplicable -> false
                    }
                    if (countsAsWorking) {
                        workingSets++
                        if (primaryPart != null) {
                            muscleWorkingSets[primaryPart] = (muscleWorkingSets[primaryPart] ?: 0.0) + 1.0
                            musclePrimaryLoad[primaryPart] = (musclePrimaryLoad[primaryPart] ?: 0.0) + PRIMARY_LOAD_WEIGHT
                        }
                        for (secPart in secondaryParts) {
                            muscleSecondaryLoad[secPart] = (muscleSecondaryLoad[secPart] ?: 0.0) + SECONDARY_LOAD_WEIGHT
                        }
                    }
                }
            }

            ComputedSessionMetrics(
                session = s,
                date = date,
                durationMinutes = s.durationSec / 60.0,
                totalVolumeKg = totalVol,
                workingSets = workingSets,
                hasUnavailableVolume = hasUnavailable,
                muscleVolume = muscleVolume,
                muscleWorkingSets = muscleWorkingSets,
                musclePrimaryLoad = musclePrimaryLoad,
                muscleSecondaryLoad = muscleSecondaryLoad,
            )
        }

        val currentItems = sessionMetrics.filter { currentRange.contains(it.date) }
        val prevItems = sessionMetrics.filter { prevRange.contains(it.date) }

        val muscleLoads = aggregateMuscleLoads(currentItems)

        val currentDuration = currentItems.sumOf { it.durationMinutes }
        val prevDuration = prevItems.sumOf { it.durationMinutes }
        val currentVolForSelected = currentItems.sumOf { it.volumeFor(selectedVolumeMuscle) }
        val prevVolForSelected = prevItems.sumOf { it.volumeFor(selectedVolumeMuscle) }

        val bucketSpecs = buildBucketSpecs(granularity, currentRange, weekStartDay)
        val durationValues = bucketSpecs.map { spec ->
            currentItems.filter { spec.range.contains(it.date) }.sumOf { it.durationMinutes }
        }
        val durationAvg = computeMovingAverage(durationValues, windowSize = 3)
        val durationBuckets = bucketSpecs.mapIndexed { idx, spec ->
            TrendBucket(
                label = spec.label,
                x = idx.toDouble(),
                value = durationValues[idx],
                movingAverage = durationAvg[idx],
            )
        }

        val volumeValues = bucketSpecs.map { spec ->
            currentItems.filter { spec.range.contains(it.date) }.sumOf { it.volumeFor(selectedVolumeMuscle) }
        }
        val volumeAvg = computeMovingAverage(volumeValues, windowSize = 3)
        val volumeBuckets = bucketSpecs.mapIndexed { idx, spec ->
            TrendBucket(
                label = spec.label,
                x = idx.toDouble(),
                value = volumeValues[idx],
                movingAverage = volumeAvg[idx],
            )
        }

        val weeklyFrequency = computeWeeklyFrequency(
            items = sessionMetrics,
            endDate = currentRange.end,
            weekStartDay = weekStartDay,
            weeksCount = pastWeeksCount,
        )

        val prMilestones = buildPrMilestones(prSnapshots, exercisesById)

        return AnalyticsDashboardData(
            range = currentRange,
            previousRange = prevRange,
            granularity = granularity,
            includeCardio = includeCardio,
            sessionCount = currentItems.size,
            trainingDays = currentItems.map { it.date }.toSet().size,
            totalVolumeKg = currentItems.sumOf { it.totalVolumeKg },
            totalDurationMinutes = currentDuration,
            totalWorkingSets = currentItems.sumOf { it.workingSets },
            hasUnavailableVolume = currentItems.any { it.hasUnavailableVolume },
            weeklyFrequency = weeklyFrequency,
            durationBuckets = durationBuckets,
            durationDelta = computePeriodDelta(currentDuration, prevDuration),
            volumeBuckets = volumeBuckets,
            volumeDelta = computePeriodDelta(currentVolForSelected, prevVolForSelected),
            selectedVolumeMuscle = selectedVolumeMuscle,
            muscleLoads = muscleLoads,
            prMilestones = prMilestones,
        )
    }

    fun computePeriodReport(
        type: ReportPeriodType,
        yearMonth: YearMonth,
        sessions: List<WorkoutSessionEntity>,
        workoutExercises: List<WorkoutExerciseEntity>,
        sets: List<WorkoutSetEntity>,
        exercisesById: Map<Int, ExerciseEntity>,
        prSnapshots: List<ExercisePrSnapshotEntity>,
        bodyweightHistory: List<BodyMetricEntity>,
        weekStartDay: WeekStartDay,
        zoneId: ZoneId,
        topPrLimit: Int = 8,
    ): PeriodReportData {
        val (range, label) = when (type) {
            ReportPeriodType.MONTH -> {
                DateRange(yearMonth.atDay(1), yearMonth.atEndOfMonth()) to "${yearMonth.year}年${yearMonth.monthValue}月 月报"
            }
            ReportPeriodType.YEAR -> {
                val y = yearMonth.year
                DateRange(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31)) to "${y}年 年报"
            }
        }

        val dashboard = computeDashboard(
            sessions = sessions,
            workoutExercises = workoutExercises,
            sets = sets,
            exercisesById = exercisesById,
            prSnapshots = prSnapshots,
            bodyweightHistory = bodyweightHistory,
            granularity = if (type == ReportPeriodType.MONTH) AnalyticsGranularity.MONTH else AnalyticsGranularity.YEAR,
            anchorDate = range.start,
            weekStartDay = weekStartDay,
            customRange = null,
            includeCardio = true,
            selectedVolumeMuscle = null,
            zoneId = zoneId,
            pastWeeksCount = if (type == ReportPeriodType.MONTH) 4 else 12,
        )

        val cardioCount = sessions.count { s ->
            !s.isDraft && isCardioSession(s) &&
                range.contains(Instant.ofEpochMilli(s.finishedAtEpochMs ?: s.startedAtEpochMs).atZone(zoneId).toLocalDate())
        }

        val periodPrs = prSnapshots.mapNotNull { snap ->
            val bestDateMs = maxOf(snap.maxWeightDateEpochMs, snap.maxVolumeDateEpochMs, snap.bestE1rmDateEpochMs)
            if (bestDateMs <= 0L) return@mapNotNull null
            val prDate = Instant.ofEpochMilli(bestDateMs).atZone(zoneId).toLocalDate()
            if (!range.contains(prDate)) return@mapNotNull null
            val ex = exercisesById[snap.exerciseId] ?: exercisesById.values.firstOrNull { it.uuid == snap.exerciseUuid }
            PrMilestoneItem(
                exerciseUuid = snap.exerciseUuid,
                exerciseName = ex?.nameZh ?: snap.exerciseUuid,
                bodyPart = ex?.bodyPart ?: "",
                maxWeightKg = snap.maxWeightKg,
                maxVolumeKg = snap.maxVolumeKg,
                bestE1rmKg = snap.bestE1rmKg,
                dateEpochMs = bestDateMs,
            )
        }.sortedWith(
            compareByDescending<PrMilestoneItem> { it.bestE1rmKg }
                .thenByDescending { it.maxWeightKg }
                .thenByDescending { it.maxVolumeKg },
        ).take(topPrLimit)

        val topMuscles = dashboard.muscleLoads
            .filter { it.totalLoad > 0.0 || it.volumeKg > 0.0 }
            .sortedByDescending { it.totalLoad }

        return PeriodReportData(
            type = type,
            label = label,
            range = range,
            sessionCount = dashboard.sessionCount,
            cardioCount = cardioCount,
            trainingDays = dashboard.trainingDays,
            totalVolumeKg = dashboard.totalVolumeKg,
            totalDurationMinutes = dashboard.totalDurationMinutes,
            totalWorkingSets = dashboard.totalWorkingSets,
            hasUnavailableVolume = dashboard.hasUnavailableVolume,
            topMuscles = topMuscles,
            topPrMilestones = periodPrs,
            weeklyFrequency = dashboard.weeklyFrequency,
        )
    }

    private fun aggregateMuscleLoads(items: List<ComputedSessionMetrics>): List<MuscleLoadItem> {
        return STANDARD_BODY_PARTS.map { part ->
            MuscleLoadItem(
                bodyPart = part,
                primaryLoad = items.sumOf { it.musclePrimaryLoad[part] ?: 0.0 },
                secondaryLoad = items.sumOf { it.muscleSecondaryLoad[part] ?: 0.0 },
                workingSets = items.sumOf { it.muscleWorkingSets[part] ?: 0.0 },
                volumeKg = items.sumOf { it.muscleVolume[part] ?: 0.0 },
            )
        }
    }

    private fun buildPrMilestones(
        snapshots: List<ExercisePrSnapshotEntity>,
        exercisesById: Map<Int, ExerciseEntity>,
    ): List<PrMilestoneItem> {
        val byUuid = exercisesById.values.associateBy { it.uuid }
        return snapshots
            .filter { it.maxWeightKg > 0.0 || it.maxVolumeKg > 0.0 || it.bestE1rmKg > 0.0 }
            .map { snap ->
                val ex = exercisesById[snap.exerciseId] ?: byUuid[snap.exerciseUuid]
                val latestDate = maxOf(snap.bestE1rmDateEpochMs, snap.maxWeightDateEpochMs, snap.maxVolumeDateEpochMs)
                PrMilestoneItem(
                    exerciseUuid = snap.exerciseUuid,
                    exerciseName = ex?.nameZh ?: snap.exerciseUuid,
                    bodyPart = ex?.bodyPart ?: "",
                    maxWeightKg = snap.maxWeightKg,
                    maxVolumeKg = snap.maxVolumeKg,
                    bestE1rmKg = snap.bestE1rmKg,
                    dateEpochMs = latestDate,
                )
            }
            .sortedWith(
                compareByDescending<PrMilestoneItem> { it.bestE1rmKg }
                    .thenByDescending { it.maxWeightKg }
                    .thenByDescending { it.maxVolumeKg },
            )
    }

    private fun computeWeeklyFrequency(
        items: List<ComputedSessionMetrics>,
        endDate: LocalDate,
        weekStartDay: WeekStartDay,
        weeksCount: Int,
    ): List<WeeklyFrequencyPoint> {
        val safeWeeks = weeksCount.coerceAtLeast(1)
        val lastWeekStart = startOfWeek(endDate, weekStartDay)
        return (0 until safeWeeks).map { idx ->
            val offsetWeeks = (safeWeeks - 1 - idx).toLong()
            val wStart = lastWeekStart.minusWeeks(offsetWeeks)
            val wEnd = wStart.plusDays(6)
            val range = DateRange(wStart, wEnd)
            val count = items.count { range.contains(it.date) }
            WeeklyFrequencyPoint(
                label = wStart.format(shortDateFormatter),
                sessions = count,
                x = idx.toDouble(),
            )
        }
    }

    private fun buildBucketSpecs(
        granularity: AnalyticsGranularity,
        range: DateRange,
        weekStartDay: WeekStartDay,
    ): List<BucketSpec> {
        val totalDays = range.dayCount
        return when {
            granularity == AnalyticsGranularity.WEEK || totalDays <= 14L -> {
                var d = range.start
                val list = mutableListOf<BucketSpec>()
                while (!d.isAfter(range.end)) {
                    list.add(BucketSpec(label = d.format(shortDateFormatter), range = DateRange(d, d)))
                    d = d.plusDays(1)
                }
                list
            }
            granularity == AnalyticsGranularity.YEAR || totalDays > 90L -> {
                var ym = YearMonth.from(range.start)
                val endYm = YearMonth.from(range.end)
                val list = mutableListOf<BucketSpec>()
                while (!ym.isAfter(endYm)) {
                    val bStart = maxOf(ym.atDay(1), range.start)
                    val bEnd = minOf(ym.atEndOfMonth(), range.end)
                    list.add(BucketSpec(label = "${ym.monthValue}月", range = DateRange(bStart, bEnd)))
                    ym = ym.plusMonths(1)
                }
                list
            }
            else -> {
                // 月视图或 15..90 天自定义区间按周分桶
                val list = mutableListOf<BucketSpec>()
                var cursor = range.start
                while (!cursor.isAfter(range.end)) {
                    val naturalWeekEnd = startOfWeek(cursor, weekStartDay).plusDays(6)
                    val bEnd = minOf(naturalWeekEnd, range.end)
                    list.add(BucketSpec(label = cursor.format(shortDateFormatter), range = DateRange(cursor, bEnd)))
                    cursor = bEnd.plusDays(1)
                }
                list
            }
        }
    }

    private data class BucketSpec(
        val label: String,
        val range: DateRange,
    )

    private data class ComputedSessionMetrics(
        val session: WorkoutSessionEntity,
        val date: LocalDate,
        val durationMinutes: Double,
        val totalVolumeKg: Double,
        val workingSets: Int,
        val hasUnavailableVolume: Boolean,
        val muscleVolume: Map<String, Double>,
        val muscleWorkingSets: Map<String, Double>,
        val musclePrimaryLoad: Map<String, Double>,
        val muscleSecondaryLoad: Map<String, Double>,
    ) {
        fun volumeFor(muscle: String?): Double =
            if (muscle == null) totalVolumeKg else (muscleVolume[muscle] ?: 0.0)
    }
}
