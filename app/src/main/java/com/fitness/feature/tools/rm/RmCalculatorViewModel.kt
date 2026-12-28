package com.fitness.feature.tools.rm

import androidx.lifecycle.ViewModel
import com.fitness.core.database.entity.WeightUnit
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class RmTableTab(val label: String) {
    RM("1RM–15RM"),
    PERCENTAGE("百分比 50%–100%"),
}

data class RmCalculatorUiState(
    val weightInput: String = "100",
    val repsInput: String = "5",
    val unit: WeightUnit = WeightUnit.KG,
    val barWeightKg: Double = 20.0,
    val selectedTab: RmTableTab = RmTableTab.RM,
    val expandedRowKey: String? = "RM_5",
    val showPlateDrawer: Boolean = false,
    val drawerTargetKg: Double = 100.0,
    val calculation: RmCalculationResult = RmToolCalculator.calculate(100.0, 5, WeightUnit.KG, 20.0),
)

@HiltViewModel
class RmCalculatorViewModel @Inject constructor() : ViewModel() {

    private val _uiState = MutableStateFlow(RmCalculatorUiState())
    val uiState: StateFlow<RmCalculatorUiState> = _uiState.asStateFlow()

    fun updateWeightInput(raw: String) {
        update { it.copy(weightInput = raw) }
    }

    fun updateRepsInput(raw: String) {
        update { it.copy(repsInput = raw.filter { ch -> ch.isDigit() }.take(3)) }
    }

    fun setUnit(newUnit: WeightUnit) {
        val current = _uiState.value
        if (current.unit == newUnit) return
        val currentWeight = current.weightInput.trim().toDoubleOrNull()
        val convertedText = if (currentWeight != null && currentWeight.isFinite() && currentWeight > 0.0) {
            val kg = RmToolCalculator.toKg(currentWeight, current.unit)
            val target = RmToolCalculator.fromKg(kg, newUnit)
            val rounded = kotlin.math.round(target * 10.0) / 10.0
            if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
        } else {
            current.weightInput
        }
        update { it.copy(unit = newUnit, weightInput = convertedText) }
    }

    fun setBarWeightKg(barKg: Double) {
        update { it.copy(barWeightKg = barKg) }
    }

    fun selectTab(tab: RmTableTab) {
        _uiState.value = _uiState.value.copy(selectedTab = tab)
    }

    fun toggleRowExpanded(rowKey: String) {
        val current = _uiState.value
        _uiState.value = current.copy(
            expandedRowKey = if (current.expandedRowKey == rowKey) null else rowKey,
        )
    }

    fun openPlateDrawer(targetKg: Double) {
        _uiState.value = _uiState.value.copy(
            showPlateDrawer = true,
            drawerTargetKg = targetKg.coerceAtLeast(0.0),
        )
    }

    fun adjustDrawerTarget(deltaKg: Double) {
        val current = _uiState.value
        _uiState.value = current.copy(
            drawerTargetKg = (current.drawerTargetKg + deltaKg).coerceAtLeast(0.0),
        )
    }

    fun setDrawerTarget(targetKg: Double) {
        _uiState.value = _uiState.value.copy(drawerTargetKg = targetKg.coerceAtLeast(0.0))
    }

    fun closePlateDrawer() {
        _uiState.value = _uiState.value.copy(showPlateDrawer = false)
    }

    private fun update(transform: (RmCalculatorUiState) -> RmCalculatorUiState) {
        val next = transform(_uiState.value)
        val weight = next.weightInput.trim().toDoubleOrNull() ?: 0.0
        val reps = next.repsInput.trim().toIntOrNull() ?: 0
        val calc = RmToolCalculator.calculate(
            inputWeight = weight,
            reps = reps,
            unit = next.unit,
            barWeightKg = next.barWeightKg,
        )
        _uiState.value = next.copy(calculation = calc)
    }
}
