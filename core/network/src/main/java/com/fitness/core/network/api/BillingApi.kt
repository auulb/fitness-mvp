package com.fitness.core.network.api

import com.fitness.core.network.dto.BillingProductsResponse
import retrofit2.http.GET

interface BillingApi {
    @GET("api/v1/billing/products")
    suspend fun getProducts(): BillingProductsResponse
}
