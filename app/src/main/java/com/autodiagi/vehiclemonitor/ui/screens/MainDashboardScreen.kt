package com.autodiagi.vehiclemonitor.ui.screens

import com.autodiagi.vehiclemonitor.ui.*

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import com.autodiagi.vehiclemonitor.analysis.FuelDisplay
import com.autodiagi.vehiclemonitor.analysis.FuelDisplayCalculator
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import java.util.Locale

private val CanvasColor = Night
private val SurfaceColor = Panel
private val MutedColor = MutedText
private val AccentColor = Electric
private const val HOME_READING_MAX_AGE_MS = 5_000L

@Composable
fun MainDashboardScreen(navController: NavController) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profile by database.vehicleDao().getVehicleProfile().collectAsState(null)
    val allSessions by database.recordingSessionDao().getAllSessions().collectAsState(emptyList())
    val allAlerts by database.vehicleAlertDao().getAllAlerts().collectAsState(emptyList())
    val obdState by ObdForegroundService.state.collectAsState()
    val selectedVehicleId = profile?.id
    val sessions = allSessions.filter { it.vehicleId == selectedVehicleId }
    val alerts = allAlerts.filter { it.vehicleId == selectedVehicleId && it.resolvedAtUtc == null }
    val connected = obdState.connectionState == ConnectionState.ECU_CONNECTED
    val liveTelemetryFresh = connected && obdState.readings.values.any {
        SystemClock.elapsedRealtime() - it.elapsedRealtimeMillis in 0..HOME_READING_MAX_AGE_MS
    }
    val completedSessions = sessions.filter { it.status == "completed" }
    val matchedFuelSessions = completedSessions.filter {
        it.distanceKm != null && it.fuelConsumedLiters != null && it.fuelConsumedLiters > 0.0
    }
    val coveredDistance = matchedFuelSessions.sumOf { it.distanceKm ?: 0.0 }
    val coveredFuel = matchedFuelSessions.sumOf { it.fuelConsumedLiters ?: 0.0 }
    val averageEconomy = if (coveredDistance > 0.0 && coveredFuel > 0.0) coveredDistance / coveredFuel else null

    fun readingRecord(pid: String) = obdState.readings.values.firstOrNull { it.reading.pid == pid }
    fun reading(pid: String) = readingRecord(pid)?.takeIf {
        connected && SystemClock.elapsedRealtime() - it.elapsedRealtimeMillis in 0..HOME_READING_MAX_AGE_MS
    }?.reading
    fun unavailable(pid: String, unit: String) = when {
        !connected -> "Offline"
        readingRecord(pid) != null -> "Stale"
        else -> "Unsupported $unit"
    }

    val rpm = reading("010C")
    val speed = reading("010D")
    val coolant = reading("0105")
    val voltage = reading("0142")
    val fuelRate = reading("015E")
    val speedValue = speed?.value?.toDouble()
    val rateValue = fuelRate?.value?.toDouble()
    val fuelDisplay = remember(speedValue, rateValue, connected) {
        if (connected) FuelDisplayCalculator.calculate(speedValue, rateValue) else FuelDisplay.Unavailable
    }
    val stft = reading("0106")
    val ltft = reading("0107")
    val fuelSystemEvidence = when {
        !connected -> "Unavailable while disconnected"
        stft == null && ltft == null -> "Fuel-trim sensors unsupported or not fresh"
        else -> listOfNotNull(
            stft?.let { "STFT ${it.value.fmt()} ${it.unit}" },
            ltft?.let { "LTFT ${it.value.fmt()} ${it.unit}" }
        ).joinToString(" • ")
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(CanvasColor).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("AutoDiag AI", color = Color(0xFFF1F6FA), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text(
                        profile?.let {
                            listOfNotNull(
                                listOf(it.make, it.model).filter(String::isNotBlank).joinToString(" ").ifBlank { null },
                                it.year.takeIf { year -> year > 0 }?.toString(),
                                it.odometerKm.takeIf { km -> km > 0f }?.let { km -> "Manual odometer ${km.fmt()} km" }
                            ).joinToString(" • ")
                        } ?: "No vehicle profile selected",
                        color = MutedColor,
                        fontSize = 12.sp
                    )
                }
                TextButton(
                    onClick = { navController.navigate("health") },
                    modifier = Modifier.semantics { contentDescription = "Open vehicle alerts, ${alerts.size} unresolved" }
                ) {
                    Icon(Icons.Default.Notifications, contentDescription = null, tint = if (alerts.isEmpty()) MutedColor else Color(0xFFF5C451))
                    Text(" ${alerts.size}", color = Color(0xFFF1F6FA))
                }
            }
        }
        item {
            val needsProfile = selectedVehicleId == null
            val statusColor = when {
                liveTelemetryFresh -> Color(0xFF35D9B1)
                connected -> Color(0xFFF5C451)
                else -> MutedText
            }
            Card(
                onClick = { navController.navigate(if (needsProfile) "settings" else "health") },
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, Color(0xFF24506A))
            ) {
                Column(
                    Modifier.fillMaxWidth().background(
                        Brush.linearGradient(listOf(Color(0xFF12384E), Panel))
                    ).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.DirectionsCar, null, Modifier.size(32.dp), tint = Electric)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            when {
                                liveTelemetryFresh -> "Live ECU data"
                                connected -> "Connected / stale data"
                                else -> obdState.message
                            }, color = statusColor, fontSize = 13.sp, fontWeight = FontWeight.Medium
                        )
                    }
                    Text(if (needsProfile) "Set up your vehicle" else "Vehicle health",
                        color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (needsProfile) "Add a profile to track trips and health reports."
                        else "Assessment pending · ${completedSessions.size} completed trips",
                        color = MutedText, fontSize = 14.sp
                    )
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (needsProfile) "Open garage" else "View health report",
                            color = Electric, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Default.ChevronRight, null, tint = Electric)
                    }
                }
            }
        }
        item {
            Text("Sensor readings", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        item {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeMetricCard(
                    icon = Icons.Default.Speed,
                    title = "Engine RPM",
                    value = rpm?.let { "${it.value.toInt()} RPM" } ?: unavailable("010C", "RPM"),
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("telemetry/pid/010C") }
                HomeMetricCard(
                    icon = Icons.Default.DirectionsCar,
                    title = "Vehicle speed",
                    value = speed?.let { "${it.value.toInt()} km/h" } ?: unavailable("010D", "km/h"),
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("telemetry/pid/010D") }
            }
        }
        item {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeMetricCard(
                    icon = Icons.Default.Thermostat,
                    title = "Coolant",
                    value = coolant?.let { "${it.value.toInt()} °C" } ?: unavailable("0105", "°C"),
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("telemetry/pid/0105") }
                HomeMetricCard(
                    icon = Icons.Default.Bolt,
                    title = "Module voltage",
                    value = voltage?.let { "${it.value.fmt()} V" } ?: unavailable("0142", "V"),
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("telemetry/pid/0142") }
            }
        }
        item {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeMetricCard(
                    icon = Icons.Default.LocalGasStation,
                    title = "Instant fuel",
                    value = when (fuelDisplay) {
                        is FuelDisplay.ConsumptionRate -> "${fuelDisplay.litersPerHour.fmt()} L/h"
                        is FuelDisplay.Economy -> "${fuelDisplay.kilometersPerLiter.fmt()} km/L"
                        FuelDisplay.FuelCut -> "Fuel cut"
                        FuelDisplay.Unavailable -> unavailable("015E", "fuel rate")
                    },
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("trips") }
                HomeMetricCard(
                    icon = Icons.Default.ShowChart,
                    title = "Trip average",
                    value = averageEconomy?.let { "${it.fmt()} km/L" } ?: "Awaiting trips",
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("trips") }
            }
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().clickable { navController.navigate("health") },
                border = BorderStroke(1.dp, Edge),
        colors = CardDefaults.cardColors(containerColor = SurfaceColor),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Fuel-system evidence", color = Color(0xFFF1F6FA), fontWeight = FontWeight.SemiBold)
                    Text(fuelSystemEvidence, color = MutedColor, fontSize = 12.sp)
                    Text("Tap to review current and historical findings", color = AccentColor, fontSize = 12.sp)
                }
            }
        }
        item {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeMetricCard(
                    icon = Icons.Default.Route,
                    title = "Recorded distance",
                    value = if (completedSessions.isEmpty()) "No recorded data"
                    else "${coveredDistance.fmt()} km • measured coverage",
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("trips") }
                HomeMetricCard(
                    icon = Icons.Default.Timeline,
                    title = "Recording",
                    value = if (obdState.isRecording) "Session in progress" else "${sessions.size} saved sessions",
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("trips") }
            }
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().clickable { navController.navigate("health") },
                border = BorderStroke(1.dp, Edge),
        colors = CardDefaults.cardColors(containerColor = SurfaceColor),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Alerts", color = Color(0xFFF1F6FA), fontWeight = FontWeight.SemiBold)
                    Text(
                        if (alerts.isEmpty()) "No unresolved alerts stored for this vehicle"
                        else "${alerts.size} unresolved evidence-based alerts",
                        color = if (alerts.isEmpty()) MutedColor else Color(0xFFF5C451)
                    )
                    Text("Tap to inspect alert evidence", color = AccentColor, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun HomeMetricCard(icon: ImageVector, title: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        border = BorderStroke(1.dp, Edge),
        colors = CardDefaults.cardColors(containerColor = SurfaceColor),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(20.dp), tint = Electric)
                Spacer(Modifier.width(7.dp))
                Text(title, color = MutedText, fontSize = 13.sp)
            }
            val numeric = value.firstOrNull()?.isDigit() == true && value.length <= 11
            Text(value, color = if (numeric) Color.White else MutedText,
                fontSize = if (numeric) 23.sp else 15.sp,
                fontWeight = if (numeric) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

private fun Float.fmt(): String = String.format(Locale.getDefault(), "%.1f", this)
private fun Double.fmt(): String = String.format(Locale.getDefault(), "%.1f", this)
