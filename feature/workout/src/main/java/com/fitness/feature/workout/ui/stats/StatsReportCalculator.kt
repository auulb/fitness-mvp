package com.fitness.feature.workout.ui.stats

import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.database.stats.WorkoutStatsCalculator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.min
import kotlin.math.sqrt

enum class DepthReportStatus { LOCKED, READY }

data class BodyPartBalance(
    /** 各标准部位组数占比（0..1，无数据部位为 0） */
    val shares: Map<String, Double>,
    /** 变异系数 stddev(占比)/mean(占比)；无数据时为 null */
    val cv: Double?,
    /** (1 - min(1, cv)) × 100 */
    val balanceScore: Double,
)

data class WeeklyVolumeTrend(
    /** 从最早一周到本周（长度 weeks）的容量合计 kg */
    val weekVolumesKg: List<Double>,
    val weekDurationsSeconds: List<Int>,
    /** 与 weekVolumesKg 对齐的环比增长率 (本周-上周)/上周；首周或上周为 0 时为 null */
    val growthRates: List<Double?>,
)

data class DepthReportData(
    val balance: BodyPartBalance,
    val volumeTrend: WeeklyVolumeTrend,
    val adherenceRate: Double,
    val targetSessionsPerWeek: Int,
)

/**
 * 统计页进阶报表纯函数口径（规格 3.2 / 4.2，T08 预先确认测试接缝）：
 * 1. 部位均衡度：固定 6 个标准部位 [胸, 背, 肩, 腿臀, 手臂, 核心]，无数据部位按 0 计入；
 *    - 占比 share_i = 部位组数 / 全部计入组数（全部部位占比之和恒为 1，均值 mean = 1/6）；
 *    - cv = 总体标准差(各部位占比) / mean（总体标准差分母取 N=6，不取样本 N-1）；
 *    - 均衡度评分 = (1 - min(1, cv)) × 100；无数据时 cv=null、评分 0.0。
 *    - 记录只存整体 completedSets 与逗号分隔 bodyParts：按动作涉及标准部位数均分该记录组数得到各部位组数。
 * 2. 周容量窗口：以 today（本地自然日）为终点向前切 7 天窗口，最近一周为 [today-6, today]，
 *    依次向前每 7 天一桶（4 周共覆盖 [today-27, today] 28 天）。
 *    环比增长率 = (本周容量 - 上周容量) / 上周容量；上周容量为 0 时返回 null（不除零）。
 * 3. 计划达成率 = 近 28 个自然日 [today-27, today] 内「有打卡的去重训练天数」 / (目标每周频率 × 4)，
 *    上限封顶 100%（1.0）；分母 ≤ 0 时直接返回 0.0（不产生 NaN）。
 */
object StatsReportCalculator {

    val STANDARD_BODY_PARTS: List<String> = listOf("胸", "背", "肩", "腿臀", "手臂", "核心")

    fun visibleHistory(
        records: List<WorkoutRecordEntity>,
        tier: Tier,
        nowEpochMs: Long,
        zoneId: ZoneId,
    ): List<WorkoutRecordEntity> {
        return if (tier == Tier.FREE) {
            WorkoutStatsCalculator.compute(records, nowEpochMs, zoneId).recent7DaysRecords
        } else {
            records.sortedWith(compareByDescending<WorkoutRecordEntity> { it.finishedAtEpochMs }.thenByDescending { it.id })
        }
    }

    fun setsByBodyPartFromRecords(records: List<WorkoutRecordEntity>): Map<String, Double> {
        val result = STANDARD_BODY_PARTS.associateWith { 0.0 }.toMutableMap()
        for (record in records) {
            val parts = record.bodyParts
                .split(',', '，')
                .map { it.trim() }
                .filter { it in STANDARD_BODY_PARTS }
                .distinct()
            if (parts.isEmpty()) continue
            val shareSets = record.completedSets.toDouble() / parts.size
            for (part in parts) result[part] = result.getValue(part) + shareSets
        }
        return result
    }

    /** Pro 月度周训练时长（分钟）：与近 4 周窗口一致的时长合计换算分钟。 */
    fun weeklyDurationMinutes(
        records: List<WorkoutRecordEntity>,
        nowEpochMs: Long,
        zoneId: ZoneId,
        weeks: Int = 4,
    ): List<Double> = weeklyVolumeTrend(records, nowEpochMs, zoneId, weeks).weekDurationsSeconds.map { it / 60.0 }

    /** 部位训练涉及频次：每条记录涉及的各标准部位计 1 次（诚实标注「部位训练分布/频次」，不按整次组数均摊）。 */
    fun bodyPartFrequencyFromRecords(records: List<WorkoutRecordEntity>): Map<String, Double> {
        val result = STANDARD_BODY_PARTS.associateWith { 0.0 }.toMutableMap()
        for (record in records) {
            val parts = record.bodyParts
                .split(',', '，')
                .map { it.trim() }
                .filter { it in STANDARD_BODY_PARTS }
                .distinct()
            for (part in parts) result[part] = result.getValue(part) + 1.0
        }
        return result
    }

    fun bodyPartBalance(setsByBodyPart: Map<String, Double>): BodyPartBalance {
        val partSets = STANDARD_BODY_PARTS.associateWith { (setsByBodyPart[it] ?: 0.0).coerceAtLeast(0.0) }
        val total = partSets.values.sum()
        if (total <= 0.0) {
            return BodyPartBalance(STANDARD_BODY_PARTS.associateWith { 0.0 }, null, 0.0)
        }
        val shares = partSets.mapValues { (_, v) -> v / total }
        val mean = shares.values.sum() / STANDARD_BODY_PARTS.size
        val variance = shares.values.sumOf { (it - mean) * (it - mean) } / STANDARD_BODY_PARTS.size
        val stddev = sqrt(variance)
        val cv = if (mean > 0.0) stddev / mean else null
        val score = cv?.let { (1.0 - min(1.0, it)) * 100.0 } ?: 0.0
        return BodyPartBalance(shares = shares, cv = cv, balanceScore = score)
    }

    fun weeklyVolumeTrend(
        records: List<WorkoutRecordEntity>,
        nowEpochMs: Long,
        zoneId: ZoneId,
        weeks: Int = 4,
    ): WeeklyVolumeTrend {
        val today: LocalDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val byDate = records.groupBy { Instant.ofEpochMilli(it.finishedAtEpochMs).atZone(zoneId).toLocalDate() }
        val volumes = mutableListOf<Double>()
        val durations = mutableListOf<Int>()
        for (w in 0 until weeks) {
            val endExclusive = today.plusDays(1).minusDays(7L * (weeks - 1 - w))
            val startInclusive = endExclusive.minusDays(7)
            var vol = 0.0
            var dur = 0
            var cursor = startInclusive
            while (cursor.isBefore(endExclusive)) {
                val dayRecords = byDate[cursor].orEmpty()
                vol += dayRecords.sumOf { it.volumeKg }
                dur += dayRecords.sumOf { it.durationSeconds }
                cursor = cursor.plusDays(1)
            }
            volumes.add(vol)
            durations.add(dur)
        }
        val growthRates = volumes.mapIndexed { index, current ->
            if (index == 0) {
                null
            } else {
                val prev = volumes[index - 1]
                if (prev > 0.0) (current - prev) / prev else null
            }
        }
        return WeeklyVolumeTrend(volumes, durations, growthRates)
    }

    fun planAdherenceRate(
        records: List<WorkoutRecordEntity>,
        targetSessionsPerWeek: Int,
        nowEpochMs: Long,
        zoneId: ZoneId,
    ): Double {
        val denominator = targetSessionsPerWeek.toDouble() * 4.0
        if (denominator <= 0.0) return 0.0
        val today: LocalDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val windowStart = today.minusDays(27)
        val distinctDays = records.asSequence()
            .map { Instant.ofEpochMilli(it.finishedAtEpochMs).atZone(zoneId).toLocalDate() }
            .filter { !it.isBefore(windowStart) && !it.isAfter(today) }
            .toSet()
            .size
        return (distinctDays.toDouble() / denominator).coerceIn(0.0, 1.0)
    }

    fun depthReport(
        records: List<WorkoutRecordEntity>,
        tier: Tier,
        targetSessionsPerWeek: Int,
        nowEpochMs: Long,
        zoneId: ZoneId,
    ): DepthReportData? {
        if (tier != Tier.MAX) return null
        return DepthReportData(
            balance = bodyPartBalance(setsByBodyPartFromRecords(records)),
            volumeTrend = weeklyVolumeTrend(records, nowEpochMs, zoneId, weeks = 4),
            adherenceRate = planAdherenceRate(records, targetSessionsPerWeek, nowEpochMs, zoneId),
            targetSessionsPerWeek = targetSessionsPerWeek,
        )
    }
}
