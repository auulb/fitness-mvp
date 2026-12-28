package com.fitness.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fitness.feature.home.HomeScreen
import com.fitness.feature.home.adaptive.AdaptivePlanScreen
import com.fitness.feature.home.plan.PlanDetailScreen
import com.fitness.feature.home.plan.PlanLibraryScreen
import com.fitness.feature.workout.navigation.ExerciseLibraryNavHost
import com.fitness.feature.workout.ui.session.WorkoutSessionScreen
import com.fitness.feature.workout.ui.stats.StatsScreen

object FitnessRoutes {
    const val HOME = "home"
    const val PLAN_LIBRARY = "plan_library"
    const val EXERCISE_LIBRARY = "exercise_library"
    const val SETTINGS = "settings"
    const val ADAPTIVE_PLAN = "adaptive_plan"

    const val ARG_GOAL = "goal"
    const val PLAN_LIBRARY_PATTERN = "$PLAN_LIBRARY?$ARG_GOAL={$ARG_GOAL}"
    fun planLibrary(goal: String? = null): String =
        if (goal.isNullOrBlank()) PLAN_LIBRARY else "$PLAN_LIBRARY?$ARG_GOAL=${android.net.Uri.encode(goal)}"

    const val PLAN_DETAIL = "plan_detail"
    const val ARG_PLAN_ID = "planId"
    const val PLAN_DETAIL_PATTERN = "$PLAN_DETAIL/{$ARG_PLAN_ID}"
    fun planDetail(planId: Int): String = "$PLAN_DETAIL/$planId"

    const val WORKOUT_SESSION = "workout_session"
    const val ARG_DAY_INDEX = "dayIndex"
    const val WORKOUT_SESSION_PATTERN = "$WORKOUT_SESSION/{$ARG_PLAN_ID}/{$ARG_DAY_INDEX}"
    fun workoutSession(planId: Int, dayIndex: Int): String = "$WORKOUT_SESSION/$planId/$dayIndex"

    const val STATS = "stats"
    const val ARG_RECORD_ID = "recordId"
    const val STATS_PATTERN = "$STATS?$ARG_RECORD_ID={$ARG_RECORD_ID}"
    fun stats(recordId: Long? = null): String = if (recordId != null) "$STATS?$ARG_RECORD_ID=$recordId" else STATS
}

private data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val bottomTabs = listOf(
    BottomTab(FitnessRoutes.HOME, "首页", Icons.Filled.Home),
    BottomTab(FitnessRoutes.PLAN_LIBRARY, "计划", Icons.Filled.DateRange),
    BottomTab(FitnessRoutes.EXERCISE_LIBRARY, "动作", Icons.AutoMirrored.Filled.ViewList),
    BottomTab(FitnessRoutes.SETTINGS, "设置", Icons.Filled.Settings),
)

private fun NavHostController.switchBottomTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun FitnessApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val currentBaseRoute = currentRoute?.substringBefore("?")
    val showBottomBar = bottomTabs.any { it.route == currentBaseRoute }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    bottomTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentBaseRoute == tab.route,
                            onClick = { navController.switchBottomTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = FitnessRoutes.HOME,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(FitnessRoutes.HOME) {
                HomeScreen(
                    onNavigateToProfile = { navController.switchBottomTab(FitnessRoutes.SETTINGS) },
                    onNavigateToPlanLibrary = { goal ->
                        if (goal.isNullOrBlank()) {
                            navController.switchBottomTab(FitnessRoutes.PLAN_LIBRARY)
                        } else {
                            navController.navigate(FitnessRoutes.planLibrary(goal)) { launchSingleTop = true }
                        }
                    },
                    onOpenPlan = { planId -> navController.navigate(FitnessRoutes.planDetail(planId)) },
                    onStartWorkout = { planId, dayIndex ->
                        navController.navigate(FitnessRoutes.workoutSession(planId, dayIndex))
                    },
                    onNavigateToStats = { navController.navigate(FitnessRoutes.stats()) },
                    onAdaptivePlanClick = { navController.navigate(FitnessRoutes.ADAPTIVE_PLAN) },
                )
            }
            composable(
                route = FitnessRoutes.PLAN_LIBRARY_PATTERN,
                arguments = listOf(
                    navArgument(FitnessRoutes.ARG_GOAL) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                PlanLibraryScreen(
                    onPlanClick = { planId -> navController.navigate(FitnessRoutes.planDetail(planId)) },
                    initialGoal = entry.arguments?.getString(FitnessRoutes.ARG_GOAL),
                )
            }
            composable(
                route = FitnessRoutes.PLAN_DETAIL_PATTERN,
                arguments = listOf(navArgument(FitnessRoutes.ARG_PLAN_ID) { type = NavType.IntType }),
            ) {
                PlanDetailScreen(
                    onBack = { navController.popBackStack() },
                    onStartWorkout = { planId, dayIndex ->
                        navController.navigate(FitnessRoutes.workoutSession(planId, dayIndex))
                    },
                    onShowPaywall = {},
                )
            }
            composable(
                route = FitnessRoutes.WORKOUT_SESSION_PATTERN,
                arguments = listOf(
                    navArgument(FitnessRoutes.ARG_PLAN_ID) { type = NavType.IntType },
                    navArgument(FitnessRoutes.ARG_DAY_INDEX) { type = NavType.IntType },
                ),
            ) {
                WorkoutSessionScreen(
                    onBack = { navController.popBackStack() },
                    onShowPaywall = {},
                    onFinished = { recordId ->
                        navController.navigate(FitnessRoutes.stats(recordId)) {
                            popUpTo(FitnessRoutes.HOME)
                        }
                    },
                )
            }
            composable(
                route = FitnessRoutes.STATS_PATTERN,
                arguments = listOf(
                    navArgument(FitnessRoutes.ARG_RECORD_ID) {
                        type = NavType.LongType
                        defaultValue = -1L
                    },
                ),
            ) {
                StatsScreen(
                    onShowPaywall = {},
                    onBack = { navController.popBackStack() },
                    onCloudBackupClick = null,
                    isLoggedIn = false,
                )
            }
            composable(FitnessRoutes.EXERCISE_LIBRARY) {
                ExerciseLibraryNavHost(onUpgradeClick = {})
            }
            composable(FitnessRoutes.SETTINGS) {
                LocalSettingsScreen()
            }
            composable(FitnessRoutes.ADAPTIVE_PLAN) {
                AdaptivePlanScreen(
                    onShowPaywall = {},
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
