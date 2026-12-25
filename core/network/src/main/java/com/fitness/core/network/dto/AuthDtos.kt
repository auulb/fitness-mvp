package com.fitness.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class WechatLoginRequest(val code: String)

@Serializable
data class SmsSendRequest(val phone: String)

@Serializable
data class SmsSendResponseDto(
    val ok: Boolean = true,
    val expiresIn: Int = 300,
    val resendAfter: Int = 60,
    val debugCode: String? = null,
)

@Serializable
data class SmsLoginRequest(val phone: String, val code: String)

@Serializable
data class AuthUserDto(
    val id: Long,
    val nickname: String = "健身用户",
    val phone: String? = null,
    val maskedPhone: String? = null,
)

@Serializable
data class EntitlementDto(
    val tier: String = "FREE",
    val validUntil: String? = null,
)

@Serializable
data class AuthResponseDto(
    val accessToken: String,
    val refreshToken: String,
    val user: AuthUserDto,
    val entitlement: EntitlementDto = EntitlementDto(),
)
