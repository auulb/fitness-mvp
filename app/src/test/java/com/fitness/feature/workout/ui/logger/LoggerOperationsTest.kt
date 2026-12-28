package com.fitness.feature.workout.ui.logger

import com.fitness.app.backup.PrefillMode
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.database.entity.WorkoutSetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoggerOperationsTest {

    private fun prevSet(
        index: Int,
        weight: Double? = 80.0,
        reps: Int? = 8,
        setType: SetType = SetType.WORKING,
        note: String = "",
    ) = WorkoutSetEntity(
        uuid = "prev-$index",
        workoutExerciseId = 1L,
        setIndex = index,
        setType = setType.name,
        weightKg = weight,
        reps = reps,
        isDone = true,
        note = note,
    )

    private fun block(
        measurementType: MeasurementType = MeasurementType.STRENGTH,
        sets: List<LoggerSetRow>,
    ) = LoggerExerciseBlock(
        uuid = "ex-1",
        exerciseId = 1,
        name = "杠铃卧推",
        bodyPart = "胸",
        equipment = "杠铃",
        measurementType = measurementType,
        unit = WeightUnit.KG,
        barbellWeightKg = 20.0,
        restSeconds = 90,
        pinnedNote = "",
        lottieAsset = "",
        thumbnailAsset = "",
        sets = sets,
    )

    @Test
    fun `cycleSetType cycles W to N to D to F and back to W`() {
        assertEquals(SetType.WORKING, LoggerOperations.cycleSetType(SetType.WARMUP))
        assertEquals(SetType.DROP, LoggerOperations.cycleSetType(SetType.WORKING))
        assertEquals(SetType.FAILURE, LoggerOperations.cycleSetType(SetType.DROP))
        assertEquals(SetType.WARMUP, LoggerOperations.cycleSetType(SetType.FAILURE))
    }

    @Test
    fun `gray placeholder prefill excludes unchecked sets from count and volume`() {
        val rows = LoggerOperations.applyPrefill(
            previousSets = listOf(prevSet(0, 80.0, 10, note = "底端停顿"), prevSet(1, 85.0, 8, note = "注意肩胛")),
            targetCount = 2,
            prefillMode = PrefillMode.GRAY_PLACEHOLDER,
            copySetNotes = false,
        )
        assertEquals(2, rows.size)
        assertNull(rows[0].weightKg)
        assertNull(rows[0].reps)
        assertEquals(80.0, rows[0].placeholderWeightKg!!, 1e-6)
        assertEquals(10, rows[0].placeholderReps)
        assertFalse(rows[0].isDone)
        assertEquals("", rows[0].note)

        val uncheckedSummary = LoggerOperations.computeExerciseVolume(block(sets = rows), userBodyweightKg = null)
        assertEquals(0, uncheckedSummary.completedSetCount)
        assertEquals(0.0, uncheckedSummary.totalVolumeKg, 1e-6)

        // Checking row 0 adopts its gray placeholder values into actual values and counts volume
        val checkedRow0 = LoggerOperations.toggleSetChecked(rows[0])
        assertTrue(checkedRow0.isDone)
        assertEquals(80.0, checkedRow0.weightKg!!, 1e-6)
        assertEquals(10, checkedRow0.reps)

        val afterCheck = LoggerOperations.computeExerciseVolume(
            block(sets = listOf(checkedRow0, rows[1])),
            userBodyweightKg = null,
        )
        assertEquals(1, afterCheck.completedSetCount)
        assertEquals(800.0, afterCheck.totalVolumeKg, 1e-6)
    }

    @Test
    fun `checking edited row preserves edited value instead of placeholder`() {
        val row = LoggerSetRow(
            id = "r0",
            setIndex = 0,
            setType = SetType.WORKING,
            weightKg = 90.0,
            reps = null,
            placeholderWeightKg = 80.0,
            placeholderReps = 10,
            isDone = false,
        )
        val checked = LoggerOperations.toggleSetChecked(row)
        assertEquals(90.0, checked.weightKg!!, 1e-6)
        assertEquals(10, checked.reps)
        assertTrue(checked.isDone)
    }

    @Test
    fun `prefill respects DIRECT_VALUE, NONE, and copySetNotes`() {
        val prev = listOf(prevSet(0, 60.0, 12, note = "慢下快起"))
        val direct = LoggerOperations.applyPrefill(prev, 2, PrefillMode.DIRECT_VALUE, copySetNotes = true)
        assertEquals(60.0, direct[0].weightKg!!, 1e-6)
        assertEquals(12, direct[0].reps)
        assertNull(direct[0].placeholderWeightKg)
        assertEquals("慢下快起", direct[0].note)
        assertFalse(direct[0].isDone)

        val none = LoggerOperations.applyPrefill(prev, 3, PrefillMode.NONE, copySetNotes = true)
        assertEquals(3, none.size)
        assertTrue(none.all { it.weightKg == null && it.placeholderWeightKg == null && it.note.isEmpty() })
    }

    @Test
    fun `syncSetsUpward copies effective weight and reps only to preceding rows`() {
        val rows = listOf(
            LoggerSetRow(id = "0", setIndex = 0, setType = SetType.WARMUP, weightKg = 40.0, reps = 12, isDone = true),
            LoggerSetRow(id = "1", setIndex = 1, setType = SetType.WORKING, weightKg = 60.0, reps = 10, isDone = false),
            LoggerSetRow(id = "2", setIndex = 2, setType = SetType.WORKING, weightKg = 80.0, reps = 8, isDone = false),
            LoggerSetRow(id = "3", setIndex = 3, setType = SetType.WORKING, weightKg = 85.0, reps = 6, isDone = false),
        )
        val synced = LoggerOperations.syncSetsUpward(rows, fromIndex = 2)
        assertEquals(80.0, synced[0].weightKg!!, 1e-6)
        assertEquals(8, synced[0].reps)
        assertEquals(SetType.WARMUP, synced[0].setType)
        assertTrue(synced[0].isDone)

        assertEquals(80.0, synced[1].weightKg!!, 1e-6)
        assertEquals(8, synced[1].reps)
        assertFalse(synced[1].isDone)

        // Row 2 and 3 untouched
        assertEquals(80.0, synced[2].weightKg!!, 1e-6)
        assertEquals(85.0, synced[3].weightKg!!, 1e-6)
        assertEquals(6, synced[3].reps)
    }

    @Test
    fun `syncSetsDownward copies effective weight and reps only to subsequent rows`() {
        val rows = listOf(
            LoggerSetRow(id = "0", setIndex = 0, setType = SetType.WARMUP, weightKg = 40.0, reps = 12, isDone = true),
            LoggerSetRow(id = "1", setIndex = 1, setType = SetType.WORKING, weightKg = null, reps = null, placeholderWeightKg = 75.0, placeholderReps = 9, isDone = false),
            LoggerSetRow(id = "2", setIndex = 2, setType = SetType.WORKING, weightKg = 60.0, reps = 10, isDone = false),
            LoggerSetRow(id = "3", setIndex = 3, setType = SetType.DROP, weightKg = 50.0, reps = 12, isDone = false),
        )
        val synced = LoggerOperations.syncSetsDownward(rows, fromIndex = 1)
        // Row 0 untouched
        assertEquals(40.0, synced[0].weightKg!!, 1e-6)
        assertEquals(12, synced[0].reps)
        // Row 1 unchanged
        assertNull(synced[1].weightKg)
        // Rows 2 & 3 updated from row 1's effective values (75 x 9)
        assertEquals(75.0, synced[2].weightKg!!, 1e-6)
        assertEquals(9, synced[2].reps)
        assertEquals(75.0, synced[3].weightKg!!, 1e-6)
        assertEquals(9, synced[3].reps)
        assertEquals(SetType.DROP, synced[3].setType)
    }

    @Test
    fun `weighted and assisted bodyweight use BodyweightVolumeCalculator and report missing bodyweight`() {
        val weightedSet = LoggerSetRow(id = "w1", setIndex = 0, setType = SetType.WORKING, weightKg = 10.0, reps = 10, isDone = true)
        val missingWeighted = LoggerOperations.computeExerciseVolume(
            block(MeasurementType.WEIGHTED_BODYWEIGHT, listOf(weightedSet)),
            userBodyweightKg = null,
        )
        assertEquals(1, missingWeighted.completedSetCount)
        assertEquals(0.0, missingWeighted.totalVolumeKg, 1e-6)
        assertTrue(missingWeighted.hasUnavailableBodyweightVolume)
        assertTrue(missingWeighted.unavailableHint!!.contains("体重"))

        val validWeighted = LoggerOperations.computeExerciseVolume(
            block(MeasurementType.WEIGHTED_BODYWEIGHT, listOf(weightedSet)),
            userBodyweightKg = 70.0,
        )
        assertFalse(validWeighted.hasUnavailableBodyweightVolume)
        assertEquals(800.0, validWeighted.totalVolumeKg, 1e-6) // (70 + 10) * 10

        val assistedSet = LoggerSetRow(id = "a1", setIndex = 0, setType = SetType.WORKING, weightKg = 20.0, reps = 8, isDone = true)
        val validAssisted = LoggerOperations.computeExerciseVolume(
            block(MeasurementType.ASSISTED_BODYWEIGHT, listOf(assistedSet)),
            userBodyweightKg = 70.0,
        )
        assertEquals(400.0, validAssisted.totalVolumeKg, 1e-6) // (70 - 20) * 8

        val missingAssisted = LoggerOperations.computeExerciseVolume(
            block(MeasurementType.ASSISTED_BODYWEIGHT, listOf(assistedSet)),
            userBodyweightKg = 0.0,
        )
        assertTrue(missingAssisted.hasUnavailableBodyweightVolume)
    }

    @Test
    fun `warmup sets count in completed sets but not volume`() {
        val rows = listOf(
            LoggerSetRow(id = "0", setIndex = 0, setType = SetType.WARMUP, weightKg = 40.0, reps = 10, isDone = true),
            LoggerSetRow(id = "1", setIndex = 1, setType = SetType.WORKING, weightKg = 80.0, reps = 8, isDone = true),
        )
        val summary = LoggerOperations.computeExerciseVolume(block(sets = rows), userBodyweightKg = null)
        assertEquals(2, summary.completedSetCount)
        assertEquals(640.0, summary.totalVolumeKg, 1e-6)
    }

    @Test
    fun `duplicate delete restore and clear behave deterministically`() {
        val rows = listOf(
            LoggerSetRow(id = "a", setIndex = 0, setType = SetType.WORKING, weightKg = 60.0, reps = 10, side = SetSide.LEFT, feel = SetFeel.NORMAL, rpe = 8.0, note = "稳", isDone = true),
            LoggerSetRow(id = "b", setIndex = 1, setType = SetType.WORKING, weightKg = 65.0, reps = 8, isDone = false),
        )
        val duped = LoggerOperations.duplicateSet(rows, 0)
        assertEquals(3, duped.size)
        assertNotEquals(duped[0].id, duped[1].id)
        assertEquals(60.0, duped[1].weightKg!!, 1e-6)
        assertFalse(duped[1].isDone)
        assertEquals(listOf(0, 1, 2), duped.map { it.setIndex })

        val (afterDel, removed) = LoggerOperations.deleteSet(duped, 1)
        assertEquals(2, afterDel.size)
        assertEquals(duped[1].id, removed!!.id)
        assertEquals(listOf(0, 1), afterDel.map { it.setIndex })

        val restored = LoggerOperations.restoreSet(afterDel, 1, removed)
        assertEquals(3, restored.size)
        assertEquals(removed.id, restored[1].id)
        assertEquals(listOf(0, 1, 2), restored.map { it.setIndex })

        val cleared = LoggerOperations.clearSetValues(rows[0])
        assertNull(cleared.weightKg)
        assertNull(cleared.reps)
        assertNull(cleared.rpe)
        assertNull(cleared.feel)
        assertEquals("", cleared.note)
        assertFalse(cleared.isDone)
        assertEquals(SetSide.LEFT, cleared.side)
    }

    @Test
    fun `keyboard digit buffer enforces single decimal and clean backspace`() {
        assertEquals("8", LoggerOperations.applyKeyboardDigit("", "8", allowDecimal = true))
        assertEquals("82", LoggerOperations.applyKeyboardDigit("8", "2", allowDecimal = true))
        assertEquals("82.", LoggerOperations.applyKeyboardDigit("82", ".", allowDecimal = true))
        assertEquals("82.", LoggerOperations.applyKeyboardDigit("82.", ".", allowDecimal = true))
        assertEquals("82.5", LoggerOperations.applyKeyboardDigit("82.", "5", allowDecimal = true))
        assertEquals("82.", LoggerOperations.applyKeyboardDigit("82.5", "BACKSPACE", allowDecimal = true))
        assertEquals("0.", LoggerOperations.applyKeyboardDigit("", ".", allowDecimal = true))
        assertEquals("5", LoggerOperations.applyKeyboardDigit("0", "5", allowDecimal = true))
        assertEquals("12", LoggerOperations.applyKeyboardDigit("12", ".", allowDecimal = false))
        assertEquals("", LoggerOperations.applyKeyboardDigit("82.5", "CLEAR", allowDecimal = true))
    }

    @Test
    fun `weight unit converter round-trips kg and lbs`() {
        val lbs = WeightUnitConverter.kgToDisplay(100.0, WeightUnit.LBS)
        assertEquals(220.46, lbs, 0.1)
        val backToKg = WeightUnitConverter.displayToKg(lbs, WeightUnit.LBS)
        assertEquals(100.0, backToKg, 0.05)
        assertEquals(100.0, WeightUnitConverter.kgToDisplay(100.0, WeightUnit.KG), 1e-6)
    }
}
