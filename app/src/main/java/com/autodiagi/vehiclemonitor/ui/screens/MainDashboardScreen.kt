package com.autodiagi.vehiclemonitor.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.autodiagi.vehiclemonitor.ui.*

import android.os.SystemClock
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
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
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import com.autodiagi.vehiclemonitor.service.forVehicle
import com.autodiagi.vehiclemonitor.service.homePressures
import java.util.Locale

private val CanvasColor: Color @Composable get() = Night
private val SurfaceColor: Color @Composable get() = Panel
private val MutedColor: Color @Composable get() = MutedText
private val AccentColor: Color @Composable get() = Electric
private const val HOME_READING_MAX_AGE_MS = 5_000L

@Composable
fun MainDashboardScreen(navController: NavController) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profile by remember(database) { database.vehicleDao().getVehicleProfile() }.collectAsStateWithLifecycle(null)
    val allSessions by remember(database, profile?.id) { database.recordingSessionDao().savedFor(profile?.id) }.collectAsStateWithLifecycle(emptyList())
    val allAlerts by remember(database) { database.vehicleAlertDao().getAllAlerts() }.collectAsStateWithLifecycle(emptyList())
    val rawState by ObdForegroundService.state.collectAsStateWithLifecycle()
    val obdState = rawState.forVehicle(profile?.id)
    val prefs = remember { context.getSharedPreferences("live", 0) }
    val favoriteKey = "favorites/${profile?.id ?: "unassigned"}"
    var favorites by remember(favoriteKey) {
        val legacy = prefs.getStringSet("favorites", setOf("010C", "010D", "0105", "0142"))
        mutableStateOf(prefs.getStringSet(favoriteKey, legacy).orEmpty().toSet())
    }
    fun toggle(pid: String) {
        favorites = if (pid in favorites) favorites - pid else favorites + pid
        prefs.edit().putStringSet(favoriteKey, favorites).apply()
    }
    val selectedVehicleId = profile?.id
    val sessions = allSessions.filter { it.vehicleId == selectedVehicleId }
    val alerts = allAlerts.filter { it.vehicleId == selectedVehicleId && it.resolvedAtUtc == null }
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { delay(500); now = SystemClock.elapsedRealtime() } }
    val connected = obdState.connectionState == ConnectionState.ECU_CONNECTED
    val tires = obdState.homePressures(selectedVehicleId, SystemClock.elapsedRealtime())
    val pinned = obdState.readings.values.filter {
        it.reading.pid in favorites && (!it.reading.pid.startsWith("TPMS-") || it in tires)
    }.sortedBy { it.reading.name }
    val liveTelemetryFresh = connected && obdState.readings.values.any {
        (now - it.elapsedRealtimeMillis).coerceAtLeast(0L) in 0..HOME_READING_MAX_AGE_MS
    }
    val savedSessions = com.autodiagi.vehiclemonitor.analysis.savedEvidence(sessions, selectedVehicleId)
    val history by economyHistory(database, savedSessions)
    val coveredDistance = com.autodiagi.vehiclemonitor.analysis.savedDistanceKm(savedSessions)

    fun readingRecord(pid: String) = obdState.readings.values.firstOrNull { it.reading.pid == pid }
    fun reading(pid: String) = readingRecord(pid)?.takeIf {
        connected && (now - it.elapsedRealtimeMillis).coerceAtLeast(0L) in 0..HOME_READING_MAX_AGE_MS
    }?.reading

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
                    Text("AutoDiag AI", color = palette.text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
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
                    Icon(Icons.Default.Notifications, contentDescription = null, tint = if (alerts.isEmpty()) MutedColor else palette.warning)
                    Text(" ${alerts.size}", color = palette.text)
                }
            }
        }
        item {
            val needsProfile = selectedVehicleId == null
            val statusColor = when {
                liveTelemetryFresh -> palette.positive
                connected -> palette.warning
                else -> MutedText
            }
            Card(
                onClick = { navController.navigate(if (needsProfile) "settings" else "health") },
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, palette.heroBorder)
            ) {
                Column(
                    Modifier.fillMaxWidth().background(
                        Brush.linearGradient(listOf(palette.hero, Panel))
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
                        color = palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (needsProfile) "Add a profile to track trips and health reports."
                        else if (savedSessions.isEmpty()) "No saved sessions yet"
                        else "${savedSessions.size} saved sessions · ${savedSessions.count { it.status == "interrupted" }} interrupted",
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
            Text("Sensor readings", color = palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        item {
            InstrumentCluster(obdState, now) {
                navController.navigate("telemetry/pid/$it")
            }
        }
        if (tires.isNotEmpty()) item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = SurfaceColor)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Tire pressure · TPMS", color = palette.text, fontWeight = FontWeight.Bold)
                    tires.forEach { tire ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(tire.reading.name.removeSuffix(" tire pressure"), color = MutedColor)
                            Text("${tire.reading.value.fmt()} kPa", color = Electric)
                        }
                    }
                }
            }
        }
        if (pinned.isNotEmpty()) item {
            ClusterFavorites(pinned, connected, false, { navController.navigate("telemetry/pid/" + it.reading.pid) }, ::toggle)
        }
        history?.let { economy -> item {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeMetricCard(
                    icon = Icons.Default.Timeline,
                    title = if (economy.estimated) "Completed trips · estimated economy" else "Completed trips · average economy",
                    value = "${economy.kmPerLiter.fmt()} km/L",
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("trips") }
            }
        } }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().clickable { navController.navigate("health") },
                border = BorderStroke(1.dp, Edge),
        colors = CardDefaults.cardColors(containerColor = SurfaceColor),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Fuel-system evidence", color = palette.text, fontWeight = FontWeight.SemiBold)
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
                    value = if (coveredDistance == null) "No recorded data"
                    else "%.2f km · saved trips".format(coveredDistance),
                    modifier = Modifier.weight(1f)
                ) { navController.navigate("trips") }
                HomeMetricCard(
                    icon = Icons.Default.Timeline,
                    title = "Recording",
                    value = if (obdState.isRecording) "Session in progress" else "${savedSessions.size} saved sessions",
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
                    Text("Alerts", color = palette.text, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (alerts.isEmpty()) "No unresolved alerts stored for this vehicle"
                        else "${alerts.size} unresolved evidence-based alerts",
                        color = if (alerts.isEmpty()) MutedColor else palette.warning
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
            Text(value, color = if (numeric) palette.text else MutedText,
                fontSize = if (numeric) 23.sp else 15.sp,
                fontWeight = if (numeric) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

private fun Float.fmt(): String = String.format(Locale.getDefault(), "%.1f", this)
private fun Double.fmt(): String = String.format(Locale.getDefault(), "%.1f", this)
