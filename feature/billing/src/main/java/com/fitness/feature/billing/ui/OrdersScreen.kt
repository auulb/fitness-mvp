package com.fitness.feature.billing.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.network.dto.OrderStatusDto
import com.fitness.feature.billing.BuildConfig
import com.fitness.core.ui.theme.FitnessAccent
import com.fitness.core.ui.theme.FitnessOnAccent
import com.fitness.core.ui.theme.FitnessTextMuted
import com.fitness.core.ui.theme.FitnessTextPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrdersScreen(
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: OrdersViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("我的订单", color = FitnessTextPrimary, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("orders_back")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = FitnessTextPrimary,
                        )
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::refresh) {
                        Text("刷新", color = FitnessAccent)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
        ) {
            when {
                state.isLoading && state.orders.isEmpty() -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center).testTag("orders_loading"),
                        color = FitnessAccent,
                    )
                }
                state.errorMessage != null && state.orders.isEmpty() -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(state.errorMessage!!, color = FitnessTextMuted, fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(onClick = viewModel::refresh) {
                            Text("重试", color = FitnessAccent)
                        }
                    }
                }
                state.orders.isEmpty() -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("暂无订单记录", color = FitnessTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("购买会员后可在这里查看订单状态", color = FitnessTextMuted, fontSize = 12.sp)
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize().testTag("orders_list"),
                    ) {
                        items(state.orders, key = { it.outTradeNo }) { order ->
                            OrderCard(
                                order = order,
                                isSyncing = state.syncingOutTradeNo == order.outTradeNo,
                                onSyncClick = { viewModel.syncOrderStatus(order.outTradeNo) },
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun isRefundableStatus(status: String): Boolean =
    status.uppercase() == "PAID" || status.uppercase() == "FULFILLED"

/** 读取构建配置客服邮箱并过滤占位邮箱。 */
fun supportEmailOrNull(raw: String): String? =
    raw.trim().takeIf {
        it.isNotEmpty() &&
            !it.equals("support@example.com", ignoreCase = true) &&
            !it.contains("example.com", ignoreCase = true)
    }

@Composable
private fun OrderCard(
    order: OrderStatusDto,
    isSyncing: Boolean,
    onSyncClick: () -> Unit,
) {
    var showAfterSales by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().testTag("order_card_${order.outTradeNo}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(orderPlanTitle(order), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FitnessTextPrimary)
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (order.status == "FULFILLED") FitnessAccent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = orderStatusLabel(order.status),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        fontSize = 12.sp,
                        color = if (order.status == "FULFILLED") FitnessAccent else FitnessTextMuted,
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(formatOrderAmountYuan(order.amountFen), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = FitnessTextPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(orderChannelLabel(order.channel), fontSize = 12.sp, color = FitnessTextMuted)
                Text(formatOrderTime(order.createdAt), fontSize = 12.sp, color = FitnessTextMuted)
            }
            if (isOrderNonTerminal(order.status)) {
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onSyncClick,
                    enabled = !isSyncing,
                    colors = ButtonDefaults.buttonColors(containerColor = FitnessAccent, contentColor = FitnessOnAccent),
                    modifier = Modifier.fillMaxWidth().testTag("order_sync_${order.outTradeNo}"),
                ) {
                    Text(if (isSyncing) "同步中…" else "同步订单状态", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (isRefundableStatus(order.status)) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showAfterSales = true },
                    modifier = Modifier.fillMaxWidth().testTag("order_after_sales_${order.outTradeNo}"),
                ) {
                    Text("申请售后", fontSize = 13.sp, color = FitnessAccent)
                }
            }
        }
    }

    if (showAfterSales) {
        AfterSalesDialog(order = order, onDismiss = { showAfterSales = false })
    }
}

@Composable
private fun AfterSalesDialog(order: OrderStatusDto, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val supportEmail = supportEmailOrNull(BuildConfig.SUPPORT_EMAIL)

    fun openMailto(subject: String) {
        if (supportEmail == null) return
        val intent = android.content.Intent(
            android.content.Intent.ACTION_SENDTO,
            android.net.Uri.parse("mailto:$supportEmail?subject=${android.net.Uri.encode(subject)}"),
        )
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "未找到可用的邮件应用，请复制邮箱或订单号联系客服", Toast.LENGTH_SHORT).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("after_sales_dialog"),
        title = { Text("申请售后") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("订单号：${order.outTradeNo}", fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("after_sales_order_no"))
                Text(
                    "客服处理说明：复制订单号后联系官方客服说明退款/售后诉求。经客服与运营核实后，将通过原支付渠道人工退款并同步调整会员有效期（按订单购买天数扣减有效期，不足扣减则立即回落为 Free，已退款订单不会重复扣减）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (supportEmail != null) {
                    Text("客服邮箱：$supportEmail", color = FitnessAccent, modifier = Modifier.testTag("after_sales_support_email"))
                } else {
                    Text("也可在「我的 → 意见反馈」中附带订单号提交售后申请。", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(order.outTradeNo))
                        Toast.makeText(context, "订单号已复制", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("after_sales_copy_order"),
                ) { Text("复制订单号", color = FitnessAccent) }
                if (supportEmail != null) {
                    TextButton(
                        onClick = { openMailto("订单售后申请 ${order.outTradeNo}") },
                        modifier = Modifier.testTag("after_sales_email_button"),
                    ) { Text("邮件联系客服", color = FitnessAccent) }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}
