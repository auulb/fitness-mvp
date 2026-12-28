package com.fitness.feature.home.adaptive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.ui.theme.FitnessMaxAccent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class AdaptiveEntryUiState(
    val isMax: Boolean = false,
    val hasCachedPlan: Boolean = false,
)

@HiltViewModel
class AdaptivePlanEntryViewModel @Inject constructor(
    store: AdaptivePlanStore,
    entitlementProvider: EntitlementProvider,
) : ViewModel() {
    val uiState: StateFlow<AdaptiveEntryUiState> = combine(
        store.record,
        entitlementProvider.observeTier(),
    ) { record, tier ->
        AdaptiveEntryUiState(isMax = tier == Tier.MAX, hasCachedPlan = record != null)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AdaptiveEntryUiState(),
    )
}

/** 首页「Max 自适应计划」入口卡（独立小组件，不侵入 HomeViewModel 既有状态）。 */
@Composable
fun AdaptivePlanEntryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AdaptivePlanEntryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val cardTitle = if (state.isMax && state.hasCachedPlan) "本周自适应计划" else "Max 自适应计划"
    val subtitle = if (state.isMax && state.hasCachedPlan) {
        "Max 专属定制 · 继续查看"
    } else {
        "按目标自动定制 · 周度动态调训"
    }

    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("MAX 专属私教", color = FitnessMaxAccent, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text("进入 ›", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(cardTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
