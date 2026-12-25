package com.fitness.feature.home

import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.SessionDraftCodec
import com.fitness.core.database.entity.SessionDraftEntity
import com.fitness.core.database.entity.TrialUsageEntity
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import com.fitness.feature.home.plan.PlanDetailEvent
import com.fitness.feature.home.plan.PlanDetailViewModel
import com.fitness.feature.home.plan.PlanLibraryViewModel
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
import org.junit.Assert.assertNull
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
class PlanDetailAndHomeViewModelTest {

    private lateinit var db: FitnessDatabase
    private lateinit var entitlement: PreviewEntitlementProvider
    private val zone = ZoneId.of("Asia/Shanghai")
    private val clock = Clock.fixed(Instant.parse("2026-12-24T04:00:00Z"), zone) // 2026-12-24 12:00 CST

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .addCallback(PlanSeedCallback(context))
            .allowMainThreadQueries()
            .build()
        entitlement = PreviewEntitlementProvider()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun detailVm(planId: Int) = PlanDetailViewModel(
        savedStateHandle = SavedStateHandle(mapOf("planId" to planId)),
        planDao = db.planDao(),
        exerciseDao = db.exerciseDao(),
        trialUsageDao = db.trialUsageDao(),
        entitlementProvider = entitlement,
    )

    @Test
    fun `计划详情Free用户未体验时主CTA弹付费墙而体验日按钮可直接开始Day1`() = runTest {
        val vm = detailVm(5)
        val state = vm.uiState.first { !it.isLoading }

        assertEquals("升级 Pro 解锁完整计划", state.mainCtaText)
        assertFalse(state.isPlanUnlocked)
        assertTrue(state.isTrialAvailable)
        assertEquals("先试练体验日（仅 Day 1）", state.trialButtonText)
        assertTrue(state.resolvedDays.size >= 3)
        assertFalse(state.resolvedDays.first().items.isEmpty())
        assertTrue(state.resolvedDays.first().items.first().name.isNotBlank())

        vm.onPrimaryCtaClick()
        assertEquals(PlanDetailEvent.ShowPaywall, vm.events.first())

        vm.onTrialDayClick()
        assertEquals(PlanDetailEvent.StartWorkout(5, 1), vm.events.first())
    }

    @Test
    fun `计划详情体验日后Day1也锁定且点主CTA或体验日按钮均发ShowPaywall`() = runTest {
        db.trialUsageDao().insert(TrialUsageEntity(planId = 5, dayIndex = 1, usedAtEpochMs = 1000L))
        val vm = detailVm(5)
        val state = vm.uiState.first { !it.isLoading }

        assertFalse(state.isTrialAvailable)
        assertEquals("体验日已用完 · 已上锁", state.trialButtonText)
        assertTrue(state.resolvedDays.first().isLockedForTier)

        vm.onTrialDayClick()
        assertEquals(PlanDetailEvent.ShowPaywall, vm.events.first())

        vm.onPrimaryCtaClick()
        assertEquals(PlanDetailEvent.ShowPaywall, vm.events.first())
    }

    @Test
    fun `计划详情Free计划与PRO档位不显示锁定且可直接开始`() = runTest {
        val freeVm = detailVm(1)
        val freeState = freeVm.uiState.first { !it.isLoading }
        assertTrue(freeState.isPlanUnlocked)
        assertEquals("开始 Day 1 跟练", freeState.mainCtaText)
        assertNull(freeState.trialButtonText)
        freeVm.onPrimaryCtaClick()
        assertEquals(PlanDetailEvent.StartWorkout(1, 1), freeVm.events.first())

        entitlement.setPreviewTier(Tier.PRO)
        val proVm = detailVm(5)
        val proState = proVm.uiState.first { !it.isLoading }
        assertTrue(proState.isPlanUnlocked)
        assertTrue(proState.resolvedDays.none { it.isLockedForTier })
    }

    @Test
    fun `计划库筛选与清除筛选在ViewModel状态接缝生效`() = runTest {
        val vm = PlanLibraryViewModel(db.planDao(), entitlement)
        assertEquals(16, vm.uiState.first { !it.isLoading }.plans.size)

        vm.setGoal("拉伸")
        vm.setLocation("健身房")
        assertTrue(vm.uiState.first { !it.isLoading && it.plans.isEmpty() }.plans.isEmpty())

        vm.clearFilters()
        val cleared = vm.uiState.first { !it.isLoading && it.plans.size == 16 }
        assertNull(cleared.goal)
        assertNull(cleared.location)
    }

    @Test
    fun `档位胶囊文案非 Free 显示剩余天数 Free 显示 Free 老用户标题用推荐计划名`() = runTest {
        val now = clock.millis()
        assertEquals("Free", formatHomeTierBadge(Tier.FREE, now + 10 * 86_400_000L, now))
        assertEquals("Pro · 剩余 5 天", formatHomeTierBadge(Tier.PRO, now + 4 * 86_400_000L + 1, now))
        assertEquals("Max · 剩余 30 天", formatHomeTierBadge(Tier.MAX, now + 30 * 86_400_000L, now))

        val fakeCache = object : com.fitness.core.database.entitlement.EntitlementCache {
            private val snap = kotlinx.coroutines.flow.MutableStateFlow(
                com.fitness.core.database.entitlement.CachedEntitlement(Tier.PRO, now + 10 * 86_400_000L),
            )
            override val snapshot: kotlinx.coroutines.flow.StateFlow<com.fitness.core.database.entitlement.CachedEntitlement> = snap
            override fun currentSnapshot(nowMs: Long) = snap.value
            override fun write(tierName: String, validUntilEpochMs: Long?) {}
            override fun clear() {}
        }
        entitlement.setPreviewTier(Tier.PRO)
        val vm = HomeViewModel(db.planDao(), db.workoutRecordDao(), db.sessionDraftDao(), entitlement, clock, fakeCache)
        assertEquals(now + 10 * 86_400_000L, vm.uiState.first { !it.isLoading }.validUntilEpochMs)

        db.workoutRecordDao().insert(
            WorkoutRecordEntity(
                clientUuid = "old-user-1",
                planSlug = "beginner-fat-loss",
                durationSeconds = 1200,
                completedSets = 12,
                volumeKg = 600.0,
                finishedAtEpochMs = now - 3600_000L,
            ),
        )
        entitlement.setPreviewTier(Tier.FREE)
        val oldVm = HomeViewModel(db.planDao(), db.workoutRecordDao(), db.sessionDraftDao(), entitlement, clock)
        val oldState = oldVm.uiState.first { !it.isLoading && it.totalWorkouts == 1 }
        assertTrue(oldState.draftSummary == null)
        assertTrue(oldState.todayTitle != "选一个目标，今天开始第一练")
        assertEquals(oldState.recommendedPlan?.name, oldState.todayTitle)
    }

    @Test
    fun `Home无草稿有历史时显示推荐卡 有未完成草稿时优先显示继续上次训练与本周圆点`() = runTest {
        val vmEmpty = HomeViewModel(db.planDao(), db.workoutRecordDao(), db.sessionDraftDao(), entitlement, clock)
        val emptyState = vmEmpty.uiState.first { !it.isLoading }
        assertNull(emptyState.draftSummary)
        assertEquals("选一个目标，今天开始第一练", emptyState.todayTitle)

        db.workoutRecordDao().insert(
            WorkoutRecordEntity(
                clientUuid = "today-1",
                planSlug = "beginner-fat-loss",
                durationSeconds = 1200,
                completedSets = 12,
                volumeKg = 600.0,
                finishedAtEpochMs = clock.millis() - 3600_000L,
            ),
        )
        db.sessionDraftDao().save(
            SessionDraftEntity(
                planId = 1,
                dayIndex = 1,
                currentExerciseIndex = 2,
                checkedSetsJson = SessionDraftCodec.encodeCheckedSets(listOf(listOf(0, 1), emptyList(), listOf(0))),
                weightsKgJson = SessionDraftCodec.encodeWeightsKg(listOf(0.0, 0.0, 0.0)),
                durationSecondsSoFar = 600,
                updatedAtEpochMs = clock.millis(),
            ),
        )
        val vmDraft = HomeViewModel(db.planDao(), db.workoutRecordDao(), db.sessionDraftDao(), entitlement, clock)
        val state = vmDraft.uiState.first { !it.isLoading && it.draftSummary != null }
        assertEquals("继续上次训练", state.todayTitle)
        assertEquals(1, state.draftSummary!!.planId)
        assertEquals(1, state.draftSummary.dayIndex)
        assertEquals(1, state.weekDots.count { it }) // 今天周四有打卡，本周圆点只亮1格（周四索引3）
        assertTrue(state.weekDots[3])
    }
}
