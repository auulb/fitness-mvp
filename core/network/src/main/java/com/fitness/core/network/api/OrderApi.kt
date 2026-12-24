package com.fitness.core.network.api

import com.fitness.core.network.dto.CreateOrderRequest
import com.fitness.core.network.dto.CreateOrderResponse
import com.fitness.core.network.dto.MeEntitlementDto
import com.fitness.core.network.dto.MyOrdersResponse
import com.fitness.core.network.dto.OrderStatusDto
import com.fitness.core.network.dto.SandboxCallbackRequest
import com.fitness.core.network.dto.SandboxMarkPaidRequest
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface OrderApi {
    @POST("api/v1/orders")
    suspend fun createOrder(@Body body: CreateOrderRequest): CreateOrderResponse

    @GET("api/v1/orders/{outTradeNo}")
    suspend fun getOrder(@Path("outTradeNo") outTradeNo: String): OrderStatusDto

    @POST("api/v1/orders/{outTradeNo}/sync")
    suspend fun syncOrder(
        @Path("outTradeNo") outTradeNo: String,
        @Body body: Map<String, String> = emptyMap(),
    ): OrderStatusDto

    @GET("api/v1/me/orders")
    suspend fun listMyOrders(): MyOrdersResponse
}

interface EntitlementApi {
    @GET("api/v1/me/entitlement")
    suspend fun getEntitlement(): MeEntitlementDto
}

/** 沙箱联调接口（仅后端 ENABLE_SANDBOX_PAY 开启时存在）；T06 真实支付不依赖它。 */
interface SandboxPayApi {
    @POST("api/v1/sandbox/mark-paid")
    suspend fun markPaid(@Body body: SandboxMarkPaidRequest): Map<String, kotlinx.serialization.json.JsonElement>

    @POST("api/v1/callbacks/sandbox")
    suspend fun sendSandboxCallback(@Body body: SandboxCallbackRequest): Map<String, kotlinx.serialization.json.JsonElement>
}
