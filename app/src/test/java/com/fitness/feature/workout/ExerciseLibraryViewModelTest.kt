package com.fitness.feature.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.feature.workout.ui.ExerciseLibraryViewModel
import com.fitness.feature.workout.ui.library.ExerciseConfigInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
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
class ExerciseLibraryViewModelTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var entitlementProvider: PreviewEntitlementProvider
    private lateinit var prefsStore: LocalPreferencesStore

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .allowMainThreadQueries()
            .build()
        entitlementProvider = PreviewEntitlementProvider()
        prefsStore = LocalPreferencesStore(context)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `默认排序遵循 置顶优先 然后高频与最近 最后按部位顺序`() = runBlocking {
        val exerciseDao = db.exerciseDao()
        val sessionDao = db.workoutSessionDao()
        val all = exerciseDao.getAll()

        val coreEx = all.first { it.bodyPart == "核心" }
        val armEx = all.first { it.bodyPart == "手臂" }
        val legEx = all.first { it.bodyPart == "腿臀" }
        val backEx = all.first { it.bodyPart == "背" }

        // 核心动作置顶（即使 0 次完成也排第 1）
        exerciseDao.setPinnedById(coreEx.id, isPinned = true, updatedAt = 100L)

        // 手臂动作完成 2 次（较旧）
        val s1 = sessionDao.insertSession(WorkoutSessionEntity(uuid = "s1", title = "T1", startedAtEpochMs = 1_000L, finishedAtEpochMs = 2_000L, isDraft = false))
        sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we1", sessionId = s1, exerciseId = armEx.id, orderIndex = 0))
        val s2 = sessionDao.insertSession(WorkoutSessionEntity(uuid = "s2", title = "T2", startedAtEpochMs = 3_000L, finishedAtEpochMs = 4_000L, isDraft = false))
        sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we2", sessionId = s2, exerciseId = armEx.id, orderIndex = 0))

        // 腿臀动作完成 1 次（更新）
        val s3 = sessionDao.insertSession(WorkoutSessionEntity(uuid = "s3", title = "T3", startedAtEpochMs = 5_000L, finishedAtEpochMs = 6_000L, isDraft = false))
        sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we3", sessionId = s3, exerciseId = legEx.id, orderIndex = 0))

        // 背动作完成 1 次（比腿臀更新）
        val s4 = sessionDao.insertSession(WorkoutSessionEntity(uuid = "s4", title = "T4", startedAtEpochMs = 7_000L, finishedAtEpochMs = 8_000L, isDraft = false))
        sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we4", sessionId = s4, exerciseId = backEx.id, orderIndex = 0))

        val vm = ExerciseLibraryViewModel(exerciseDao, entitlementProvider, prefsStore)
        val state = withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 80 } }

        assertEquals(coreEx.id, state.items[0].exercise.id)
        assertEquals(0, state.items[0].completionCount)

        assertEquals(armEx.id, state.items[1].exercise.id)
        assertEquals(2, state.items[1].completionCount)

        assertEquals(backEx.id, state.items[2].exercise.id)
        assertEquals(1, state.items[2].completionCount)

        assertEquals(legEx.id, state.items[3].exercise.id)
        assertEquals(1, state.items[3].completionCount)

        // 未使用动作按部位顺序：胸 -> 背 -> 肩 -> 腿臀 -> 手臂 -> 核心
        val unusedParts = state.items.drop(4).map { it.exercise.bodyPart }
        val expectedPartOrder = listOf("胸", "背", "肩", "腿臀", "手臂", "核心")
        val ranks = unusedParts.map { expectedPartOrder.indexOf(it) }
        assertEquals(ranks.sorted(), ranks)
    }

    @Test
    fun `支持双轴筛选与关键词搜索及无图纯文本偏好透传`() = runBlocking {
        val vm = ExerciseLibraryViewModel(db.exerciseDao(), entitlementProvider, prefsStore)
        withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 80 } }

        vm.onBodyPartSelected("胸")
        vm.onEquipmentSelected("哑铃")
        vm.onSearchQueryChange("卧推")

        val filtered = withTimeout(5_000) {
            vm.uiState.first { it.selectedBodyPart == "胸" && it.selectedEquipment == "哑铃" && it.query == "卧推" && it.items.size == 3 }
        }
        assertEquals(
            setOf("哑铃平板卧推", "哑铃上斜卧推", "地板哑铃卧推"),
            filtered.items.map { it.exercise.nameZh }.toSet(),
        )
        assertFalse(filtered.textOnlyMode)

        prefsStore.update { it.copy(hideImages = true) }
        val textOnly = withTimeout(5_000) { vm.uiState.first { it.textOnlyMode } }
        assertTrue(textOnly.hideImages)
        assertTrue(textOnly.textOnlyMode)
    }

    @Test
    fun `自定义动作支持全部8种计量类型新建编辑归档与恢复`() = runBlocking {
        val vm = ExerciseLibraryViewModel(db.exerciseDao(), entitlementProvider, prefsStore)
        withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.items.size == 80 } }

        MeasurementType.entries.forEachIndexed { idx, type ->
            vm.saveExerciseConfig(
                ExerciseConfigInput(
                    id = null,
                    isCustom = true,
                    nameZh = "测试动作_${type.name}_$idx",
                    bodyPart = "胸",
                    equipment = "器械",
                    measurementType = type,
                    isPinned = false,
                    defaultUnit = WeightUnit.LBS,
                    barbellWeightKg = 15.0,
                    restSeconds = 75,
                    pinnedNote = "档位 $idx",
                ),
            )
        }

        val withCustom = withTimeout(5_000) { vm.uiState.first { it.items.size == 80 + MeasurementType.entries.size } }
        val target = withCustom.items.first { it.exercise.measurementType == MeasurementType.ASSISTED_BODYWEIGHT.name }.exercise
        assertEquals(WeightUnit.LBS.name, target.defaultUnit)
        assertEquals(15.0, target.barbellWeightKg, 0.001)
        assertEquals("档位 5", target.pinnedNote)

        // 编辑该自定义动作
        vm.saveExerciseConfig(
            ExerciseConfigInput(
                id = target.id,
                isCustom = true,
                nameZh = "已修改辅助引体",
                bodyPart = "背",
                equipment = "器械",
                measurementType = MeasurementType.ASSISTED_BODYWEIGHT,
                isPinned = true,
                defaultUnit = WeightUnit.KG,
                barbellWeightKg = 0.0,
                restSeconds = 120,
                pinnedNote = "插销 35kg",
            ),
        )
        val editedState = withTimeout(5_000) {
            vm.uiState.first { st -> st.items.any { it.exercise.id == target.id && it.exercise.nameZh == "已修改辅助引体" } }
        }
        val edited = editedState.items.first { it.exercise.id == target.id }.exercise
        assertTrue(edited.isPinned)
        assertEquals("背", edited.bodyPart)
        assertEquals(WeightUnit.KG.name, edited.defaultUnit)
        assertEquals(120, edited.restSeconds)
        assertEquals("插销 35kg", edited.pinnedNote)

        // 归档后从常规列表消失，但切到已归档筛选可见
        vm.setArchived(target.id, archived = true)
        val afterArchive = withTimeout(5_000) {
            vm.uiState.first { st -> !st.showArchivedOnly && st.items.none { it.exercise.id == target.id } }
        }
        assertEquals(80 + MeasurementType.entries.size - 1, afterArchive.items.size)
        assertEquals(1, afterArchive.archivedCount)

        vm.setShowArchivedOnly(true)
        val archivedView = withTimeout(5_000) {
            vm.uiState.first { st -> st.showArchivedOnly && st.items.size == 1 && st.items.first().exercise.id == target.id }
        }
        assertTrue(archivedView.items.first().exercise.isArchived)

        // 恢复动作
        vm.setArchived(target.id, archived = false)
        val restoredArchivedView = withTimeout(5_000) {
            vm.uiState.first { st -> st.showArchivedOnly && st.items.isEmpty() && st.archivedCount == 0 }
        }
        assertTrue(restoredArchivedView.items.isEmpty())
    }
}
