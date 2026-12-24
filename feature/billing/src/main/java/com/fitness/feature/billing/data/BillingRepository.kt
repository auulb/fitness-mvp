package com.fitness.feature.billing.data

import com.fitness.core.network.api.BillingApi
import java.util.concurrent.CancellationException
import javax.inject.Inject

data class BillingProduct(
    val productCode: String,
    val tier: String,
    val durationDays: Int,
    val amountFen: Int,
)

data class BillingProducts(
    val products: List<BillingProduct>,
    val isLocalFallback: Boolean,
)

interface BillingRepository {
    suspend fun getProducts(): BillingProducts
}

/** 后端不可用时的本地兜底价格（规格 3.1 / 9.3：仅做展示兜底，下单金额永远以后端为准）。 */
val FALLBACK_BILLING_PRODUCTS: List<BillingProduct> = listOf(
    BillingProduct(productCode = "PRO_MONTH", tier = "PRO", durationDays = 30, amountFen = 2500),
    BillingProduct(productCode = "PRO_YEAR", tier = "PRO", durationDays = 365, amountFen = 15800),
    BillingProduct(productCode = "MAX_MONTH", tier = "MAX", durationDays = 30, amountFen = 4900),
    BillingProduct(productCode = "MAX_YEAR", tier = "MAX", durationDays = 365, amountFen = 29800),
)

class BillingRepositoryImpl @Inject constructor(
    private val api: BillingApi,
) : BillingRepository {
    override suspend fun getProducts(): BillingProducts {
        return try {
            val remote = api.getProducts()
            if (remote.products.isEmpty()) {
                BillingProducts(FALLBACK_BILLING_PRODUCTS, isLocalFallback = true)
            } else {
                BillingProducts(
                    products = remote.products.map { dto ->
                        BillingProduct(
                            productCode = dto.productCode,
                            tier = dto.tier,
                            durationDays = dto.durationDays,
                            amountFen = dto.amountFen,
                        )
                    },
                    isLocalFallback = false,
                )
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            BillingProducts(FALLBACK_BILLING_PRODUCTS, isLocalFallback = true)
        }
    }
}
