package com.fitness.feature.billing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.feature.billing.data.BillingProduct
import com.fitness.feature.billing.data.BillingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ProfileUiState(
    val isLoading: Boolean = true,
    val products: List<BillingProduct> = emptyList(),
    val isLocalFallbackPrice: Boolean = false,
    val currentTier: String = "Free",
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val repository: BillingRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    init {
        loadProducts()
    }

    fun loadProducts() {
        _uiState.value = _uiState.value.copy(isLoading = true)
        viewModelScope.launch {
            val result = repository.getProducts()
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                products = result.products,
                isLocalFallbackPrice = result.isLocalFallback,
            )
        }
    }
}
