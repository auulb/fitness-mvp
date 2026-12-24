package com.fitness.core.network.api

import com.fitness.core.network.dto.AuthResponseDto
import com.fitness.core.network.dto.SmsLoginRequest
import com.fitness.core.network.dto.SmsSendRequest
import com.fitness.core.network.dto.SmsSendResponseDto
import com.fitness.core.network.dto.WechatLoginRequest
import retrofit2.http.Body
import retrofit2.http.POST

interface AuthApi {
    @POST("api/v1/auth/wechat")
    suspend fun wechatLogin(@Body body: WechatLoginRequest): AuthResponseDto

    @POST("api/v1/auth/sms/send")
    suspend fun sendSmsCode(@Body body: SmsSendRequest): SmsSendResponseDto

    @POST("api/v1/auth/sms/login")
    suspend fun smsLogin(@Body body: SmsLoginRequest): AuthResponseDto
}
