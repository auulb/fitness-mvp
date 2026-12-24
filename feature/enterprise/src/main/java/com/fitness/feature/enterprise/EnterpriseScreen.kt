package com.fitness.feature.enterprise

import androidx.compose.runtime.Composable

/** 企业咨询路由入口（T01 在 FitnessApp 路由 "enterprise" 挂载），委托给 T09 真实落地页。 */
@Composable
fun EnterpriseScreen(
    onBack: () -> Unit = {},
) {
    EnterpriseInquiryScreen(onBack = onBack)
}
