package com.fitness.feature.workout

import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import com.fitness.feature.workout.timer.ElapsedClock
import com.fitness.feature.workout.ui.session.SessionOverridesStore
import com.fitness.feature.workout.ui.session.SharedPreferencesSessionOverridesStore
import com.fitness.feature.workout.ui.session.WorkoutSessionEvent
import com.fitness.feature.workout.ui.session.WorkoutSessionViewModel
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
class WorkoutSessionProToolsTest {

    private lateinit var db: FitnessDatabase
    private lateinit var entitlement: PreviewEntitlementProvider
    private lateinit var overridesStore: SessionOverridesStore
    private val elapsedClock = object : ElapsedClock {
        var nowMs = 1_000_000L
        override fun elapsedRealtimeMs(): Long = nowMs
    }
    private val wallClock = Clock.fixed(Instant.ofEpochMilli(1_700_000_000_000L), ZoneId.of("Asia/Shanghai"))

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("session_overrides", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .addCallback(PlanSeedCallback(context))
            .allowMainThreadQueries()
            .build()
        entitlement = PreviewEntitlementProvider()
        overridesStore = SharedPreferencesSessionOverridesStore(context)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun createVm(planId: Int = 1, dayIndex: Int = 1): WorkoutSessionViewModel =
        WorkoutSessionViewModel(
            savedStateHandle = SavedStateHandle(mapOf("planId" to planId, "dayIndex" to dayIndex)),
            planDao = db.planDao(),
            trialUsageDao = db.trialUsageDao(),
            sessionDraftDao = db.sessionDraftDao(),
            workoutRecordDao = db.workoutRecordDao(),
            exerciseDao = db.exerciseDao(),
            entitlementProvider = entitlement,
            elapsedClock = elapsedClock,
            clock = wallClock,
            sessionOverridesStore = overridesStore,
        )

    @Test
    fun `Pro换动作保留已勾组并应用新动作默认参数且恢复后覆盖仍在`() = runTest {
        entitlement.setPreviewTier(Tier.PRO)
        val vm1 = createVm()
        vm1.uiState.first { !it.isLoading }

        // 动作 0 为徒手深蹲(id=1)，预设替代含 19(臀桥, 默认 4组×15次, 休息45s)
        vm1.toggleSet(0, 0)
        vm1.toggleSet(0, 1)
        val replaced = vm1.replaceCurrentExercise(19)

        assertTrue(replaced)
        val swapped = vm1.uiState.value.exercises[0]
        assertEquals(19, swapped.exerciseId)
        assertEquals("臀桥", swapped.name)
        assertEquals(setOf(0, 1), swapped.checkedSets)
        assertEquals(4, swapped.targetSets)
        assertEquals(15, swapped.targetReps)
        assertEquals(45, swapped.restSeconds)

        // 自定义索引 0 与动作 1 的目标参数
        assertTrue(vm1.customizeCurrentExercise(sets = 4, reps = 10, restSeconds = 90))
        vm1.selectExercise(1)
        assertTrue(vm1.customizeCurrentExercise(sets = 5, reps = 12, restSeconds = 120))
        vm1.selectExercise(0)
        val idx0AfterCustom = vm1.uiState.value.exercises[0]
        assertEquals(19, idx0AfterCustom.exerciseId)
        assertEquals(4, idx0AfterCustom.targetSets)
        assertEquals(10, idx0AfterCustom.targetReps)
        assertEquals(90, idx0AfterCustom.restSeconds)

        vm1.saveProgress()

        // 重建 ViewModel 模拟退出恢复
        val vm2 = createVm()
        val restored = vm2.uiState.first { !it.isLoading }
        val r0 = restored.exercises[0]
        assertEquals(19, r0.exerciseId)
        assertEquals(setOf(0, 1), r0.checkedSets)
        assertEquals(4, r0.targetSets)
        assertEquals(10, r0.targetReps)
        assertEquals(90, r0.restSeconds)

        val r1 = restored.exercises[1]
        assertEquals(5, r1.targetSets)
        assertEquals(12, r1.targetReps)
        assertEquals(120, r1.restSeconds)

        // 完成后清理覆盖缓存，下一次新会话回到计划原始编排
        vm2.finishAndSave()
        assertTrue(overridesStore.getOverrides("draft:1:1").isEmpty())
    }

    @Test
    fun `换动作列表来自预置替代列表且排除当前动作`() = runTest {
        entitlement.setPreviewTier(Tier.MAX)
        val vm = createVm()
        vm.uiState.first { !it.isLoading }

        val options = vm.loadSubstitutionOptions()
        assertTrue(options.isNotEmpty())
        assertFalse(options.any { it.id == 1 })
        assertEquals(setOf(19, 37), options.map { it.id }.toSet())
    }

    @Test
    fun `Free点换动作或自定义只发ShowPaywall且会话状态不变也不退出`() = runTest {
        entitlement.setPreviewTier(Tier.FREE)
        val vm = createVm()
        vm.uiState.first { !it.isLoading }
        vm.toggleSet(0, 0)
        val before = vm.uiState.value

        val swapResult = vm.replaceCurrentExercise(19)
        assertFalse(swapResult)
        assertEquals(WorkoutSessionEvent.ShowPaywall, vm.events.first())

        val customResult = vm.customizeCurrentExercise(sets = 4, reps = 10, restSeconds = 90)
        assertFalse(customResult)
        assertEquals(WorkoutSessionEvent.ShowPaywall, vm.events.first())

        val pickerRequest = vm.requestSubstitutionPicker()
        assertFalse(pickerRequest)
        assertEquals(WorkoutSessionEvent.ShowPaywall, vm.events.first())

        val customDialogRequest = vm.requestCustomizeDialog()
        assertFalse(customDialogRequest)
        assertEquals(WorkoutSessionEvent.ShowPaywall, vm.events.first())

        assertEquals(before, vm.uiState.value)
        assertFalse(vm.uiState.value.isCompleted)
        assertEquals(0, db.workoutRecordDao().count())
    }

    @Test
    fun `自定义4组10次90秒生效且越界输入被拒绝并提示`() = runTest {
        entitlement.setPreviewTier(Tier.PRO)
        val vm = createVm()
        vm.uiState.first { !it.isLoading }

        assertTrue(vm.customizeCurrentExercise(sets = 4, reps = 10, restSeconds = 90))
        val item = vm.uiState.value.currentExercise!!
        assertEquals(4, item.targetSets)
        assertEquals(10, item.targetReps)
        assertEquals(90, item.restSeconds)

        assertFalse(vm.customizeCurrentExercise(sets = 0, reps = 10, restSeconds = 90))
        assertTrue((vm.events.first() as WorkoutSessionEvent.ShowMessage).message.startsWith("组数需在 1-20 之间"))

        assertFalse(vm.customizeCurrentExercise(sets = 50, reps = 10, restSeconds = 90))
        assertTrue((vm.events.first() as WorkoutSessionEvent.ShowMessage).message.startsWith("组数需在 1-20 之间"))

        assertFalse(vm.customizeCurrentExercise(sets = 4, reps = 0, restSeconds = 90))
        assertFalse(vm.customizeCurrentExercise(sets = 4, reps = 10, restSeconds = 10))

        val unchanged = vm.uiState.value.currentExercise!!
        assertEquals(4, unchanged.targetSets)
        assertEquals(10, unchanged.targetReps)
        assertEquals(90, unchanged.restSeconds)
    }

    @Test
    fun `回落 Free 忽略 Pro 自定义覆盖切回 Pro 恢复覆盖`() = runTest {
        entitlement.setPreviewTier(Tier.PRO)
        val vmPro = createVm()
        val initial = vmPro.uiState.first { !it.isLoading }
        val defaultSets = initial.exercises[0].targetSets
        val defaultReps = initial.exercises[0].targetReps

        assertTrue(vmPro.customizeCurrentExercise(sets = 6, reps = 8, restSeconds = 75))
        assertEquals(6, vmPro.uiState.value.exercises[0].targetSets)

        // 切到 Free 重建会话：不应用覆盖，仍回到默认组次/休息
        entitlement.setPreviewTier(Tier.FREE)
        val vmFree = createVm()
        val freeState = vmFree.uiState.first { !it.isLoading }
        assertEquals(defaultSets, freeState.exercises[0].targetSets)
        assertEquals(defaultReps, freeState.exercises[0].targetReps)
        assertEquals(75, overridesStore.getOverrides("draft:1:1")[0]?.restSeconds)

        // Free 点自定义/换动作仍弹付费墙且不生效
        assertFalse(vmFree.customizeCurrentExercise(sets = 9, reps = 9, restSeconds = 60))
        assertEquals(WorkoutSessionEvent.ShowPaywall, vmFree.events.first())
        assertEquals(defaultSets, vmFree.uiState.value.exercises[0].targetSets)

        // 切回 PRO 覆盖仍在，可继续恢复
        entitlement.setPreviewTier(Tier.PRO)
        val vmProAgain = createVm()
        val restored = vmProAgain.uiState.first { !it.isLoading }
        assertEquals(6, restored.exercises[0].targetSets)
        assertEquals(8, restored.exercises[0].targetReps)
        assertEquals(75, restored.exercises[0].restSeconds)
    }

    @Test
    fun `放弃本次清理自定义与换动作覆盖缓存`() = runTest {
        entitlement.setPreviewTier(Tier.PRO)
        val vm = createVm()
        vm.uiState.first { !it.isLoading }
        vm.customizeCurrentExercise(sets = 6, reps = 8, restSeconds = 75)
        vm.saveProgress()
        assertTrue(overridesStore.getOverrides("draft:1:1").isNotEmpty())

        vm.discardAndExit()
        assertTrue(overridesStore.getOverrides("draft:1:1").isEmpty())
    }
}
