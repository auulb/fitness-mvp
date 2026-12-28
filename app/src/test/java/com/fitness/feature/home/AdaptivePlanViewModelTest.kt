package com.fitness.feature.home

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.engine.AdaptiveGoal
import com.fitness.core.engine.KotlinAdaptiveEngine
import com.fitness.feature.home.adaptive.AdaptivePlanEvent
import com.fitness.feature.home.adaptive.AdaptivePlanStore
import com.fitness.feature.home.adaptive.AdaptivePlanViewModel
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdaptivePlanViewModelTest {
    private lateinit var db: FitnessDatabase
    private lateinit var entitlement: PreviewEntitlementProvider
    private lateinit var store: AdaptivePlanStore

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .allowMainThreadQueries()
            .build()
        entitlement = PreviewEntitlementProvider()
        store = AdaptivePlanStore(context)
        store.clear()
    }

    @After
    fun tearDown() {
        store.clear()
        db.close()
        Dispatchers.resetMain()
    }

    private fun vm() = AdaptivePlanViewModel(
        exerciseDao = db.exerciseDao(),
        entitlementProvider = entitlement,
        store = store,
        engine = KotlinAdaptiveEngine(),
    )

    @Test
    fun `Free与Pro用户进入自适应页锁定且点生成或调整均弹付费墙`() = runTest {
        for (tier in listOf(Tier.FREE, Tier.PRO)) {
            entitlement.setPreviewTier(tier)
            val vm = vm()
            val state = vm.uiState.first { !it.isLoading }
            assertTrue(state.isLocked)
            assertFalse(state.canEdit)
            assertNull(state.cachedPlan)

            vm.onGenerateClick()
            assertEquals(AdaptivePlanEvent.ShowPaywall, vm.events.first())
            assertNull(vm.uiState.value.cachedPlan)

            vm.onAdjustClick()
            assertEquals(AdaptivePlanEvent.ShowPaywall, vm.events.first())
        }
    }

    @Test
    fun `Max用户生成计划成功并写入本地缓存`() = runTest {
        entitlement.setPreviewTier(Tier.MAX)
        val vm = vm()
        assertTrue(vm.uiState.first { !it.isLoading }.canEdit)
        assertFalse(vm.uiState.value.isLocked)

        vm.setDaysPerWeek(4)
        vm.setSessionMinutes(45)
        vm.onGenerateClick()

        val state = vm.uiState.first { it.cachedPlan != null }
        val plan = state.cachedPlan!!
        assertEquals(4, plan.daysPerWeek)
        assertTrue(plan.weekPlans.all { it.days.size == 4 })
        assertNotNull(store.load())
        assertEquals(plan, store.load()!!.plan)
        assertTrue(vm.uiState.value.adjustmentReason == null)

        vm.setFeedbackCompletion(1.0f)
        vm.setFeedbackRpe(7)
        vm.onAdjustClick()
        assertNotNull(vm.uiState.value.adjustmentReason)
    }

    @Test
    fun `Max到期回落Free后最近一份计划只读保留且重新生成与调整锁定弹付费墙`() = runTest {
        entitlement.setPreviewTier(Tier.MAX)
        val vm = vm()
        vm.uiState.first { !it.isLoading && it.canEdit }
        vm.onGenerateClick()
        val generated = vm.uiState.first { it.cachedPlan != null }.cachedPlan!!

        entitlement.setPreviewTier(Tier.FREE)
        val freeState = vm.uiState.first { it.tier == Tier.FREE && !it.canEdit }
        assertTrue(freeState.isLocked)
        assertFalse(freeState.canEdit)
        assertNotNull(freeState.cachedPlan)
        assertEquals(generated, freeState.cachedPlan)

        vm.onGenerateClick()
        assertEquals(AdaptivePlanEvent.ShowPaywall, vm.events.first())
        vm.onAdjustClick()
        assertEquals(AdaptivePlanEvent.ShowPaywall, vm.events.first())
        assertEquals(generated, vm.uiState.value.cachedPlan)
        assertEquals(generated, store.load()!!.plan)
    }

    @Test
    fun `选择不同目标与器械后Max生成的计划遵守约束`() = runTest {
        entitlement.setPreviewTier(Tier.MAX)
        val vm = vm()
        vm.uiState.first { !it.isLoading && it.canEdit }
        vm.setGoal(AdaptiveGoal.FAT_LOSS)
        vm.setDaysPerWeek(1)
        vm.clearEquipment()
        vm.toggleEquipment("徒手")
        vm.onGenerateClick()

        val plan = vm.uiState.first { it.cachedPlan != null }.cachedPlan!!
        assertEquals(AdaptiveGoal.FAT_LOSS, plan.goal)
        assertEquals(1, plan.weekPlans.first().days.size)
        assertTrue(plan.weekPlans.flatMap { it.days }.flatMap { d -> d.exercises }.all { it.equipment == "徒手" })
    }
}
