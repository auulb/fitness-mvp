package com.fitness.feature.billing

import com.fitness.core.network.api.BillingApi
import com.fitness.core.network.dto.BillingProductDto
import com.fitness.core.network.dto.BillingProductsResponse
import com.fitness.feature.billing.data.BillingRepositoryImpl
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 接缝：BillingRepository 公开接口（Fake 外部 HTTP API，验证映射与错误兜底）。 */
class BillingRepositoryTest {

    private class FakeBillingApi(
        private val response: BillingProductsResponse? = null,
        private val error: Throwable? = null,
    ) : BillingApi {
        override suspend fun getProducts(): BillingProductsResponse {
            error?.let { throw it }
            return response!!
        }
    }

    @Test
    fun `拉取成功时将后端返回的产品编码、金额分与天数映射为领域模型`() = runTest {
        val apiResponse = BillingProductsResponse(
            products = listOf(
                BillingProductDto("PRO_MONTH", "PRO", 30, 2500),
                BillingProductDto("PRO_YEAR", "PRO", 365, 15800),
                BillingProductDto("MAX_MONTH", "MAX", 30, 4900),
                BillingProductDto("MAX_YEAR", "MAX", 365, 29800),
            ),
        )
        val repository = BillingRepositoryImpl(FakeBillingApi(response = apiResponse))

        val result = repository.getProducts()

        assertFalse(result.isLocalFallback)
        assertEquals(
            listOf(
                Triple("PRO_MONTH", 2500, 30),
                Triple("PRO_YEAR", 15800, 365),
                Triple("MAX_MONTH", 4900, 30),
                Triple("MAX_YEAR", 29800, 365),
            ),
            result.products.map { Triple(it.productCode, it.amountFen, it.durationDays) },
        )
        assertEquals(listOf("PRO", "PRO", "MAX", "MAX"), result.products.map { it.tier })
    }

    @Test
    fun `网络异常时兜底返回规格四档静态价格并标记本地缓存价格`() = runTest {
        val repository = BillingRepositoryImpl(
            FakeBillingApi(error = IOException("Failed to connect to 10.0.2.2:3000")),
        )

        val result = repository.getProducts()

        assertTrue(result.isLocalFallback)
        assertEquals(
            listOf(
                Triple("PRO_MONTH", 2500, 30),
                Triple("PRO_YEAR", 15800, 365),
                Triple("MAX_MONTH", 4900, 30),
                Triple("MAX_YEAR", 29800, 365),
            ),
            result.products.map { Triple(it.productCode, it.amountFen, it.durationDays) },
        )
    }

    @Test
    fun `服务端异常（非 IOException）时同样安全兜底不抛异常`() = runTest {
        val repository = BillingRepositoryImpl(
            FakeBillingApi(error = IllegalStateException("HTTP 502 Bad Gateway")),
        )

        val result = repository.getProducts()

        assertTrue(result.isLocalFallback)
        assertEquals(4, result.products.size)
        assertEquals(2500, result.products.first { it.productCode == "PRO_MONTH" }.amountFen)
        assertEquals(29800, result.products.first { it.productCode == "MAX_YEAR" }.amountFen)
    }
}
