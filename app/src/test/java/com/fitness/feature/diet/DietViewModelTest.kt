package com.fitness.feature.diet

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.BodyMetricEntity
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DietViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var prefsStore: DietPreferencesStore
    private lateinit var viewModel: DietViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_diet_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsStore = DietPreferencesStore(context)
        viewModel = DietViewModel(
            appContext = context,
            dietDao = db.dietDao(),
            bodyMetricDao = db.bodyMetricDao(),
            dietPrefsStore = prefsStore,
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun drain() {
        shadowOf(Looper.getMainLooper()).idle()
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private suspend fun awaitUntil(label: String, timeoutMs: Long = 5_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            drain()
            if (predicate()) return
            Thread.sleep(10L)
        }
        drain()
        assertTrue("Timed out waiting for: $label", predicate())
    }

    @Test
    fun `quick log entry defaults blank name, auto-computes kcal, edits and deletes cleanly`() = runTest {
        awaitUntil("default templates seeded") { db.dietDao().getAllCarbCycleTemplates().size == 3 }

        viewModel.quickLogEntry(
            existingId = null,
            existingUuid = null,
            mealType = MealType.BREAKFAST,
            nameInput = "   ",
            proteinInput = "25",
            carbsInput = "40",
            fatInput = "8",
            noteInput = "训练前",
            nowEpochMs = 1000L,
        )
        awaitUntil("quick entry inserted") { db.dietDao().getAllEntries().size == 1 }

        val entry = db.dietDao().getAllEntries().first()
        assertEquals("早餐快速录入", entry.name)
        assertEquals(MealType.BREAKFAST.name, entry.mealType)
        // 25*4 + 40*4 + 8*9 = 100 + 160 + 72 = 332
        assertEquals(332, entry.caloriesKcal)

        // Edit existing entry
        viewModel.quickLogEntry(
            existingId = entry.id,
            existingUuid = entry.uuid,
            mealType = MealType.LUNCH,
            nameInput = "鸡胸肉饭",
            proteinInput = "40",
            carbsInput = "50",
            fatInput = "5",
            noteInput = "少油",
            nowEpochMs = 2000L,
        )
        awaitUntil("entry edited") { db.dietDao().getAllEntries().firstOrNull()?.name == "鸡胸肉饭" }

        val updated = db.dietDao().getAllEntries()
        assertEquals(1, updated.size)
        assertEquals(MealType.LUNCH.name, updated.first().mealType)
        // 160 + 200 + 45 = 405
        assertEquals(405, updated.first().caloriesKcal)

        // Delete
        viewModel.deleteEntry(entry.id)
        awaitUntil("entry deleted") { db.dietDao().getAllEntries().isEmpty() }
    }

    @Test
    fun `custom foods support favorite sorting and one-tap logging with serving multiplier`() = runTest {
        awaitUntil("default templates seeded") { db.dietDao().getAllCarbCycleTemplates().size == 3 }

        viewModel.saveCustomFood(
            existingId = null,
            existingUuid = null,
            nameInput = "米饭",
            servingDescInput = "1 碗",
            proteinInput = "4",
            carbsInput = "45",
            fatInput = "0.5",
            isFavorite = false,
            nowEpochMs = 1000L,
        )
        viewModel.saveCustomFood(
            existingId = null,
            existingUuid = null,
            nameInput = "鸡胸肉",
            servingDescInput = "100 g",
            proteinInput = "23",
            carbsInput = "0",
            fatInput = "1.5",
            isFavorite = false,
            nowEpochMs = 2000L,
        )
        awaitUntil("two custom foods saved") { db.dietDao().getAllCustomFoods().size == 2 }

        val rice = db.dietDao().getAllCustomFoods().first { it.name == "米饭" }
        viewModel.toggleCustomFoodFavorite(rice)
        awaitUntil("favorite sorted first") {
            val foods = viewModel.uiState.value.filteredFoods
            foods.size == 2 && foods.first().name == "米饭" && foods.first().isFavorite
        }

        val sortedFoods = viewModel.uiState.value.filteredFoods
        assertEquals("米饭", sortedFoods.first().name)
        assertTrue(sortedFoods.first().isFavorite)

        // Log 1.5 servings of rice to DINNER
        viewModel.logCustomFood(
            food = sortedFoods.first(),
            mealType = MealType.DINNER,
            multiplierInput = "1.5",
            nowEpochMs = 3000L,
        )
        awaitUntil("scaled food logged") { db.dietDao().getAllEntries().size == 1 }

        val entries = db.dietDao().getAllEntries()
        assertEquals("米饭 ×1.5", entries.first().name)
        assertEquals(MealType.DINNER.name, entries.first().mealType)
        assertEquals(6.0, entries.first().proteinG, 0.001)
        assertEquals(67.5, entries.first().carbsG, 0.001)
        assertEquals(0.8, entries.first().fatG, 0.001)
        // 6*4 + 67.5*4 + 0.8*9 = 24 + 270 + 7.2 = 301.2 -> 301
        assertEquals(301, entries.first().caloriesKcal)

        viewModel.deleteCustomFood(rice.id)
        awaitUntil("food deleted") { db.dietDao().getAllCustomFoods().size == 1 }
    }

    @Test
    fun `water tracker adds, undoes, resets, and persists daily target`() = runTest {
        awaitUntil("default templates seeded") { db.dietDao().getAllCarbCycleTemplates().size == 3 }

        viewModel.updateDailyWaterTarget("2000")
        viewModel.addWater(250, nowEpochMs = 100L)
        viewModel.addWater(500, nowEpochMs = 200L)
        viewModel.addCustomWater("300", nowEpochMs = 300L)
        awaitUntil("water total 1050ml") { viewModel.uiState.value.waterProgress.totalMl == 1050 }

        assertEquals(2000, prefsStore.readDailyWaterTargetMl())
        assertEquals(0.525f, viewModel.uiState.value.waterProgress.ratio, 0.001f)

        // Undo last (300ml) -> 750ml
        viewModel.undoLastWaterLog()
        awaitUntil("water undone to 750ml") { viewModel.uiState.value.waterProgress.totalMl == 750 }

        // Reset day -> 0ml
        viewModel.resetTodayWaterLogs()
        awaitUntil("water reset to 0ml") { viewModel.uiState.value.waterProgress.totalMl == 0 }
    }

    @Test
    fun `carb cycle templates seed without bodyweight, apply exclusively to today, and recalculate from bodyweight`() = runTest {
        awaitUntil("default templates seeded") {
            db.dietDao().getAllCarbCycleTemplates().size == 3 &&
                viewModel.uiState.value.carbTemplates.size == 3
        }

        val initialTemplates = db.dietDao().getAllCarbCycleTemplates()
        assertFalse(viewModel.uiState.value.hasValidBodyweight)
        assertTrue(viewModel.uiState.value.carbCycleBasisLabel.contains("未记录有效体重"))
        assertNull(viewModel.uiState.value.activeCarbTemplate)

        // Apply HIGH to today
        val high = initialTemplates.first { it.tier == CarbCycleTier.HIGH.name }
        viewModel.applyTemplateToToday(high.id, nowEpochMs = 1000L)
        awaitUntil("HIGH active") { viewModel.uiState.value.activeCarbTemplate?.id == high.id }
        assertEquals(1, db.dietDao().getAllCarbCycleTemplates().count { it.isActive })

        // Switch to LOW -> exclusivity maintained
        val low = initialTemplates.first { it.tier == CarbCycleTier.LOW.name }
        viewModel.applyTemplateToToday(low.id, nowEpochMs = 2000L)
        awaitUntil("LOW active exclusively") { viewModel.uiState.value.activeCarbTemplate?.id == low.id }

        val afterSwitch = db.dietDao().getAllCarbCycleTemplates()
        assertEquals(1, afterSwitch.count { it.isActive })
        assertEquals(low.id, afterSwitch.first { it.isActive }.id)

        // Add bodyweight 80.0 kg and recalculate
        db.bodyMetricDao().upsert(
            BodyMetricEntity(
                uuid = "bw-1",
                recordedAtEpochMs = 5000L,
                weightKg = 80.0,
            ),
        )
        awaitUntil("bodyweight observed") { viewModel.uiState.value.hasValidBodyweight }

        viewModel.estimateTemplatesFromBodyweight(nowEpochMs = 6000L)
        awaitUntil("templates recalculated from 80kg") {
            db.dietDao().getAllCarbCycleTemplates()
                .firstOrNull { it.tier == CarbCycleTier.HIGH.name }
                ?.proteinG == 160.0
        }

        val stateWithWeight = viewModel.uiState.value
        assertTrue(stateWithWeight.hasValidBodyweight)
        assertTrue(stateWithWeight.carbCycleBasisLabel.contains("80.0 kg"))
        val updatedHigh = db.dietDao().getAllCarbCycleTemplates().first { it.tier == CarbCycleTier.HIGH.name }
        // 80*2.0=160, 80*4.0=320, 80*0.6=48
        assertEquals(160.0, updatedHigh.proteinG, 0.001)
        assertEquals(320.0, updatedHigh.carbsG, 0.001)
        assertEquals(48.0, updatedHigh.fatG, 0.001)
        // LOW remains the active template
        val updatedLow = db.dietDao().getAllCarbCycleTemplates().first { it.tier == CarbCycleTier.LOW.name }
        assertTrue(updatedLow.isActive)
        assertNotNull(stateWithWeight.activeCarbTemplate)
    }

    @Test
    fun `buildCsvExportString includes logged entries and water summary with BOM`() = runTest {
        awaitUntil("default templates seeded") { db.dietDao().getAllCarbCycleTemplates().size == 3 }
        val today = LocalDate.now()

        viewModel.quickLogEntry(
            existingId = null,
            existingUuid = null,
            mealType = MealType.LUNCH,
            nameInput = "三文鱼沙拉",
            proteinInput = "30",
            carbsInput = "12",
            fatInput = "16",
            noteInput = "",
            nowEpochMs = 100L,
        )
        viewModel.addWater(500, nowEpochMs = 200L)
        awaitUntil("entry and water persisted") {
            db.dietDao().getAllEntries().size == 1 && db.dietDao().getAllWaterLogs().size == 1
        }

        val csv = viewModel.buildCsvExportString()
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("三文鱼沙拉"))
        assertTrue("Expected water summary row for $today, actual:\n$csv", csv.contains("WATER_SUMMARY,$today,,当日饮水汇总,,,,,500"))
    }
}
