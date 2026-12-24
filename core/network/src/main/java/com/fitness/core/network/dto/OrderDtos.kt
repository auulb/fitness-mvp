package com.fitness.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class MeEntitlementDto(
    val tier: String = "FREE",
    val validUntil: String? = null,
)

@Serializable
data class CreateOrderRequest(
    val productCode: String,
    val channel: String,
)

@Serializable
data class CreateOrderResponse(
    val outTradeNo: String,
    val status: String,
    val planTier: String,
    val durationDays: Int,
    val amountFen: Int,
    val channel: String,
    val payParams: JsonObject? = null,
    val sandboxEnabled: Boolean = false,
)

@Serializable
data class OrderStatusDto(
    val outTradeNo: String,
    val status: String,
    val planTier: String = "",
    val durationDays: Int = 0,
    val amountFen: Int = 0,
    val channel: String = "",
    val paidAt: String? = null,
    val fulfilledAt: String? = null,
    val entitlement: MeEntitlementDto? = null,
    val productCode: String = "",
    val transactionId: String? = null,
    val createdAt: String? = null,
)

@Serializable
data class MyOrdersResponse(
    val orders: List<OrderStatusDto> = emptyList(),
)

@Serializable
data class SandboxMarkPaidRequest(
    val outTradeNo: String,
    val amountFen: Int? = null,
)

@Serializable
data class SandboxCallbackRequest(
    val outTradeNo: String,
    val amountFen: Int? = null,
    val transactionId: String? = null,
)
