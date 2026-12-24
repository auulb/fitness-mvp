package com.fitness.feature.billing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.feature.billing.data.AddOfflinePackResult
import com.fitness.feature.billing.data.OfflineCacheManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OfflineCacheUiState(
    val isLoading: Boolean = true,
    val tier: Tier = Tier.FREE,
    val presetPlans: List<TrainingPlanEntity> = emptyList(),
    val customPlans: List<TrainingPlanEntity> = emptyList(),
    val availableToAdd: List<TrainingPlanEntity> = emptyList(),
    val bannerMessage: String? = null,
    val showAddPicker: Boolean = false,
)

sealed interface OfflineCacheEvent {
    data object ShowPaywall : OfflineCacheEvent
    data class Toast(val message: String) : OfflineCacheEvent
}

@HiltViewModel
class OfflineCacheViewModel @Inject constructor(
    private val manager: OfflineCacheManager,
    private val planDao: PlanDao,
    private val entitlementProvider: EntitlementProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(OfflineCacheUiState())
    val uiState: StateFlow<OfflineCacheUiState> = _uiState.asStateFlow()

    private val _events = Channel<OfflineCacheEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    companion object {
        const val EXPIRED_CLEANUP_MESSAGE = "会员到期，已为你清理自选离线包，预置包不受影响"
    }

    init {
        viewModelScope.launch {
            syncAndReload()
            entitlementProvider.observeTier().drop(1).collect {
                syncAndReload()
            }
        }
    }

    /** 页面重新进入或档位变化时调用：自动清理非预置自选包并刷新列表。 */
    fun syncAndReload() {
        viewModelScope.launch {
            val cleaned = manager.syncForCurrentTier()
            val snap = manager.snapshot()
            val allPlans = planDao.getAll()
            val byId = allPlans.associateBy { it.id }
            _uiState.update { current ->
                current.copy(
                    isLoading = false,
                    tier = snap.tier,
                    presetPlans = snap.presetIds.mapNotNull { byId[it] },
                    customPlans = snap.customIds.mapNotNull { byId[it] },
                    availableToAdd = allPlans.filter { !it.isFree && it.id !in snap.presetIds && it.id !in snap.customIds },
                    bannerMessage = if (cleaned) EXPIRED_CLEANUP_MESSAGE else current.bannerMessage,
                )
            }
        }
    }

    fun onAddEntryClick() {
        viewModelScope.launch {
            if (entitlementProvider.currentTier() == Tier.FREE) {
                _events.send(OfflineCacheEvent.ShowPaywall)
            } else {
                _uiState.update { it.copy(showAddPicker = true) }
            }
        }
    }

    fun dismissAddPicker() {
        _uiState.update { it.copy(showAddPicker = false) }
    }

    fun addCustomPlan(planId: Int) {
        viewModelScope.launch {
            when (val result = manager.addCustomPlan(planId)) {
                is AddOfflinePackResult.Added -> {
                    _uiState.update { it.copy(showAddPicker = false) }
                    syncAndReload()
                }
                is AddOfflinePackResult.Rejected -> {
                    if (entitlementProvider.currentTier() == Tier.FREE) {
                        _uiState.update { it.copy(showAddPicker = false) }
                        _events.send(OfflineCacheEvent.ShowPaywall)
                    }
                    _events.send(OfflineCacheEvent.Toast(result.message))
                }
            }
        }
    }

    fun removeCustomPlan(planId: Int) {
        manager.removeCustomPlan(planId)
        syncAndReload()
    }
}
