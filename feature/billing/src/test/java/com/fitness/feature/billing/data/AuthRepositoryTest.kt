package com.fitness.feature.billing.data

import androidx.test.core.app.ApplicationProvider
import com.fitness.core.network.api.AuthApi
import com.fitness.core.network.auth.InMemoryTokenStore
import com.fitness.core.network.dto.AuthResponseDto
import com.fitness.core.network.dto.AuthUserDto
import com.fitness.core.network.dto.EntitlementDto
import com.fitness.core.network.dto.SmsLoginRequest
import com.fitness.core.network.dto.SmsSendRequest
import com.fitness.core.network.dto.SmsSendResponseDto
import com.fitness.core.network.dto.WechatLoginRequest
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuthRepositoryTest {

    private class FakeAuthApi : AuthApi {
        override suspend fun wechatLogin(body: WechatLoginRequest): AuthResponseDto {
            if (body.code.isBlank()) throw IOException("bad code")
            return AuthResponseDto(
                accessToken = "wx-access-${body.code}",
                refreshToken = "wx-refresh",
                user = AuthUserDto(id = 42L, nickname = "微信健友", maskedPhone = null),
                entitlement = EntitlementDto("FREE", null),
            )
        }

        override suspend fun sendSmsCode(body: SmsSendRequest): SmsSendResponseDto =
            SmsSendResponseDto(ok = true, expiresIn = 300, resendAfter = 60, debugCode = "123456")

        override suspend fun smsLogin(body: SmsLoginRequest): AuthResponseDto =
            AuthResponseDto(
                accessToken = "sms-access-${body.phone}",
                refreshToken = "sms-refresh",
                user = AuthUserDto(id = 7L, nickname = "健身用户", phone = body.phone, maskedPhone = "138****5678"),
                entitlement = EntitlementDto("FREE", null),
            )
    }

    @Test
    fun `短信登录保存 token 并更新 AuthState，重启后可恢复登录态，登出清空`() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val tokenStore = InMemoryTokenStore()
        val repo = AuthRepositoryImpl(context, FakeAuthApi(), tokenStore)

        assertFalse(repo.authState.value.isLoggedIn)

        val result = repo.loginWithSms("13812345678", "123456")
        assertTrue(result.isSuccess)
        assertEquals("sms-access-13812345678", tokenStore.getAccessToken())
        val state = repo.authState.value
        assertTrue(state.isLoggedIn)
        assertEquals(7L, state.userId)
        assertEquals("138****5678", state.maskedPhone)

        // 模拟进程重启：同一 Context + 同一 SharedPreferencesTokenStore 持久化介质重新构造
        val repoRestarted = AuthRepositoryImpl(context, FakeAuthApi(), tokenStore)
        assertTrue(repoRestarted.authState.value.isLoggedIn)
        assertEquals("138****5678", repoRestarted.authState.value.maskedPhone)

        repoRestarted.logout()
        assertNull(tokenStore.getAccessToken())
        assertFalse(repoRestarted.authState.value.isLoggedIn)
    }

    @Test
    fun `微信 code 登录与发码接口返回结果`() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val tokenStore = InMemoryTokenStore()
        val repo = AuthRepositoryImpl(context, FakeAuthApi(), tokenStore)

        val send = repo.sendSmsCode("13812345678")
        assertTrue(send.isSuccess)
        assertEquals(60, send.getOrThrow())

        val login = repo.loginWithWechat("wx-code-1")
        assertTrue(login.isSuccess)
        assertEquals("wx-access-wx-code-1", tokenStore.getAccessToken())
        assertEquals("微信健友", login.getOrThrow().nickname)
    }
}
