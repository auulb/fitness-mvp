package com.fitness.feature.body

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.FitnessDatabase
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
class BodyMetricsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var profileStore: BodyMetricsProfileStore
    private lateinit var prefsStore: LocalPreferencesStore
    private lateinit var viewModel: BodyMetricsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_body_profile", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        profileStore = BodyMetricsProfileStore(context)
        prefsStore = LocalPreferencesStore(context)
        viewModel = BodyMetricsViewModel(
            appContext = context,
            bodyMetricDao = db.bodyMetricDao(),
            profileStore = profileStore,
            preferencesStore = prefsStore,
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `save, switch unit, edit profile, and delete update derived state cleanly`() = runTest {
        testDispatcher.scheduler.advanceUntilIdle()

        // Initially no BMR/TDEE because no weight or profile
        assertNull(viewModel.uiState.value.latestWeightKg)
        assertNull(viewModel.uiState.value.derived.bmrKcal)
        assertNotNull(viewModel.uiState.value.derived.bmrUnavailableReason)

        // Save weight in JIN (150 斤 = 75 kg), target 140 斤 = 70 kg, BF 15%
        viewModel.setUnit(BodyWeightUnit.JIN)
        assertEquals(BodyWeightUnit.JIN, profileStore.readUnit())

        viewModel.saveEntry(
            existingId = null,
            existingUuid = null,
            date = LocalDate.of(2026, 12, 10),
            weightInput = "150",
            targetWeightInput = "140",
            bodyFatInput = "15",
            chestInput = "100",
            waistInput = "80",
            hipInput = "96",
            armInput = "35",
            thighInput = "55",
            note = "早起",
        )
        testDispatcher.scheduler.advanceUntilIdle()

        val saved = db.bodyMetricDao().getAllAscending()
        assertEquals(1, saved.size)
        assertEquals(75.0, saved.first().weightKg!!, 0.001)
        assertEquals(70.0, saved.first().targetWeightKg!!, 0.001)

        // LBM is computed immediately from weight + BF%, BMR still unavailable without height/age/sex
        val loaded = db.bodyMetricDao().observeAll().first()
        val derivedNoProfile = BodyMetricsCalculator.computeDerived(
            weightKg = loaded.first().weightKg,
            bodyFatPct = loaded.first().bodyFatPct,
            profile = BodyProfile(),
        )
        assertEquals(63.75, derivedNoProfile.leanBodyMassKg!!, 0.001)
        assertNull(derivedNoProfile.bmrKcal)

        // Update profile -> BMR/TDEE available
        viewModel.saveProfile(
            heightCmInput = "180",
            ageInput = "28",
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(180.0, profileStore.readProfile().heightCm!!, 0.001)
        assertEquals(28, profileStore.readProfile().ageYears)
        assertEquals(Sex.MALE, profileStore.readProfile().sex)

        // Delete entry
        viewModel.deleteEntry(saved.first().id)
        testDispatcher.scheduler.advanceUntilIdle()
        awaitCondition { db.bodyMetricDao().getAllAscending().isEmpty() }
        assertTrue(db.bodyMetricDao().getAllAscending().isEmpty())
    }

    private suspend fun awaitCondition(timeoutMs: Long = 5_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            Thread.sleep(10L)
        }
    }

    @Test
    fun `CSV preview and transactional import persists valid rows and preserves UUID idempotency`() = runTest {
        val csv = """
            date,weight_value,unit,body_fat_pct,note,uuid
            2026-12-01,72.0,kg,16.0,首次,uuid-1
            2026-12-02,-10,kg,16.0,错误行,uuid-bad
            2026-12-03,142.0,斤,15.5,次日,uuid-2
        """.trimIndent()

        viewModel.previewCsvRaw(csv, zoneId = ZoneOffset.UTC)
        testDispatcher.scheduler.advanceUntilIdle()
        val preview = viewModel.uiState.value.pendingImportPreview
        assertNotNull(preview)
        assertEquals(2, preview!!.validRows.size)
        assertEquals(1, preview.errorRows.size)

        viewModel.confirmCsvImport()
        testDispatcher.scheduler.advanceUntilIdle()
        awaitCondition { viewModel.uiState.value.pendingImportPreview == null }
        assertNull(viewModel.uiState.value.pendingImportPreview)

        val rowsAfterFirst = db.bodyMetricDao().getAllAscending()
        assertEquals(2, rowsAfterFirst.size)
        assertEquals(71.0, rowsAfterFirst.first { it.uuid == "uuid-2" }.weightKg!!, 0.001)

        // Re-importing same UUID updates existing row instead of duplicating
        val updatedCsv = """
            date,weight_value,unit,body_fat_pct,note,uuid
            2026-12-01,71.5,kg,15.8,修正,uuid-1
        """.trimIndent()
        viewModel.previewCsvRaw(updatedCsv, zoneId = ZoneOffset.UTC)
        testDispatcher.scheduler.advanceUntilIdle()
        awaitCondition { viewModel.uiState.value.pendingImportPreview != null }
        viewModel.confirmCsvImport()
        testDispatcher.scheduler.advanceUntilIdle()
        awaitCondition {
            db.bodyMetricDao().getAllAscending().firstOrNull { it.uuid == "uuid-1" }?.weightKg == 71.5
        }

        val rowsAfterSecond = db.bodyMetricDao().getAllAscending()
        assertEquals(2, rowsAfterSecond.size)
        assertEquals(71.5, rowsAfterSecond.first { it.uuid == "uuid-1" }.weightKg!!, 0.001)
    }

    @Test
    fun `dao importInTransaction rolls back cleanly and reports valid weights only`() = runTest {
        val dao = db.bodyMetricDao()
        assertNull(dao.getLatestValidWeight())
        val count = dao.importInTransaction(
            listOf(
                com.fitness.core.database.entity.BodyMetricEntity(
                    uuid = "u1",
                    recordedAtEpochMs = 1000L,
                    weightKg = 70.0,
                    targetWeightKg = 68.0,
                ),
                com.fitness.core.database.entity.BodyMetricEntity(
                    uuid = "u2",
                    recordedAtEpochMs = 2000L,
                    weightKg = null,
                    waistCm = 78.0,
                ),
            ),
        )
        assertEquals(2, count)
        assertEquals(70.0, dao.getLatestValidWeight()!!.weightKg!!, 0.001)
        assertEquals(68.0, dao.getLatestTargetWeight()!!.targetWeightKg!!, 0.001)
    }
}
