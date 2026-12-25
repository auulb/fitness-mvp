package com.fitness.feature.billing.data

import android.content.Context
import androidx.core.content.edit
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.network.api.AuthApi
import com.fitness.core.network.auth.TokenStore
import com.fitness.core.network.dto.AuthResponseDto
import com.fitness.core.network.dto.SmsLoginRequest
import com.fitness.core.network.dto.SmsSendRequest
import com.fitness.core.network.dto.WechatLoginRequest
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.Serializable
import retrofit2.HttpException
import java.io.IOException

/** 前端登录态（T05 购买前通过 `authState.value.isLoggedIn` 判断是否已登录）。 */
data class AuthState(
    val isLoggedIn: Boolean = false,
    val userId: Long? = null,
    val nickname: String? = null,
    val phone: String? = null,
    val maskedPhone: String? = null,
    val tier: String = "FREE",
) {
    /** 「我的」页展示名：优先昵称，其次手机号掩码。 */
    val displayLabel: String
        get() = when {
            !isLoggedIn -> ""
            !maskedPhone.isNullOrBlank() && (nickname.isNullOrBlank() || nickname == "健身用户") -> maskedPhone!!
            !nickname.isNullOrBlank() -> nickname
            !maskedPhone.isNullOrBlank() -> maskedPhone
            else -> "已登录用户"
        }
}

interface AuthRepository {
    val authState: StateFlow<AuthState>
    suspend fun loginWithWechat(code: String): Result<AuthState>
    /** 成功返回下次可重发的秒数（通常 60）。 */
    suspend fun sendSmsCode(phone: String): Result<Int>
    suspend fun loginWithSms(phone: String, code: String): Result<AuthState>
    fun logout()
    /** 重新核对 TokenStore（例如 401 拦截器清 token 后），返回最新登录态。 */
    fun refreshAuthState(): AuthState
}

class AuthRepositoryImpl @Inject constructor(
    @ApplicationContext context: Context,
    private val authApi: AuthApi,
    private val tokenStore: TokenStore,
    private val entitlementCache: EntitlementCache? = null,
) : AuthRepository {
    private val profilePrefs = context.getSharedPreferences(PREFS_PROFILE, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _authState = MutableStateFlow(restoreAuthState())
    override val authState: StateFlow<AuthState> = _authState.asStateFlow()

    override suspend fun loginWithWechat(code: String): Result<AuthState> = runCatching {
        val response = authApi.wechatLogin(WechatLoginRequest(code))
        applyLogin(response)
    }.mapError("微信登录失败，请稍后重试")

    override suspend fun sendSmsCode(phone: String): Result<Int> = runCatching {
        val res = authApi.sendSmsCode(SmsSendRequest(phone))
        res.resendAfter
    }.mapError("验证码发送失败，请稍后重试")

    override suspend fun loginWithSms(phone: String, code: String): Result<AuthState> = runCatching {
        val response = authApi.smsLogin(SmsLoginRequest(phone, code))
        applyLogin(response)
    }.mapError("登录失败，请稍后重试")

    private fun <T> Result<T>.mapError(fallback: String): Result<T> = fold(
        onSuccess = { Result.success(it) },
        onFailure = { e ->
            val msg = when (e) {
                is HttpException -> {
                    val body = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
                    val serverError = body?.let(::parseApiErrorMessage)
                    serverError ?: when (e.code()) {
                        400 -> fallback
                        429 -> "操作过于频繁，请稍后再试"
                        401 -> "登录已过期，请重新登录"
                        else -> "服务器繁忙（${e.code()}），请稍后重试"
                    }
                }
                is IOException -> "网络连接失败，请检查网络后重试"
                else -> e.message ?: fallback
            }
            Result.failure(IllegalStateException(msg, e))
        },
    )

    private fun parseApiErrorMessage(body: String): String? =
        runCatching {
            json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()

    private fun applyLogin(response: AuthResponseDto): AuthState {
        tokenStore.saveTokens(response.accessToken, response.refreshToken)
        // 登录返回的 entitlement 同步写入权益缓存（后端已做惰性到期回落，本地再兜底校验 validUntil）；
        // EntitlementSyncerImpl 同时会监听 authState 变化触发 /me/entitlement 刷新。
        entitlementCache?.let { cache ->
            val validUntilMs = response.entitlement.validUntil?.let { iso ->
                runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrNull()
            }
            if (response.entitlement.tier == "FREE" || (validUntilMs != null && validUntilMs <= System.currentTimeMillis())) {
                cache.write("FREE", null)
            } else {
                cache.write(response.entitlement.tier, validUntilMs)
            }
        }
        val state = AuthState(
            isLoggedIn = true,
            userId = response.user.id,
            nickname = response.user.nickname,
            phone = response.user.phone,
            maskedPhone = response.user.maskedPhone ?: maskPhone(response.user.phone),
            tier = response.entitlement.tier,
        )
        profilePrefs.edit {
            putString(KEY_PROFILE, serializeProfile(state))
        }
        _authState.value = state
        return state
    }

    override fun logout() {
        entitlementCache?.clear()
        tokenStore.clear()
        profilePrefs.edit().remove(KEY_PROFILE).apply()
        _authState.value = AuthState()
    }

    override fun refreshAuthState(): AuthState {
        val restored = restoreAuthState()
        _authState.value = restored
        return restored
    }

    private fun restoreAuthState(): AuthState {
        val hasToken = !tokenStore.getAccessToken().isNullOrBlank()
        if (!hasToken) return AuthState()
        val cached = profilePrefs.getString(KEY_PROFILE, null)
        if (!cached.isNullOrBlank()) {
            val parsed = runCatching { json.decodeFromString(CachedProfile.serializer(), cached) }.getOrNull()
            if (parsed != null) {
                return AuthState(
                    isLoggedIn = true,
                    userId = parsed.userId.takeIf { it > 0L },
                    nickname = parsed.nickname,
                    phone = parsed.phone,
                    maskedPhone = parsed.maskedPhone ?: maskPhone(parsed.phone),
                    tier = parsed.tier,
                )
            }
        }
        return AuthState(isLoggedIn = true, tier = "FREE")
    }

    private fun serializeProfile(state: AuthState): String = json.encodeToString(
        CachedProfile.serializer(),
        CachedProfile(
            userId = state.userId ?: 0L,
            nickname = state.nickname,
            phone = state.phone,
            maskedPhone = state.maskedPhone,
            tier = state.tier,
        ),
    )

    private fun maskPhone(phone: String?): String? =
        if (phone != null && phone.length >= 7) phone.take(3) + "****" + phone.takeLast(4) else phone

    private companion object {
        const val PREFS_PROFILE = "fitness_auth_profile"
        const val KEY_PROFILE = "profile_json"
    }

    @Serializable
    private data class CachedProfile(
        val userId: Long = 0L,
        val nickname: String? = null,
        val phone: String? = null,
        val maskedPhone: String? = null,
        val tier: String = "FREE",
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthModule {
    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindWorkoutSyncer(impl: WorkoutSyncCoordinator): WorkoutSyncer
}
