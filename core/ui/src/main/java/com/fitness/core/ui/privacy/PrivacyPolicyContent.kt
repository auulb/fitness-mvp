package com.fitness.core.ui.privacy

/** 内置隐私政策与用户协议文本（本地展示，不依赖外部网页）。 */
object PrivacyPolicyContent {
    /** 清理空值与占位邮箱，避免把示例邮箱展示给真实用户。 */
    fun sanitizeContactEmail(contactEmail: String?): String? =
        contactEmail?.trim()?.takeIf { it.isNotEmpty() && !it.equals("support@example.com", ignoreCase = true) && !it.contains("example.com", ignoreCase = true) }

    val SUMMARY_POINTS: List<String> = listOf(
        "1. 信息收集范围：手机号或微信 openid 用于登录与会员权益；训练记录用于统计与云端同步；企业表单字段用于顾问联系。",
        "2. 第三方 SDK：微信 OpenSDK（微信登录/微信支付）、支付宝 SDK（支付宝支付）、JNA（本地计算桥接，不收集数据）。",
        "3. 权限说明：仅申请网络、震动、通知权限；不申请通讯录、定位、电话权限。",
        "4. 账号注销：在「我的」页面可随时注销账号，云端训练记录删除、手机号与微信解绑。",
        "5. 同意前不会初始化任何第三方统计、支付、推送 SDK。",
    )

    val FULL_TEXT: String get() = fullText(null)

    fun fullText(contactEmail: String? = null): String = buildString {
        appendLine("一、信息收集与使用范围")
        appendLine("1. 手机号 / 微信 openid：用于账号登录、身份识别与订阅权益归属。")
        appendLine("2. 训练记录（计划、动作、组次、时长、容量等）：用于本地统计图表与登录后的云端备份同步。")
        appendLine("3. 企业咨询表单（公司名称、联系人、联系方式、预计人数、备注）：仅用于企业顾问与您取得联系。")
        appendLine("4. 本地存储：上述数据优先保存在本机，未登录时训练记录不会上传云端。")
        appendLine()
        appendLine("二、第三方 SDK 清单")
        appendLine("1. 微信 OpenSDK（腾讯）：用于微信登录与微信支付；仅在您发起对应功能或同意隐私政策后初始化。")
        appendLine("2. 支付宝 SDK（蚂蚁集团）：用于支付宝 App 支付；仅在您发起支付宝支付时按需初始化。")
        appendLine("3. JNA（Java Native Access）：用于本地 Rust 训练计划引擎的计算桥接，纯本地运行，不收集也不上传任何数据。")
        appendLine()
        appendLine("三、权限清单")
        appendLine("申请权限：网络（INTERNET，用于登录、权益与云同步）、震动（VIBRATE，用于组间休息倒计时提醒）、通知（用于训练提醒）。")
        appendLine("明确不申请：通讯录、定位、电话权限。")
        appendLine()
        appendLine("四、账号注销与个人数据删除")
        appendLine("您可在「我的 → 账号注销」自助申请注销。注销后：服务端删除云端训练记录、解绑并清空手机号与微信 openid、会员权益重置为 Free，本地登录态与缓存一并清除，不可恢复。历史订单仅保留脱敏外键供财务审计。")
        appendLine()
        appendLine("五、联系我们")
        val email = sanitizeContactEmail(contactEmail)
        if (email != null) {
            append("如有隐私相关问题，请联系客服邮箱：$email，或在 App「我的 → 意见反馈」中提交问题。")
        } else {
            append("如有隐私相关问题，请通过 App「我的 → 意见反馈」与我们联系。")
        }
    }
}
