package com.fitness.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fitness.app.backup.AppPreferences
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.feature.body.BodyMetricsScreen
import com.fitness.feature.diet.DietScreen
import com.fitness.feature.settings.governance.DataGovernanceScreen
import com.fitness.feature.home.HomeScreen
import com.fitness.feature.home.adaptive.AdaptivePlanScreen
import com.fitness.feature.home.plan.PlanDetailScreen
import com.fitness.feature.home.plan.PlanLibraryScreen
import com.fitness.feature.tools.cardio.CardioScreen
import com.fitness.feature.tools.hiit.HiitScreen
import com.fitness.feature.tools.memo.MemoScreen
import com.fitness.feature.tools.rm.RmCalculatorScreen
import com.fitness.feature.workout.navigation.ExerciseLibraryNavHost
import com.fitness.feature.workout.timer.ActiveWorkoutState
import com.fitness.feature.workout.timer.ActiveWorkoutTracker
import com.fitness.feature.workout.timer.WorkoutNotificationTimer
import com.fitness.feature.workout.ui.logger.WorkoutLoggerRepository
import com.fitness.feature.workout.ui.logger.components.ActiveWorkoutBar
import com.fitness.feature.workout.ui.session.WorkoutSessionScreen
import com.fitness.feature.workout.ui.stats.StatsScreen
import kotlinx.coroutines.launch

private fun NavHostController.switchBottomTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FitnessApp(
    preferencesStore: LocalPreferencesStore? = null,
    activeWorkoutTracker: ActiveWorkoutTracker? = null,
    workoutLoggerRepository: WorkoutLoggerRepository? = null,
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val currentBaseRoute = currentRoute?.substringBefore("?")
    val isInWorkoutSession = currentRoute.orEmpty().startsWith(FitnessRoutes.WORKOUT_SESSION)
    val showChrome = AppNavigationSpec.bottomTabs.any { it.route == currentBaseRoute }

    val prefs by if (preferencesStore != null) {
        preferencesStore.preferences.collectAsStateWithLifecycle()
    } else {
        remember { mutableStateOf(AppPreferences()) }
    }

    val activeWorkout by if (activeWorkoutTracker != null) {
        activeWorkoutTracker.state.collectAsStateWithLifecycle()
    } else {
        remember { mutableStateOf(ActiveWorkoutState()) }
    }

    var showStartSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val showMessage: (String) -> Unit = { msg ->
        scope.launch {
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (activeWorkoutTracker != null && activeWorkout.isActive && !isInWorkoutSession) {
                    ActiveWorkoutBar(
                        activeState = activeWorkout,
                        tracker = activeWorkoutTracker,
                        onResume = {
                            val planId = activeWorkout.planId
                            val dayIndex = activeWorkout.dayIndex
                            if (planId != null && planId > 0 && dayIndex != null && dayIndex > 0) {
                                navController.navigate(FitnessRoutes.workoutSession(planId, dayIndex)) {
                                    launchSingleTop = true
                                }
                            } else {
                                showMessage("已定位草稿「${activeWorkout.title.ifBlank { "自由训练" }}」，请在计划或自由力量入口继续")
                            }
                        },
                        onConfirmDiscard = {
                            scope.launch {
                                workoutLoggerRepository?.deleteAllDrafts()
                                WorkoutNotificationTimer.cancel(context)
                                activeWorkoutTracker.clear()
                                showMessage("已放弃未完成的训练草稿")
                            }
                        },
                    )
                }
                if (showChrome) {
                    NavigationBar {
                        AppNavigationSpec.bottomTabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentBaseRoute == tab.route,
                                onClick = { navController.switchBottomTab(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (showChrome) {
                FloatingActionButton(
                    onClick = { showStartSheet = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "开始记录")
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
                        navController.navigate(FitnessRoutes.planLibrary(goal)) { launchSingleTop = true }
                    },
                    onOpenPlan = { planId -> navController.navigate(FitnessRoutes.planDetail(planId)) },
                    onStartWorkout = { planId, dayIndex ->
                        navController.navigate(FitnessRoutes.workoutSession(planId, dayIndex))
                    },
                    onNavigateToStats = { navController.navigate(FitnessRoutes.stats()) },
                    onAdaptivePlanClick = { navController.navigate(FitnessRoutes.ADAPTIVE_PLAN) },
                    onOverflowToolClick = { action ->
                        when (action) {
                            OverflowToolAction.PLAN_LIBRARY -> navController.navigate(FitnessRoutes.planLibrary()) { launchSingleTop = true }
                            OverflowToolAction.ANALYTICS -> navController.navigate(FitnessRoutes.stats()) { launchSingleTop = true }
                            OverflowToolAction.SMART_WIZARD -> navController.navigate(FitnessRoutes.ADAPTIVE_PLAN) { launchSingleTop = true }
                            OverflowToolAction.RM_CALCULATOR -> navController.navigate(FitnessRoutes.RM_CALCULATOR) { launchSingleTop = true }
                            OverflowToolAction.MEMOS -> navController.navigate(FitnessRoutes.MEMOS) { launchSingleTop = true }
                        }
                    },
                )
            }
            composable(FitnessRoutes.EXERCISE_LIBRARY) {
                ExerciseLibraryNavHost(onUpgradeClick = {})
            }
            composable(FitnessRoutes.HISTORY) {
                HistoryPlaceholderScreen(
                    onOpenStats = { navController.navigate(FitnessRoutes.stats()) { launchSingleTop = true } },
                    onOpenPlanLibrary = { navController.navigate(FitnessRoutes.planLibrary()) { launchSingleTop = true } },
                )
            }
            composable(FitnessRoutes.SETTINGS) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .clickable {
                                navController.navigate(FitnessRoutes.DATA_GOVERNANCE) { launchSingleTop = true }
                            },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "数据导入与治理",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Hevy / Strong / 训记 CSV · 动作合并去重 · 健康校验重算",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                                )
                            }
                            Icon(Icons.Filled.ChevronRight, contentDescription = null)
                        }
                    }
                    LocalSettingsScreen()
                }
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
                    activeWorkoutTracker = activeWorkoutTracker,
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
            composable(FitnessRoutes.ADAPTIVE_PLAN) {
                AdaptivePlanScreen(
                    onShowPaywall = {},
                    onBack = { navController.popBackStack() },
                )
            }
            composable(FitnessRoutes.BODY_METRICS) {
                BodyMetricsScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(FitnessRoutes.DIET) {
                DietScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(FitnessRoutes.HIIT_TIMER) {
                HiitScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(FitnessRoutes.CARDIO_LOG) {
                CardioScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(FitnessRoutes.RM_CALCULATOR) {
                RmCalculatorScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(FitnessRoutes.MEMOS) {
                MemoScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(FitnessRoutes.DATA_GOVERNANCE) {
                DataGovernanceScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }

    if (showStartSheet) {
        val slots = remember(prefs) { AppNavigationSpec.buildFabLaunchSlots(prefs) }
        ModalBottomSheet(
            onDismissRequest = { showStartSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "开始记录",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(12.dp))
                slots.forEachIndexed { index, slot ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showStartSheet = false
                                when (slot.action) {
                                    QuickStartAction.TODAY_PLAN -> {
                                        navController.navigate(FitnessRoutes.planLibrary()) { launchSingleTop = true }
                                    }
                                    QuickStartAction.FREE_STRENGTH -> {
                                        showMessage("自由力量记录页将在训练流升级阶段接入")
                                    }
                                    QuickStartAction.CARDIO -> {
                                        navController.navigate(FitnessRoutes.CARDIO_LOG) { launchSingleTop = true }
                                    }
                                    QuickStartAction.HIIT -> {
                                        navController.navigate(FitnessRoutes.HIIT_TIMER) { launchSingleTop = true }
                                    }
                                    QuickStartAction.REST_DAY -> {
                                        showMessage("已标记休息日入口（将在日历阶段持久化）")
                                    }
                                    QuickStartAction.BODY_METRICS -> {
                                        navController.navigate(FitnessRoutes.BODY_METRICS) { launchSingleTop = true }
                                    }
                                    QuickStartAction.DIET -> {
                                        navController.navigate(FitnessRoutes.DIET) { launchSingleTop = true }
                                    }
                                    QuickStartAction.PERIOD_TRACKING -> {
                                        showMessage("经期记录为预留入口，后续版本开放")
                                    }
                                }
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = slot.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = slot.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (index < slots.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}
