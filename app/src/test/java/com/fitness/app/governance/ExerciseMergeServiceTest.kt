package com.fitness.app.governance

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.database.entity.HiitTemplateEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.PlanDay
import com.fitness.core.database.entity.PlanExerciseItem
import com.fitness.core.database.entity.SupersetGroupEntity
import com.fitness.core.database.entity.SupersetGroupItemEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.pr.PrSnapshotService
import com.fitness.feature.tools.hiit.HiitExerciseListStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExerciseMergeServiceTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var prService: PrSnapshotService
    private lateinit var hiitStore: HiitExerciseListStore
    private lateinit var mergeService: ExerciseMergeService
    private val json = Json { ignoreUnknownKeys = true }

    private fun makeExercise(
        id: Int,
        uuid: String,
        name: String,
        alts: String = "",
        subs: String = "[]",
        isCustom: Boolean = false,
    ) = ExerciseEntity(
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
        substitutionIdsJson = subs,
        uuid = uuid,
        measurementType = MeasurementType.STRENGTH.name,
        isCustom = isCustom,
        alternativeExerciseUuids = alts,
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_hiit_meta", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val holder = DatabaseHolder(context) { db }
        prService = PrSnapshotService(holder)
        hiitStore = HiitExerciseListStore(context)
        mergeService = ExerciseMergeService(holder, prService, hiitStore)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `merge rejects self-merge`() = runBlocking {
        val target = makeExercise(1, "uuid-target", "杠铃卧推")
        db.exerciseDao().upsert(target)

        val result = mergeService.merge("uuid-target", "uuid-target")
        assertTrue(result.isFailure)
    }

    @Test
    fun `merge redirects all references, deduplicates, archives source, and rebuilds target PR`() = runBlocking {
        val target = makeExercise(1, "uuid-target", "杠铃卧推", alts = "uuid-source,uuid-other", subs = "[2,3]")
        val source = makeExercise(2, "uuid-source", "平板杠铃卧推", isCustom = true)
        val other = makeExercise(3, "uuid-other", "哑铃卧推", alts = "uuid-source,uuid-target", subs = "[2,1]")
        db.exerciseDao().insertAll(listOf(target, source, other))

        // Workout history: target had 90x5, source had 110x5 (should become target's new PR!)
        val s1 = db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(
                uuid = "s1",
                title = "Chest 1",
                startedAtEpochMs = 1_700_000_000_000L,
                finishedAtEpochMs = 1_700_000_100_000L,
                isDraft = false,
            ),
        )
        val weTarget = db.workoutSessionDao().insertWorkoutExercise(
            WorkoutExerciseEntity(uuid = "we-t", sessionId = s1, exerciseId = target.id, orderIndex = 0),
        )
        db.workoutSessionDao().insertSets(
            listOf(WorkoutSetEntity(uuid = "st-1", workoutExerciseId = weTarget, setIndex = 0, weightKg = 90.0, reps = 5, isDone = true)),
        )

        val s2 = db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(
                uuid = "s2",
                title = "Chest 2",
                startedAtEpochMs = 1_700_100_000_000L,
                finishedAtEpochMs = 1_700_100_100_000L,
                isDraft = false,
            ),
        )
        val weSource = db.workoutSessionDao().insertWorkoutExercise(
            WorkoutExerciseEntity(uuid = "we-s", sessionId = s2, exerciseId = source.id, orderIndex = 0),
        )
        db.workoutSessionDao().insertSets(
            listOf(WorkoutSetEntity(uuid = "ss-1", workoutExerciseId = weSource, setIndex = 0, weightKg = 110.0, reps = 5, isDone = true)),
        )

        // Pre-seed stale PR snapshot for source
        db.exercisePrDao().upsert(ExercisePrSnapshotEntity(exerciseUuid = source.uuid, exerciseId = source.id, maxWeightKg = 110.0))

        // Superset containing BOTH source and target (must deduplicate to target once!)
        val groupId = db.supersetDao().insertGroup(SupersetGroupEntity(uuid = "sg-1", name = "Chest SS"))
        db.supersetDao().insertItems(
            listOf(
                SupersetGroupItemEntity(groupId = groupId, exerciseUuid = source.uuid, orderIndex = 0),
                SupersetGroupItemEntity(groupId = groupId, exerciseUuid = target.uuid, orderIndex = 1),
                SupersetGroupItemEntity(groupId = groupId, exerciseUuid = other.uuid, orderIndex = 2),
            ),
        )

        // Training plan referencing source.id
        val daysJson = json.encodeToString(
            ListSerializer(PlanDay.serializer()),
            listOf(PlanDay(1, "Push", listOf(PlanExerciseItem(source.id, 4, 8, 90)))),
        )
        db.planDao().upsert(
            TrainingPlanEntity(
                id = 10,
                slug = "p10",
                name = "Test Plan",
                goal = "MUSCLE",
                location = "GYM",
                difficulty = "BEGINNER",
                durationWeeks = 4,
                sessionsPerWeek = 3,
                estimatedMinutes = 45,
                targetAudience = "all",
                requiredTier = "FREE",
                daysJson = daysJson,
                uuid = "plan-10",
                isCustom = true,
            ),
        )

        // Exercise preset pack referencing source.uuid & target.uuid
        db.periodizationDao().upsertPresetPack(
            ExercisePresetPackEntity(
                uuid = "pack-1",
                name = "Push Pack",
                exerciseUuidsJson = json.encodeToString(ListSerializer(String.serializer()), listOf(source.uuid, target.uuid, other.uuid)),
            ),
        )

        // HIIT template storing source.nameZh & source.uuid
        db.toolDao().upsertHiitTemplate(HiitTemplateEntity(uuid = "hiit-1", name = "HIIT A", rounds = 2))
        hiitStore.saveExercises("hiit-1", listOf(source.nameZh, source.uuid))

        val mergeResult = mergeService.merge(source.uuid, target.uuid, nowEpochMs = 1_700_200_000_000L).getOrThrow()

        assertEquals(1, mergeResult.workoutExercisesMigrated)
        assertEquals(2, mergeResult.alternativesUpdated)
        assertEquals(2, mergeResult.substitutionsUpdated)
        assertEquals(1, mergeResult.supersetItemsUpdated)
        assertEquals(1, mergeResult.plansUpdated)
        assertEquals(1, mergeResult.presetPacksUpdated)
        assertEquals(1, mergeResult.hiitTemplatesUpdated)

        // Zero dangling workout_exercises
        assertTrue(db.exercisePrDao().getWorkoutExercisesByExerciseId(source.id).isEmpty())
        assertEquals(2, db.exercisePrDao().getWorkoutExercisesByExerciseId(target.id).size)

        // Alternatives & substitutions deduplicated without self-reference
        val updatedTarget = db.exerciseDao().findByUuid(target.uuid)!!
        assertEquals("uuid-other", updatedTarget.alternativeExerciseUuids)
        assertEquals("[3]", updatedTarget.substitutionIdsJson)
        val updatedOther = db.exerciseDao().findByUuid(other.uuid)!!
        assertEquals("uuid-target", updatedOther.alternativeExerciseUuids)
        assertEquals("[1]", updatedOther.substitutionIdsJson)

        // Superset deduplicated & re-indexed
        val ssItems = db.supersetDao().getItemsForGroup(groupId)
        assertEquals(listOf(target.uuid, other.uuid), ssItems.map { it.exerciseUuid })
        assertEquals(listOf(0, 1), ssItems.map { it.orderIndex })

        // Training plan redirected
        val updatedPlan = db.planDao().findByUuid("plan-10")!!
        assertEquals(target.id, updatedPlan.days.first().exercises.first().exerciseId)

        // Preset pack redirected & deduplicated
        val updatedPack = db.periodizationDao().findPresetPackByUuid("pack-1")!!
        val packUuids = json.decodeFromString(ListSerializer(String.serializer()), updatedPack.exerciseUuidsJson)
        assertEquals(listOf(target.uuid, other.uuid), packUuids)

        // HIIT template redirected
        val hiitList = hiitStore.loadExercises("hiit-1", 2)
        assertEquals(listOf(target.nameZh, target.uuid), hiitList)

        // Source soft-archived & PR snapshot removed; target PR rebuilt with merged 110 kg
        val updatedSource = db.exerciseDao().findByUuid(source.uuid)!!
        assertTrue(updatedSource.isArchived)
        assertFalse(updatedTarget.isArchived)
        assertNull(db.exercisePrDao().findByExerciseUuid(source.uuid))

        val targetPr = db.exercisePrDao().findByExerciseUuid(target.uuid)
        assertNotNull(targetPr)
        assertEquals(110.0, targetPr!!.maxWeightKg, 1e-6)
        assertEquals(550.0, targetPr.maxVolumeKg, 1e-6)
    }
}
