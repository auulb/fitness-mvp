package com.fitness.feature.billing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.ui.theme.FitnessAccent
import com.fitness.core.ui.theme.FitnessMaxAccent
import com.fitness.feature.billing.data.BillingProduct

@Composable
fun ProfileScreen(
    modifier: Modifier = Modifier,
    onEnterpriseClick: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ProfileContent(
        state = state,
        onRetry = viewModel::loadProducts,
        onEnterpriseClick = onEnterpriseClick,
        modifier = modifier,
    )
}

@Composable
fun ProfileContent(
    state: ProfileUiState,
    onRetry: () -> Unit,
    onEnterpriseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "我的",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    text = "当前档位 ${state.currentTier}",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = FitnessAccent,
                )
            }
        }

        Text(
            text = "单次购买固定时长 · 到期不自动续费",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state.isLocalFallbackPrice) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("local_cache_price_banner"),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "本地缓存价格",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = FitnessMaxAccent,
                    )
                    Text(
                        text = "网络连接失败，当前展示本地缓存参考价，以下单时服务端价格为准",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (state.isLoading) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = FitnessAccent)
            }
        }

        state.products.forEach { product ->
            BillingProductCard(product = product)
        }

        if (state.isLocalFallbackPrice && !state.isLoading) {
            TextButton(onClick = onRetry, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("重新加载价格", color = FitnessAccent)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedButton(
            onClick = onEnterpriseClick,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("企业团体采购 / 企业合作 →")
        }
    }
}

@Composable
private fun BillingProductCard(product: BillingProduct) {
    val accent = if (product.tier == "MAX") FitnessMaxAccent else FitnessAccent
    val title = when (product.productCode) {
        "PRO_MONTH" -> "Pro 月卡"
        "PRO_YEAR" -> "Pro 年卡"
        "MAX_MONTH" -> "Max 月卡"
        "MAX_YEAR" -> "Max 年卡"
        else -> "${product.tier} ${product.productCode}"
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("price_card_${product.productCode}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "有效期 ${product.durationDays} 天",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (product.productCode == "PRO_YEAR") {
                    Text(
                        text = "立省约 47%",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                    )
                }
            }
            Text(
                text = formatPriceYuan(product.amountFen),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = accent,
            )
        }
    }
}

internal fun formatPriceYuan(amountFen: Int): String =
    if (amountFen % 100 == 0) "¥${amountFen / 100}" else String.format("¥%.2f", amountFen / 100.0)
