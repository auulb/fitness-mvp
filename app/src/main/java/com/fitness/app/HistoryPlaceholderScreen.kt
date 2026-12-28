package com.fitness.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.fitness.feature.history.HistoryScreen

/**
 * 「历史」Tab 入口（已由 Ticket 06 切换至完整月历与单日补录页 [HistoryScreen]，保持 FitnessApp.kt 零改动）。
 */
@Composable
fun HistoryPlaceholderScreen(
    onOpenStats: () -> Unit,
    onOpenPlanLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HistoryScreen(
        onOpenStats = onOpenStats,
        onOpenPlanLibrary = onOpenPlanLibrary,
        modifier = modifier,
    )
}
