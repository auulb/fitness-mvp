package com.fitness.app.governance

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.pr.PrSnapshotService
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataHealthServiceTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var prService: PrSnapshotService
    private lateinit var healthService: DataHealthService
    private val zoneId = ZoneId.of("Asia/Shanghai")

    private fun makeExercise(id: Int, uuid: String, name: String, isCustom: Boolean = false) = ExerciseEntity(
        id = id,
        slug = "ex_$id",
        nameZh = name,
        bodyPart = "胸部",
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
        uuid = uuid,
        measurementType = MeasurementType.STRENGTH.name,
        isCustom = isCustom,
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val holder = DatabaseHolder(context) { db }
        prService = PrSnapshotService(holder)
        healthService = DataHealthService(holder, prService)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `scan detects empty strength sessions, abnormal sets, orphans, duplicates while ignoring REST, CARDIO, HIIT and drafts`() = runBlocking {
        db.exerciseDao().insertAll(
            listOf(
                makeExercise(1, "ex-1", "杠铃卧推", isCustom = false),
                makeExercise(2, "ex-2", "杠铃卧推", isCustom = true),
            ),
        )

        val day1 = LocalDate.of(2025, 5, 10).atTime(10, 0).atZone(zoneId).toInstant().toEpochMilli()
        val day2 = LocalDate.of(2025, 5, 11).atTime(10, 0).atZone(zoneId).toInstant().toEpochMilli()
        val day3 = LocalDate.of(2025, 5, 12).atTime(10, 0).atZone(zoneId).toInstant().toEpochMilli()

        // Valid session (2 sets: 100x5 + 80x10 = 1300 kg)
        val validId = db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(uuid = "valid-s", title = "Valid", startedAtEpochMs = day1, finishedAtEpochMs = day1 + 1000, isDraft = false),
        )
        val validWe = db.workoutSessionDao().insertWorkoutExercise(
            WorkoutExerciseEntity(uuid = "valid-we", sessionId = validId, exerciseId = 1, orderIndex = 0),
        )
        db.workoutSessionDao().insertSets(
            listOf(
                WorkoutSetEntity(uuid = "vs-1", workoutExerciseId = validWe, setIndex = 0, weightKg = 100.0, reps = 5, isDone = true),
                WorkoutSetEntity(uuid = "vs-2", workoutExerciseId = validWe, setIndex = 1, weightKg = 80.0, reps = 10, isDone = true),
            ),
        )

        // Valid session 2 (for streak = 2 days across day1 & day2)
        val s2 = db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(uuid = "valid-s2", title = "Valid 2", startedAtEpochMs = day2, finishedAtEpochMs = day2 + 1000, isDraft = false),
        )
        val we2 = db.workoutSessionDao().insertWorkoutExercise(
            WorkoutExerciseEntity(uuid = "valid-we2", sessionId = s2, exerciseId = 1, orderIndex = 0),
        )
        db.workoutSessionDao().insertSets(
            listOf(WorkoutSetEntity(uuid = "vs-3", workoutExerciseId = we2, setIndex = 0, weightKg = 60.0, reps = 10, isDone = true)),
        )

        // Empty completed STRENGTH session (MUST flag)
        db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(uuid = "empty-s", title = "Empty", startedAtEpochMs = day3, finishedAtEpochMs = day3, isDraft = false, sessionType = "STRENGTH"),
        )

        // REST, CARDIO, HIIT, and DRAFT sessions (MUST ignore!)
        db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(uuid = "rest-s", title = "Rest", startedAtEpochMs = day3, finishedAtEpochMs = day3, isDraft = false, sessionType = "REST"),
        )
        db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(uuid = "cardio-s", title = "Run", startedAtEpochMs = day3, finishedAtEpochMs = day3, durationSec = 1800, isDraft = false, sessionType = "CARDIO"),
        )
        db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(uuid = "hiit-s", title = "Tabata", startedAtEpochMs = day3, finishedAtEpochMs = day3, durationSec = 600, isDraft = false, sessionType = "HIIT"),
        )
        db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(uuid = "draft-s", title = "Draft", startedAtEpochMs = day3, isDraft = true, sessionType = "STRENGTH"),
        )

        // Abnormal set inside valid session 2
        db.workoutSessionDao().insertSets(
            listOf(WorkoutSetEntity(uuid = "bad-set", workoutExerciseId = we2, setIndex = 1, weightKg = -20.0, reps = -3, rpe = 12.5, isDone = false)),
        )

        // Orphaned records via raw SQL with foreign keys temporarily disabled
        val wdb = db.openHelper.writableDatabase
        wdb.execSQL("PRAGMA foreign_keys = OFF")
        wdb.execSQL(
            "INSERT INTO workout_exercises (uuid, session_id, exercise_id, order_index, unit, measurement_type, rest_sec, note, updated_at) " +
                "VALUES ('orphan-we', 9999, 1, 0, 'KG', 'STRENGTH', 90, '', 0)",
        )
        wdb.execSQL(
            "INSERT INTO workout_sets (uuid, workout_exercise_id, set_index, set_type, is_done, side, note, updated_at) " +
                "VALUES ('orphan-ws', 8888, 0, 'WORKING', 0, 'BOTH', '', 0)",
        )
        wdb.execSQL("PRAGMA foreign_keys = ON")

        val report = healthService.scan()
        assertEquals(listOf("empty-s"), report.emptyCompletedSessions.map { it.sessionUuid })
        assertEquals(listOf("bad-set"), report.abnormalSets.map { it.setUuid })
        assertEquals(listOf("orphan-we"), report.orphanedWorkoutExercises.map { it.uuid })
        assertEquals(listOf("orphan-ws"), report.orphanedSets.map { it.uuid })
        assertEquals(1, report.duplicateExerciseGroups.size)
        assertEquals("ex-1", report.duplicateExerciseGroups.first().targetUuid)
        assertEquals(listOf("ex-2"), report.duplicateExerciseGroups.first().sourceUuids)

        // Safe cleanup: delete empty + orphans, clamp abnormal set
        val cleanupResult = healthService.cleanup(
            DataCleanupOptions(
                deleteEmptySessions = true,
                fixAbnormalSets = AbnormalSetFixMode.CLAMP,
                deleteOrphanedRecords = true,
            ),
        )
        assertEquals(1, cleanupResult.emptySessionsDeleted)
        assertEquals(1, cleanupResult.abnormalSetsFixed)
        assertEquals(1, cleanupResult.orphanedExercisesDeleted)
        assertEquals(1, cleanupResult.orphanedSetsDeleted)

        // Verify clamped row & intact valid sessions
        val cleanedSets = db.workoutSessionDao().getSetsForExercise(we2)
        val fixedBad = cleanedSets.first { it.uuid == "bad-set" }
        assertEquals(0.0, fixedBad.weightKg!!, 1e-6)
        assertEquals(0, fixedBad.reps)
        assertEquals(10.0, fixedBad.rpe!!, 1e-6)

        val afterScan = healthService.scan()
        assertTrue(afterScan.emptyCompletedSessions.isEmpty())
        assertTrue(afterScan.abnormalSets.isEmpty())
        assertTrue(afterScan.orphanedWorkoutExercises.isEmpty())
        assertTrue(afterScan.orphanedSets.isEmpty())

        // Rebuild caches (anchor at day3 -> day2 + day1 = 2-day streak, volume = 1300 + 600 = 1900)
        val rebuilt = healthService.rebuildCaches(nowEpochMs = day3, zoneId = zoneId)
        assertEquals(1, rebuilt.rebuiltPrCount)
        assertEquals(4, rebuilt.completedSessionCount) // valid-s, valid-s2, cardio-s, hiit-s (REST ignored)
        assertEquals(1900.0, rebuilt.totalVolumeKg, 1e-6)
        assertEquals(3, rebuilt.currentStreakDays) // day3 has cardio/hiit, day2 valid-s2, day1 valid-s!
    }
}
