package com.autodiagi.vehiclemonitor.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.vehiclehealth.presentation.VehicleHealthReportScreen

@Composable
fun VehicleHealthScreen(navController: NavController) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profile by remember(database) { database.vehicleDao().getVehicleProfile() }.collectAsStateWithLifecycle(null)

    VehicleHealthReportScreen(
        navController = navController,
        vehicleId = profile?.id
    )
}
