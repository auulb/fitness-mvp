package com.fitness.feature.billing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
    onUpgradeClick: () -> Unit = {},
    onMyOrdersClick: () -> Unit = {},
    onOfflineCacheClick: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showLoginSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refreshAuthState() }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ProfileEvent.Toast -> android.widget.Toast.makeText(context, event.message, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    ProfileContent(
        state = state,
        onRetry = viewModel::loadProducts,
        onEnterpriseClick = onEnterpriseClick,
        modifier = modifier,
        onLoginClick = { showLoginSheet = true },
        onSyncNowClick = viewModel::syncNow,
        onUpgradeClick = onUpgradeClick,
        onMyOrdersClick = onMyOrdersClick,
        onOfflineCacheClick = onOfflineCacheClick,
    )

    if (showLoginSheet) {
        LoginSheet(
            onDismiss = { showLoginSheet = false },
            onSuccess = {
                showLoginSheet = false
                viewModel.refreshAuthState()
            },
        )
    }
}

@Composable
fun ProfileContent(
    state: ProfileUiState,
    onRetry: () -> Unit,
    onEnterpriseClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLoginClick: () -> Unit = {},
    onSyncNowClick: () -> Unit = {},
    onUpgradeClick: () -> Unit = {},
    onMyOrdersClick: () -> Unit = {},
    onOfflineCacheClick: () -> Unit = {},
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

        AccountSyncCard(
            state = state,
            onLoginClick = onLoginClick,
            onSyncNowClick = onSyncNowClick,
        )

        MemberCard(
            state = state,
            onUpgradeClick = onUpgradeClick,
            onMyOrdersClick = onMyOrdersClick,
        )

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
            BillingProductCard(product = product, onClick = onUpgradeClick)
        }

        if (state.isLocalFallbackPrice && !state.isLoading) {
            TextButton(onClick = onRetry, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("重新加载价格", color = FitnessAccent)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth().testTag("profile_feature_list"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOfflineCacheClick() }
                    .padding(16.dp)
                    .testTag("profile_offline_cache_entry"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("离线缓存管理", fontWeight = FontWeight.SemiBold)
                Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        OutlinedButton(
            onClick = onEnterpriseClick,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("企业团体采购 / 企业合作 →")
        }
    }
}

@Composable
private fun AccountSyncCard(
    state: ProfileUiState,
    onLoginClick: () -> Unit,
    onSyncNowClick: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("account_sync_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!state.isLoggedIn) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onLoginClick() },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("当前为游客模式", fontWeight = FontWeight.Bold)
                        Text(
                            text = if (state.unsyncedCount > 0) {
                                "本地未同步 ${state.unsyncedCount} 条 · 登录可云端备份"
                            } else {
                                "登录后可开启云端备份与权益同步"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = onLoginClick, modifier = Modifier.testTag("profile_login_button")) {
                        Text("点击登录")
                    }
                }
            } else {
                Text(state.userLabel.ifBlank { "已登录用户" }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = when {
                        state.isSyncing -> "正在同步打卡记录…"
                        state.unsyncedCount > 0 -> "本地未同步 ${state.unsyncedCount} 条"
                        else -> "已全部同步"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("profile_sync_status"),
                )
                if (!state.syncMessage.isNullOrBlank()) {
                    Text(
                        text = state.syncMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = FitnessAccent,
                    )
                }
                OutlinedButton(
                    onClick = onSyncNowClick,
                    enabled = !state.isSyncing && state.unsyncedCount > 0,
                    modifier = Modifier.testTag("profile_sync_now_button"),
                ) {
                    Text("立即同步")
                }
            }
        }
    }
}

@Composable
private fun MemberCard(
    state: ProfileUiState,
    onUpgradeClick: () -> Unit,
    onMyOrdersClick: () -> Unit,
) {
    val accent = if (state.currentTierCode == "MAX") FitnessMaxAccent else FitnessAccent
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_member_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "当前档位：${state.currentTier}",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                )
                Text(
                    text = state.expirySummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("profile_expiry_summary"),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onUpgradeClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("profile_upgrade_button"),
                ) {
                    Text("续费/升级")
                }
                OutlinedButton(
                    onClick = onMyOrdersClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("profile_my_orders_entry"),
                ) {
                    Text("我的订单")
                }
            }
        }
    }
}

@Composable
private fun BillingProductCard(product: BillingProduct, onClick: () -> Unit = {}) {
    val accent = if (product.tier == "MAX") FitnessMaxAccent else FitnessAccent
    val title = when (product.productCode) {
        "PRO_MONTH" -> "Pro 月卡"
        "PRO_YEAR" -> "Pro 年卡"
        "MAX_MONTH" -> "Max 月卡"
        "MAX_YEAR" -> "Max 年卡"
        else -> "${product.tier} ${product.productCode}"
    }
    Card(
        onClick = onClick,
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
