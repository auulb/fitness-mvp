package com.fitness.core.database.stats

import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.entity.computeSetVolumeKg
import com.fitness.core.database.entity.computeSetVolumeKgOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyweightVolumeCalculatorTest {

    private fun workingSet(
        weightKg: Double? = null,
        reps: Int? = 10,
        setType: SetType = SetType.WORKING,
        isDone: Boolean = true,
    ) = WorkoutSetEntity(
        uuid = "set-1",
        workoutExerciseId = 1L,
        setIndex = 1,
        setType = setType.name,
        weightKg = weightKg,
        reps = reps,
        isDone = isDone,
    )

    @Test
    fun `weighted bodyweight computes (bodyweight + added) x reps when bodyweight is logged`() {
        val set = workingSet(weightKg = 15.0, reps = 8)
        val result = BodyweightVolumeCalculator.evaluate(
            measurementType = MeasurementType.WEIGHTED_BODYWEIGHT,
            set = set,
            userBodyweightKg = 72.5,
        )
        assertTrue(result is VolumeResult.Computed)
        val computed = result as VolumeResult.Computed
        assertEquals(87.5, computed.effectiveLoadKg, 0.0001)
        assertEquals(700.0, computed.volumeKg, 0.0001)
        assertEquals(8, computed.reps)
        assertEquals(700.0, computeSetVolumeKgOrNull(MeasurementType.WEIGHTED_BODYWEIGHT, set, 72.5)!!, 0.0001)
        assertEquals(700.0, computeSetVolumeKg(MeasurementType.WEIGHTED_BODYWEIGHT, set, 72.5), 0.0001)
    }

    @Test
    fun `assisted bodyweight computes max(0, bodyweight - assist) x reps and clamps at zero`() {
        val set = workingSet(weightKg = 25.0, reps = 10)
        val normal = BodyweightVolumeCalculator.evaluate(
            measurementType = MeasurementType.ASSISTED_BODYWEIGHT,
            set = set,
            userBodyweightKg = 70.0,
        ) as VolumeResult.Computed
        assertEquals(45.0, normal.effectiveLoadKg, 0.0001)
        assertEquals(450.0, normal.volumeKg, 0.0001)

        val overAssisted = BodyweightVolumeCalculator.evaluate(
            measurementType = MeasurementType.ASSISTED_BODYWEIGHT,
            set = workingSet(weightKg = 90.0, reps = 12),
            userBodyweightKg = 70.0,
        ) as VolumeResult.Computed
        assertEquals(0.0, overAssisted.effectiveLoadKg, 0.0001)
        assertEquals(0.0, overAssisted.volumeKg, 0.0001)
    }

    @Test
    fun `weighted and assisted bodyweight return NeedsBodyweight instead of guessing default when missing or invalid`() {
        val weightedSet = workingSet(weightKg = 20.0, reps = 8)
        val assistedSet = workingSet(weightKg = 15.0, reps = 10)

        for (badBw in listOf(null, 0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val wRes = BodyweightVolumeCalculator.evaluate(MeasurementType.WEIGHTED_BODYWEIGHT, weightedSet, badBw)
            assertTrue("Expected NeedsBodyweight for weighted with bw=$badBw", wRes is VolumeResult.NeedsBodyweight)
            val wNeeds = wRes as VolumeResult.NeedsBodyweight
            assertEquals(8, wNeeds.reps)
            assertEquals(20.0, wNeeds.loadKg, 0.0001)
            assertNull(computeSetVolumeKgOrNull(MeasurementType.WEIGHTED_BODYWEIGHT, weightedSet, badBw))
            assertEquals(0.0, computeSetVolumeKg(MeasurementType.WEIGHTED_BODYWEIGHT, weightedSet, badBw), 0.0001)

            val aRes = BodyweightVolumeCalculator.evaluate(MeasurementType.ASSISTED_BODYWEIGHT, assistedSet, badBw)
            assertTrue("Expected NeedsBodyweight for assisted with bw=$badBw", aRes is VolumeResult.NeedsBodyweight)
            val aNeeds = aRes as VolumeResult.NeedsBodyweight
            assertEquals(10, aNeeds.reps)
            assertEquals(15.0, aNeeds.loadKg, 0.0001)
            assertNull(computeSetVolumeKgOrNull(MeasurementType.ASSISTED_BODYWEIGHT, assistedSet, badBw))
            assertEquals(0.0, computeSetVolumeKg(MeasurementType.ASSISTED_BODYWEIGHT, assistedSet, badBw), 0.0001)
        }
    }

    @Test
    fun `warmup, undone, zero-rep, and non-weighted types are not applicable`() {
        val warmup = workingSet(weightKg = 10.0, reps = 10, setType = SetType.WARMUP)
        val undone = workingSet(weightKg = 10.0, reps = 10, isDone = false)
        val zeroReps = workingSet(weightKg = 10.0, reps = 0)
        val cardio = workingSet(weightKg = 10.0, reps = 10)

        assertEquals(VolumeResult.NotApplicable, BodyweightVolumeCalculator.evaluate(MeasurementType.WEIGHTED_BODYWEIGHT, warmup, null))
        assertEquals(VolumeResult.NotApplicable, BodyweightVolumeCalculator.evaluate(MeasurementType.ASSISTED_BODYWEIGHT, undone, null))
        assertEquals(VolumeResult.NotApplicable, BodyweightVolumeCalculator.evaluate(MeasurementType.WEIGHTED_BODYWEIGHT, zeroReps, 70.0))
        assertEquals(VolumeResult.NotApplicable, BodyweightVolumeCalculator.evaluate(MeasurementType.CARDIO, cardio, 70.0))

        assertEquals(0.0, computeSetVolumeKgOrNull(MeasurementType.WEIGHTED_BODYWEIGHT, warmup, null)!!, 0.0001)
        assertEquals(0.0, computeSetVolumeKgOrNull(MeasurementType.STRENGTH, undone, null)!!, 0.0001)
    }

    @Test
    fun `strength computes weight x reps regardless of bodyweight`() {
        val set = workingSet(weightKg = 100.0, reps = 5)
        val result = BodyweightVolumeCalculator.evaluate(MeasurementType.STRENGTH, set, userBodyweightKg = null)
        assertEquals(VolumeResult.Computed(volumeKg = 500.0, effectiveLoadKg = 100.0, reps = 5), result)
        assertEquals(500.0, computeSetVolumeKgOrNull(MeasurementType.STRENGTH, set, null)!!, 0.0001)
    }

    @Test
    fun `formatLabel shows reps and added or assist load when bodyweight is missing`() {
        val weightedLabel = BodyweightVolumeCalculator.formatUnavailableHint(
            VolumeResult.NeedsBodyweight(MeasurementType.WEIGHTED_BODYWEIGHT, reps = 8, loadKg = 15.0),
        )
        assertTrue(weightedLabel.contains("+15"))
        assertTrue(weightedLabel.contains("8"))
        assertTrue(weightedLabel.contains("体重"))

        val assistedLabel = BodyweightVolumeCalculator.formatUnavailableHint(
            VolumeResult.NeedsBodyweight(MeasurementType.ASSISTED_BODYWEIGHT, reps = 10, loadKg = 20.0),
        )
        assertTrue(assistedLabel.contains("-20"))
        assertTrue(assistedLabel.contains("10"))
        assertTrue(assistedLabel.contains("体重"))
    }
}
