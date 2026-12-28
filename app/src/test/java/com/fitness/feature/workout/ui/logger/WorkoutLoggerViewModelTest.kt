package com.fitness.feature.workout.ui.logger

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.PrefillMode
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.pr.PrSnapshotService
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.feature.workout.timer.ElapsedClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import java.time.ZonedDateTime
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutLoggerViewModelTest {

    private lateinit var db: FitnessDatabase
    private lateinit var queryExecutor: ExecutorService
    private lateinit var txExecutor: ExecutorService
    private lateinit var prefs: LocalPreferencesStore
    private lateinit var repo: WorkoutLoggerRepository
    private lateinit var prService: PrSnapshotService
    private val zone = ZoneId.of("Asia/Shanghai")
    private val baseEpochMs = ZonedDateTime.of(2026, 12, 15, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val wallClock = Clock.fixed(Instant.ofEpochMilli(baseEpochMs), zone)
    private val elapsedClock = object : ElapsedClock {
        var nowMs = 1_000_000L
        override fun elapsedRealtimeMs(): Long = nowMs
    }

    private val benchSeed = LoggerExerciseSeed(
        exerciseId = 10,
        name = "杠铃卧推",
        bodyPart = "胸",
        equipment = "杠铃",
        barbellWeightKg = 20.0,
        targetSets = 2,
        targetReps = 8,
        restSeconds = 120,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("fitness_local_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        queryExecutor = Executors.newSingleThreadExecutor()
        txExecutor = Executors.newSingleThreadExecutor()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(queryExecutor)
            .setTransactionExecutor(txExecutor)
            .build()
        val holder = DatabaseHolder(context) { db }
        prefs = LocalPreferencesStore(context)
        repo = WorkoutLoggerRepository(holder)
        prService = PrSnapshotService(holder)
    }

    @After
    fun tearDown() {
        txExecutor.shutdown()
        txExecutor.awaitTermination(5, TimeUnit.SECONDS)
        queryExecutor.shutdown()
        queryExecutor.awaitTermination(5, TimeUnit.SECONDS)
        db.close()
        Dispatchers.resetMain()
    }

    private fun createVm() = WorkoutLoggerViewModel(repo, prefs, prService, elapsedClock, wallClock)

    private suspend fun seedPreviousCompletedSession() {
        val dao = db.workoutSessionDao()
        val sId = dao.insertSession(
            WorkoutSessionEntity(
                uuid = "prev-completed",
                title = "上次推日",
                startedAtEpochMs = baseEpochMs - 86_400_000L,
                finishedAtEpochMs = baseEpochMs - 83_000_000L,
                durationSec = 3400,
                isDraft = false,
            ),
        )
        val weId = dao.insertWorkoutExercise(
            WorkoutExerciseEntity(
                uuid = "prev-we",
                sessionId = sId,
                exerciseId = 10,
                orderIndex = 0,
            ),
        )
        dao.insertSets(
            listOf(
                WorkoutSetEntity(uuid = "p-0", workoutExerciseId = weId, setIndex = 0, setType = SetType.WORKING.name, weightKg = 80.0, reps = 8, isDone = true, note = "手感好"),
                WorkoutSetEntity(uuid = "p-1", workoutExerciseId = weId, setIndex = 1, setType = SetType.WORKING.name, weightKg = 85.0, reps = 6, isDone = true, note = "力竭"),
            ),
        )
    }

    @Test
    fun `draft is persisted in real time and excluded from completed history until finished`() = runTest {
        seedPreviousCompletedSession()
        val vm = createVm()
        vm.initializeSession(planId = 1, dayIndex = 1, title = "推日训练", seeds = listOf(benchSeed))

        // Gray placeholder prefill active by default; zero completed sets & volume
        assertEquals(PrefillMode.GRAY_PLACEHOLDER, vm.uiState.value.prefillMode)
        assertEquals(0, vm.uiState.value.sessionVolumeSummary.completedSetCount)
        assertEquals(0.0, vm.uiState.value.sessionVolumeSummary.totalVolumeKg, 1e-6)
        assertEquals(80.0, vm.uiState.value.exercises[0].sets[0].placeholderWeightKg!!, 1e-6)

        // Draft exists in DB, completed count still only 1 (from seed)
        assertNotNull(db.workoutSessionDao().getActiveDraft())
        assertEquals(1, db.workoutSessionDao().getCompletedSessionsSince(0L).size)

        // Check first set -> adopts 80 x 8 = 640kg
        vm.toggleSetDoneAt(0, 0)
        assertEquals(1, vm.uiState.value.sessionVolumeSummary.completedSetCount)
        assertEquals(640.0, vm.uiState.value.sessionVolumeSummary.totalVolumeKg, 1e-6)

        // Still draft before finishing
        assertEquals(1, db.workoutSessionDao().getCompletedSessionsSince(0L).size)

        // Finish promotes draft to completed and opens single-session export sheet
        val saved = vm.finishSession()
        assertNotNull(saved)
        assertFalse(saved!!.isDraft)
        assertTrue(vm.uiState.value.showExportSheet)
        assertNull(db.workoutSessionDao().getActiveDraft())
        assertEquals(2, db.workoutSessionDao().getCompletedSessionsSince(0L).size)

        val csv = vm.buildSingleSessionCsv(zone)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("杠铃卧推"))
        assertTrue(csv.contains("80.0,8"))
    }

    @Test
    fun `delete whole session and undo restores session with exercises and sets`() = runTest {
        val vm = createVm()
        vm.initializeSession(planId = null, dayIndex = null, title = "自由训练", seeds = listOf(benchSeed))
        vm.toggleSetDoneAt(0, 0)
        val uuid = vm.uiState.value.sessionUuid
        assertNotNull(db.workoutSessionDao().findSessionByUuid(uuid))

        vm.confirmDeleteSession()
        assertTrue(vm.uiState.value.isDeleted)
        assertNull(db.workoutSessionDao().findSessionByUuid(uuid))

        vm.undoDeleteSession()
        assertFalse(vm.uiState.value.isDeleted)
        assertNotNull(db.workoutSessionDao().findSessionByUuid(uuid))
    }

    @Test
    fun `time edit locks session to original calendar date`() = runTest {
        val vm = createVm()
        vm.initializeSession(planId = null, dayIndex = null, title = "自由训练", seeds = listOf(benchSeed))

        val ok = vm.saveDateLockedTime(startHour = 18, startMinute = 10, endHour = 19, endMinute = 0, zoneId = zone)
        assertTrue(ok.isSuccess)
        assertEquals(50 * 60, vm.uiState.value.durationSec)

        val bad = vm.saveDateLockedTime(startHour = 19, startMinute = 0, endHour = 18, endMinute = 30, zoneId = zone)
        assertTrue(bad.isFailure)
        assertEquals(50 * 60, vm.uiState.value.durationSec)
    }

    @Test
    fun `plate calculator applies solved weight directly to current set`() = runTest {
        val vm = createVm()
        vm.initializeSession(planId = null, dayIndex = null, title = "自由训练", seeds = listOf(benchSeed))
        vm.openPlateCalculator()
        vm.setPlateBarWeight(20.0)
        vm.setPlateTarget(100.0)
        vm.applyPlateWeightToCurrentSet()

        assertFalse(vm.uiState.value.showPlateDrawer)
        assertEquals(100.0, vm.uiState.value.currentSet!!.weightKg!!, 1e-6)
    }

    @Test
    fun `finishSession deletes and undo recompute PR snapshots and increment workoutsSinceBackup`() = runTest {
        val exercise = com.fitness.core.database.entity.ExerciseEntity(
            id = benchSeed.exerciseId,
            slug = "barbell_bench_press",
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
            uuid = "ex-bench-pr",
            measurementType = com.fitness.core.database.entity.MeasurementType.STRENGTH.name,
        )
        db.exerciseDao().upsert(exercise)
        assertEquals(0, prefs.readAppPreferences().workoutsSinceBackup)

        val vm = createVm()
        vm.initializeSession(planId = null, dayIndex = null, title = "胸日", seeds = listOf(benchSeed))
        vm.selectSetCell(0, 0, ActiveKeyboardField.WEIGHT)
        vm.onKeyboardKey("1"); vm.onKeyboardKey("0"); vm.onKeyboardKey("0")
        vm.selectSetCell(0, 0, ActiveKeyboardField.REPS)
        vm.onKeyboardKey("5")
        vm.toggleSetDoneAt(0, 0)

        vm.finishSession()
        val afterFinish = db.exercisePrDao().findByExerciseUuid("ex-bench-pr")
        assertNotNull(afterFinish)
        assertEquals(100.0, afterFinish!!.maxWeightKg, 1e-4)
        assertEquals(1, prefs.readAppPreferences().workoutsSinceBackup)

        vm.confirmDeleteSession()
        assertNull(db.exercisePrDao().findByExerciseUuid("ex-bench-pr"))

        vm.undoDeleteSession()
        val afterUndo = db.exercisePrDao().findByExerciseUuid("ex-bench-pr")
        assertNotNull(afterUndo)
        assertEquals(100.0, afterUndo!!.maxWeightKg, 1e-4)
    }
}
