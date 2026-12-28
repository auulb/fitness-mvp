package com.fitness.feature.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.feature.workout.ui.superset.SupersetItemInput
import com.fitness.feature.workout.ui.superset.SupersetViewModel
import com.fitness.feature.workout.ui.superset.validateSupersetDraft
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
class SupersetViewModelTest {

    private lateinit var db: FitnessDatabase

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `固定超级组校验仅允许2至3个不重复动作与非空名称`() {
        assertNotNull(validateSupersetDraft("  ", listOf("a", "b"), 90))
        assertNotNull(validateSupersetDraft("超级组", listOf("a"), 90))
        assertNotNull(validateSupersetDraft("超级组", listOf("a", "b", "c", "d"), 90))
        assertNotNull(validateSupersetDraft("超级组", listOf("a", "a"), 90))
        assertNotNull(validateSupersetDraft("超级组", listOf("a", "b"), -10))

        assertNull(validateSupersetDraft("二合一组", listOf("a", "b"), 90))
        assertNull(validateSupersetDraft("三合一组", listOf("a", "b", "c"), 0))
    }

    @Test
    fun `固定超级组支持增删改重排与归档动作名称保留`() = runBlocking {
        val exerciseDao = db.exerciseDao()
        val supersetDao = db.supersetDao()
        val exercises = exerciseDao.getAll().take(3)
        val vm = SupersetViewModel(supersetDao, exerciseDao)

        // 无效保存（仅 1 个动作）应报错且不落库
        vm.saveSuperset(
            editingGroupId = null,
            existingUuid = null,
            name = "无效组",
            note = "",
            restSec = 60,
            items = listOf(SupersetItemInput(exerciseUuid = exercises[0].uuid)),
        )
        val errState = withTimeout(5_000) { vm.uiState.first { it.feedbackMessage != null } }
        assertTrue(errState.groups.isEmpty())
        vm.clearFeedback()

        // 新建 2 动作超级组
        vm.saveSuperset(
            editingGroupId = null,
            existingUuid = null,
            name = "推拉配对",
            note = "组间不休息",
            restSec = 90,
            items = listOf(
                SupersetItemInput(exerciseUuid = exercises[0].uuid, defaultSets = 4, defaultReps = 10),
                SupersetItemInput(exerciseUuid = exercises[1].uuid, defaultSets = 4, defaultReps = 12),
            ),
        )
        val created = withTimeout(5_000) { vm.uiState.first { it.groups.size == 1 } }.groups.first()
        assertEquals("推拉配对", created.group.name)
        assertEquals(2, created.items.size)
        assertEquals(listOf(exercises[0].uuid, exercises[1].uuid), created.items.map { it.item.exerciseUuid })

        // 编辑为 3 动作并重排顺序
        vm.saveSuperset(
            editingGroupId = created.group.id,
            existingUuid = created.group.uuid,
            name = "三合一循环",
            note = "高强度",
            restSec = 120,
            items = listOf(
                SupersetItemInput(exerciseUuid = exercises[2].uuid, defaultSets = 3, defaultReps = 15),
                SupersetItemInput(exerciseUuid = exercises[1].uuid, defaultSets = 3, defaultReps = 12),
                SupersetItemInput(exerciseUuid = exercises[0].uuid, defaultSets = 3, defaultReps = 10),
            ),
        )
        val updated = withTimeout(5_000) {
            vm.uiState.first { it.groups.firstOrNull()?.group?.name == "三合一循环" }
        }.groups.first()
        assertEquals(3, updated.items.size)
        assertEquals(
            listOf(exercises[2].uuid, exercises[1].uuid, exercises[0].uuid),
            updated.items.map { it.item.exerciseUuid },
        )

        // 即使其中某个动作后来归档，超级组展示仍解析出其名称并标记已归档，且可选动作池不包含已归档动作
        exerciseDao.setArchivedById(exercises[2].id, isArchived = true, updatedAt = 999L)
        val afterArchive = withTimeout(5_000) {
            vm.uiState.first { st -> st.activeExercises.none { it.id == exercises[2].id } }
        }
        val archivedItem = afterArchive.groups.first().items.first()
        assertEquals(exercises[2].nameZh, archivedItem.exercise?.nameZh)
        assertTrue(archivedItem.exercise?.isArchived == true)

        // 删除超级组并验证子项已级联清空
        vm.deleteSuperset(updated.group.id)
        withTimeout(5_000) { vm.uiState.first { it.groups.isEmpty() } }
        assertTrue(supersetDao.getAllItems().isEmpty())
    }
}
