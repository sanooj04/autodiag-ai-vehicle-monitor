package com.autodiagi.vehiclemonitor.ui

import android.os.Bundle
import android.content.res.Configuration
import android.view.Window
import android.view.WindowManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.autodiagi.vehiclemonitor.ui.screens.*

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        (application as com.autodiagi.vehiclemonitor.AutoDiagApp).store.refresh()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AutoDiagAppTheme(window) {
                MainScreen(window)
            }
        }
    }
}

@Composable
private fun AutoDiagAppTheme(window: Window, content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", 0) }
    var mode by remember(prefs) { mutableStateOf(Appearance.stored(prefs.getString("theme", null))) }
    val selection = remember(mode, prefs) {
        ThemeSelection(mode) { choice ->
            mode = choice
            prefs.edit().putString("theme", choice.name).apply()
        }
    }
    val dark = mode.isDark(androidx.compose.foundation.isSystemInDarkTheme())
    val p = if (dark) DarkPalette else LightPalette
    val scheme = remember(dark) {
        val base = if (dark) darkColorScheme() else lightColorScheme()
        base.copy(
            background = p.background, surface = p.panel, onBackground = p.text,
            onSurface = p.text, primary = p.accent, onPrimary = p.background,
            primaryContainer = p.selected, onPrimaryContainer = p.text,
            secondary = p.accent, onSecondary = p.background, secondaryContainer = p.selected,
            onSecondaryContainer = p.text, outline = p.muted, outlineVariant = p.edge,
            surfaceVariant = p.edge, onSurfaceVariant = p.muted, surfaceTint = p.accent,
            error = p.critical, surfaceContainer = p.panel, surfaceContainerHigh = p.panel,
            surfaceContainerLow = p.panel, surfaceContainerHighest = p.hero
        )
    }
    SideEffect {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        if (android.os.Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = p.background.toArgb()
            window.navigationBarColor = p.panel.toArgb()
        }
    }
    CompositionLocalProvider(LocalPalette provides p, LocalAppearance provides selection) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

@Composable
fun MainScreen(window: Window) {
    val portraitState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        val connection by remember {
            ObdForegroundService.state.map { it.connectionState }.distinctUntilChanged()
        }.collectAsState(ConnectionState.DISCONNECTED)
        DrivingWindow(window, connection == ConnectionState.ECU_CONNECTED)
        LandscapeCluster()
        // Only rotating back restores app navigation. Android Home and Recents remain available.
        BackHandler { }
    } else {
        portraitState.SaveableStateProvider("portrait") { PortraitNavigation() }
    }
}

@Composable
private fun PortraitNavigation() {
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
                            screen == Screen.Trips && currentRoute == "recorder" ||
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
                            }
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Electric,
                            selectedTextColor = Electric,
                            unselectedIconColor = MutedText,
                            unselectedTextColor = MutedText,
                            indicatorColor = palette.selected
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        BackHandler(enabled = currentRoute != Screen.Dashboard.route) {
            if (currentRoute == "recorder" || currentRoute?.contains("/pid/") == true) navController.popBackStack() else navController.navigate(Screen.Dashboard.route) {
                popUpTo(Screen.Dashboard.route) { inclusive = false }
                launchSingleTop = true
            }
        }
        NavHost(
            navController = navController,
            startDestination = Screen.Dashboard.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Dashboard.route) {
                MainDashboardScreen(navController)
            }
            composable(Screen.LiveTelemetry.route) {
                LiveTelemetryScreen(navController)
            }
            composable(
                route = "${Screen.LiveTelemetry.route}/pid/{pid}?sensor={sensor}",
                arguments = listOf(
                    navArgument("pid") { type = androidx.navigation.NavType.StringType },
                    navArgument("sensor") {
                        type = androidx.navigation.NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { entry ->
                LiveTelemetryScreen(navController, entry.arguments?.getString("pid"), entry.arguments?.getString("sensor"))
            }
            composable(Screen.HealthReport.route) { VehicleHealthScreen(navController) }
            composable(Screen.Diagnostics.route) { DiagnosticsScreen() }
            composable(Screen.Trips.route) { TripHistoryScreen(navController) }
            composable("recorder") { TripHistoryScreen(navController, recorder = true) }
            composable(Screen.Settings.route) { VehicleSettingsScreen() }
        }

    }
}

@Composable
private fun DrivingWindow(window: Window, connected: Boolean) {
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val previousBehavior = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = previousBehavior
        }
    }
    if (connected) DisposableEffect(window) {
        val awake = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val wasAwake = window.attributes.flags and awake != 0
        window.addFlags(awake)
        onDispose {
            if (!wasAwake) window.clearFlags(awake)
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
