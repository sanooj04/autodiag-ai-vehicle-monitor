package com.autodiagi.vehiclemonitor.ui.screens

import com.autodiagi.vehiclemonitor.ui.*

import android.content.Intent
import android.os.SystemClock
import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.autodiagi.vehiclemonitor.analysis.VehicleBaselineEngine
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.data.VehicleAbnormalityEventEntity
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

@Composable
fun VehicleHealthScreen(navController: NavController) {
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
    val recentSessionIds = sessions
        .filter { it.vehicleId == selectedId }
        .sortedByDescending { it.startTimeUtc }
        .take(2)
        .map { it.id }
    val baseline = remember(rpmSamples, warmIdleTripCount) {
        VehicleBaselineEngine().calculateBaseline(rpmSamples.map(Double::toFloat), warmIdleTripCount)
    }
    val alerts = allAlerts.filter { it.vehicleId == selectedId && it.resolvedAtUtc == null }
    val scansFlow = remember(selectedId) {
        selectedId?.let { database.diagnosticScanDao().getScansForVehicle(it) } ?: emptyFlow()
    }
    val scans by scansFlow.collectAsState(emptyList())
    val dtcScans = scans.filter { it.mode in setOf("STORED", "PENDING", "PERMANENT") }
    val latestDtcScans = dtcScans.groupBy { it.mode }.values.mapNotNull { it.maxByOrNull { scan -> scan.scannedAtUtc } }
    val deepEvidence = scans.filter { it.mode !in setOf("STORED", "PENDING", "PERMANENT") }
    val latestDeepEvidence = deepEvidence.groupBy { it.mode }.values.mapNotNull { it.maxByOrNull { scan -> scan.scannedAtUtc } }
    val abnormalitiesFlow = remember(selectedId) {
        selectedId?.let { database.vehicleAbnormalityDao().getForVehicle(it) } ?: emptyFlow()
    }
    val abnormalityEvents by abnormalitiesFlow.collectAsState(emptyList())
    var abnormalityFilter by remember(selectedId) { mutableStateOf("All") }
    val latestCoolant = obdState.readings.values.firstOrNull { it.reading.pid == "0105" }
    val scope = rememberCoroutineScope()
    val coolantFresh = latestCoolant != null &&
        SystemClock.elapsedRealtime() - latestCoolant.elapsedRealtimeMillis in 0..10_000L &&
        obdState.connectionState == ConnectionState.ECU_CONNECTED

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Night).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Vehicle Health Evidence", color = Color(0xFFF1F6FA), fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(
                profile?.let { "${it.make} ${it.model} • profile-specific local data" } ?: "Select a vehicle to scope health evidence",
                color = MutedText,
                modifier = Modifier.padding(top = 5.dp)
            )
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Warm-idle reference", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            profile == null -> "Unavailable: no selected vehicle"
                            baseline == null -> "Learning: $warmIdleTripCount qualifying sessions and ${rpmSamples.size} valid samples; at least 5 sessions and 30 samples are required."
                            else -> "Reference median ${baseline.baselineValue.toInt()} RPM • robust spread ${baseline.standardDeviation.toInt()} RPM • ${baseline.sampleCount} valid samples"
                        },
                        color = if (baseline == null) Color(0xFFE6B459) else Electric
                    )
                    Text(
                        "This is a vehicle-specific stability reference, not a safety score or factory specification. Comparisons require warm coolant and zero reported speed.",
                        color = MutedText,
                        fontSize = 12.sp
                    )
                    Text("${matchingSessions.size} completed sessions for this vehicle", color = MutedText, fontSize = 12.sp)
                }
            }
        }
        item {
            Text("Current and scanned evidence", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = obdState.connectionState == ConnectionState.ECU_CONNECTED && !obdState.scanInProgress,
                    onClick = {
                        context.startService(
                            Intent(context, ObdForegroundService::class.java)
                                .setAction(ObdForegroundService.ACTION_QUICK_SCAN)
                        )
                    }
                ) { Text("Quick scan") }
                OutlinedButton(
                    enabled = obdState.connectionState == ConnectionState.ECU_CONNECTED && !obdState.scanInProgress,
                    onClick = {
                        context.startService(
                            Intent(context, ObdForegroundService::class.java)
                                .setAction(ObdForegroundService.ACTION_DEEP_SCAN)
                        )
                    }
                ) { Text("Deep scan") }
            }
        }
        if (obdState.scanInProgress) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${obdState.scanLabel ?: "Scan"}: ${obdState.scanProgress}%",
                        color = Color(0xFFF5C451)
                    )
                    TextButton(onClick = {
                        context.startService(
                            Intent(context, ObdForegroundService::class.java)
                                .setAction(ObdForegroundService.ACTION_CANCEL_SCAN)
                        )
                    }) { Text("Cancel") }
                }
            }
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
                    latestDtcScans.isEmpty() -> "Not scanned"
                    latestDtcScans.size < 3 -> "Partial coverage: ${latestDtcScans.size}/3 DTC services have saved results"
                    latestDtcScans.any { !it.successful } -> "Incomplete: one or more DTC services failed; empty results are not treated as clear"
                    latestDtcScans.all { it.resultSummary == "No codes reported" } -> "All three saved DTC services reported no codes"
                    else -> latestDtcScans.filter { it.successful && it.resultSummary != "No codes reported" }
                        .joinToString(" • ") { "${it.mode}: ${it.resultSummary}" }
                }
            )
        }
        item {
            EvidenceCard(
                title = "Deep scan evidence",
                detail = if (latestDeepEvidence.isEmpty()) "Not scanned"
                else latestDeepEvidence.joinToString(" • ") {
                    "${it.mode}: ${if (it.successful) it.resultSummary else "unavailable"}"
                }
            )
        }
        item {
            Text("Historical abnormalities", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOfNotNull("All", "Active", "Resolved").plus(
                    buildList {
                        if (recentSessionIds.isNotEmpty()) add("Latest drive")
                        if (recentSessionIds.size > 1) add("Previous drive")
                    }
                ).forEach { filter ->
                    TextButton(onClick = { abnormalityFilter = filter }) {
                        Text(filter, color = if (abnormalityFilter == filter) Electric else MutedText)
                    }
                }
            }
        }
        val visibleEvents = abnormalityEvents.filter { event ->
            when (abnormalityFilter) {
                "Active" -> event.endTimeUtc == null
                "Resolved" -> event.endTimeUtc != null
                "Latest drive" -> event.sessionId == recentSessionIds.getOrNull(0)
                "Previous drive" -> event.sessionId == recentSessionIds.getOrNull(1)
                else -> true
            }
        }
        if (visibleEvents.isEmpty()) {
            item {
                Text(
                    if (abnormalityEvents.isEmpty()) "No recorded abnormality events for this vehicle."
                    else "No events match this history filter.",
                    color = MutedText
                )
            }
        }
        items(visibleEvents, key = { "abnormality-${it.id}" }) { event ->
            AbnormalityCard(event) {
                navController.navigate("telemetry/pid/${event.parameterPid}")
            }
        }
        item {
            Text("Current supported evidence", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        val groups = obdState.readings.values
            .filter { obdState.connectionState == ConnectionState.ECU_CONNECTED }
            .groupBy { sensorGroup(it.reading.pid) }
        listOf("Engine & cooling", "Fuel & combustion", "Intake & emissions", "Electrical", "Other supported data")
            .forEach { group ->
                val readings = groups[group].orEmpty().distinctBy { it.reading.pid }
                if (readings.isNotEmpty()) {
                    item { Text(group, color = Electric, fontWeight = FontWeight.SemiBold) }
                    items(readings, key = { "health-${group}-${it.reading.pid}" }) { reading ->
                        EvidenceCard(
                            title = reading.reading.name,
                            detail = "${reading.reading.value} ${reading.reading.unit} • ECU PID ${reading.reading.pid} • " +
                                "${if (SystemClock.elapsedRealtime() - reading.elapsedRealtimeMillis in 0..10_000L) "fresh" else "stale"} • ${reading.quality}",
                            onClick = { navController.navigate("telemetry/pid/${reading.reading.pid}") }
                        )
                    }
                }
            }
        item {
            Text("Open local alerts: ${alerts.size}", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
        }
        if (alerts.isEmpty()) {
            item { Text("No unresolved alerts are stored for this vehicle.", color = MutedText) }
        }
        items(alerts.size) { index ->
            val alert = alerts[index]
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("${alert.severity}: ${alert.title}", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Medium)
                    Text(alert.detail, color = MutedText, fontSize = 13.sp)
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
private fun AbnormalityCard(event: VehicleAbnormalityEventEntity, onClick: () -> Unit) {
    val state = if (event.endTimeUtc == null) "Active; no clearing evidence yet" else "Resolved from subsequent evidence"
    val expected = if (event.expectedMinimum != null || event.expectedMaximum != null) {
        " • expected ${event.expectedMinimum ?: "—"} to ${event.expectedMaximum ?: "—"}"
    } else ""
    EvidenceCard(
        title = "${event.severity}: ${event.type.replace('_', ' ')}",
        detail = "Started ${DateFormat.getDateTimeInstance().format(Date(event.startTimeUtc))} • " +
            "last seen ${DateFormat.getDateTimeInstance().format(Date(event.lastSeenUtc))} • " +
            "${event.sampleCount} samples • min ${event.observedMinimum} / max ${event.observedMaximum}$expected • " +
            "$state • ${event.operatingContext} • ${event.dataQuality} • ${event.ruleVersion}",
        onClick = onClick
    )
}

private fun sensorGroup(pid: String): String = when (pid) {
    "010C", "010D", "0105", "0104", "0111" -> "Engine & cooling"
    "0103", "0106", "0107", "0108", "0109", "015E", "012F" -> "Fuel & combustion"
    "010A", "010B", "010F", "0110", "012C", "012D", "012E", "0133" -> "Intake & emissions"
    "0142" -> "Electrical"
    else -> "Other supported data"
}

@Composable
private fun EvidenceCard(title: String, detail: String, onClick: (() -> Unit)? = null) {
    val cardModifier = onClick?.let { Modifier.fillMaxWidth().clickable(onClick = it) } ?: Modifier.fillMaxWidth()
    Card(
        modifier = cardModifier,
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = Color(0xFFF1F6FA), fontWeight = FontWeight.Medium)
            Text(detail, color = MutedText, fontSize = 13.sp)
        }
    }
}
