package com.autodiagi.vehiclemonitor.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.autodiagi.vehiclemonitor.ui.screens.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AutoDiagAppTheme {
                MainScreen()
            }
        }
    }
}

@Composable
fun AutoDiagAppTheme(content: @Composable () -> Unit) {
    val darkColorScheme = darkColorScheme(
        background = Night,
        surface = Panel,
        primary = Electric,
        onPrimary = Night,
        onBackground = Color(0xFFF1F6FA),
        onSurface = Color(0xFFF1F6FA),
        outline = Edge, secondary = Electric, surfaceVariant = Edge, onSurfaceVariant = MutedText
    )
    MaterialTheme(colorScheme = darkColorScheme, content = content)
}

@Composable
fun MainScreen() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val items = listOf(
        Screen.Dashboard,
        Screen.LiveTelemetry,
        Screen.HealthReport,
        Screen.Diagnostics,
        Screen.Trips,
        Screen.Settings
    )

    Scaffold(
        containerColor = Night,
        bottomBar = {
            NavigationBar(
                containerColor = Panel,
                tonalElevation = 0.dp
            ) {
                items.forEach { screen ->
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = null) },
                        label = { Text(screen.title, fontSize = 11.sp) },
                        selected = currentRoute == screen.route ||
                            screen.route == Screen.LiveTelemetry.route && currentRoute?.startsWith("${screen.route}/") == true,
                        onClick = {
                            if (currentRoute != screen.route) {
                                navController.navigate(screen.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = screen.route != Screen.Dashboard.route
                                    }
                                    launchSingleTop = true
                                    restoreState = screen.route != Screen.Dashboard.route
                                }
                            } else if (screen.route == Screen.Dashboard.route) {
                                navController.navigate(Screen.Dashboard.route) {
                                    popUpTo(Screen.Dashboard.route) { inclusive = false }
                                    launchSingleTop = true
                                }
                            }
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Electric,
                            selectedTextColor = Electric,
                            unselectedIconColor = MutedText,
                            unselectedTextColor = MutedText,
                            indicatorColor = Color(0xFF123F54)
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        BackHandler(enabled = currentRoute != Screen.Dashboard.route) {
            navController.navigate(Screen.Dashboard.route) {
                popUpTo(Screen.Dashboard.route) { inclusive = false }
                launchSingleTop = true
            }
        }
        NavHost(
            navController = navController,
            startDestination = Screen.Dashboard.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Dashboard.route) { MainDashboardScreen(navController) }
            composable(Screen.LiveTelemetry.route) { LiveTelemetryScreen(navController) }
            composable(
                route = "${Screen.LiveTelemetry.route}/pid/{pid}",
                arguments = listOf(navArgument("pid") { type = androidx.navigation.NavType.StringType })
            ) { entry -> LiveTelemetryScreen(navController, entry.arguments?.getString("pid")) }
            composable(Screen.HealthReport.route) { VehicleHealthScreen(navController) }
            composable(Screen.Diagnostics.route) { DiagnosticsScreen() }
            composable(Screen.Trips.route) { TripHistoryScreen() }
            composable(Screen.Settings.route) { VehicleSettingsScreen() }
        }
    }
}

sealed class Screen(val route: String, val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    object Dashboard : Screen("dashboard", "Home", Icons.Default.Dashboard)
    object LiveTelemetry : Screen("telemetry", "Live", Icons.Default.Speed)
    object HealthReport : Screen("health", "Health", Icons.Default.Favorite)
    object Diagnostics : Screen("diagnostics", "OBD", Icons.Default.Build)
    object Trips : Screen("trips", "Trips", Icons.Default.Timeline)
    object Settings : Screen("settings", "Garage", Icons.Default.DirectionsCar)
}
