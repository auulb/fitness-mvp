package com.fitness.feature.billing.ui

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.ui.theme.FitnessAccent
import com.fitness.core.ui.theme.FitnessBackground
import com.fitness.core.ui.theme.FitnessDanger
import com.fitness.core.ui.theme.FitnessMaxAccent
import com.fitness.core.ui.theme.FitnessOnAccent
import com.fitness.core.ui.theme.FitnessOutline
import com.fitness.core.ui.theme.FitnessSurface
import com.fitness.core.ui.theme.FitnessSurfaceVariant
import com.fitness.core.ui.theme.FitnessTextMuted
import com.fitness.core.ui.theme.FitnessTextPrimary
import kotlin.math.roundToInt

private val CardShape = RoundedCornerShape(16.dp)
private val PillShape = RoundedCornerShape(6.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallSheet(
    onDismiss: () -> Unit,
    onNavigateEnterprise: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PaywallViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) { viewModel.onSheetOpened() }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is PaywallEvent.Toast -> Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                PaywallEvent.CloseSheet -> onDismiss()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = FitnessBackground,
        contentColor = FitnessTextPrimary,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
            ) {
                // 顶部关闭与模式标签
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0x22C8F542),
                    ) {
                        Text(
                            text = "单次购买 · 到期不自动续费",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FitnessAccent,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(30.dp)
                            .background(FitnessSurfaceVariant, CircleShape)
                            .testTag("paywall_close"),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭", tint = FitnessTextMuted, modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "解锁完整健身体验",
                    fontSize = 25.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = FitnessTextPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "月卡 30 天 / 年卡 365 天固定时长，不自动扣款；Pro 全库+自定义+统计，Max 自适应生成与动态调训",
                    fontSize = 12.sp,
                    color = FitnessTextMuted,
                )
                Spacer(modifier = Modifier.height(16.dp))

                // 三档选择卡
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TierTab(
                        title = "Free",
                        tag = "基础免费练",
                        selected = state.selectedTier == Tier.FREE,
                        accent = FitnessAccent,
                        onClick = { viewModel.selectTier(Tier.FREE) },
                        modifier = Modifier.weight(1f).testTag("paywall_tier_FREE"),
                    )
                    TierTab(
                        title = "Pro",
                        tag = "全场任选",
                        selected = state.selectedTier == Tier.PRO,
                        accent = FitnessAccent,
                        onClick = { viewModel.selectTier(Tier.PRO) },
                        modifier = Modifier.weight(1f).testTag("paywall_tier_PRO"),
                    )
                    TierTab(
                        title = "Max",
                        tag = "自适应私教脑",
                        selected = state.selectedTier == Tier.MAX,
                        accent = FitnessMaxAccent,
                        onClick = { viewModel.selectTier(Tier.MAX) },
                        modifier = Modifier.weight(1f).testTag("paywall_tier_MAX"),
                    )
                }

                // 月卡/年卡切换（Free 不展示）
                if (state.selectedTier != Tier.FREE) {
                    Spacer(modifier = Modifier.height(14.dp))
                    val accent = if (state.selectedTier == Tier.MAX) FitnessMaxAccent else FitnessAccent
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CycleCard(
                            label = "月卡",
                            priceYuan = priceText(state.priceFenFor(state.selectedTier, BillingPeriod.MONTH)),
                            originYuan = "",
                            saveBadge = "",
                            footnote = "30 天有效 · 随时再买",
                            selected = state.selectedPeriod == BillingPeriod.MONTH,
                            accent = accent,
                            onClick = { viewModel.selectPeriod(BillingPeriod.MONTH) },
                            modifier = Modifier.weight(1f).testTag("paywall_period_MONTH"),
                        )
                        CycleCard(
                            label = "年卡",
                            priceYuan = priceText(state.priceFenFor(state.selectedTier, BillingPeriod.YEAR)),
                            originYuan = if (state.selectedTier == Tier.MAX) "¥588" else "¥300",
                            saveBadge = if (state.selectedTier == Tier.MAX) "省 49%" else "立省约 47%",
                            footnote = "365 天有效 · 折后超划算",
                            selected = state.selectedPeriod == BillingPeriod.YEAR,
                            accent = accent,
                            onClick = { viewModel.selectPeriod(BillingPeriod.YEAR) },
                            modifier = Modifier.weight(1f).testTag("paywall_period_YEAR"),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                PerksBox(selectedTier = state.selectedTier)
                Spacer(modifier = Modifier.height(16.dp))
            }

            // 底部固定购买操作区 + 协议 + 企业咨询横幅
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FitnessBackground)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                if (state.isProPurchaseBlocked) {
                    Text(
                        text = state.proDisabledReason,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FitnessMaxAccent,
                        modifier = Modifier
                            .padding(bottom = 8.dp)
                            .testTag("paywall_pro_disabled_reason"),
                    )
                }
                if (!state.purchaseStatusText.isNullOrBlank()) {
                    Text(
                        text = state.purchaseStatusText!!,
                        fontSize = 12.sp,
                        color = FitnessAccent,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }

                if (state.selectedTier != Tier.FREE) {
                    PaymentChannelRow(
                        selectedChannel = state.paymentChannel,
                        onSelect = viewModel::selectChannel,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                val accent = if (state.selectedTier == Tier.MAX) FitnessMaxAccent else FitnessAccent
                val priceYuan = state.selectedTier.let {
                    priceText(state.priceFenFor(it, state.selectedPeriod))
                }
                val ctaText = when {
                    state.isPurchasing -> "支付结果确认中…"
                    state.isProPurchaseBlocked -> state.proDisabledReason
                    state.selectedTier == Tier.FREE -> "当前可免费使用 · 继续去训练"
                    else -> "开通 ${state.selectedTier.displayName} ${state.selectedPeriod.label} $priceYuan"
                }
                Button(
                    onClick = viewModel::onBuyClick,
                    enabled = !state.isPurchasing && !state.isProPurchaseBlocked,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = FitnessOnAccent,
                        disabledContainerColor = if (state.isProPurchaseBlocked) FitnessSurfaceVariant else accent.copy(alpha = 0.5f),
                        disabledContentColor = if (state.isProPurchaseBlocked) FitnessTextMuted else FitnessOnAccent.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("paywall_buy_button"),
                ) {
                    if (state.isPurchasing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = FitnessOnAccent,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(text = ctaText, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }

                if (state.selectedTier != Tier.FREE) {
                    AgreementRow(
                        checked = state.agreementChecked,
                        shakeTick = state.agreementShakeTick,
                        onToggle = { viewModel.setAgreementChecked(!state.agreementChecked) },
                    )
                    if (state.agreementError != null) {
                        Text(
                            text = state.agreementError!!,
                            fontSize = 11.sp,
                            color = FitnessDanger,
                            modifier = Modifier.padding(start = 32.dp, top = 2.dp),
                        )
                    }
                }

                // 企业咨询固定横幅：关闭弹层并跳 enterprise 路由
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            onDismiss()
                            onNavigateEnterprise()
                        }
                        .testTag("paywall_enterprise_banner"),
                    color = Color(0x14C8F542),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x38C8F542)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "企业团体采购 / 员工健身福利？获取企业定制方案 →",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = FitnessTextPrimary,
                            )
                            Text(
                                text = "企业专属定制方案与阶梯报价 · 顾问 1 对 1 对接",
                                fontSize = 10.sp,
                                color = FitnessTextMuted,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (state.showLoginSheet) {
        LoginSheet(
            onDismiss = viewModel::onLoginDismiss,
            onSuccess = viewModel::onLoginSuccess,
        )
    }
}

@Composable
private fun TierTab(
    title: String,
    tag: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(CardShape)
            .clickable(onClick = onClick),
        color = if (selected) accent.copy(alpha = 0.13f) else FitnessSurface,
        shape = CardShape,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.5.dp,
            color = if (selected) accent else FitnessOutline,
        ),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = FitnessTextPrimary)
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = tag,
                fontSize = 11.sp,
                color = if (selected) accent else FitnessTextMuted,
            )
        }
    }
}

@Composable
private fun CycleCard(
    label: String,
    priceYuan: String,
    originYuan: String,
    saveBadge: String,
    footnote: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        color = if (selected) FitnessSurfaceVariant else FitnessSurface,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, if (selected) accent else FitnessOutline),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FitnessTextPrimary)
                if (saveBadge.isNotEmpty()) {
                    Box(
                        modifier = Modifier.background(accent, PillShape).padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(text = saveBadge, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = FitnessOnAccent)
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(text = priceYuan, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = FitnessTextPrimary)
                if (originYuan.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = originYuan,
                        fontSize = 12.sp,
                        color = FitnessTextMuted,
                        textDecoration = TextDecoration.LineThrough,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = footnote, fontSize = 11.sp, color = FitnessTextMuted)
        }
    }
}

@Composable
private fun PerksBox(selectedTier: Tier) {
    val perks: List<Pair<Boolean, String>> = when (selectedTier) {
        Tier.FREE -> listOf(
            true to "4 套入门训练计划永久免费练",
            true to "40 个基础动作矢量示范与要领",
            true to "跟练计时、组数勾选与休息倒计时",
            true to "基础打卡记录（近 7 天与累计次数）",
            false to "高级计划自定义与换动作（Pro 解锁）",
            false to "自适应计划生成与动态调训（Max 专属）",
        )
        Tier.PRO -> listOf(
            true to "全部 16 套计划 + 80 个动作完整要领（全库任选）",
            true to "跟练自由换动作、自定义组次与休息时长",
            true to "计划离线缓存，地铁/弱网也能练",
            true to "完整历史记录与月度训练统计图表",
            false to "自适应计划生成与动态调训（Max 专属）",
        )
        Tier.MAX -> listOf(
            true to "包含 Pro 全部权益（全库 16 计划 + 80 动作）",
            true to "自适应计划生成：按目标/器械/每周天数定制",
            true to "周度智能调训：按上周完成情况自动加减强度",
            true to "深度数据报告：部位均衡度、容量趋势、达成率",
        )
    }
    Surface(
        color = FitnessSurface,
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, FitnessOutline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = when (selectedTier) {
                    Tier.FREE -> "Free 永久免费包含"
                    Tier.PRO -> "Pro 包含权益"
                    Tier.MAX -> "Max 包含权益"
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = FitnessTextMuted,
            )
            Spacer(modifier = Modifier.height(6.dp))
            perks.forEach { (enabled, text) ->
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = if (enabled) "✓" else "✕",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (enabled) (if (selectedTier == Tier.MAX) FitnessMaxAccent else FitnessAccent) else FitnessTextMuted,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = text,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = if (enabled) FitnessTextPrimary else FitnessTextMuted.copy(alpha = 0.65f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AgreementRow(
    checked: Boolean,
    shakeTick: Int,
    onToggle: () -> Unit,
) {
    val offsetX = remember { Animatable(0f) }
    LaunchedEffect(shakeTick) {
        if (shakeTick > 0) {
            offsetX.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 420
                    -12f at 60
                    12f at 120
                    -9f at 180
                    9f at 240
                    -5f at 300
                    0f at 420
                },
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .offset { androidx.compose.ui.unit.IntOffset(offsetX.value.roundToInt(), 0) }
            .clickable(onClick = onToggle)
            .testTag("paywall_agreement_row"),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(
                checkedColor = FitnessAccent,
                uncheckedColor = FitnessTextMuted,
                checkmarkColor = FitnessOnAccent,
            ),
            modifier = Modifier.size(28.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "我已阅读并同意《会员服务协议》：虚拟会员权益一经开通即时生效，非因服务不可用不支持无理由退款；单次购买 30/365 天时长，到期不自动续费。",
            fontSize = 10.5.sp,
            lineHeight = 15.sp,
            color = FitnessTextMuted,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

@Composable
private fun PaymentChannelRow(
    selectedChannel: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "支付方式",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = FitnessTextMuted,
            modifier = Modifier.padding(end = 2.dp),
        )
        ChannelChip(
            label = "支付宝",
            selected = selectedChannel == "ALIPAY",
            accent = Color(0xFF1677FF),
            onClick = { onSelect("ALIPAY") },
            modifier = Modifier.weight(1f).testTag("paywall_channel_ALIPAY"),
        )
        ChannelChip(
            label = "微信支付",
            selected = selectedChannel == "WECHAT",
            accent = Color(0xFF07C160),
            onClick = { onSelect("WECHAT") },
            modifier = Modifier.weight(1f).testTag("paywall_channel_WECHAT"),
        )
    }
}

@Composable
private fun ChannelChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        color = if (selected) accent.copy(alpha = 0.16f) else FitnessSurface,
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.2.dp,
            color = if (selected) accent else FitnessOutline,
        ),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (selected) "✓ $label" else label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) FitnessTextPrimary else FitnessTextMuted,
            )
        }
    }
}

private fun priceText(amountFen: Int): String =
    if (amountFen % 100 == 0) "¥${amountFen / 100}" else String.format("¥%.2f", amountFen / 100.0)
