package com.fitness.feature.home.adaptive

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 本地智能计划入口路由（v0.04a / Ticket 07）：
 * 直接承载零联网、不限次的 5 步本地智能计划向导 [PlanWizardScreen]。
 */
@Composable
fun AdaptivePlanScreen(
    onShowPaywall: () -> Unit = {},
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    PlanWizardScreen(
        onBack = onBack,
        modifier = modifier,
    )
}
