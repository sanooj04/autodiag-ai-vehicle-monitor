package com.autodiagi.vehiclemonitor.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import java.util.Locale

@Composable
fun MainDashboardScreen(navController: NavController) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profile by database.vehicleDao().getVehicleProfile().collectAsState(null)
    val allSessions by database.recordingSessionDao().getAllSessions().collectAsState(emptyList())
    val allAlerts by database.vehicleAlertDao().getAllAlerts().collectAsState(emptyList())
    val obdState by ObdForegroundService.state.collectAsState()
    val sessions = allSessions.filter { it.vehicleId == profile?.id }
    val alerts = allAlerts.filter { it.vehicleId == profile?.id && it.resolvedAtUtc == null }
    val connected = obdState.connectionState == ConnectionState.ECU_CONNECTED
    val measuredDistance = sessions.mapNotNull { it.distanceKm }.takeIf { it.isNotEmpty() }?.sum()
    val measuredFuel = sessions.mapNotNull { it.fuelConsumedLiters }.takeIf { it.isNotEmpty() }?.sum()
    val completedTrips = sessions.count { it.status == "completed" }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0C1822)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("AutoDiag AI", color = Color(0xFFF1F6FA), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text(
                        profile?.let { "${it.make} ${it.model}".trim() } ?: "No vehicle profile selected",
                        color = Color(0xFF90A6B6)
                    )
                }
                Text(
                    if (connected) "ECU verified" else "Not live",
                    color = if (connected) Color(0xFF42E3B3) else Color(0xFF90A6B6),
                    fontWeight = FontWeight.Bold
                )
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530)), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Vehicle health", color = Color(0xFF90A6B6), fontSize = 14.sp)
                    Text(
                        when {
                            completedTrips < 5 -> "Insufficient history"
                            else -> "Local baseline learning"
                        },
                        color = Color(0xFF42E3B3),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "A health score is withheld until comparable, vehicle-specific evidence is sufficient. It is not a safety certification.",
                        color = Color(0xFF90A6B6),
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = { navController.navigate("health") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF42E3B3), contentColor = Color(0xFF0C1822))
                    ) { Text("View evidence") }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DashboardMetric(
                    modifier = Modifier.weight(1f),
                    title = "Recorded distance",
                    value = measuredDistance?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "—",
                    unit = "km"
                )
                DashboardMetric(
                    modifier = Modifier.weight(1f),
                    title = "Measured fuel",
                    value = measuredFuel?.let { String.format(Locale.getDefault(), "%.2f", it) } ?: "—",
                    unit = "L"
                )
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530)), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Recording", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
                    Text(
                        if (obdState.isRecording) "Verified engine-on session in progress"
                        else "No active engine-on session",
                        color = Color(0xFF90A6B6)
                    )
                    Text("${sessions.size} saved sessions • $completedTrips completed", color = Color(0xFF90A6B6), fontSize = 12.sp)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530)), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Vehicle alerts", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
                    if (alerts.isEmpty()) {
                        Text("No unresolved locally recorded alerts.", color = Color(0xFF90A6B6))
                    } else {
                        alerts.take(3).forEach { alert ->
                            Text("${alert.severity}: ${alert.title}", color = Color(0xFFE6B459))
                            Text(alert.detail, color = Color(0xFF90A6B6), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        item {
            Text(
                "Gemini intelligence is optional and not configured. No static AI assessment or external data sharing is used.",
                color = Color(0xFF90A6B6),
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun DashboardMetric(modifier: Modifier, title: String, value: String, unit: String) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Color(0xFF142530))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Color(0xFF90A6B6), fontSize = 12.sp)
            Text("$value $unit", color = Color(0xFF42E3B3), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}
