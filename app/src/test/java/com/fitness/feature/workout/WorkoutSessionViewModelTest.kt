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
import org.junit.Assert.assertNotNull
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

private class MutableClock(var epochMs: Long, private val zoneId: ZoneId = ZoneId.of("Asia/Shanghai")) : Clock() {
    override fun getZone(): ZoneId = zoneId
    override fun withZone(zone: ZoneId): Clock = MutableClock(epochMs, zone)
    override fun instant(): Instant = Instant.ofEpochMilli(epochMs)
    override fun millis(): Long = epochMs
}

private class FakeElapsedClock(var nowMs: Long = 1_000_000L) : ElapsedClock {
    override fun elapsedRealtimeMs(): Long = nowMs
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutSessionViewModelTest {

    private lateinit var db: FitnessDatabase
    private lateinit var entitlement: PreviewEntitlementProvider
    private val elapsedClock = FakeElapsedClock()
    private val wallClock = MutableClock(1_700_000_000_000L)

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

    private fun createVm(planId: Int, dayIndex: Int): WorkoutSessionViewModel =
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
        )

    @Test
    fun `Free用户首次跟练付费计划Day1允许并标记为体验模式`() = runTest {
        val vm = createVm(planId = 5, dayIndex = 1)
        val state = vm.uiState.first { !it.isLoading }

        assertFalse(state.isLocked)
        assertTrue(state.isTrialSession)
        assertEquals(5, state.planId)
        assertEquals(1, state.dayIndex)
        assertTrue(state.exercises.isNotEmpty())
    }

    @Test
    fun `Free用户完成保存体验日Day1后第二次进入被锁定并收到ShowPaywall且不再写入打卡`() = runTest {
        val vm1 = createVm(planId = 5, dayIndex = 1)
        vm1.uiState.first { !it.isLoading }
        assertFalse(vm1.uiState.value.isLocked)

        vm1.completeCurrentSet()
        elapsedClock.nowMs += 600_000L
        vm1.finishAndSave()

        assertEquals(1, db.workoutRecordDao().count())
        assertTrue(db.trialUsageDao().hasUsed(5, 1))
        assertNull(db.sessionDraftDao().getActiveDraft())

        val vm2 = createVm(planId = 5, dayIndex = 1)
        val locked = vm2.uiState.first { !it.isLoading }
        assertTrue(locked.isLocked)
        assertEquals(WorkoutSessionEvent.ShowPaywall, vm2.events.first())

        vm2.finishAndSave()
        assertEquals(1, db.workoutRecordDao().count())
    }

    @Test
    fun `Free用户进入付费计划Day2从一开始锁定并触发ShowPaywall而PRO档位可直接跟练`() = runTest {
        val vmFreeDay2 = createVm(planId = 5, dayIndex = 2)
        val state = vmFreeDay2.uiState.first { !it.isLoading }
        assertTrue(state.isLocked)
        assertEquals(WorkoutSessionEvent.ShowPaywall, vmFreeDay2.events.first())

        entitlement.setPreviewTier(Tier.PRO)
        val vmProDay2 = createVm(planId = 5, dayIndex = 2)
        val proState = vmProDay2.uiState.first { !it.isLoading }
        assertFalse(proState.isLocked)
        assertFalse(proState.isTrialSession)
    }

    @Test
    fun `中途退出保存进度后新会话实例能恢复已勾组数当前动作索引负重与已练时长`() = runTest {
        val vm1 = createVm(planId = 1, dayIndex = 1)
        vm1.uiState.first { !it.isLoading }

        vm1.toggleSet(exerciseIndex = 0, setIndex = 0)
        vm1.toggleSet(exerciseIndex = 0, setIndex = 1)
        vm1.toggleSet(exerciseIndex = 1, setIndex = 0)
        vm1.selectExercise(2)
        vm1.updateWeightKg(exerciseIndex = 2, weightKg = 12.5)
        elapsedClock.nowMs += 95_000L

        vm1.saveProgress()
        assertEquals(0, db.workoutRecordDao().count())
        assertNotNull(db.sessionDraftDao().getActiveDraft())

        val vm2 = createVm(planId = 1, dayIndex = 1)
        val restored = vm2.uiState.first { !it.isLoading }
        assertFalse(restored.isLocked)
        assertEquals(2, restored.currentExerciseIndex)
        assertEquals(setOf(0, 1), restored.exercises[0].checkedSets)
        assertEquals(setOf(0), restored.exercises[1].checkedSets)
        assertEquals(12.5, restored.exercises[2].weightKg, 0.001)
        assertEquals(95, restored.totalElapsedSeconds)

        // 不匹配 planId/dayIndex 的草稿不会串台到其他训练日
        val vmOtherDay = createVm(planId = 1, dayIndex = 2)
        val fresh = vmOtherDay.uiState.first { !it.isLoading }
        assertEquals(0, fresh.currentExerciseIndex)
        assertTrue(fresh.exercises.all { it.checkedSets.isEmpty() })
    }

    @Test
    fun `完成跟练落库总容量按时长组数负重固定口径计算并累计连续打卡天数`() = runTest {
        // 先造一条昨天的打卡记录（Asia/Shanghai 昨天）
        db.workoutRecordDao().insert(
            com.fitness.core.database.entity.WorkoutRecordEntity(
                clientUuid = "yesterday-record",
                planSlug = "beginner-fat-loss",
                durationSeconds = 1000,
                completedSets = 10,
                volumeKg = 500.0,
                finishedAtEpochMs = wallClock.millis() - 24L * 3600L * 1000L,
                bodyParts = "胸",
            ),
        )

        val vm = createVm(planId = 1, dayIndex = 1)
        val initial = vm.uiState.first { !it.isLoading }
        assertEquals(15, initial.exercises[0].targetReps) // 徒手深蹲 reps=15
        assertEquals(12, initial.exercises[1].targetReps) // 俯卧撑 reps=12

        vm.toggleSet(0, 0)
        vm.toggleSet(0, 1)
        vm.updateWeightKg(0, 10.0) // 动作0完成2组：2*15*10 = 300kg
        vm.toggleSet(1, 0)
        vm.updateWeightKg(1, 20.0) // 动作1完成1组：1*12*20 = 240kg，动作2未完成不计容量

        elapsedClock.nowMs += 125_000L
        vm.finishAndSave()

        val records = db.workoutRecordDao().getAll()
        assertEquals(2, records.size)
        val saved = db.workoutRecordDao().findByClientUuid(
            vm.uiState.value.completedRecord!!.clientUuid,
        )!!
        assertEquals(540.0, saved.volumeKg, 0.001)
        assertEquals(3, saved.completedSets)
        assertEquals(125, saved.durationSeconds)
        assertTrue(saved.bodyParts.contains("腿臀"))
        assertTrue(saved.bodyParts.contains("胸"))
        assertFalse(saved.isSynced)
        assertEquals(2, vm.uiState.value.streakDays)
    }
}
