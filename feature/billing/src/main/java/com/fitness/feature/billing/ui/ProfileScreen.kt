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
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import com.fitness.feature.billing.BuildConfig
import com.fitness.feature.billing.data.BillingProduct

@Composable
fun ProfileScreen(
    modifier: Modifier = Modifier,
    onEnterpriseClick: () -> Unit = {},
    onUpgradeClick: () -> Unit = {},
    onMyOrdersClick: () -> Unit = {},
    onOfflineCacheClick: () -> Unit = {},
    onPrivacyPolicyClick: () -> Unit = {},
    onAccountDeactivated: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel(),
    accountViewModel: AccountViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val accountState by accountViewModel.uiState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showLoginSheet by rememberSaveable { mutableStateOf(false) }
    var showDeactivateDialog by rememberSaveable { mutableStateOf(false) }
    var showFeedbackDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refreshAuthState() }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ProfileEvent.Toast -> Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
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
        onPrivacyPolicyClick = onPrivacyPolicyClick,
        onAccountDeactivateClick = { showDeactivateDialog = true },
        onFeedbackClick = { showFeedbackDialog = true },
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

    if (showFeedbackDialog) {
        FeedbackDialog(
            supportEmail = supportEmailOrNull(BuildConfig.SUPPORT_EMAIL),
            onDismiss = { showFeedbackDialog = false },
        )
    }

    if (showDeactivateDialog) {
        DeactivateAccountDialog(
            isDeactivating = accountState.isDeactivating,
            errorMessage = accountState.errorMessage,
            onConfirm = {
                accountViewModel.deactivateAccount(
                    onDeactivated = {
                        showDeactivateDialog = false
                        Toast.makeText(context, "账号已注销", Toast.LENGTH_SHORT).show()
                        onAccountDeactivated()
                    },
                )
            },
            onDismiss = { if (!accountState.isDeactivating) showDeactivateDialog = false },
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
    onPrivacyPolicyClick: () -> Unit = {},
    onAccountDeactivateClick: () -> Unit = {},
    onFeedbackClick: () -> Unit = {},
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
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "意见反馈",
                tag = "profile_feedback_entry",
                onClick = onFeedbackClick,
            )
        }

        OutlinedButton(
            onClick = onEnterpriseClick,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("企业团体采购 / 企业合作 →")
        }

        Spacer(modifier = Modifier.height(4.dp))

        ComplianceSettingsCard(
            onPrivacyPolicyClick = onPrivacyPolicyClick,
            onAccountDeactivateClick = onAccountDeactivateClick,
        )

        Text(
            text = "关于 / 设置 · 备案号见上方「关于与备案号」",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

@Composable
private fun FeedbackDialog(
    supportEmail: String?,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val versionName = rememberAppVersionName()

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("feedback_dialog"),
        title = { Text("意见反馈") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("版本号：$versionName", fontWeight = FontWeight.SemiBold)
                Text(
                    "欢迎反馈训练计划、动作跟练、会员支付与售后等问题。提交时请附上问题发生时间与订单号（如适用），便于客服快速定位。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (supportEmail != null) {
                    Text("反馈邮箱：$supportEmail", color = FitnessAccent, modifier = Modifier.testTag("feedback_support_email"))
                } else {
                    Text("当前未配置外部客服邮箱，请留意 App 内公告或稍后重试。", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (supportEmail != null) {
                    TextButton(
                        onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(supportEmail))
                            Toast.makeText(context, "邮箱地址已复制", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.testTag("feedback_copy_email"),
                    ) { Text("复制邮箱", color = FitnessAccent) }
                    TextButton(
                        onClick = {
                            val subject = android.net.Uri.encode("App 意见反馈（版本 $versionName）")
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$supportEmail?subject=$subject"))
                            try {
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                Toast.makeText(context, "未找到邮件应用，请使用「复制邮箱」", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.testTag("feedback_mailto_button"),
                    ) { Text("发送邮件", color = FitnessAccent) }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun ComplianceSettingsCard(
    onPrivacyPolicyClick: () -> Unit,
    onAccountDeactivateClick: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showAbout by rememberSaveable { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_settings_card"),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(
                "设置与关于",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            SettingsRow(
                title = "隐私政策与第三方 SDK 清单",
                tag = "settings_privacy_policy",
                onClick = onPrivacyPolicyClick,
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "关于与备案号",
                tag = "settings_about",
                onClick = { showAbout = true },
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "清除缓存",
                tag = "settings_clear_cache",
                onClick = {
                    runCatching {
                        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                        context.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                    }
                    Toast.makeText(context, "缓存已清理", Toast.LENGTH_SHORT).show()
                },
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "账号注销",
                tag = "settings_deactivate_account",
                onClick = onAccountDeactivateClick,
            )
        }
    }

    if (showAbout) {
        val versionName = rememberAppVersionName()
        AlertDialog(
            onDismissRequest = { showAbout = false },
            modifier = Modifier.testTag("about_dialog"),
            title = { Text("关于健身计划") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("版本号：$versionName")
                    Text("开发者：健身计划团队（自营会员制训练工具）", style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = BuildConfig.ICP_FILING_NUMBER,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = FitnessAccent,
                            textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                        ),
                        modifier = Modifier
                            .clickable {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://beian.miit.gov.cn"),
                                )
                                try {
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    Toast.makeText(context, "无法打开备案查询页面，请稍后再试", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .testTag("icp_filing_link"),
                    )
                    Text("（点击备案号前往工信部备案系统查询）", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun rememberAppVersionName(): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    return runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "0.1.0"
}

@Composable
private fun SettingsRow(title: String, tag: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp)
            .testTag(tag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontWeight = FontWeight.Medium)
        Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DeactivateAccountDialog(
    isDeactivating: Boolean,
    errorMessage: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var checked by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("deactivate_confirm_dialog"),
        title = { Text("确认注销账号") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "注销将删除云端训练记录并解绑手机号与微信，本地设备数据（含本地打卡记录、草稿与个性化缓存）一并清除，不可恢复。",
                    color = MaterialTheme.colorScheme.error,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(enabled = !isDeactivating) { checked = !checked },
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { if (!isDeactivating) checked = it },
                        modifier = Modifier.testTag("deactivate_ack_checkbox"),
                    )
                    Text("我已了解上述后果，确认注销", style = MaterialTheme.typography.bodyMedium)
                }
                if (errorMessage != null) {
                    Text(errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (isDeactivating) {
                    Text("正在注销，请稍候…", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = checked && !isDeactivating,
                modifier = Modifier.testTag("confirm_deactivate_button"),
            ) {
                Text(if (isDeactivating) "注销中…" else "确认注销")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isDeactivating) { Text("取消") }
        },
    )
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
