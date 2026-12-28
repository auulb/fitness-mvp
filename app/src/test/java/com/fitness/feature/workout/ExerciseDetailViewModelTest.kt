package com.fitness.feature.workout

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.feature.workout.ui.ExerciseDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExerciseDetailViewModelTest {

    private lateinit var db: FitnessDatabase
    private lateinit var entitlementProvider: PreviewEntitlementProvider

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .allowMainThreadQueries()
            .build()
        entitlementProvider = PreviewEntitlementProvider()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `Free档位查Pro专属动作仅见前2条要领且锁定 切到PRO后全部解锁`() = runBlocking {
        val dao = db.exerciseDao()
        val proExercise = dao.getAll().first { !it.isFree }
        assertTrue(proExercise.steps.size > 2)

        val viewModel = ExerciseDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("exerciseId" to proExercise.id)),
            exerciseDao = dao,
            entitlementProvider = entitlementProvider,
        )

        val locked = withTimeout(5_000) { viewModel.uiState.first { !it.isLoading } }
        assertTrue(locked.isLocked)
        assertEquals(2, locked.visibleSteps.size)
        assertEquals(proExercise.steps.take(2), locked.visibleSteps)

        entitlementProvider.setPreviewTier(Tier.PRO)

        val unlocked = withTimeout(5_000) { viewModel.uiState.first { !it.isLoading && !it.isLocked } }
        assertFalse(unlocked.isLocked)
        assertEquals(unlocked.steps.size, unlocked.visibleSteps.size)
        assertEquals(proExercise.steps.size, unlocked.steps.size)
        assertEquals(Tier.PRO, unlocked.tier)
    }

    @Test
    fun `Free档位查看Free动作直接解锁全部要领`() = runBlocking {
        val dao = db.exerciseDao()
        val freeExercise = dao.getAll().first { it.isFree }

        val viewModel = ExerciseDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("exerciseId" to freeExercise.id)),
            exerciseDao = dao,
            entitlementProvider = entitlementProvider,
        )

        val state = withTimeout(5_000) { viewModel.uiState.first { !it.isLoading } }
        assertFalse(state.isLocked)
        assertEquals(state.steps.size, state.visibleSteps.size)
        assertEquals(freeExercise.steps, state.steps)
    }
}
