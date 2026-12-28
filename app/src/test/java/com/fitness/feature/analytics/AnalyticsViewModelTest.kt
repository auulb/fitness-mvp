package com.fitness.feature.analytics

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnalyticsViewModelTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var prefsStore: LocalPreferencesStore
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val fixedDate: LocalDate = LocalDate.of(2025, 1, 15)
    private val fixedClock: Clock = Clock.fixed(fixedDate.atTime(12, 0).atZone(zone).toInstant(), zone)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefsStore = LocalPreferencesStore(context)
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun newVm(): AnalyticsViewModel = AnalyticsViewModel(
        exercisePrDao = db.exercisePrDao(),
        exerciseDao = db.exerciseDao(),
        bodyMetricDao = db.bodyMetricDao(),
        preferencesStore = prefsStore,
        clock = fixedClock,
    )

    @Test
    fun `card reorder persists across ViewModel recreation`() = runTest {
        val vm = newVm()
        val initial = vm.uiState.first { !it.isLoading }
        assertEquals(6, initial.cardOrder.size)

        vm.moveCardBy(AnalyticsCardId.PR, -2)
        val moved = vm.uiState.first { it.cardOrder.indexOf(AnalyticsCardId.PR) == 3 }
        assertEquals(AnalyticsCardId.PR, moved.cardOrder[3])

        // Simulate app restart with new Store & ViewModel
        val reloadedStore = LocalPreferencesStore(context)
        val reloadedVm = AnalyticsViewModel(
            exercisePrDao = db.exercisePrDao(),
            exerciseDao = db.exerciseDao(),
            bodyMetricDao = db.bodyMetricDao(),
            preferencesStore = reloadedStore,
            clock = fixedClock,
        )
        val reloadedState = reloadedVm.uiState.first { !it.isLoading }
        assertEquals(moved.cardOrder, reloadedState.cardOrder)
    }

    @Test
    fun `loads Room sessions PR snapshots toggles cardio and switches monthly or annual report`() = runTest {
        val exercise = ExerciseEntity(
            id = 1,
            slug = "bench",
            nameZh = "杠铃卧推",
            bodyPart = "胸",
            equipment = "杠铃",
            difficulty = 2,
            isFree = true,
            defaultSets = 3,
            defaultReps = 8,
            restSeconds = 90,
            stepsJson = "[]",
            mistakesJson = "[]",
            breathingTip = "",
            lottieAsset = "",
            thumbnailAsset = "",
            substitutionIdsJson = "[]",
            secondaryMusclesJson = "[\"肱三头肌\"]",
            uuid = "ex-bench",
        )
        db.exerciseDao().upsert(exercise)

        val msJan = fixedDate.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val sId = db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(
                uuid = "s-1",
                title = "胸日",
                startedAtEpochMs = msJan - 3_600_000L,
                finishedAtEpochMs = msJan,
                durationSec = 3600,
                isDraft = false,
                sessionType = "STRENGTH",
            ),
        )
        db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(
                uuid = "s-cardio",
                title = "跑步",
                startedAtEpochMs = msJan - 86_400_000L - 1_800_000L,
                finishedAtEpochMs = msJan - 86_400_000L,
                durationSec = 1800,
                isDraft = false,
                sessionType = "CARDIO",
            ),
        )
        val weId = db.workoutSessionDao().insertWorkoutExercise(
            WorkoutExerciseEntity(uuid = "we-1", sessionId = sId, exerciseId = 1, orderIndex = 0),
        )
        db.workoutSessionDao().insertSets(
            listOf(
                WorkoutSetEntity(
                    uuid = "set-1",
                    workoutExerciseId = weId,
                    setIndex = 0,
                    weightKg = 100.0,
                    reps = 5,
                    isDone = true,
                ),
            ),
        )
        db.exercisePrDao().upsert(
            ExercisePrSnapshotEntity(
                exerciseUuid = "ex-bench",
                exerciseId = 1,
                maxWeightKg = 100.0,
                maxVolumeKg = 500.0,
                bestE1rmKg = 112.5,
                bestE1rmDateEpochMs = msJan,
            ),
        )

        val vm = newVm()
        val loaded = vm.uiState.first { !it.isLoading && (it.dashboard?.sessionCount ?: 0) == 2 }
        val dashboard = loaded.dashboard
        assertNotNull(dashboard)
        assertEquals(2, dashboard!!.sessionCount)
        assertEquals(500.0, dashboard.totalVolumeKg, 1e-6)
        assertEquals(1, dashboard.prMilestones.size)
        assertEquals("杠铃卧推", dashboard.prMilestones.first().exerciseName)

        vm.setIncludeCardio(false)
        val noCardio = vm.uiState.first { !it.filter.includeCardio }
        assertEquals(1, noCardio.dashboard!!.sessionCount)
        assertEquals(60.0, noCardio.dashboard!!.totalDurationMinutes, 1e-6)

        vm.selectGranularity(AnalyticsGranularity.CUSTOM)
        vm.setCustomRange(LocalDate.of(2025, 1, 15), LocalDate.of(2025, 1, 15))
        val customState = vm.uiState.first { it.filter.granularity == AnalyticsGranularity.CUSTOM }
        assertEquals(1L, customState.dashboard!!.range.dayCount)

        vm.selectReportType(ReportPeriodType.YEAR)
        val yearState = vm.uiState.first { it.filter.reportType == ReportPeriodType.YEAR }
        assertEquals("${YearMonth.from(fixedDate).year}年 年报", yearState.report!!.label)
        assertEquals(2, yearState.report!!.sessionCount)
        assertFalse(yearState.showPrBadges.not())
        assertTrue(AnalyticsReportFormatter.formatMarkdown(yearState.report!!).contains("杠铃卧推"))
    }
}
