package com.fitness.feature.workout

import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.feature.workout.ui.stats.StatsTab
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatsViewModelTest {

    private lateinit var db: FitnessDatabase

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            FitnessDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `Pro 展示周训练时长与部位频次分布但深度报告锁定 Max 开放深度报告`() = runTest {
        val zone = ZoneId.of("Asia/Shanghai")
        val nowMs = java.time.LocalDate.of(2024, 1, 28).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val dao = db.workoutRecordDao()
        dao.insert(WorkoutRecordEntity(clientUuid = "a", planSlug = "p", durationSeconds = 1800, completedSets = 10, volumeKg = 500.0, finishedAtEpochMs = nowMs - 86_400_000L, bodyParts = "胸,背"))
        dao.insert(WorkoutRecordEntity(clientUuid = "b", planSlug = "p", durationSeconds = 1200, completedSets = 8, volumeKg = 300.0, finishedAtEpochMs = nowMs - 2 * 86_400_000L, bodyParts = "胸"))

        val provider = PreviewEntitlementProvider()
        provider.setPreviewTier(Tier.PRO)
        val proVm = StatsViewModel(
            savedStateHandle = SavedStateHandle(),
            workoutRecordDao = dao,
            planDao = db.planDao(),
            entitlementProvider = provider,
            clock = Clock.fixed(Instant.ofEpochMilli(nowMs), zone),
        )
        val proState = proVm.uiState.first { !it.isLoading && !it.isMonthlyLocked }
        assertFalse(proState.isMonthlyLocked)
        assertEquals(50.0, proState.monthlyWeekDurationsMinutes.sum(), 1e-6)
        assertEquals(2, proState.stats.currentMonthCount)
        assertEquals(2.0 / 3.0, proState.monthlyBodyPartShares["胸"]!!, 1e-6)
        assertEquals(1.0 / 3.0, proState.monthlyBodyPartShares["背"]!!, 1e-6)
        assertTrue(proState.isDepthReportLocked)
        assertEquals(null, proState.depthReport)

        provider.setPreviewTier(Tier.MAX)
        val maxState = proVm.uiState.first { it.tier == Tier.MAX && !it.isDepthReportLocked }
        assertFalse(maxState.isDepthReportLocked)
        assertTrue(maxState.depthReport != null)
    }

    @Test
    fun `未登录Free档位本地统计累计与近7天且月度卡锁定 指定recordId进入打卡完成Tab`() = runTest {
        val zone = ZoneId.of("Asia/Shanghai")
        val nowMs = 1_700_000_000_000L
        db.workoutRecordDao().insert(
            WorkoutRecordEntity(
                clientUuid = "local-1",
                planSlug = "beginner-fat-loss",
                durationSeconds = 900,
                completedSets = 15,
                volumeKg = 450.0,
                finishedAtEpochMs = nowMs,
                bodyParts = "腿臀,核心",
            ),
        )
        val vm = StatsViewModel(
            savedStateHandle = SavedStateHandle(mapOf("recordId" to 1L)),
            workoutRecordDao = db.workoutRecordDao(),
            planDao = db.planDao(),
            entitlementProvider = PreviewEntitlementProvider(),
            clock = Clock.fixed(Instant.ofEpochMilli(nowMs + 60_000L), zone),
        )

        val state = vm.uiState.first { !it.isLoading }
        assertTrue(state.isMonthlyLocked)
        assertEquals(1, state.stats.totalCount)
        assertEquals(1, state.stats.recent7DaysCount)
        assertEquals(StatsTab.COMPLETION, state.selectedTab)
        assertEquals("local-1", state.completionRecord?.clientUuid)
        assertEquals("beginner-fat-loss", state.completionRecord?.planSlug)

        val provider = PreviewEntitlementProvider()
        val proVm = StatsViewModel(
            savedStateHandle = SavedStateHandle(),
            workoutRecordDao = db.workoutRecordDao(),
            planDao = db.planDao(),
            entitlementProvider = provider,
            clock = Clock.fixed(Instant.ofEpochMilli(nowMs + 60_000L), zone),
        )
        provider.setPreviewTier(Tier.PRO)
        val proState = proVm.uiState.first { !it.isLoading && !it.isMonthlyLocked }
        assertEquals(StatsTab.STATS, proState.selectedTab)
        assertFalse(proState.isMonthlyLocked)
    }
}
