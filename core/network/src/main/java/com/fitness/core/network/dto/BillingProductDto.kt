package com.fitness.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class BillingProductDto(
    val productCode: String,
    val tier: String,
    val durationDays: Int,
    val amountFen: Int,
)

@Serializable
data class BillingProductsResponse(
    val products: List<BillingProductDto>,
)
