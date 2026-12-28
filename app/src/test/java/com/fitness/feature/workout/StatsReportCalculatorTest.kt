package com.fitness.feature.workout

import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.feature.workout.ui.stats.DepthReportStatus
import com.fitness.feature.workout.ui.stats.StatsReportCalculator
import com.fitness.feature.workout.ui.stats.StatsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatsReportCalculatorTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val today: LocalDate = LocalDate.of(2024, 1, 28)
    private val nowMs: Long = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun daysAgoMs(days: Long): Long =
        today.minusDays(days).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun record(daysAgo: Long, volumeKg: Double = 100.0, sets: Int = 10, bodyParts: String = "胸"): WorkoutRecordEntity =
        WorkoutRecordEntity(
            id = daysAgo,
            clientUuid = "uuid-$daysAgo-$volumeKg",
            planSlug = "p1",
            durationSeconds = 1800,
            completedSets = sets,
            volumeKg = volumeKg,
            finishedAtEpochMs = daysAgoMs(daysAgo),
            bodyParts = bodyParts,
        )

    @Test
    fun `8天前记录Free可见0条而Pro可见1条且完整历史倒序`() {
        val records = listOf(record(daysAgo = 8), record(daysAgo = 1), record(daysAgo = 0))
        val freeVisible = StatsReportCalculator.visibleHistory(records, Tier.FREE, nowMs, zone)
        val proVisible = StatsReportCalculator.visibleHistory(records, Tier.PRO, nowMs, zone)

        assertEquals(0, freeVisible.count { it.finishedAtEpochMs == daysAgoMs(8) })
        assertEquals(2, freeVisible.size)
        assertEquals(3, proVisible.size)
        assertEquals(1, proVisible.count { it.finishedAtEpochMs == daysAgoMs(8) })
        assertTrue(proVisible[0].finishedAtEpochMs >= proVisible[1].finishedAtEpochMs)

        val onlyEightDaysAgo = listOf(record(daysAgo = 8))
        assertEquals(0, StatsReportCalculator.visibleHistory(onlyEightDaysAgo, Tier.FREE, nowMs, zone).size)
        assertEquals(1, StatsReportCalculator.visibleHistory(onlyEightDaysAgo, Tier.PRO, nowMs, zone).size)
    }

    @Test
    fun `部位占比与均衡度公式精确匹配手算字面量`() {
        // [10, 20, 30] 总 60，肩/手臂/核心无数据按 0 计入固定 6 部位
        val dist = StatsReportCalculator.bodyPartBalance(
            mapOf("胸" to 10.0, "背" to 20.0, "腿臀" to 30.0),
        )
        assertEquals(1.0 / 6.0, dist.shares["胸"]!!, 1e-9)
        assertEquals(1.0 / 3.0, dist.shares["背"]!!, 1e-9)
        assertEquals(0.5, dist.shares["腿臀"]!!, 1e-9)
        assertEquals(0.0, dist.shares["肩"]!!, 0.0)
        assertEquals(0.0, dist.shares["手臂"]!!, 0.0)
        assertEquals(0.0, dist.shares["核心"]!!, 0.0)
        // 该组 cv = (2/√3) ≈ 1.1547 > 1，评分封顶偏离后 min(1, cv)=1 -> 0.0
        assertEquals(0.0, dist.balanceScore, 1e-6)

        // [3,3,3,1,1,1] 占比 [1/4×3, 1/12×3]，总体 std=1/12，均值=1/6 -> cv=0.5，评分=(1-0.5)*100=50
        val mid = StatsReportCalculator.bodyPartBalance(
            mapOf("胸" to 3.0, "背" to 3.0, "肩" to 3.0, "腿臀" to 1.0, "手臂" to 1.0, "核心" to 1.0),
        )
        assertEquals(0.5, mid.cv!!, 1e-9)
        assertEquals(50.0, mid.balanceScore, 1e-9)

        // 完全均衡 -> cv=0，评分 100
        val even = StatsReportCalculator.bodyPartBalance(STANDARD_SIX_MAP)
        assertEquals(0.0, even.cv!!, 1e-9)
        assertEquals(100.0, even.balanceScore, 1e-9)
    }

    private val STANDARD_SIX_MAP = mapOf("胸" to 10.0, "背" to 10.0, "肩" to 10.0, "腿臀" to 10.0, "手臂" to 10.0, "核心" to 10.0)

    @Test
    fun `近4周容量趋势环比精确且上周为0时增长率为null不抛异常`() {
        val records = listOf(
            record(daysAgo = 24, volumeKg = 100.0), // 第1周窗口 [today-27..today-21]
            record(daysAgo = 17, volumeKg = 200.0), // 第2周窗口 [today-20..today-14]
            // 第3周窗口 [today-13..today-7] 无记录 = 0
            record(daysAgo = 2, volumeKg = 300.0),  // 第4周窗口 [today-6..today]
            record(daysAgo = 30, volumeKg = 9999.0), // 28 天窗口外，应被排除
        )
        val trend = StatsReportCalculator.weeklyVolumeTrend(records, nowMs, zone, weeks = 4)
        assertEquals(listOf(100.0, 200.0, 0.0, 300.0), trend.weekVolumesKg)
        assertEquals(4, trend.growthRates.size)
        assertNull(trend.growthRates[0])
        assertEquals(1.0, trend.growthRates[1]!!, 1e-9)
        assertEquals(-1.0, trend.growthRates[2]!!, 1e-9)
        assertNull(trend.growthRates[3])
    }

    @Test
    fun `计划达成率按近28天去重训练日除每周目标乘4且分母0返回0`() {
        val records = listOf(
            record(daysAgo = 0), record(daysAgo = 0, volumeKg = 50.0), // 同一天两练只算 1 个训练日
            record(daysAgo = 1),
            record(daysAgo = 5),
            record(daysAgo = 10),
            record(daysAgo = 20),
            record(daysAgo = 30), // 窗口外不计
        )
        // 分子 = 5 个去重训练日，分母 = 4 次/周 × 4 周 = 16 -> 5/16 = 0.3125
        assertEquals(0.3125, StatsReportCalculator.planAdherenceRate(records, 4, nowMs, zone), 1e-9)
        assertEquals(0.0, StatsReportCalculator.planAdherenceRate(records, 0, nowMs, zone), 0.0)
    }

    @Test
    fun `深度报告仅MAX计算其余档位包括到期回落均锁定`() {
        val records = listOf(record(daysAgo = 1, bodyParts = "胸,背"))
        assertNull(StatsReportCalculator.depthReport(records, Tier.FREE, 3, nowMs, zone))
        assertNull(StatsReportCalculator.depthReport(records, Tier.PRO, 3, nowMs, zone))
        val maxReport = StatsReportCalculator.depthReport(records, Tier.MAX, 3, nowMs, zone)
        assertNotNull(maxReport)
    }

    @Test
    fun `StatsViewModel中Max过期后深度报告状态为locked且月度图表面向Pro解锁`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.workoutRecordDao().insert(record(daysAgo = 1))
            db.workoutRecordDao().insert(record(daysAgo = 8, volumeKg = 200.0))
            val entitlement = PreviewEntitlementProvider()
            val vm = StatsViewModel(
                savedStateHandle = SavedStateHandle(),
                workoutRecordDao = db.workoutRecordDao(),
                planDao = db.planDao(),
                entitlementProvider = entitlement,
                clock = Clock.fixed(java.time.Instant.ofEpochMilli(nowMs), zone),
            )
            val freeState = vm.uiState.first { !it.isLoading }
            assertEquals(DepthReportStatus.LOCKED, freeState.depthReportStatus)
            assertTrue(freeState.isDepthReportLocked)
            assertNull(freeState.depthReport)
            assertEquals(1, freeState.visibleRecords.size)

            entitlement.setPreviewTier(Tier.PRO)
            val proState = vm.uiState.first { it.tier == Tier.PRO && !it.isLoading }
            assertTrue(proState.isMonthlyLocked.not())
            assertEquals(2, proState.visibleRecords.size)
            assertEquals(DepthReportStatus.LOCKED, proState.depthReportStatus)

            entitlement.setPreviewTier(Tier.MAX)
            val maxState = vm.uiState.first { it.tier == Tier.MAX && !it.isLoading }
            assertEquals(DepthReportStatus.READY, maxState.depthReportStatus)
            assertNotNull(maxState.depthReport)

            // Max 到期回落 Free -> 深度报告重新锁定，基础统计仍保留
            entitlement.setPreviewTier(Tier.FREE)
            val expiredState = vm.uiState.first { it.tier == Tier.FREE && it.depthReportStatus == DepthReportStatus.LOCKED && !it.isLoading }
            assertNull(expiredState.depthReport)
            assertEquals(2, expiredState.stats.totalCount)
        } finally {
            db.close()
            Dispatchers.resetMain()
        }
    }
}
