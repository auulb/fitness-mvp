package com.fitness.feature.billing

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.seed.PlanSeedCallback
import com.fitness.feature.billing.data.AddOfflinePackResult
import com.fitness.feature.billing.data.OfflineCacheManager
import com.fitness.feature.billing.data.OfflinePlanStore
import com.fitness.feature.billing.ui.OfflineCacheEvent
import com.fitness.feature.billing.ui.OfflineCacheViewModel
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflinePlanStoreTest {

    private lateinit var db: FitnessDatabase
    private lateinit var entitlement: PreviewEntitlementProvider

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("offline_plans", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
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

    private fun manager(): OfflineCacheManager =
        OfflineCacheManager(OfflinePlanStore(ApplicationProvider.getApplicationContext(), db.planDao()), entitlement)

    @Test
    fun `Free添加自选包被拒绝且预置4套Free计划始终存在`() = runTest {
        val store = OfflinePlanStore(ApplicationProvider.getApplicationContext(), db.planDao())
        assertEquals(listOf(1, 2, 3, 4), store.presetPlanIds())

        val result = manager().addCustomPlan(5)
        assertTrue(result is AddOfflinePackResult.Rejected)
        assertTrue((result as AddOfflinePackResult.Rejected).message.isNotBlank())
        assertEquals(emptyList<Int>(), store.customPlanIds())
    }

    @Test
    fun `Pro添加自选包成功且过期回落Free同步后自选被清理预置保留`() = runTest {
        entitlement.setPreviewTier(Tier.PRO)
        val m = manager()
        assertTrue(m.addCustomPlan(5) is AddOfflinePackResult.Added)
        assertTrue(m.addCustomPlan(6) is AddOfflinePackResult.Added)
        assertEquals(listOf(5, 6), OfflinePlanStore(ApplicationProvider.getApplicationContext(), db.planDao()).customPlanIds())

        // 移除自选包也正常生效
        m.removeCustomPlan(6)
        assertEquals(listOf(5), m.snapshot().customIds)

        m.addCustomPlan(6)
        // 模拟到期回落 Free 并触发同步
        entitlement.setPreviewTier(Tier.FREE)
        val cleaned = m.syncForCurrentTier()
        assertTrue(cleaned)

        val snap = m.snapshot()
        assertEquals(listOf(1, 2, 3, 4), snap.presetIds)
        assertTrue(snap.customIds.isEmpty())
        assertFalse(m.addCustomPlan(7) is AddOfflinePackResult.Added)
    }

    @Test
    fun `进入页面时Free点击添加弹付费墙且过期清理给出中文提示`() = runTest {
        entitlement.setPreviewTier(Tier.PRO)
        val m = manager()
        m.addCustomPlan(5)

        // 先过期回落 Free，再进入页面
        entitlement.setPreviewTier(Tier.FREE)
        val vm = OfflineCacheViewModel(m, db.planDao(), entitlement)
        val state = vm.uiState.first { !it.isLoading }
        assertTrue(state.customPlans.isEmpty())
        assertEquals(4, state.presetPlans.size)
        assertEquals("会员到期，已为你清理自选离线包，预置包不受影响", state.bannerMessage)

        vm.onAddEntryClick()
        assertEquals(OfflineCacheEvent.ShowPaywall, vm.events.first())
    }
}
