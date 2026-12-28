package com.fitness.feature.tools

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.feature.tools.cardio.CardioMode
import com.fitness.feature.tools.cardio.CardioViewModel
import com.fitness.feature.tools.hiit.HiitExerciseListStore
import com.fitness.feature.tools.hiit.HiitViewModel
import com.fitness.feature.tools.memo.MemoExportFormat
import com.fitness.feature.tools.memo.MemoViewModel
import com.fitness.feature.tools.rm.RmCalculatorViewModel
import com.fitness.core.database.entity.WeightUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ToolsViewModelAndDbTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var prefsStore: LocalPreferencesStore
    private lateinit var hiitExerciseListStore: HiitExerciseListStore

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("fitness_hiit_meta", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsStore = LocalPreferencesStore(context)
        hiitExerciseListStore = HiitExerciseListStore(context)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun drain() {
        shadowOf(Looper.getMainLooper()).idle()
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private suspend fun awaitUntil(label: String, timeoutMs: Long = 5_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            drain()
            if (predicate()) return
            Thread.sleep(10L)
        }
        drain()
        assertTrue("Timed out waiting for: $label", predicate())
    }

    @Test
    fun `hiit viewmodel saves reloads deletes templates and records completed hiit session`() = runTest {
        val vm = HiitViewModel(
            appContext = context,
            toolDao = db.toolDao(),
            workoutSessionDao = db.workoutSessionDao(),
            bodyMetricDao = db.bodyMetricDao(),
            preferencesStore = prefsStore,
            exerciseListStore = hiitExerciseListStore,
        )

        vm.updateConfig {
            it.copy(
                name = "晨间燃脂",
                warmupSec = 15,
                workSec = 30,
                restSec = 15,
                exercises = listOf("波比跳", "开合跳"),
                rounds = 2,
                roundRestSec = 30,
                cooldownSec = 15,
            )
        }
        vm.saveAsTemplate("晨间燃脂")
        awaitUntil("hiit template saved") { db.toolDao().getAllHiitTemplates().size == 1 }

        val savedTpl = db.toolDao().getAllHiitTemplates().first()
        assertEquals(2, savedTpl.rounds)
        assertEquals(2, savedTpl.cycles)

        // Mutate config then reload saved template and confirm exercise names return from store
        vm.updateConfig { it.copy(name = "临时修改", exercises = listOf("别的动作")) }
        vm.loadTemplate(savedTpl)
        assertEquals("晨间燃脂", vm.uiState.value.config.name)
        assertEquals(listOf("波比跳", "开合跳"), vm.uiState.value.config.exercises)

        // Save completed session straight into workout_sessions history
        assertEquals(0, prefsStore.readAppPreferences().workoutsSinceBackup)
        vm.saveCompletedSession(nowEpochMs = 1_700_000_500_000L)
        awaitUntil("hiit session saved") { db.workoutSessionDao().getAllSessions().size == 1 }
        assertEquals(1, prefsStore.readAppPreferences().workoutsSinceBackup)
        val session = db.workoutSessionDao().getAllSessions().first()
        assertEquals("HIIT", session.sessionType)
        assertFalse(session.isDraft)
        assertTrue(session.isCalorieEstimate)
        assertTrue(session.note.contains("波比跳"))

        vm.deleteTemplate(savedTpl)
        awaitUntil("hiit template deleted") { db.toolDao().getAllHiitTemplates().isEmpty() }
    }

    @Test
    fun `cardio viewmodel saves interval custom session and pins recents`() = runTest {
        db.bodyMetricDao().upsert(
            BodyMetricEntity(
                uuid = "bw-1",
                recordedAtEpochMs = 1_700_000_000_000L,
                weightKg = 80.0,
            ),
        )
        val vm = CardioViewModel(
            toolDao = db.toolDao(),
            workoutSessionDao = db.workoutSessionDao(),
            bodyMetricDao = db.bodyMetricDao(),
            preferencesStore = prefsStore,
        )
        awaitUntil("latest bodyweight observed") { vm.uiState.value.latestBodyweightKg == 80.0 }
        val beforeCount = prefsStore.readAppPreferences().workoutsSinceBackup

        vm.setMode(CardioMode.INTERVAL)
        vm.applyCustomActivity("楼梯间歇冲刺")
        vm.updateDurationMinutes("25")
        vm.updateDurationSeconds("30")
        vm.updateDistanceKm("3.2")
        vm.updateAvgHeartRate("158")
        vm.updateNote("状态很好")
        vm.saveCardioSession(nowEpochMs = 1_700_000_900_000L)

        awaitUntil("cardio session saved") { db.workoutSessionDao().getAllSessions().size == 1 }
        assertEquals(beforeCount + 1, prefsStore.readAppPreferences().workoutsSinceBackup)
        val saved = db.workoutSessionDao().getAllSessions().first()
        assertEquals("CARDIO", saved.sessionType)
        assertEquals("INTERVAL", saved.cardioMode)
        assertEquals("楼梯间歇冲刺", saved.cardioActivity)
        assertEquals(1530, saved.durationSec)
        assertEquals(3200.0, saved.distanceM ?: 0.0, 1e-4)
        assertEquals(158, saved.avgHeartRate)
        assertTrue(saved.isCalorieEstimate)
        assertFalse(saved.isDraft)

        val recents = db.toolDao().getRecentCardioActivities()
        assertEquals(listOf("楼梯间歇冲刺"), recents)
    }

    @Test
    fun `memo viewmodel supports crud pin search and export content`() = runTest {
        val vm = MemoViewModel(appContext = context, toolDao = db.toolDao())

        vm.saveMemo(null, "卧推肩胛", "沉肩收紧", "胸,卧推", isPinned = false, nowEpochMs = 100L)
        vm.saveMemo(null, "深蹲腰带", "第三孔位刚好", "腿,装备", isPinned = true, nowEpochMs = 50L)
        awaitUntil("2 memos inserted") { vm.uiState.value.allMemos.size == 2 }

        // Pinned memo must always appear first even with older timestamp
        assertEquals("深蹲腰带", vm.uiState.value.visibleMemos.first().title)

        // Search keyword filters accurately
        vm.updateSearchQuery("装备")
        awaitUntil("memo search updated") { vm.uiState.value.visibleMemos.size == 1 }
        assertEquals("深蹲腰带", vm.uiState.value.visibleMemos.first().title)

        // Clear search and toggle pin on first memo
        vm.updateSearchQuery("")
        awaitUntil("search cleared") { vm.uiState.value.visibleMemos.size == 2 }
        val benchMemo = vm.uiState.value.allMemos.first { it.title == "卧推肩胛" }
        vm.togglePin(benchMemo, nowEpochMs = 200L)
        awaitUntil("bench pinned") { vm.uiState.value.visibleMemos.first().title == "卧推肩胛" }

        // Export formats
        val md = vm.buildExportContent(null, MemoExportFormat.MARKDOWN)
        assertTrue(md.contains("# 训练备忘录"))
        assertTrue(md.contains("📌 卧推肩胛"))
        val txt = vm.buildExportContent(benchMemo.copy(isPinned = true), MemoExportFormat.PLAIN_TEXT)
        assertTrue(txt.contains("[置顶] 卧推肩胛"))

        vm.deleteMemo(benchMemo)
        awaitUntil("memo deleted") { db.toolDao().getAllMemos().size == 1 }
    }

    @Test
    fun `rm calculator viewmodel converts units and expands plate rows`() {
        val vm = RmCalculatorViewModel()
        vm.updateWeightInput("100")
        vm.updateRepsInput("5")
        assertEquals(112.5, vm.uiState.value.calculation.oneRepMaxKg, 1e-6)

        vm.setUnit(WeightUnit.LBS)
        assertEquals(WeightUnit.LBS, vm.uiState.value.unit)
        assertEquals(112.5, vm.uiState.value.calculation.oneRepMaxKg, 0.2)

        vm.openPlateDrawer(100.0)
        assertTrue(vm.uiState.value.showPlateDrawer)
        vm.adjustDrawerTarget(2.5)
        assertEquals(102.5, vm.uiState.value.drawerTargetKg, 1e-6)
        vm.closePlateDrawer()
        assertFalse(vm.uiState.value.showPlateDrawer)
    }
}
