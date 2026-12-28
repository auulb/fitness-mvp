package com.fitness.feature.workout.ui.logger

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.RestTimerMode
import com.fitness.app.backup.RestVolumeLevel
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.pr.PrSnapshotService
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WeightUnit
import com.fitness.feature.workout.timer.ElapsedClock
import com.fitness.feature.workout.ui.logger.components.ExerciseGearAction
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutLoggerGearAndTimerTest {

    private lateinit var db: FitnessDatabase
    private lateinit var prefs: LocalPreferencesStore
    private lateinit var repo: WorkoutLoggerRepository
    private lateinit var prService: PrSnapshotService
    private val zone = ZoneId.of("Asia/Shanghai")
    private val baseEpochMs = ZonedDateTime.of(2026, 12, 16, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val wallClock = Clock.fixed(Instant.ofEpochMilli(baseEpochMs), zone)
    private val elapsedClock = object : ElapsedClock {
        var nowMs = 1_000_000L
        override fun elapsedRealtimeMs(): Long = nowMs
    }

    private fun exerciseEntity(
        id: Int,
        name: String,
        bodyPart: String = "胸",
        equipment: String = "杠铃",
        restSeconds: Int = 90,
        defaultUnit: String = WeightUnit.KG.name,
        barbellWeightKg: Double = 20.0,
        pinnedNote: String = "",
        alternativeUuids: String = "",
    ) = ExerciseEntity(
        id = id,
        slug = "ex-$id",
        nameZh = name,
        bodyPart = bodyPart,
        equipment = equipment,
        difficulty = 2,
        isFree = true,
        defaultSets = 3,
        defaultReps = 10,
        restSeconds = restSeconds,
        stepsJson = "[\"步骤1\"]",
        mistakesJson = "[\"错误1\"]",
        breathingTip = "下放吸气，推起呼气",
        lottieAsset = "",
        thumbnailAsset = "",
        substitutionIdsJson = "[]",
        uuid = "uuid-ex-$id",
        defaultUnit = defaultUnit,
        barbellWeightKg = barbellWeightKg,
        pinnedNote = pinnedNote,
        alternativeExerciseUuids = alternativeUuids,
    )

    private val bench = exerciseEntity(
        id = 10,
        name = "杠铃卧推",
        restSeconds = 90,
        pinnedNote = "沉肩收腹",
        alternativeUuids = "uuid-ex-11,uuid-ex-12",
    )
    private val dbPress = exerciseEntity(
        id = 11,
        name = "哑铃卧推",
        equipment = "哑铃",
        restSeconds = 75,
        defaultUnit = WeightUnit.LBS.name,
        barbellWeightKg = 0.0,
        pinnedNote = "下放充分拉伸",
    )
    private val machinePress = exerciseEntity(
        id = 12,
        name = "器械推胸",
        equipment = "器械",
        restSeconds = 60,
        pinnedNote = "座椅调到第4档",
    )
    private val fly = exerciseEntity(
        id = 13,
        name = "龙门架夹胸",
        equipment = "绳索",
        restSeconds = 60,
    )
    private val squat = exerciseEntity(
        id = 20,
        name = "杠铃深蹲",
        bodyPart = "腿",
        restSeconds = 120,
    )

    @Before
    fun setUp() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("fitness_local_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        db.exerciseDao().insertAll(listOf(bench, dbPress, machinePress, fly, squat))
        val holder = DatabaseHolder(context) { db }
        prefs = LocalPreferencesStore(context)
        repo = WorkoutLoggerRepository(holder)
        prService = PrSnapshotService(holder)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun createVm() = WorkoutLoggerViewModel(repo, prefs, prService, elapsedClock, wallClock)

    @Test
    fun `gear menu exposes exact 8 required actions`() {
        assertEquals(8, ExerciseGearAction.entries.size)
        assertEquals(
            listOf(
                ExerciseGearAction.VIEW_DETAIL,
                ExerciseGearAction.TOGGLE_UNIT,
                ExerciseGearAction.CHANGE_MEASUREMENT_TYPE,
                ExerciseGearAction.SET_REST_SECONDS,
                ExerciseGearAction.ALTERNATIVES,
                ExerciseGearAction.REORDER,
                ExerciseGearAction.REPLACE,
                ExerciseGearAction.DELETE,
            ),
            ExerciseGearAction.entries,
        )
    }

    @Test
    fun `auto start toggle controls whether checking a working set starts rest timer`() = runTest {
        val vm = createVm()
        vm.initializeSession(
            planId = null,
            dayIndex = null,
            title = "推日",
            seeds = listOf(LoggerExerciseSeed(10, "杠铃卧推", "胸", "杠铃", restSeconds = 90)),
        )

        // Default auto-start = true
        vm.toggleSetDoneAt(0, 0)
        assertTrue(vm.uiState.value.isResting)
        vm.skipRest()
        assertFalse(vm.uiState.value.isResting)

        // Turn auto-start OFF
        vm.toggleRestAutoStart()
        assertFalse(vm.uiState.value.restAutoStart)
        vm.toggleSetDoneAt(0, 1)
        assertFalse(vm.uiState.value.isResting)

        // Dual mode & volume level preferences react immediately
        vm.setRestTimerMode(RestTimerMode.STOPWATCH)
        assertEquals(RestTimerMode.STOPWATCH, vm.uiState.value.restTimerMode)
        vm.setRestVolumeLevel(RestVolumeLevel.LOUD)
        assertEquals(RestVolumeLevel.LOUD, vm.uiState.value.restVolumeLevel)
    }

    @Test
    fun `plus minus 15s updates exercise default rest in DB only when restAdjustUpdatesDefault is true`() = runTest {
        val vm = createVm()
        vm.initializeSession(
            planId = null,
            dayIndex = null,
            title = "推日",
            seeds = listOf(LoggerExerciseSeed(10, "杠铃卧推", "胸", "杠铃", restSeconds = 90)),
        )

        vm.manualStartRestTimer(0)
        assertEquals(90, vm.uiState.value.restDisplaySeconds)

        // restAdjustUpdatesDefault = false -> DB & block default remain 90s
        assertFalse(vm.uiState.value.restAdjustUpdatesDefault)
        vm.adjustRestSeconds(15)
        assertEquals(105, vm.uiState.value.restDisplaySeconds)
        assertEquals(90, vm.uiState.value.exercises[0].restSeconds)
        assertEquals(90, db.exerciseDao().findById(10)?.restSeconds)

        // Enable restAdjustUpdatesDefault = true -> -15s persists 75s to block & DB
        vm.toggleRestAdjustUpdatesDefault()
        assertTrue(vm.uiState.value.restAdjustUpdatesDefault)
        vm.adjustRestSeconds(-15)
        assertEquals(75, vm.uiState.value.exercises[0].restSeconds)
        assertEquals(75, db.exerciseDao().findById(10)?.restSeconds)
    }

    @Test
    fun `temporary superset grouping validates 2 to 3 exercises and persists superset group`() = runTest {
        val vm = createVm()
        vm.initializeSession(
            planId = null,
            dayIndex = null,
            title = "推日",
            seeds = listOf(LoggerExerciseSeed(10, "杠铃卧推", "胸", "杠铃", restSeconds = 90)),
        )

        // Reject 1 exercise as superset
        assertFalse(vm.addExercisesBatch(listOf(dbPress), groupAsSuperset = true))
        assertEquals(1, vm.uiState.value.exercises.size)

        // Reject 4 exercises as superset
        assertFalse(vm.addExercisesBatch(listOf(dbPress, machinePress, fly, squat), groupAsSuperset = true))
        assertEquals(1, vm.uiState.value.exercises.size)

        // Accept 2 exercises grouped into temporary superset
        assertTrue(vm.addExercisesBatch(listOf(dbPress, machinePress), groupAsSuperset = true))
        assertEquals(3, vm.uiState.value.exercises.size)
        val g1 = vm.uiState.value.exercises[1].supersetGroup
        val g2 = vm.uiState.value.exercises[2].supersetGroup
        assertNotNull(g1)
        assertEquals(g1, g2)
        assertNull(vm.uiState.value.exercises[0].supersetGroup)
        assertEquals("下放充分拉伸", vm.uiState.value.exercises[1].pinnedNote)

        // Persisted into Room workout_exercises.superset_group
        val draft = db.workoutSessionDao().getActiveDraft()!!
        val storedExercises = db.workoutSessionDao().getExercisesForSession(draft.id)
        assertEquals(g1, storedExercises[1].supersetGroup)
        assertEquals(g1, storedExercises[2].supersetGroup)
    }

    @Test
    fun `gear menu actions swap alternative toggle unit change type reorder delete and apply uniform rest`() = runTest {
        val vm = createVm()
        vm.initializeSession(
            planId = null,
            dayIndex = null,
            title = "全身",
            seeds = listOf(
                LoggerExerciseSeed(10, "杠铃卧推", "胸", "杠铃", restSeconds = 90),
                LoggerExerciseSeed(20, "杠铃深蹲", "腿", "杠铃", restSeconds = 120),
            ),
        )

        // Load configured alternatives from alternative_exercise_uuids
        val alts = vm.loadAlternativeExercises(0)
        assertEquals(listOf(11, 12), alts.map { it.id })

        // Complete a set on bench, then swap painlessly to alternative #11
        vm.toggleSetDoneAt(0, 0)
        vm.replaceExerciseWith(0, dbPress)
        assertEquals(11, vm.uiState.value.exercises[0].exerciseId)
        assertEquals(WeightUnit.LBS, vm.uiState.value.exercises[0].unit)
        assertEquals(0.0, vm.uiState.value.exercises[0].barbellWeightKg, 1e-6)
        assertEquals("下放充分拉伸", vm.uiState.value.exercises[0].pinnedNote)
        assertEquals(75, vm.uiState.value.exercises[0].restSeconds)
        assertTrue(vm.uiState.value.exercises[0].sets[0].isDone)

        // Single-exercise unit toggle & temporary measurement type change
        vm.toggleUnitForExercise(0)
        assertEquals(WeightUnit.KG, vm.uiState.value.exercises[0].unit)
        vm.setMeasurementTypeForExercise(0, MeasurementType.WEIGHTED_BODYWEIGHT)
        assertEquals(MeasurementType.WEIGHTED_BODYWEIGHT, vm.uiState.value.exercises[0].measurementType)

        // Reorder exercises
        vm.moveExercise(0, 1)
        assertEquals(20, vm.uiState.value.exercises[0].exerciseId)
        assertEquals(11, vm.uiState.value.exercises[1].exerciseId)
        assertEquals(1, vm.uiState.value.currentExerciseIndex)

        // Bulk uniform rest update across session
        vm.applyUniformRestSeconds(60)
        assertTrue(vm.uiState.value.exercises.all { it.restSeconds == 60 })

        // Single exercise delete
        vm.deleteExerciseAt(0)
        assertEquals(1, vm.uiState.value.exercises.size)
        assertEquals(11, vm.uiState.value.exercises[0].exerciseId)
    }

    @Test
    fun `syncExerciseSeeds refreshes unit barbell note alternatives and rest on swap`() = runTest {
        val vm = createVm()
        vm.initializeSession(
            planId = 1,
            dayIndex = 1,
            title = "推日",
            seeds = listOf(LoggerExerciseSeed(10, "杠铃卧推", "胸", "杠铃", restSeconds = 90)),
        )

        val swappedSeed = LoggerExerciseSeed(
            exerciseId = 11,
            name = "哑铃卧推",
            bodyPart = "胸",
            equipment = "哑铃",
            defaultUnit = WeightUnit.LBS,
            barbellWeightKg = 0.0,
            restSeconds = 75,
            pinnedNote = "新置顶备注",
            alternativeExerciseUuids = listOf("uuid-ex-12"),
        )
        vm.syncExerciseSeeds(listOf(swappedSeed))

        val block = vm.uiState.value.exercises[0]
        assertEquals(11, block.exerciseId)
        assertEquals(WeightUnit.LBS, block.unit)
        assertEquals(0.0, block.barbellWeightKg, 1e-6)
        assertEquals("新置顶备注", block.pinnedNote)
        assertEquals(listOf("uuid-ex-12"), block.alternativeExerciseUuids)
        assertEquals(75, block.restSeconds)
    }
}
