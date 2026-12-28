package com.fitness.feature.home.adaptive

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.InjuryTag
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.plan.PlanFilter
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.engine.AdaptiveGoal
import com.fitness.core.engine.InjuryContraindication
import com.fitness.core.engine.KotlinAdaptiveEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlanWizardViewModelTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var prefsStore: LocalPreferencesStore

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .allowMainThreadQueries()
            .build()
        prefsStore = LocalPreferencesStore(context)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `五步向导零联网不限次生成 同步全局伤痛档案 支持自定义动作包CRUD 并保存为GENERATED计划`() = runTest {
        val vm = PlanWizardViewModel(
            exerciseDao = db.exerciseDao(),
            periodizationDao = db.periodizationDao(),
            planDao = db.planDao(),
            preferencesStore = prefsStore,
            engine = KotlinAdaptiveEngine(),
        )

        val initial = vm.uiState.first { !it.isLoading }
        assertTrue(initial.presetPacks.isNotEmpty())
        assertTrue(initial.selectedWarmupExerciseIds.size in 2..3)

        // Step 1: 选伤痛（肩 + 膝），必须实时同步至全局 AppPreferences.injuryTags
        vm.toggleInjury(InjuryTag.SHOULDER)
        vm.toggleInjury(InjuryTag.KNEE)
        assertEquals(setOf(InjuryTag.SHOULDER, InjuryTag.KNEE), prefsStore.readAppPreferences().injuryTags)

        // Step 2: 选场景
        vm.nextStep()
        assertEquals(WizardStep.SCENE, vm.uiState.value.currentStep)
        vm.selectScene(TrainingScene.HOME)

        // Step 3: 自定义动作预设包 CRUD
        vm.nextStep()
        assertEquals(WizardStep.PRESET_PACK, vm.uiState.value.currentStep)
        val safeIds = vm.uiState.value.safeSceneExercises.take(3).map { it.id }.toSet()
        assertTrue(safeIds.isNotEmpty())
        vm.createCustomPresetPack("我的护肩居家包", "背/核心", safeIds, isWarmupPool = false)
        val withCustom = vm.uiState.first { s -> s.presetPacks.any { it.name == "我的护肩居家包" } }
        val customPack = withCustom.presetPacks.first { it.name == "我的护肩居家包" }
        assertTrue(!customPack.isBuiltin)

        vm.deleteCustomPresetPack(customPack)
        vm.uiState.first { s -> s.presetPacks.none { it.uuid == customPack.uuid } }

        // Step 4: 独立热身池自动挑 2–3 个安全热身动作
        vm.nextStep()
        assertEquals(WizardStep.EXERCISES_AND_WARMUP, vm.uiState.value.currentStep)
        vm.autoPickWarmupPool()
        assertTrue(vm.uiState.value.selectedWarmupExerciseIds.size in 2..3)

        // Step 5: 生成并保存（不限次重算）
        vm.nextStep()
        assertEquals(WizardStep.GOAL_AND_SCHEDULE, vm.uiState.value.currentStep)
        vm.setGoal(AdaptiveGoal.FAT_LOSS)
        vm.setDaysPerWeek(3)
        vm.toggleFocusBodyPart("背")
        vm.generatePlan(regenerateVariant = false)
        val generated1 = vm.uiState.value.generatedPlan
        assertNotNull(generated1)

        val injuries = InjuryContraindication.parseInjuryCodes(setOf("SHOULDER", "KNEE"))
        val byId = vm.uiState.value.allExercises.associateBy { it.id }
        val allPlanned = generated1!!.weekPlans.flatMap { it.days }.flatMap { it.exercises + it.warmupExercises }
        assertTrue(allPlanned.isNotEmpty())
        for (pe in allPlanned) {
            val ex = byId.getValue(pe.exerciseId)
            val conflicts = InjuryContraindication.conflictsWith(injuries, ex.nameZh, ex.bodyPart, ex.equipment, ex.injuryTags)
            assertTrue("生成的计划不应包含伤痛冲突动作: ${ex.nameZh}", conflicts.isEmpty())
        }

        // 不限次再次生成
        vm.generatePlan(regenerateVariant = true)
        assertNotNull(vm.uiState.value.generatedPlan)

        vm.setPlanName("护肩减脂3天")
        vm.setPlanColorHex("#4ECDC4")
        vm.saveGeneratedPlan()
        val savedId = vm.uiState.first { it.lastSavedPlanId != null }.lastSavedPlanId!!
        val stored = db.planDao().findById(savedId)
        assertNotNull(stored)
        assertEquals("护肩减脂3天", stored!!.name)
        assertEquals(PlanFilter.SOURCE_GENERATED, stored.source)
        assertEquals("#4ECDC4", stored.colorHex)
        assertTrue(stored.isCustom)
    }
}
