package com.fitness.feature.billing.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.ui.theme.FitnessAccent
import com.fitness.core.ui.theme.FitnessMaxAccent

@Composable
fun OfflineCacheScreen(
    onBack: () -> Unit,
    onShowPaywall: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OfflineCacheViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.syncAndReload()
        viewModel.events.collect { event ->
            when (event) {
                is OfflineCacheEvent.ShowPaywall -> onShowPaywall()
                is OfflineCacheEvent.Toast -> Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (state.showAddPicker) {
        AlertDialog(
            onDismissRequest = viewModel::dismissAddPicker,
            title = { Text("添加自选离线包") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("选择要标记预加载的计划（示范动画本就内置本地）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.availableToAdd.isEmpty()) {
                        Text("所有非预置计划均已加入自选包", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    state.availableToAdd.forEach { plan ->
                        TextButton(
                            onClick = { viewModel.addCustomPlan(plan.id) },
                            modifier = Modifier.fillMaxWidth().testTag("add_offline_plan_${plan.id}"),
                        ) { Text("${plan.name}（${plan.sessionsPerWeek}次/周）", modifier = Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = viewModel::dismissAddPicker) { Text("关闭") }
            },
        )
    }

    Column(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") }
            Text("离线缓存管理", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("计划与示范已内置本地", fontWeight = FontWeight.Bold, color = FitnessAccent)
                    Text(
                        "训练计划与动作 Lottie 示范已随 App 内置离线可用。离线包用于快速直达与预加载标记，并非额外下载媒体文件（每套标记仅约 2 KB 元数据）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state.bannerMessage != null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Text(
                        state.bannerMessage.orEmpty(),
                        modifier = Modifier.fillMaxWidth().padding(14.dp).testTag("offline_banner_message"),
                        color = FitnessMaxAccent,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Text("预置离线包（4 套 Free 计划 · 不可删除）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            state.presetPlans.forEach { plan ->
                OfflinePlanRow(plan = plan, badge = "已内置 · 预置包", onRemove = null)
            }

            Text("我的自选离线包", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (state.customPlans.isEmpty()) {
                Text(
                    if (state.tier == Tier.FREE) "当前为 Free 档，仅保留预置离线包；升级 Pro 可自选添加。" else "暂未添加自选离线包",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.customPlans.forEach { plan ->
                    OfflinePlanRow(plan = plan, badge = "已标记 · 预加载就绪", onRemove = { viewModel.removeCustomPlan(plan.id) })
                }
            }

            Button(
                onClick = viewModel::onAddEntryClick,
                modifier = Modifier.fillMaxWidth().testTag("add_offline_pack_button"),
            ) {
                Text(if (state.tier == Tier.FREE) "添加自选离线包（升级 Pro）" else "添加自选离线包")
            }
            if (state.tier == Tier.FREE) {
                OutlinedButton(onClick = onShowPaywall, modifier = Modifier.fillMaxWidth()) {
                    Text("了解 Pro 离线包与完整计划权益")
                }
            }
        }
    }
}

@Composable
private fun OfflinePlanRow(plan: TrainingPlanEntity, badge: String, onRemove: (() -> Unit)?) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().testTag("offline_plan_${plan.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(plan.name, fontWeight = FontWeight.SemiBold)
                Text(badge, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onRemove != null) {
                TextButton(onClick = onRemove, modifier = Modifier.testTag("remove_offline_${plan.id}")) {
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text("不可删除", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
