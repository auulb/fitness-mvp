package com.fitness.core.pr

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.tools.OneRepMaxCalculator
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrSnapshotServiceTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var service: PrSnapshotService

    private val squat = ExerciseEntity(
        id = 1,
        slug = "barbell-squat",
        nameZh = "杠铃深蹲",
        bodyPart = "腿部",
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
        uuid = "ex-squat",
        measurementType = MeasurementType.STRENGTH.name,
    )

    private val pullUp = ExerciseEntity(
        id = 2,
        slug = "weighted-pull-up",
        nameZh = "负重引体向上",
        bodyPart = "背部",
        equipment = "自重",
        difficulty = 2,
        isFree = true,
        defaultSets = 4,
        defaultReps = 6,
        restSeconds = 120,
        stepsJson = "[]",
        mistakesJson = "[]",
        breathingTip = "",
        lottieAsset = "",
        thumbnailAsset = "",
        substitutionIdsJson = "[]",
        uuid = "ex-pullup",
        measurementType = MeasurementType.WEIGHTED_BODYWEIGHT.name,
    )

    private val assistedDip = ExerciseEntity(
        id = 3,
        slug = "assisted-dip",
        nameZh = "辅助双杠臂屈伸",
        bodyPart = "胸部",
        equipment = "器械",
        difficulty = 1,
        isFree = true,
        defaultSets = 3,
        defaultReps = 10,
        restSeconds = 90,
        stepsJson = "[]",
        mistakesJson = "[]",
        breathingTip = "",
        lottieAsset = "",
        thumbnailAsset = "",
        substitutionIdsJson = "[]",
        uuid = "ex-assisted-dip",
        measurementType = MeasurementType.ASSISTED_BODYWEIGHT.name,
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        service = PrSnapshotService(DatabaseHolder(context) { db })
        runBlocking {
            db.exerciseDao().insertAll(listOf(squat, pullUp, assistedDip))
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `recomputeForExercise skips drafts unchecked and warmup sets`() = runBlocking {
        val dao = db.workoutSessionDao()

        // Completed session 1: warmup 120x5 (MUST skip), unchecked 200x1 (MUST skip), working 100x5 + 80x10
        val s1Id = dao.insertSession(
            WorkoutSessionEntity(
                uuid = "s1",
                title = "腿日 1",
                startedAtEpochMs = 1_700_000_000_000L,
                finishedAtEpochMs = 1_700_000_360_000L,
                durationSec = 3600,
                isDraft = false,
            ),
        )
        val we1Id = dao.insertWorkoutExercise(
            WorkoutExerciseEntity(
                uuid = "we1",
                sessionId = s1Id,
                exerciseId = squat.id,
                orderIndex = 0,
                measurementType = MeasurementType.STRENGTH.name,
            ),
        )
        dao.insertSets(
            listOf(
                WorkoutSetEntity(uuid = "set1", workoutExerciseId = we1Id, setIndex = 0, setType = SetType.WARMUP.name, weightKg = 120.0, reps = 5, isDone = true),
                WorkoutSetEntity(uuid = "set2", workoutExerciseId = we1Id, setIndex = 1, setType = SetType.WORKING.name, weightKg = 200.0, reps = 1, isDone = false),
                WorkoutSetEntity(uuid = "set3", workoutExerciseId = we1Id, setIndex = 2, setType = SetType.WORKING.name, weightKg = 100.0, reps = 5, isDone = true),
                WorkoutSetEntity(uuid = "set4", workoutExerciseId = we1Id, setIndex = 3, setType = SetType.DROP.name, weightKg = 80.0, reps = 10, isDone = true),
            ),
        )

        // Draft session with huge numbers (MUST skip)
        val dId = dao.insertSession(
            WorkoutSessionEntity(
                uuid = "draft1",
                title = "草稿",
                startedAtEpochMs = 1_700_100_000_000L,
                finishedAtEpochMs = null,
                isDraft = true,
            ),
        )
        val weDraftId = dao.insertWorkoutExercise(
            WorkoutExerciseEntity(
                uuid = "we-draft",
                sessionId = dId,
                exerciseId = squat.id,
                orderIndex = 0,
                measurementType = MeasurementType.STRENGTH.name,
            ),
        )
        dao.insertSets(
            listOf(
                WorkoutSetEntity(uuid = "set-d1", workoutExerciseId = weDraftId, setIndex = 0, setType = SetType.WORKING.name, weightKg = 300.0, reps = 5, isDone = true),
            ),
        )

        val snapshot = service.recomputeForExercise(squat.uuid)
        assertNotNull(snapshot)
        snapshot!!
        assertEquals(100.0, snapshot.maxWeightKg, 1e-6)
        assertEquals("s1", snapshot.maxWeightSessionUuid)
        assertEquals(1_700_000_360_000L, snapshot.maxWeightDateEpochMs)
        // Session volume = 100*5 + 80*10 = 1300
        assertEquals(1300.0, snapshot.maxVolumeKg, 1e-6)
        assertEquals("s1", snapshot.maxVolumeSessionUuid)
        // Best e1RM: max(brzycki(100, 5)=112.5, brzycki(80, 10)=106.666...) = 112.5
        assertEquals(OneRepMaxCalculator.brzycki(100.0, 5), snapshot.bestE1rmKg, 1e-6)
        assertEquals("s1", snapshot.bestE1rmSessionUuid)

        // Persisted in Room
        val persisted = db.exercisePrDao().findByExerciseUuid(squat.uuid)
        assertEquals(snapshot, persisted)
    }

    @Test
    fun `recomputeForExercise distinguishes max weight session from max volume session`() = runBlocking {
        val dao = db.workoutSessionDao()

        // s1: heavy single (max weight & best e1RM)
        val s1 = dao.insertSession(
            WorkoutSessionEntity(
                uuid = "s-heavy",
                title = "大重量日",
                startedAtEpochMs = 1_700_000_000_000L,
                finishedAtEpochMs = 1_700_000_100_000L,
                isDraft = false,
            ),
        )
        val we1 = dao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we-h", sessionId = s1, exerciseId = squat.id, orderIndex = 0))
        dao.insertSets(
            listOf(
                WorkoutSetEntity(uuid = "sh1", workoutExerciseId = we1, setIndex = 0, weightKg = 140.0, reps = 1, isDone = true),
            ),
        )

        // s2: high volume (max volume)
        val s2 = dao.insertSession(
            WorkoutSessionEntity(
                uuid = "s-vol",
                title = "容量日",
                startedAtEpochMs = 1_700_100_000_000L,
                finishedAtEpochMs = 1_700_100_200_000L,
                isDraft = false,
            ),
        )
        val we2 = dao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we-v", sessionId = s2, exerciseId = squat.id, orderIndex = 0))
        dao.insertSets(
            listOf(
                WorkoutSetEntity(uuid = "sv1", workoutExerciseId = we2, setIndex = 0, weightKg = 90.0, reps = 10, isDone = true),
                WorkoutSetEntity(uuid = "sv2", workoutExerciseId = we2, setIndex = 1, weightKg = 90.0, reps = 10, isDone = true),
            ),
        )

        val snapshot = service.recomputeForExercise(squat.uuid)!!
        assertEquals(140.0, snapshot.maxWeightKg, 1e-6)
        assertEquals("s-heavy", snapshot.maxWeightSessionUuid)
        assertEquals(1800.0, snapshot.maxVolumeKg, 1e-6)
        assertEquals("s-vol", snapshot.maxVolumeSessionUuid)
        assertEquals(140.0, snapshot.bestE1rmKg, 1e-6)
        assertEquals("s-heavy", snapshot.bestE1rmSessionUuid)
    }

    @Test
    fun `bodyweight exercises use logged bodyweight and never fabricate when missing`() = runBlocking {
        val dao = db.workoutSessionDao()
        val t1 = 1_700_000_000_000L

        // Weighted pull-up with NO bodyweight logged
        val s1 = dao.insertSession(WorkoutSessionEntity(uuid = "bw-none", title = "背", startedAtEpochMs = t1, finishedAtEpochMs = t1, isDraft = false))
        val we1 = dao.insertWorkoutExercise(
            WorkoutExerciseEntity(uuid = "we-p1", sessionId = s1, exerciseId = pullUp.id, orderIndex = 0, measurementType = MeasurementType.WEIGHTED_BODYWEIGHT.name),
        )
        dao.insertSets(listOf(WorkoutSetEntity(uuid = "sp1", workoutExerciseId = we1, setIndex = 0, weightKg = 10.0, reps = 5, isDone = true)))

        assertNull(service.recomputeForExercise(pullUp.uuid))

        // Log bodyweight 70 kg before session -> effective load = 80 kg, volume = 400 kg
        db.bodyMetricDao().upsert(BodyMetricEntity(uuid = "bm1", recordedAtEpochMs = t1 - 10_000L, weightKg = 70.0))
        val snapPullUp = service.recomputeForExercise(pullUp.uuid)!!
        assertEquals(80.0, snapPullUp.maxWeightKg, 1e-6)
        assertEquals(400.0, snapPullUp.maxVolumeKg, 1e-6)
        assertEquals(OneRepMaxCalculator.brzycki(80.0, 5), snapPullUp.bestE1rmKg, 1e-6)

        // Assisted dip with 20 kg assist at 70 kg BW -> effective load = 50 kg, volume = 500 kg
        val s2 = dao.insertSession(WorkoutSessionEntity(uuid = "dip1", title = "胸", startedAtEpochMs = t1, finishedAtEpochMs = t1, isDraft = false))
        val we2 = dao.insertWorkoutExercise(
            WorkoutExerciseEntity(uuid = "we-d1", sessionId = s2, exerciseId = assistedDip.id, orderIndex = 0, measurementType = MeasurementType.ASSISTED_BODYWEIGHT.name),
        )
        dao.insertSets(listOf(WorkoutSetEntity(uuid = "sd1", workoutExerciseId = we2, setIndex = 0, weightKg = 20.0, reps = 10, isDone = true)))

        val snapDip = service.recomputeForExercise(assistedDip.uuid)!!
        assertEquals(50.0, snapDip.maxWeightKg, 1e-6)
        assertEquals(500.0, snapDip.maxVolumeKg, 1e-6)
    }

    @Test
    fun `recomputeAll removes stale snapshots and incremental delete clears empty exercise`() = runBlocking {
        val dao = db.workoutSessionDao()
        val s1 = dao.insertSession(WorkoutSessionEntity(uuid = "s1", title = "腿", startedAtEpochMs = 1_700_000_000_000L, finishedAtEpochMs = 1_700_000_000_000L, isDraft = false))
        val we1 = dao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we1", sessionId = s1, exerciseId = squat.id, orderIndex = 0))
        dao.insertSets(listOf(WorkoutSetEntity(uuid = "set1", workoutExerciseId = we1, setIndex = 0, weightKg = 100.0, reps = 5, isDone = true)))

        // Insert a stale snapshot for an exercise with no sets
        db.exercisePrDao().upsert(
            com.fitness.core.database.entity.ExercisePrSnapshotEntity(
                exerciseUuid = pullUp.uuid,
                exerciseId = pullUp.id,
                maxWeightKg = 999.0,
            ),
        )

        val rebuilt = service.recomputeAll()
        assertEquals(1, rebuilt.size)
        assertEquals(squat.uuid, rebuilt.first().exerciseUuid)
        assertNull(db.exercisePrDao().findByExerciseUuid(pullUp.uuid))

        // Delete session -> incremental recompute clears snapshot
        dao.deleteSessionByUuid("s1")
        assertNull(service.recomputeForExercise(squat.uuid))
        assertTrue(db.exercisePrDao().getAll().isEmpty())
    }
}
