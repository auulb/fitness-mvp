package com.fitness.core.network.auth

import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthInterceptorTest {

    private class FakeChain(private val request: Request, private val statusCode: Int = 200) :
        Interceptor.Chain {
        var proceededRequest: Request? = null

        override fun request(): Request = request
        override fun proceed(request: Request): Response {
            proceededRequest = request
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(statusCode)
                .message("OK")
                .body("{}".toResponseBody("application/json".toMediaType()))
                .build()
        }

        override fun connection() = null
        override fun call() = throw UnsupportedOperationException()
        override fun connectTimeoutMillis() = 0
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun readTimeoutMillis() = 0
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun writeTimeoutMillis() = 0
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
    }

    @Test
    fun `已登录请求自动附带 Bearer Token，登录与发码接口不附带`() {
        val store = InMemoryTokenStore().apply { saveTokens("tok-abc", "ref-abc") }
        val interceptor = AuthInterceptor(store)

        val protectedChain = FakeChain(Request.Builder().url("http://127.0.0.1/api/v1/me/entitlement").build())
        interceptor.intercept(protectedChain)
        assertEquals("Bearer tok-abc", protectedChain.proceededRequest?.header("Authorization"))

        val syncChain = FakeChain(Request.Builder().url("http://127.0.0.1/api/v1/workout-records/sync").build())
        interceptor.intercept(syncChain)
        assertEquals("Bearer tok-abc", syncChain.proceededRequest?.header("Authorization"))

        val sendChain = FakeChain(Request.Builder().url("http://127.0.0.1/api/v1/auth/sms/send").build())
        interceptor.intercept(sendChain)
        assertNull(sendChain.proceededRequest?.header("Authorization"))
    }

    @Test
    fun `401 仅在 token 未被新登录替换时清理 TokenStore`() {
        val store = InMemoryTokenStore().apply { saveTokens("tok-old", "ref-old") }
        val interceptor = AuthInterceptor(store)

        interceptor.intercept(FakeChain(Request.Builder().url("http://127.0.0.1/api/v1/me/entitlement").build(), 401))
        assertNull(store.getAccessToken())

        store.saveTokens("tok-new", "ref-new")
        // 模拟旧请求发出后用户已重新登录，响应回来时 token 已变化，不应清掉新 token
        val oldChain = object : Interceptor.Chain by FakeChain(
            Request.Builder().url("http://127.0.0.1/api/v1/me/entitlement")
                .header("Authorization", "Bearer tok-old").build(),
            401,
        ) {}
        interceptor.intercept(oldChain)
        assertEquals("tok-new", store.getAccessToken())
    }
}
