package com.fitness.core.network.auth

import javax.inject.Inject

/**
 * 微信 SDK 抽象（T04 抽象接口 + 安全默认实现；T06 接入官方 SDK 后替换 Hilt 绑定）。
 */
interface WechatBridge {
    /** 是否安装微信（未安装时登录弹层隐藏微信主按钮）。 */
    fun isWechatInstalled(): Boolean

    /** 拉起微信授权并返回 code；默认实现未接入 SDK，被调用时抛异常由 ViewModel 转为中文提示。 */
    suspend fun requestAuthCode(): String
}

class DefaultWechatBridge @Inject constructor() : WechatBridge {
    override fun isWechatInstalled(): Boolean = false

    override suspend fun requestAuthCode(): String {
        throw IllegalStateException("微信登录暂未接入官方 SDK，请使用手机号验证码登录")
    }
}
