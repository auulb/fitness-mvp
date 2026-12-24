package com.fitness.core.network.api

import com.fitness.core.network.dto.DeactivateResponseDto
import retrofit2.http.POST

/** T10 账号注销接口（JWT 由 AuthInterceptor 注入）。 */
interface AccountApi {
    @POST("api/v1/me/deactivate")
    suspend fun deactivateAccount(): DeactivateResponseDto
}
