package com.fitness.core.network.auth

import javax.inject.Inject

/** 微信 SDK 登录抽象。 */
interface WechatBridge {
    /** 是否安装微信（未安装时登录弹层隐藏微信主按钮）。 */
    fun isWechatInstalled(): Boolean

    /** 拉起微信授权并返回 code。 */
    suspend fun requestAuthCode(): String
}

/** 保留兼容占位实现（不再作为生产默认绑定；生产默认见 AuthBridgeModule -> OpenSdkWechatBridge）。 */
class DefaultWechatBridge @Inject constructor() : WechatBridge {
    override fun isWechatInstalled(): Boolean = false

    override suspend fun requestAuthCode(): String {
        throw IllegalStateException("微信登录暂不可用，请使用手机号验证码登录")
    }
}
