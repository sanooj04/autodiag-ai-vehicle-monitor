package com.autodiagi.vehiclemonitor.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
        background = Color(0xFF0C1822),
        surface = Color(0xFF142530),
        primary = Color(0xFF42E3B3),
        onPrimary = Color(0xFF0C1822),
        onBackground = Color(0xFFF1F6FA),
        onSurface = Color(0xFFF1F6FA),
        outline = Color(0xFF293C49)
    )
    MaterialTheme(colorScheme = darkColorScheme, content = content)
}

@Composable
fun MainScreen() {
    val navController = rememberNavController()
    val items = listOf(
        Screen.Dashboard,
        Screen.LiveTelemetry,
        Screen.HealthReport,
        Screen.Diagnostics,
        Screen.Trips,
        Screen.Settings
    )

    Scaffold(
        containerColor = Color(0xFF0C1822),
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF142530),
                tonalElevation = 8.dp
            ) {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route

                items.forEach { screen ->
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = screen.title) },
                        label = { Text(screen.title) },
                        selected = currentRoute == screen.route,
                        onClick = {
                            if (currentRoute != screen.route) {
                                navController.navigate(screen.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFF42E3B3),
                            selectedTextColor = Color(0xFF42E3B3),
                            unselectedIconColor = Color(0xFF90A6B6),
                            unselectedTextColor = Color(0xFF90A6B6),
                            indicatorColor = Color(0xFF293C49)
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Dashboard.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Dashboard.route) { MainDashboardScreen(navController) }
            composable(Screen.LiveTelemetry.route) { LiveTelemetryScreen() }
            composable(Screen.HealthReport.route) { VehicleHealthScreen() }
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
    object Diagnostics : Screen("diagnostics", "ELM327", Icons.Default.Build)
    object Trips : Screen("trips", "Trips", Icons.Default.Timeline)
    object Settings : Screen("settings", "Garage", Icons.Default.Settings)
}
