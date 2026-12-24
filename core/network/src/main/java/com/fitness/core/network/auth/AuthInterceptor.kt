package com.fitness.core.network.auth

import okhttp3.Interceptor
import okhttp3.Response

/**
 * 自动为业务接口附带 `Authorization: Bearer <accessToken>`。
 * 登录/发码接口（/api/v1/auth/ 前缀）不附带 Token；收到 401 时若 Token 未被新登录替换则清理本地 Token。
 */
class AuthInterceptor(
    private val tokenStore: TokenStore,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val isAuthEndpoint = original.url.encodedPath.startsWith("/api/v1/auth/")
        val existingToken = tokenStore.getAccessToken()

        val request = if (!isAuthEndpoint && !existingToken.isNullOrBlank() && original.header("Authorization") == null) {
            original.newBuilder().header("Authorization", "Bearer $existingToken").build()
        } else {
            original
        }

        val response = chain.proceed(request)
        if (response.code == 401 && !isAuthEndpoint) {
            val sentHeader = request.header("Authorization")
            val sentToken = sentHeader?.removePrefix("Bearer ")?.trim()
            if (!sentToken.isNullOrBlank() && sentToken == tokenStore.getAccessToken()) {
                tokenStore.clear()
            }
        }
        return response
    }
}
