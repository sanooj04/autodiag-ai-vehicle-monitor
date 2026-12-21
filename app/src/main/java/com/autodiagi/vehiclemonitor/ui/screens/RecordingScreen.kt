package com.autodiagi.vehiclemonitor.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.navigation.NavController
import com.autodiagi.vehiclemonitor.analysis.*
import com.autodiagi.vehiclemonitor.data.*
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.*
import com.autodiagi.vehiclemonitor.ui.*
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

private val recordingRed: Color @Composable get() = palette.critical
private fun RecordingSessionEntity.duration() = "${durationMillis / 60000}m ${durationMillis / 1000 % 60}s"
private fun RecordingSessionEntity.date() =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(startTimeUtc))

@Composable
fun TripHistoryScreen(nav: NavController, recorder: Boolean = false) {
    val context = LocalContext.current
    val db = remember(context) { AppDatabase.getDatabase(context) }
    val dao = db.telemetryDao()
    val sessions by remember(db) { db.recordingSessionDao().getAllSessions() }.collectAsStateWithLifecycle(emptyList())
    val profiles by remember(db) { db.vehicleDao().getAllVehicleProfiles() }.collectAsStateWithLifecycle(emptyList())
    val vehicle = profiles.firstOrNull { it.isSelected }
    val rawState by ObdForegroundService.state.collectAsStateWithLifecycle()
    val state = rawState.forVehicle(vehicle?.id)
    val connected = state.connectionState == ConnectionState.ECU_CONNECTED
    var allVehicles by rememberSaveable(vehicle?.id) { mutableStateOf(false) }
    val saved = if ((recorder && allVehicles) || vehicle == null) sessions.filter { it.status != "recording" }
        else savedEvidence(sessions, vehicle.id)
    val active = sessions.firstOrNull { it.id == state.activeSessionId }
    val records by reportState<Map<Long, Pair<SessionPerformance, TripEconomy?>>>(emptyMap(), saved to recorder) {
        withContext(Dispatchers.IO) {
            saved.associate { trip ->
                val rows = dao.performanceSamples(trip.id)
                trip.id to (SessionPerformanceCalculator.calculate(rows) to matchedEconomy(rows, trip.durationMillis, allowPartial = true))
            }
        }
    }
    val qualifying = saved.filter { vehicle != null && it.vehicleId == vehicle.id && it.status == "completed" }
        .mapNotNull { records[it.id] }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var removing by remember { mutableStateOf<RecordingSessionEntity?>(null) }
    var pendingStop by rememberSaveable { mutableStateOf<Long?>(null) }
    var exporting by rememberSaveable { mutableStateOf<Long?>(null) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val id = exporting
        if (id != null && uri != null) scope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val rows = correctedSamples(dao.getSamplesForSessionOnce(id))
                    require(rows.isNotEmpty()) { "No samples available for export" }
                    writeCsv(context, uri, rows, dao.sessionEvidence(id))
                    rows.size
                }
                message = "Saved $count samples from #$id"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "CSV export failed"
            } finally {
                exporting = null
            }
        } else {
            exporting = null
            message = "CSV cancelled · recording retained"
        }
    }
    fun export(id: Long) {
        if (exporting != null) return
        exporting = id
        message = null
        picker.launch("autodiag-session-$id.csv")
    }
    LaunchedEffect(pendingStop, saved) {
        val trip = saved.firstOrNull { it.id == pendingStop } ?: return@LaunchedEffect
        pendingStop = null
        if (trip.status == "completed") export(trip.id)
        else message = "Recording interrupted · available samples can be exported below"
    }
    fun name(trip: RecordingSessionEntity) = profiles.firstOrNull { it.id == trip.vehicleId }
        ?.let { "${it.make} ${it.model}".trim() } ?: "Session #${trip.id}"

    LazyColumn(Modifier.fillMaxSize().background(Night), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (recorder) IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
                Column(Modifier.weight(1f)) {
                    Text(if (recorder) "Data Recording" else "Trip Details", fontWeight = FontWeight.Bold, fontSize = 21.sp)
                    Text(if (recorder) "AutoDiag ${com.autodiagi.vehiclemonitor.BuildConfig.VERSION_NAME} · CSV telemetry" else vehicle?.let { "${it.make} ${it.model} · ${it.year}" } ?: "All vehicles",
                        color = MutedText, fontSize = 13.sp)
                }
                if (!recorder) Text(if (connected) "● OBD-II live" else "Offline",
                    color = if (connected) palette.positive else MutedText, fontSize = 12.sp)
            }
        }
        if (recorder) {
            item {
                RecorderPanel(state, active, dao, pendingStop != null || exporting != null) {
                    val id = state.activeSessionId
                    val request = Intent(context, ObdForegroundService::class.java)
                    if (id != null) {
                        pendingStop = id
                        request.setAction(ObdForegroundService.ACTION_STOP_RECORDING).putExtra("sessionId", id)
                    } else request.setAction(ObdForegroundService.ACTION_START_RECORDING)
                    context.startService(request)
                }
            }
            message?.let { item { Text(it, color = Electric) } }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Edge)) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Performance benchmarks", fontWeight = FontWeight.Bold)
                        val benchmarks = TripBenchmarks(qualifying)
                        Text(vehicle?.let { "${it.make} ${it.model} · ${qualifying.size} completed" }
                            ?: "Select a vehicle in Garage", color = MutedText, fontSize = 12.sp)
                        Metrics(listOf(
                            "0–100 km/h" to (benchmarks.sprint?.let { "%.2f s".format(it) } ?: "No run"),
                            "Peak RPM" to qualifying.mapNotNull { it.first.peakRpm }.maxOrNull()?.toInt()?.toString(),
                            "Peak load" to qualifying.mapNotNull { it.first.peakLoadPercent }.maxOrNull()?.let { "%.0f%%".format(it) }
                        ))
                        Metrics(listOf(
                            "Top speed" to benchmarks.peak?.let { "${it.toInt()} km/h" },
                            "Best mileage" to (benchmarks.best?.label() ?: "Not enough data")
                        ))
                        if (qualifying.isNotEmpty()) benchmarks.sprintNote?.let { note ->
                            Text(note, color = MutedText, fontSize = 12.sp)
                            benchmarks.shortSprint?.let { Text("Best 0–60 km/h · %.2f s".format(it), color = Electric) }
                        }
                        if (qualifying.isNotEmpty() && benchmarks.best == null) {
                            benchmarks.partial?.let { partial ->
                                Text("Partial economy · %.2f km/L".format(partial.kmPerLiter) +
                                    (if (partial.estimated) " est." else "") + " · ${partial.partialPercent}% of one trip",
                                    color = Electric, fontSize = 13.sp)
                            }
                            Text("Best mileage requires matching speed and fuel readings for at least 80% of a trip and 0.10 km of covered distance.",
                                color = MutedText, fontSize = 12.sp)
                        }
                    }
                }
            }
            item { Text("Saved telemetry sessions", fontWeight = FontWeight.Bold) }
        } else {
            item {
                Card(onClick = { nav.navigate("recorder") }, colors = CardDefaults.cardColors(containerColor = Panel),
                    border = BorderStroke(1.dp, Edge)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.FiberManualRecord, null, tint = if (state.isRecording) recordingRed else Electric)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text("Data Recording & 0–100 km/h", fontWeight = FontWeight.Bold)
                            Text(if (state.isRecording) "Recording · Open live session" else "Record, export CSV and view personal bests",
                                color = MutedText, fontSize = 12.sp)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = MutedText)
                    }
                }
            }
        }
        if (recorder && vehicle != null) item {
            TextButton(onClick = { allVehicles = !allVehicles }) {
                Text(if (allVehicles) "Show only ${vehicle.make} ${vehicle.model}" else "Show all vehicles and unassigned recordings")
            }
        }
        if (saved.isEmpty()) item { Text("No saved recordings yet", color = MutedText) }
        items(saved, key = { it.id }) { trip ->
            val record = records[trip.id]
            Card(onClick = { selected = trip.id }, shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Edge)) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name(trip), fontWeight = FontWeight.Bold)
                            Text(trip.date(), color = MutedText, fontSize = 12.sp)
                            if (recorder) {
                                val count by remember(trip.id) { dao.observeSessionSampleCount(trip.id) }.collectAsStateWithLifecycle(0L)
                                Text("$count samples · ${trip.duration()} · ${trip.status}", color = MutedText, fontSize = 12.sp)
                            }
                        }
                        if (recorder) TextButton(enabled = exporting == null && pendingStop == null,
                            onClick = { export(trip.id) }) { Text("CSV") }
                        else Text(trip.status.replaceFirstChar { it.uppercase() }, fontSize = 12.sp,
                            color = if (trip.status == "completed") palette.positive else palette.warning)
                    }
                    if (recorder) TextButton(enabled = exporting == null, onClick = { removing = trip }) {
                        Text("Delete recording", color = palette.critical)
                    }
                    if (!recorder) {
                        Metrics(listOf(
                            "Distance" to trip.distanceKm?.let { "%.2f km".format(it) },
                            "Duration" to trip.duration(),
                            (if (record?.second?.partialPercent != null) "Partial" else "Economy") to
                                record?.second?.let { "%.2f km/L".format(it.kmPerLiter) },
                            "Max speed" to record?.first?.maximumSpeedKmh?.let { "${it.toInt()} km/h" }
                        ))
                        val note = when {
                            record == null -> "Calculating trip metrics…"
                            record.first.maximumSpeedKmh == null -> "No valid speed samples"
                            record.first.maximumSpeedKmh == 0.0 -> "Stationary session · economy requires distance"
                            record.second == null -> "Too few matching speed and fuel readings for trip economy."
                            record.second?.partialPercent != null ->
                                (if (record.second?.estimated == true) "Estimated" else "Measured") +
                                    " over ${record.second?.partialPercent}% of the trip · excluded from best mileage"
                            record.second?.estimated == true -> "Economy estimated from airflow"
                            else -> null
                        }
                        if (note != null) Text(note, color = MutedText, fontSize = 12.sp)
                    }
                }
            }
        }
    }
    removing?.let { trip ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Delete recording #${trip.id}?") },
            text = { Text("Permanently delete its samples, diagnostic evidence and abnormality events. Export a CSV first if needed.") },
            confirmButton = { TextButton(onClick = {
                removing = null
                scope.launch {
                    try {
                        db.recordingSessionDao().deleteSaved(trip.id, trip.vehicleId)
                        withContext(Dispatchers.IO) {
                            java.io.File(context.cacheDir, "recording-exports/autodiag-session-${trip.id}.csv").delete()
                        }
                        message = "Recording deleted"
                    }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { message = "Deletion failed. Recording retained." }
                }
            }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } })
    }
    saved.firstOrNull { it.id == selected }?.let { trip ->
        SessionDetailDialog(trip) { selected = null }
    }
}

@Composable
private fun Metrics(metrics: List<Pair<String, String?>>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < (metrics.size * 87).dp * androidx.compose.ui.platform.LocalDensity.current.fontScale) 2 else metrics.size
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            metrics.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    group.forEach { (label, value) ->
                        Column(Modifier.weight(1f)) {
                            Text(label, color = MutedText, fontSize = 12.sp)
                            Text(value ?: "—", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecorderPanel(state: ObdServiceState, active: RecordingSessionEntity?, dao: TelemetryDao,
    busy: Boolean, onAction: () -> Unit) {
    val connected = state.connectionState == ConnectionState.ECU_CONNECTED
    val recording = state.activeSessionId != null
    val history = state.readingHistory.values.firstOrNull { it.lastOrNull()?.reading?.pid == "010C" }
        .orEmpty().filter { it.timestampUtc >= (active?.startTimeUtc ?: Long.MAX_VALUE) }.takeLast(60)
    val span = if (history.size > 1) history.last().elapsedRealtimeMillis - history.first().elapsedRealtimeMillis else 0L
    val rate = if (span > 0) " · RPM %.1f Hz".format((history.size - 1) * 1000.0 / span) else ""
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, if (recording) recordingRed else Edge)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (recording) "Recording live telemetry" else "Telemetry recorder", fontWeight = FontWeight.Bold)
                    if (active != null) {
                        val count by remember(active.id) { dao.observeSessionSampleCount(active.id) }.collectAsStateWithLifecycle(0L)
                        Text("$count samples · ${active.duration()}$rate", color = MutedText, fontSize = 12.sp)
                    } else Text(when {
                        state.lowStorage -> "Low storage · free space to record"
                        state.manualRecordingRequested -> "Waiting for a valid reading"
                        connected -> "Ready to record"
                        else -> "Connect an OBD-II adapter to start"
                    }, color = MutedText)
                }
                if (recording) Text("● REC", color = recordingRed, fontWeight = FontWeight.Bold)
            }
            val plot = palette
            if (span > 0) Canvas(Modifier.fillMaxWidth().height(54.dp)) {
                val min = history.minOf { it.reading.value }
                val range = history.maxOf { it.reading.value } - min
                fun point(row: TimedSensorReading) = Offset(
                    size.width * (row.elapsedRealtimeMillis - history.first().elapsedRealtimeMillis) / span,
                    if (range == 0f) size.height / 2 else size.height * (.9f - .8f * (row.reading.value - min) / range))
                history.zipWithNext().forEach { (a, b) ->
                    if (b.elapsedRealtimeMillis - a.elapsedRealtimeMillis in 1..5000L)
                        drawLine(plot.accent, point(a), point(b), 2.dp.toPx())
                }
                drawCircle(plot.accent, 4.dp.toPx(), point(history.last()))
            }
            Button(onClick = onAction, modifier = Modifier.fillMaxWidth(),
                enabled = !busy && (recording || (connected && !state.lowStorage && !state.scanInProgress && !state.manualRecordingRequested)),
                colors = ButtonDefaults.buttonColors(containerColor = if (recording) recordingRed else Electric, contentColor = Night)) {
                Text(when {
                    busy -> "Saving…"
                    recording -> "■   Stop & Save CSV Log"
                    state.manualRecordingRequested -> "Starting…"
                    else -> "Start recording"
                })
            }
        }
    }
}
