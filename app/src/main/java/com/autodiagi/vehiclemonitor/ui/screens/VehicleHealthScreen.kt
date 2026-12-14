package com.autodiagi.vehiclemonitor.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autodiagi.vehiclemonitor.analysis.VehicleBaselineEngine
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

@Composable
fun VehicleHealthScreen() {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profile by database.vehicleDao().getVehicleProfile().collectAsState(null)
    val sessions by database.recordingSessionDao().getAllSessions().collectAsState(emptyList())
    val allAlerts by database.vehicleAlertDao().getAllAlerts().collectAsState(emptyList())
    val obdState by ObdForegroundService.state.collectAsState()
    val selectedId = profile?.id
    val rpmSamplesFlow = remember(selectedId) {
        selectedId?.let { database.telemetryDao().getWarmIdleRpmSamples(it) } ?: emptyFlow()
    }
    val warmIdleCountFlow = remember(selectedId) {
        selectedId?.let { database.telemetryDao().getWarmIdleSessionCount(it) } ?: emptyFlow()
    }
    val rpmSamples by rpmSamplesFlow.collectAsState(emptyList())
    val warmIdleTripCount by warmIdleCountFlow.collectAsState(0)
    val matchingSessions = sessions.filter { it.vehicleId == selectedId && it.status == "completed" }
    val baseline = remember(rpmSamples, warmIdleTripCount) {
        VehicleBaselineEngine().calculateBaseline(rpmSamples.map(Double::toFloat), warmIdleTripCount)
    }
    val alerts = allAlerts.filter { it.vehicleId == selectedId && it.resolvedAtUtc == null }
    val scansFlow = remember(selectedId) {
        selectedId?.let { database.diagnosticScanDao().getScansForVehicle(it) } ?: emptyFlow()
    }
    val scans by scansFlow.collectAsState(emptyList())
    val latestScan = scans.firstOrNull()
    val latestCoolant = obdState.readings.values.firstOrNull { it.reading.pid == "0105" }
    val scope = rememberCoroutineScope()
    val coolantFresh = latestCoolant != null &&
        SystemClock.elapsedRealtime() - latestCoolant.elapsedRealtimeMillis in 0..10_000L &&
        obdState.connectionState == ConnectionState.ECU_CONNECTED

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0C1822)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Vehicle Health Evidence", color = Color(0xFFF1F6FA), fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(
                profile?.let { "${it.make} ${it.model} • profile-specific local data" } ?: "Select a vehicle to scope health evidence",
                color = Color(0xFF90A6B6),
                modifier = Modifier.padding(top = 5.dp)
            )
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530)), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Warm-idle reference", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            profile == null -> "Unavailable: no selected vehicle"
                            baseline == null -> "Learning: $warmIdleTripCount qualifying sessions and ${rpmSamples.size} valid samples; at least 5 sessions and 30 samples are required."
                            else -> "Reference median ${baseline.baselineValue.toInt()} RPM • robust spread ${baseline.standardDeviation.toInt()} RPM • ${baseline.sampleCount} valid samples"
                        },
                        color = if (baseline == null) Color(0xFFE6B459) else Color(0xFF42E3B3)
                    )
                    Text(
                        "This is a vehicle-specific stability reference, not a safety score or factory specification. Comparisons require warm coolant and zero reported speed.",
                        color = Color(0xFF90A6B6),
                        fontSize = 12.sp
                    )
                    Text("${matchingSessions.size} completed sessions for this vehicle", color = Color(0xFF90A6B6), fontSize = 12.sp)
                }
            }
        }
        item {
            Text("Current and scanned evidence", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        item {
            EvidenceCard(
                title = "Coolant temperature",
                detail = if (coolantFresh) "${latestCoolant!!.reading.value.toInt()} °C • fresh ECU PID 0105"
                else "Unavailable or stale • no current condition inferred"
            )
        }
        item {
            EvidenceCard(
                title = "Diagnostic scan",
                detail = when {
                    latestScan == null -> "Not scanned"
                    !latestScan.successful -> "Scan unsuccessful: ${latestScan.resultSummary}"
                    latestScan.resultSummary == "No codes reported" -> "${latestScan.mode} scan reported no codes"
                    else -> "${latestScan.mode}: ${latestScan.resultSummary}"
                }
            )
        }
        item {
            Text("Open local alerts: ${alerts.size}", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
        }
        if (alerts.isEmpty()) {
            item { Text("No unresolved alerts are stored for this vehicle.", color = Color(0xFF90A6B6)) }
        }
        items(alerts.size) { index ->
            val alert = alerts[index]
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530)), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("${alert.severity}: ${alert.title}", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Medium)
                    Text(alert.detail, color = Color(0xFF90A6B6), fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                database.vehicleAlertDao().acknowledge(alert.id, System.currentTimeMillis())
                            }
                        }, enabled = alert.acknowledgedAtUtc == null) {
                            Text(if (alert.acknowledgedAtUtc == null) "Acknowledge" else "Acknowledged")
                        }
                        TextButton(onClick = {
                            scope.launch {
                                database.vehicleAlertDao().resolve(alert.id, System.currentTimeMillis())
                            }
                        }) { Text("Resolve") }
                    }
                }
            }
        }
    }
}

@Composable
private fun EvidenceCard(title: String, detail: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530)), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = Color(0xFFF1F6FA), fontWeight = FontWeight.Medium)
            Text(detail, color = Color(0xFF90A6B6), fontSize = 13.sp)
        }
    }
}
