package com.fitness.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.fitness.feature.billing.ui.ProfileScreen
import com.fitness.feature.enterprise.EnterpriseScreen
import com.fitness.feature.home.HomeScreen
import com.fitness.feature.workout.WorkoutScreen

object FitnessRoutes {
    const val HOME = "home"
    const val WORKOUT = "workout"
    const val PROFILE = "profile"
    const val ENTERPRISE = "enterprise"
}

private data class BottomTab(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

private val bottomTabs = listOf(
    BottomTab(FitnessRoutes.HOME, "首页", Icons.Filled.Home),
    BottomTab(FitnessRoutes.WORKOUT, "训练", Icons.Filled.FitnessCenter),
    BottomTab(FitnessRoutes.PROFILE, "我的", Icons.Filled.Person),
)

@Composable
fun FitnessApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = bottomTabs.any { it.route == currentRoute }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    bottomTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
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
                    onNavigateToProfile = {
                        navController.navigate(FitnessRoutes.PROFILE) { launchSingleTop = true }
                    },
                )
            }
            composable(FitnessRoutes.WORKOUT) {
                WorkoutScreen()
            }
            composable(FitnessRoutes.PROFILE) {
                ProfileScreen(
                    onEnterpriseClick = {
                        navController.navigate(FitnessRoutes.ENTERPRISE)
                    },
                )
            }
            composable(FitnessRoutes.ENTERPRISE) {
                EnterpriseScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
