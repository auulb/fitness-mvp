package com.fitness.feature.workout.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fitness.feature.workout.ui.ExerciseDetailScreen
import com.fitness.feature.workout.ui.ExerciseLibraryScreen

/** 动作库内部路由名（:feature:workout 自持，不依赖 :app）。 */
object ExerciseLibraryRoutes {
    const val EXERCISE_LIBRARY: String = "exercise_library"
    const val EXERCISE_DETAIL: String = "exercise_detail"
    const val ARG_EXERCISE_ID: String = "exerciseId"
    const val EXERCISE_DETAIL_PATTERN: String = "$EXERCISE_DETAIL/{$ARG_EXERCISE_ID}"

    fun exerciseDetail(exerciseId: Int): String = "$EXERCISE_DETAIL/$exerciseId"
}

/**
 * 动作库 -> 动作详情 内部导航容器。
 * T03 跟练页或 T05 定价弹层可直接复用 [ExerciseLibraryRoutes] 与外层 [onUpgradeClick] 回调。
 */
@Composable
fun ExerciseLibraryNavHost(
    onUpgradeClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = ExerciseLibraryRoutes.EXERCISE_LIBRARY,
        modifier = modifier,
    ) {
        composable(ExerciseLibraryRoutes.EXERCISE_LIBRARY) {
            ExerciseLibraryScreen(
                onExerciseClick = { exerciseId ->
                    navController.navigate(ExerciseLibraryRoutes.exerciseDetail(exerciseId)) {
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(
            route = ExerciseLibraryRoutes.EXERCISE_DETAIL_PATTERN,
            arguments = listOf(
                navArgument(ExerciseLibraryRoutes.ARG_EXERCISE_ID) { type = NavType.IntType },
            ),
        ) {
            ExerciseDetailScreen(
                onBack = { navController.popBackStack() },
                onUpgradeClick = onUpgradeClick,
            )
        }
    }
}
