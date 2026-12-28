package com.fitness.feature.history

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.pr.PrSnapshotService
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
class HistoryRepositoryAndViewModelTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var prService: PrSnapshotService
    private lateinit var repository: HistoryRepository
    private lateinit var prefsStore: LocalPreferencesStore
    private val zone = ZoneId.systemDefault()

    private val bench = ExerciseEntity(
        id = 1,
        slug = "bench-press",
        nameZh = "杠铃卧推",
        bodyPart = "胸部",
        equipment = "杠铃",
        difficulty = 2,
        isFree = true,
        defaultSets = 4,
        defaultReps = 8,
        restSeconds = 120,
        stepsJson = "[]",
        mistakesJson = "[]",
        breathingTip = "",
        lottieAsset = "",
        thumbnailAsset = "",
        substitutionIdsJson = "[]",
        uuid = "ex-bench",
        measurementType = MeasurementType.STRENGTH.name,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val holder = DatabaseHolder(context) { db }
        prService = PrSnapshotService(holder)
        repository = HistoryRepository(holder, prService)
        prefsStore = LocalPreferencesStore(context)
        runBlocking {
            db.exerciseDao().upsert(bench)
            db.planDao().upsert(
                TrainingPlanEntity(
                    id = 9,
                    slug = "ppl",
                    name = "推拉腿",
                    goal = "muscle",
                    location = "gym",
                    difficulty = "intermediate",
                    durationWeeks = 8,
                    sessionsPerWeek = 3,
                    estimatedMinutes = 60,
                    targetAudience = "all",
                    requiredTier = "FREE",
                    daysJson = "[]",
                    uuid = "plan-ppl",
                    colorHex = "#33AAFF",
                ),
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun insertUncheckedSession(date: LocalDate, uuid: String = "s-orig"): Long {
        val ms = date.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val sId = db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(
                uuid = uuid,
                title = "胸日",
                planId = 9,
                startedAtEpochMs = ms,
                finishedAtEpochMs = ms + 3_600_000L,
                durationSec = 3600,
                note = "原始心得",
                isDraft = false,
            ),
        )
        val weId = db.workoutSessionDao().insertWorkoutExercise(
            WorkoutExerciseEntity(
                uuid = "we-$uuid",
                sessionId = sId,
                exerciseId = bench.id,
                orderIndex = 0,
                measurementType = MeasurementType.STRENGTH.name,
                note = "动作备注",
            ),
        )
        db.workoutSessionDao().insertSets(
            listOf(
                WorkoutSetEntity(
                    uuid = "set1-$uuid",
                    workoutExerciseId = weId,
                    setIndex = 0,
                    setType = SetType.WORKING.name,
                    weightKg = 80.0,
                    reps = 8,
                    side = SetSide.BOTH.name,
                    feel = SetFeel.NORMAL.name,
                    rpe = 8.0,
                    isDone = false,
                    note = "热得差不多",
                ),
                WorkoutSetEntity(
                    uuid = "set2-$uuid",
                    workoutExerciseId = weId,
                    setIndex = 1,
                    setType = SetType.WORKING.name,
                    weightKg = 90.0,
                    reps = 5,
                    side = SetSide.BOTH.name,
                    feel = SetFeel.HARD.name,
                    rpe = 9.0,
                    isDone = false,
                    note = "最后一下稳",
                ),
            ),
        )
        return sId
    }

    @Test
    fun `markAllSetsDone updates completion volume and PR snapshot`() = runBlocking {
        val date = LocalDate.of(2026, 12, 10)
        insertUncheckedSession(date)
        assertNull(db.exercisePrDao().findByExerciseUuid(bench.uuid))

        val updated = repository.markAllSetsDoneForDate(date, zone)
        assertEquals(2, updated)

        val snap = db.exercisePrDao().findByExerciseUuid(bench.uuid)
        assertNotNull(snap)
        assertEquals(90.0, snap!!.maxWeightKg, 1e-6)
        // Volume = 80*8 + 90*5 = 640 + 450 = 1090
        assertEquals(1090.0, snap.maxVolumeKg, 1e-6)

        val vm = HistoryViewModel(repository, db.bodyMetricDao(), prefsStore)
        vm.selectDate(date)
        val state = withTimeout(5_000) {
            vm.uiState.first { it.selectedDate == date && it.selectedDaySessions.isNotEmpty() }
        }
        assertEquals(1090.0, state.selectedDayKpis.totalVolumeKg, 1e-6)
        assertEquals(2, state.selectedDayKpis.totalSets)
        assertEquals("本地估算", state.selectedDayKpis.calorieLabel)
        assertTrue(state.selectedDayKpis.estimatedCaloriesKcal > 0)
        assertEquals(0, state.selectedDaySessions.first().uncheckedSetCount)
    }

    @Test
    fun `copy and move preserve every set note feel and rpe and refresh PR milestone dates`() = runBlocking {
        val origDate = LocalDate.of(2026, 12, 1)
        val copyDate = LocalDate.of(2026, 12, 5)
        val moveDate = LocalDate.of(2026, 12, 12)
        insertUncheckedSession(origDate, uuid = "s-orig")
        repository.markAllSetsDoneForDate(origDate, zone)

        val copied = repository.copySessionToDate("s-orig", copyDate, zone)!!
        assertEquals(copyDate, HistoryCalendarCalculator.sessionLocalDate(copied, zone))
        assertTrue(copied.uuid != "s-orig")
        val copiedEx = db.workoutSessionDao().getExercisesForSession(copied.id)
        assertEquals(1, copiedEx.size)
        val copiedSets = db.workoutSessionDao().getSetsForExercise(copiedEx.first().id)
        assertEquals(2, copiedSets.size)
        assertEquals("最后一下稳", copiedSets[1].note)
        assertEquals(SetFeel.HARD.name, copiedSets[1].feel)
        assertEquals(9.0, copiedSets[1].rpe!!, 1e-6)
        assertEquals("动作备注", copiedEx.first().note)

        // Move original to Dec 12
        assertTrue(repository.moveSessionToDate("s-orig", moveDate, zone))
        val moved = db.workoutSessionDao().findSessionByUuid("s-orig")!!
        assertEquals(moveDate, HistoryCalendarCalculator.sessionLocalDate(moved, zone))
        val movedEx = db.workoutSessionDao().getExercisesForSession(moved.id)
        assertEquals(2, db.workoutSessionDao().getSetsForExercise(movedEx.first().id).size)

        // Delete both -> PR snapshot cleared
        assertTrue(repository.deleteSession("s-orig"))
        assertNotNull(db.exercisePrDao().findByExerciseUuid(bench.uuid)) // copied still holds PR!
        assertTrue(repository.deleteSession(copied.uuid))
        assertNull(db.exercisePrDao().findByExerciseUuid(bench.uuid))
    }

    @Test
    fun `updateSessionNote backfill rest day and weekStartDay toggle work end to end`() = runBlocking {
        val date = LocalDate.of(2026, 12, 8)
        val vm = HistoryViewModel(repository, db.bodyMetricDao(), prefsStore)
        vm.selectDate(date)
        vm.createRestDayForSelectedDate()

        val withRest = withTimeout(5_000) {
            vm.uiState.first { it.selectedDaySessions.size == 1 }
        }
        val restUuid = withRest.selectedDaySessions.first().session.uuid
        assertEquals(HistorySessionType.REST, withRest.selectedDaySessions.first().sessionType)

        vm.updateSessionNote(restUuid, "拉伸放松")
        val noted = withTimeout(5_000) {
            vm.uiState.first { it.selectedDaySessions.firstOrNull()?.session?.note == "拉伸放松" }
        }
        assertEquals("拉伸放松", noted.selectedDaySessions.first().session.note)

        vm.toggleWeekStartDay()
        val sunday = withTimeout(5_000) {
            vm.uiState.first { it.weekStartDay == WeekStartDay.SUNDAY }
        }
        assertEquals("日", sunday.monthGrid.weekdayHeaders.first())
    }
}
