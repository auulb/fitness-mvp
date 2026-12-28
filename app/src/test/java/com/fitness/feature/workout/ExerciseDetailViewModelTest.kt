package com.fitness.feature.workout

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.pr.PrSnapshotService
import com.fitness.feature.workout.ui.ExerciseDetailViewModel
import com.fitness.feature.workout.ui.detail.ExerciseChartRange
import com.fitness.feature.workout.ui.detail.ExerciseDetailTab
import com.fitness.feature.workout.ui.library.ExerciseConfigInput
import java.time.LocalDate
import java.time.ZoneId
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
class ExerciseDetailViewModelTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var entitlementProvider: PreviewEntitlementProvider
    private lateinit var preferencesStore: LocalPreferencesStore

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
        preferencesStore = LocalPreferencesStore(context)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `Free档位查Pro专属动作仅见前2条要领且锁定 切到PRO后全部解锁`() = runBlocking {
        val dao = db.exerciseDao()
        val proExercise = dao.getAll().first { !it.isFree }
        assertTrue(proExercise.steps.size > 2)

        val viewModel = ExerciseDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("exerciseId" to proExercise.id)),
            exerciseDao = dao,
            entitlementProvider = entitlementProvider,
            preferencesStore = preferencesStore,
            exercisePrDao = db.exercisePrDao(),
            bodyMetricDao = db.bodyMetricDao(),
        )

        val locked = withTimeout(5_000) { viewModel.uiState.first { !it.isLoading } }
        assertTrue(locked.isLocked)
        assertEquals(2, locked.visibleSteps.size)
        assertEquals(proExercise.steps.take(2), locked.visibleSteps)

        entitlementProvider.setPreviewTier(Tier.PRO)

        val unlocked = withTimeout(5_000) { viewModel.uiState.first { !it.isLoading && !it.isLocked } }
        assertFalse(unlocked.isLocked)
        assertEquals(unlocked.steps.size, unlocked.visibleSteps.size)
        assertEquals(proExercise.steps.size, unlocked.steps.size)
        assertEquals(Tier.PRO, unlocked.tier)
    }

    @Test
    fun `Free档位查看Free动作直接解锁全部要领`() = runBlocking {
        val dao = db.exerciseDao()
        val freeExercise = dao.getAll().first { it.isFree }

        val viewModel = ExerciseDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("exerciseId" to freeExercise.id)),
            exerciseDao = dao,
            entitlementProvider = entitlementProvider,
            preferencesStore = preferencesStore,
            exercisePrDao = db.exercisePrDao(),
            bodyMetricDao = db.bodyMetricDao(),
        )

        val state = withTimeout(5_000) { viewModel.uiState.first { !it.isLoading } }
        assertFalse(state.isLocked)
        assertEquals(state.steps.size, state.visibleSteps.size)
        assertEquals(freeExercise.steps, state.steps)
    }

    @Test
    fun `详情页默认要点页且官方要点与动画默认折叠 并响应无图无动画偏好`() = runBlocking {
        val dao = db.exerciseDao()
        val ex = dao.getAll().first()
        val viewModel = ExerciseDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("exerciseId" to ex.id)),
            exerciseDao = dao,
            entitlementProvider = entitlementProvider,
            preferencesStore = preferencesStore,
            exercisePrDao = db.exercisePrDao(),
            bodyMetricDao = db.bodyMetricDao(),
        )

        val initial = withTimeout(5_000) { viewModel.uiState.first { !it.isLoading } }
        assertEquals(ExerciseDetailTab.CUES, initial.selectedTab)
        assertFalse(initial.officialDemoExpanded)
        assertFalse(initial.officialCuesExpanded)
        assertFalse(initial.hideImages)
        assertFalse(initial.hideAnimations)

        viewModel.toggleOfficialDemo()
        viewModel.toggleOfficialCues()
        val expanded = withTimeout(5_000) {
            viewModel.uiState.first { it.officialDemoExpanded && it.officialCuesExpanded }
        }
        assertTrue(expanded.officialDemoExpanded)
        assertTrue(expanded.officialCuesExpanded)

        viewModel.selectTab(ExerciseDetailTab.HISTORY)
        assertEquals(ExerciseDetailTab.HISTORY, withTimeout(5_000) { viewModel.uiState.first { it.selectedTab == ExerciseDetailTab.HISTORY } }.selectedTab)

        viewModel.selectTab(ExerciseDetailTab.CHARTS)
        assertEquals(ExerciseDetailTab.CHARTS, withTimeout(5_000) { viewModel.uiState.first { it.selectedTab == ExerciseDetailTab.CHARTS } }.selectedTab)

        preferencesStore.update { it.copy(hideImages = true, hideAnimations = true) }
        val prefsUpdated = withTimeout(5_000) { viewModel.uiState.first { it.hideImages && it.hideAnimations } }
        assertTrue(prefsUpdated.hideImages)
        assertTrue(prefsUpdated.hideAnimations)
    }

    @Test
    fun `详情页一站式编辑配置与置顶即时持久化到Room`() = runBlocking {
        val dao = db.exerciseDao()
        val ex = dao.getAll().first()
        val viewModel = ExerciseDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("exerciseId" to ex.id)),
            exerciseDao = dao,
            entitlementProvider = entitlementProvider,
            preferencesStore = preferencesStore,
            exercisePrDao = db.exercisePrDao(),
            bodyMetricDao = db.bodyMetricDao(),
        )
        withTimeout(5_000) { viewModel.uiState.first { !it.isLoading } }

        viewModel.togglePin()
        val pinned = withTimeout(5_000) { viewModel.uiState.first { it.exercise?.isPinned == true } }
        assertTrue(pinned.exercise!!.isPinned)

        viewModel.saveConfig(
            ExerciseConfigInput.fromEntity(pinned.exercise!!).copy(
                defaultUnit = WeightUnit.LBS,
                barbellWeightKg = 15.0,
                restSeconds = 150,
                pinnedNote = "插销 4 档，肘部贴紧身体",
            ),
        )
        val saved = withTimeout(5_000) {
            viewModel.uiState.first { it.exercise?.pinnedNote == "插销 4 档，肘部贴紧身体" }
        }.exercise!!
        assertEquals(WeightUnit.LBS.name, saved.defaultUnit)
        assertEquals(15.0, saved.barbellWeightKg, 0.001)
        assertEquals(150, saved.restSeconds)
        assertTrue(saved.updatedAtEpochMs > 0L)
    }

    @Test
    fun `历史与图表页签读取预计算PR快照并响应showPrBadges与年份范围切换`() = runBlocking {
        val dao = db.exerciseDao()
        val sessionDao = db.workoutSessionDao()
        val ex = dao.getAll().first()
        val zone = ZoneId.systemDefault()
        val lastYear = LocalDate.now(zone).year - 1
        val thisYear = LocalDate.now(zone).year
        val lastYearMs = LocalDate.of(lastYear, 6, 1).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val thisYearMs = LocalDate.of(thisYear, 3, 15).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()

        val s1 = sessionDao.insertSession(
            WorkoutSessionEntity(uuid = "hist-1", title = "去年训练", startedAtEpochMs = lastYearMs, finishedAtEpochMs = lastYearMs + 3_600_000L, isDraft = false),
        )
        val we1 = sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we-h1", sessionId = s1, exerciseId = ex.id, orderIndex = 0))
        sessionDao.insertSets(listOf(WorkoutSetEntity(uuid = "set-h1", workoutExerciseId = we1, setIndex = 0, weightKg = 80.0, reps = 8, isDone = true)))

        val s2 = sessionDao.insertSession(
            WorkoutSessionEntity(uuid = "hist-2", title = "今年突破", startedAtEpochMs = thisYearMs, finishedAtEpochMs = thisYearMs + 3_600_000L, isDraft = false),
        )
        val we2 = sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we-h2", sessionId = s2, exerciseId = ex.id, orderIndex = 0))
        sessionDao.insertSets(listOf(WorkoutSetEntity(uuid = "set-h2", workoutExerciseId = we2, setIndex = 0, weightKg = 100.0, reps = 10, isDone = true)))

        PrSnapshotService(DatabaseHolder(context) { db }).recomputeForExercise(ex.uuid)

        val viewModel = ExerciseDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("exerciseId" to ex.id)),
            exerciseDao = dao,
            entitlementProvider = entitlementProvider,
            preferencesStore = preferencesStore,
            exercisePrDao = db.exercisePrDao(),
            bodyMetricDao = db.bodyMetricDao(),
        )

        val loaded = withTimeout(5_000) {
            viewModel.uiState.first { !it.isLoading && it.historyEntries.size == 2 && it.prSnapshot != null }
        }
        assertEquals(100.0, loaded.prSnapshot!!.maxWeightKg, 1e-6)
        assertTrue(loaded.historyEntries.first().hasAnyPr)
        assertEquals(2, loaded.chartsData.volumeSeries.size)

        viewModel.selectChartRange(ExerciseChartRange.THIS_YEAR)
        val thisYearState = withTimeout(5_000) {
            viewModel.uiState.first { it.selectedChartRange == ExerciseChartRange.THIS_YEAR && it.chartsData.volumeSeries.size == 1 }
        }
        assertEquals(1000.0, thisYearState.chartsData.volumeSeries.first().value, 1e-6)

        viewModel.selectChartRange(ExerciseChartRange.PAST_YEARS)
        val pastState = withTimeout(5_000) {
            viewModel.uiState.first { it.selectedChartRange == ExerciseChartRange.PAST_YEARS && it.chartsData.volumeSeries.size == 1 }
        }
        assertEquals(640.0, pastState.chartsData.volumeSeries.first().value, 1e-6)

        preferencesStore.update { it.copy(showPrBadges = false) }
        val hidden = withTimeout(5_000) { viewModel.uiState.first { !it.showPrBadges } }
        assertTrue(hidden.historyEntries.all { !it.hasAnyPr })
    }
}
