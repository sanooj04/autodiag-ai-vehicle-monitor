package com.autodiagi.vehiclemonitor.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.autodiagi.vehiclemonitor.ui.*

import android.content.Intent
import android.os.SystemClock
import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.data.TelemetryDao
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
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
import com.autodiagi.vehiclemonitor.service.forVehicle
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import androidx.compose.runtime.key
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.autodiagi.vehiclemonitor.analysis.SessionEvidence
import com.autodiagi.vehiclemonitor.analysis.sessionEvidence
import com.autodiagi.vehiclemonitor.analysis.savedEvidence
import com.autodiagi.vehiclemonitor.analysis.faultLines

@Composable
fun VehicleHealthScreen(navController: NavController) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profile by remember(database) { database.vehicleDao().getVehicleProfile() }.collectAsStateWithLifecycle(null)
    val sessions by remember(database, profile?.id) { database.recordingSessionDao().savedFor(profile?.id) }.collectAsStateWithLifecycle(emptyList())
    val allAlerts by remember(database) { database.vehicleAlertDao().getAllAlerts() }.collectAsStateWithLifecycle(emptyList())
    val rawState by ObdForegroundService.state.collectAsStateWithLifecycle()
    val obdState = rawState.forVehicle(profile?.id)
    val selectedId = profile?.id
    val matchingSessions = savedEvidence(sessions, selectedId)
    val report by key(selectedId) {
        reportState<List<SessionEvidence>?>(null, matchingSessions) {
            val vehicle = selectedId ?: return@reportState null
            withContext(Dispatchers.IO) {
                matchingSessions.map { session ->
                    sessionEvidence(session, database.telemetryDao().healthPoints(session.id, vehicle))
                }
            }
        }
    }
    val evidence = report.orEmpty()
    val idleTrend by reportState("", evidence) {
        withContext(Dispatchers.Default) { com.autodiagi.vehiclemonitor.analysis.idleComparison(evidence) }
    }
    val qualifying = evidence.filter { it.session.status == "completed" && it.warmIdle.isNotEmpty() }
    val warmIdleTripCount = qualifying.size
    val rpmSamples = qualifying.flatMap { it.warmIdle.takeLast(400) }.take(2000)
    val recentSessionIds = evidence.filter { it.moving }.map { it.session }
        .sortedWith(compareByDescending<com.autodiagi.vehiclemonitor.data.RecordingSessionEntity> { it.startTimeUtc }.thenByDescending { it.id })
        .take(2)
        .map { it.id }
    val baseline = remember(rpmSamples, warmIdleTripCount) {
        VehicleBaselineEngine().calculateBaseline(rpmSamples, warmIdleTripCount)
    }
    val alerts = allAlerts.filter { it.vehicleId == selectedId && it.resolvedAtUtc == null }
    val scansFlow = remember(selectedId) {
        selectedId?.let { database.diagnosticScanDao().getScansForVehicle(it) } ?: emptyFlow()
    }
    val scans by scansFlow.collectAsStateWithLifecycle(emptyList())
    val dtcScans = scans.filter { it.mode in setOf("STORED", "PENDING", "PERMANENT") }

    val deepEvidence = scans.filter { it.mode !in setOf("STORED", "PENDING", "PERMANENT") }
    val latestDeepEvidence = deepEvidence.groupBy { it.mode }.values.mapNotNull { it.maxByOrNull { scan -> scan.scannedAtUtc } }
    val abnormalitiesFlow = remember(selectedId) {
        selectedId?.let { database.vehicleAbnormalityDao().getForVehicle(it) } ?: emptyFlow()
    }
    val abnormalityEvents by key(selectedId) { abnormalitiesFlow.collectAsStateWithLifecycle(emptyList()) }
    val historyFilters = buildList {
        addAll(listOf("All", "Active", "Resolved"))
        if (recentSessionIds.isNotEmpty()) add("Latest drive")
        if (recentSessionIds.size > 1) add("Previous drive")
    }
    var selectedFilter by remember(selectedId) { mutableStateOf("All") }
    val abnormalityFilter = selectedFilter.takeIf { it in historyFilters } ?: "All"
    val scope = rememberCoroutineScope()
    val connected = obdState.connectionState == ConnectionState.ECU_CONNECTED

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Night).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Vehicle Health Evidence", color = palette.text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(
                profile?.let { "${it.make} ${it.model} • profile-specific local data" } ?: "Select a vehicle to scope health evidence",
                color = MutedText,
                modifier = Modifier.padding(top = 5.dp)
            )
        }
        item {
            val drives = evidence.count { it.moving }
            val idle = evidence.count { !it.moving && (it.peakRpm ?: 0.0) > 0 && it.peakSpeed == 0.0 }
            val partial = evidence.count { it.session.status == "interrupted" }
            val detail = when {
                selectedId == null -> "Select a vehicle to view its records"
                report == null -> "Reading saved sessions…"
                evidence.isEmpty() -> if (obdState.isRecording && obdState.vehicleId == selectedId)
                    "Recording in progress · report available when saved" else "No saved sessions for this vehicle"
                else -> buildString {
                    append("${evidence.size} saved · ${evidence.size - partial} completed · $partial interrupted\n")
                    append("Drives $drives · Stationary $idle")
                    val other = evidence.size - drives - idle
                    if (other > 0) append(" · Unclassified $other")
                    append("\nRecorded distance %.1f km".format(evidence.sumOf { it.session.distanceKm ?: 0.0 }))
                    evidence.mapNotNull { it.peakCoolant }.maxOrNull()?.let { append(" · Peak coolant ${it.toInt()} °C") }
                    append("\nOpen alerts ${alerts.size} · Warm idle $warmIdleTripCount qualifying")
                    if (partial > 0) append("\nInterrupted sessions include only readings saved before the connection ended.")
                }
            }
            EvidenceCard("Vehicle health report", detail) { navController.navigate(Screen.Trips.route) }
        }
        if (qualifying.isNotEmpty()) item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Typical warm idle", color = palette.text, fontWeight = FontWeight.Bold)
                    if (idleTrend.isNotBlank()) Text(idleTrend, color = MutedText, fontSize = 12.sp)
                    Text(
                        when {
                            profile == null -> "Unavailable: no selected vehicle"
                            baseline == null -> "Learning from $warmIdleTripCount completed sessions and ${rpmSamples.size} samples. Needs 5 sessions and 30 samples."
                            else -> "Reference median ${baseline.baselineValue.toInt()} RPM • robust spread ${baseline.standardDeviation.toInt()} RPM • ${baseline.sampleCount} valid samples"
                        },
                        color = if (baseline == null) palette.warning else Electric
                    )
                    Text(
                        "Based on this vehicle at 0 km/h with coolant at 80–105 °C. Use it to compare idle RPM over time.",
                        color = MutedText,
                        fontSize = 12.sp
                    )

                }
            }
        }
        item {
            Text(if (connected) "Current and saved evidence" else "Saved diagnostic evidence", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        if (connected) item {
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
        if (!connected) item {
            Button(onClick = { navController.navigate(Screen.Diagnostics.route) }) { Text("Connect OBD-II") }
        }
        if (connected && obdState.scanInProgress) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${obdState.scanLabel ?: "Scan"}: ${obdState.scanProgress}%",
                        color = palette.warning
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
                title = "Scanned fault codes",
                detail = faultLines(dtcScans) { scanTimestamp(it).removeSuffix(" · ") }
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { navController.navigate(Screen.Trips.route) }) { Text("Trip history") }
                TextButton(onClick = { navController.navigate(Screen.Settings.route) }) { Text("Maintenance") }
            }
        }
        item {
            EvidenceCard(
                title = "Deep scan evidence",
                detail = if (latestDeepEvidence.isEmpty()) "Not scanned"
                else latestDeepEvidence.joinToString(" • ") {
                    "${it.mode} · ${scanTimestamp(it.scannedAtUtc)}${if (it.successful) it.resultSummary else "unavailable"}"
                }
            )
        }
        item {
            Text("Historical abnormalities", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                maxItemsInEachRow = 3,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                historyFilters.forEach { filter ->
                    FilterChip(
                        selected = abnormalityFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter) }
                    )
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
            AbnormalityCard(event, database.telemetryDao())
        }
        item {
            Text("Current supported evidence", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        val groups = obdState.readings.values
            .filter { obdState.connectionState == ConnectionState.ECU_CONNECTED }
            .filter { it.reading.pid != "0105" }
            .groupBy { sensorGroup(it.reading.pid) }
        listOf("Engine & cooling", "Fuel & combustion", "Intake & emissions", "Electrical", "Other supported data")
            .forEach { group ->
                val readings = groups[group].orEmpty().distinctBy { it.reading.name }
                if (readings.isNotEmpty()) {
                    item { Text(group, color = Electric, fontWeight = FontWeight.SemiBold) }
                    items(readings, key = { "health-${group}-${it.reading.name}" }) { reading ->
                        EvidenceCard(
                            title = reading.reading.name,
                            detail = (if (reading.reading.pid == "0103") com.autodiagi.vehiclemonitor.obd.SensorDecoder.fuelStatus(reading.reading.value.toInt())
                                else if (reading.reading.unit == "readiness") readinessText(reading.reading.value)
                                else "%.2f %s".format(reading.reading.value, reading.reading.unit)) + " • ECU PID ${reading.reading.pid} • " +
                                "${if (SystemClock.elapsedRealtime() - reading.elapsedRealtimeMillis in 0..10_000L) "fresh" else "stale"} • ${reading.quality}",
                            onClick = { navController.navigate(reading.reading.historyRoute()) }
                        )
                    }
                }
            }
        item {
            Text("Open local alerts: ${alerts.size}", color = palette.text, fontWeight = FontWeight.Bold)
        }
        if (alerts.isEmpty()) {
            item { Text("No unresolved alerts are stored for this vehicle.", color = MutedText) }
        }
        items(alerts.size) { index ->
            val alert = alerts[index]
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("${alert.severity}: ${alert.title}", color = palette.text, fontWeight = FontWeight.Medium)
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
internal fun AbnormalityCard(event: VehicleAbnormalityEventEntity, dao: TelemetryDao) {
    var open by remember(event.vehicleId, event.id) { mutableStateOf(false) }
    if (open) WarningDetails(event, dao) { open = false }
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
        onClick = { open = true }
    )
}

@Composable
private fun WarningDetails(event: VehicleAbnormalityEventEntity, dao: TelemetryDao, close: () -> Unit) {
    val samples by reportState<List<TelemetrySampleEntity>?>(null, event.id) {
        val session = event.sessionId ?: return@reportState emptyList()
        val vehicle = event.vehicleId ?: return@reportState emptyList()
        dao.warningSamples(session, vehicle, event.parameterPid, event.startTimeUtc - 30_000L,
            event.startTimeUtc + 30_000L).filter { it.value.isFinite() }
    }
    val points = samples.orEmpty()
    val unit = when (event.parameterPid) {
        "0105" -> "°C"
        "0142" -> "V"
        else -> points.firstOrNull()?.unit.orEmpty()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (event.parameterPid == "0105") "Recorded coolant temperature" else "Recorded warning") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${event.type.replace('_', ' ')} • ${event.parameterPid}")
                Text("Started ${DateFormat.getDateTimeInstance().format(Date(event.startTimeUtc))}")
                Text("${event.sampleCount} samples • Min ${event.observedMinimum} $unit • Max ${event.observedMaximum} $unit")
                Text(event.operatingContext)
                when {
                    samples == null -> Text("Loading saved readings…")
                    points.size < 2 -> Text("Too few saved readings near this warning to draw a graph.")
                    else -> {
                        Text("Trip #${event.sessionId} • 30 seconds before and after the warning began")
                        TelemetryTimeSeriesChart(points, event.parameterPid, Long.MAX_VALUE)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Close") } }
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
            Text(title, color = palette.text, fontWeight = FontWeight.Medium)
            Text(detail, color = MutedText, fontSize = 13.sp)
        }
    }
}

private fun scanTimestamp(timestamp: Long?): String = timestamp?.let {
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) + " · "
}.orEmpty()
