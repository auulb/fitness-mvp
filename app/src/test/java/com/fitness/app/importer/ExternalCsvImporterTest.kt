package com.fitness.app.importer

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.pr.PrSnapshotService
import com.fitness.core.tools.OneRepMaxCalculator
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExternalCsvImporterTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var prService: PrSnapshotService
    private lateinit var importer: ExternalCsvImporter
    private val zoneId = ZoneId.of("Asia/Shanghai")

    private val bench = ExerciseEntity(
        id = 1,
        slug = "barbell-bench-press",
        nameZh = "杠铃卧推",
        bodyPart = "胸部",
        equipment = "杠铃",
        difficulty = 2,
        isFree = true,
        defaultSets = 4,
        defaultReps = 8,
        restSeconds = 90,
        stepsJson = "[]",
        mistakesJson = "[]",
        breathingTip = "",
        lottieAsset = "",
        thumbnailAsset = "",
        substitutionIdsJson = "[]",
        uuid = "ex-bench",
        measurementType = MeasurementType.STRENGTH.name,
    )

    private val squat = ExerciseEntity(
        id = 2,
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

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val holder = DatabaseHolder(context) { db }
        prService = PrSnapshotService(holder)
        importer = ExternalCsvImporter(holder, prService)
        runBlocking {
            db.exerciseDao().insertAll(listOf(bench, squat))
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `preview detects matched vs unmatched exercises, supports manual map and auto-create, rebuilds PR`() = runBlocking {
        val csv = """
            title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe
            Push A,2025-01-12 14:30,2025-01-12 15:30,Good,杠铃卧推,,,0,warmup,60,10,,,6
            Push A,2025-01-12 14:30,2025-01-12 15:30,Good,杠铃卧推,,,1,normal,100,5,,,8.5
            Push A,2025-01-12 14:30,2025-01-12 15:30,Good,BB Squat,,,0,normal,120,5,,,9
            Push A,2025-01-12 14:30,2025-01-12 15:30,Good,Cable Lateral Raise,,,0,normal,10,15,,,8
        """.trimIndent()

        val preview = importer.preview(csv, zoneId).getOrThrow()
        assertEquals(ExternalCsvSource.HEVY, preview.source)
        assertEquals(4, preview.totalRows)
        assertEquals(1, preview.distinctSessions)
        assertEquals(0, preview.duplicateSessionCount)
        assertEquals(mapOf("杠铃卧推" to bench.uuid), preview.matchedExercises)
        assertEquals(listOf("BB Squat", "Cable Lateral Raise"), preview.unmatchedExercises)

        val result = importer.import(
            preview = preview,
            resolutions = mapOf(
                "BB Squat" to ExerciseResolution.MapExisting(squat.uuid),
                "Cable Lateral Raise" to ExerciseResolution.CreateCustom(
                    nameZh = "绳索侧平举",
                    bodyPart = "肩部",
                    equipment = "绳索",
                    measurementType = MeasurementType.STRENGTH,
                ),
            ),
            autoCreateUnmatched = false,
            nowEpochMs = 1_740_000_000_000L,
        )

        assertEquals(1, result.sessionsImported)
        assertEquals(0, result.sessionsSkippedAsDuplicate)
        assertEquals(1, result.exercisesCreated)
        assertEquals(3, result.workoutExercisesInserted)
        assertEquals(4, result.setsInserted)
        assertEquals(3, result.rebuiltPrCount)

        // Custom exercise created
        val customExercises = db.exerciseDao().getCustomExercises()
        assertEquals(1, customExercises.size)
        assertEquals("绳索侧平举", customExercises.first().nameZh)
        assertTrue(customExercises.first().isCustom)

        // PR snapshots rebuilt (warmup 60x10 excluded from bench PR!)
        val benchPr = db.exercisePrDao().findByExerciseUuid(bench.uuid)
        assertNotNull(benchPr)
        assertEquals(100.0, benchPr!!.maxWeightKg, 1e-6)
        assertEquals(500.0, benchPr.maxVolumeKg, 1e-6)
        assertEquals(OneRepMaxCalculator.brzycki(100.0, 5), benchPr.bestE1rmKg, 1e-6)

        val squatPr = db.exercisePrDao().findByExerciseUuid(squat.uuid)
        assertNotNull(squatPr)
        assertEquals(120.0, squatPr!!.maxWeightKg, 1e-6)
    }

    @Test
    fun `re-importing identical CSV is idempotent and creates zero duplicates`() = runBlocking {
        val csv = """
            Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE
            2025-02-01 09:00:00,Leg Day,1h 0m,杠铃深蹲,1,100,8,0,0,,solid,8
            2025-02-01 09:00:00,Leg Day,1h 0m,杠铃深蹲,2,100,8,0,0,,solid,8.5
        """.trimIndent()

        val firstPreview = importer.preview(csv, zoneId).getOrThrow()
        assertEquals(0, firstPreview.duplicateSessionCount)
        val firstResult = importer.import(firstPreview)
        assertEquals(1, firstResult.sessionsImported)
        assertEquals(2, firstResult.setsInserted)

        val secondPreview = importer.preview(csv, zoneId).getOrThrow()
        assertEquals(1, secondPreview.duplicateSessionCount)
        val secondResult = importer.import(secondPreview)
        assertEquals(0, secondResult.sessionsImported)
        assertEquals(1, secondResult.sessionsSkippedAsDuplicate)
        assertEquals(0, secondResult.setsInserted)

        assertEquals(1, db.workoutSessionDao().getAllSessions().size)
    }

    @Test
    fun `autoCreateUnmatched creates custom exercise for unmapped Chinese CSV names`() = runBlocking {
        val csv = "\uFEFF" + """
            日期,训练名称,动作,组序号,组类型,重量,次数,备注,RPE
            2025-03-05 20:00,背部训练,自创划船动作,1,正式,50,12,顶峰停顿,8
        """.trimIndent()

        val preview = importer.preview(csv, zoneId).getOrThrow()
        assertEquals(ExternalCsvSource.XUNJI, preview.source)
        assertEquals(listOf("自创划船动作"), preview.unmatchedExercises)

        val result = importer.import(preview, autoCreateUnmatched = true)
        assertEquals(1, result.sessionsImported)
        assertEquals(1, result.exercisesCreated)
        assertEquals(1, result.rebuiltPrCount)
        assertTrue(db.exerciseDao().getCustomExercises().any { it.nameZh == "自创划船动作" })
    }
}
