package com.fitness.feature.billing.ui

import com.fitness.core.network.dto.OrderStatusDto
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val NON_TERMINAL_EXCLUDED = setOf("FULFILLED", "CLOSED", "REFUNDED")

/** 订单金额展示：分精确转元字符串，如 2500 -> "¥25.00"。 */
fun formatOrderAmountYuan(amountFen: Int): String {
    val abs = kotlin.math.abs(amountFen)
    val sign = if (amountFen < 0) "-" else ""
    return String.format(Locale.US, "%s¥%d.%02d", sign, abs / 100, abs % 100)
}

fun orderStatusLabel(status: String): String = when (status.uppercase()) {
    "CREATED", "PAYING" -> "支付中"
    "PAID" -> "已付款"
    "FULFILLED" -> "已到账"
    "CLOSED" -> "已关闭"
    "REFUNDING" -> "退款中"
    "REFUNDED" -> "已退款"
    else -> status
}

/** 非终态（非 FULFILLED/CLOSED/REFUNDED）订单可手动同步。 */
fun isOrderNonTerminal(status: String): Boolean =
    status.uppercase() !in NON_TERMINAL_EXCLUDED

fun orderPlanTitle(order: OrderStatusDto): String {
    val tier = when {
        order.planTier.equals("MAX", ignoreCase = true) || order.productCode.startsWith("MAX") -> "Max"
        else -> "Pro"
    }
    val period = when {
        order.durationDays == 365 || order.productCode.endsWith("YEAR") -> "年卡"
        else -> "月卡"
    }
    return "$tier $period"
}

fun orderChannelLabel(channel: String): String = when (channel.uppercase()) {
    "WECHAT" -> "微信支付"
    "ALIPAY" -> "支付宝"
    else -> channel
}

fun formatOrderTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        val zoned = Instant.parse(iso).atZone(ZoneId.systemDefault())
        zoned.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault()))
    } catch (_: Throwable) {
        iso
    }
}
