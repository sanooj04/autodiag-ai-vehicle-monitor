package com.autodiagi.vehiclemonitor.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.autodiagi.vehiclemonitor.ui.*
import com.autodiagi.vehiclemonitor.obd.SensorDecoder
import com.autodiagi.vehiclemonitor.obd.recordingPids

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.autodiagi.vehiclemonitor.analysis.FuelEstimator
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.obd.SensorReading
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import com.autodiagi.vehiclemonitor.service.forVehicle
import com.autodiagi.vehiclemonitor.service.TimedSensorReading
import kotlinx.coroutines.flow.flowOf
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private const val FRESHNESS_WINDOW_MILLIS = 5_000L
private val Background: Color @Composable get() = Night
private val Surface: Color @Composable get() = Panel
private val Muted: Color @Composable get() = MutedText
private val Cyan: Color @Composable get() = Electric

internal fun SensorReading.historyRoute() =
    "${Screen.LiveTelemetry.route}/pid/${android.net.Uri.encode(pid)}?sensor=${android.net.Uri.encode(name)}"

// A single PID can report multiple independent monitors, especially drive-cycle PID 0141.
internal fun sensorHistory(
    histories: Map<String, List<TimedSensorReading>>,
    pid: String,
    name: String?
): List<TimedSensorReading> {
    val series = if (name != null) histories[name] else
        histories.values.singleOrNull { it.lastOrNull()?.reading?.pid == pid }
    return series.orEmpty().filter { it.reading.pid == pid && (name == null || it.reading.name == name) }
}

@Composable
fun LiveTelemetryScreen(navController: NavController, initialPid: String? = null, initialName: String? = null) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profile by remember(database) { database.vehicleDao().getVehicleProfile() }.collectAsStateWithLifecycle(null)
    val sessions by remember(database) { database.recordingSessionDao().getAllSessions() }.collectAsStateWithLifecycle(emptyList())
    val rawState by ObdForegroundService.state.collectAsStateWithLifecycle()
    val state = rawState.forVehicle(profile?.id)
    val live = state.connectionState == ConnectionState.ECU_CONNECTED
    var ageNow by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { ageNow = SystemClock.elapsedRealtime(); delay(1000) } }
    val readings = state.readings.values.sortedBy { it.reading.name }
    val freshReadings = readings.filter {
        live && (ageNow - it.elapsedRealtimeMillis).coerceAtLeast(0L) <= FRESHNESS_WINDOW_MILLIS
    }

    fun reading(pid: String): TimedSensorReading? = readings.firstOrNull { it.reading.pid == pid }
    fun fresh(pid: String): TimedSensorReading? = reading(pid)?.takeIf {
        live && (ageNow - it.elapsedRealtimeMillis).coerceAtLeast(0L) <= FRESHNESS_WINDOW_MILLIS
    }

    val fuelLevel = fresh("012F")?.reading?.value?.toDouble()
    val capacity = profile?.fuelTankCapacityLiters?.toDouble()
    val remainingLiters = FuelEstimator.remainingLiters(fuelLevel, capacity)
    val savedHistory = com.autodiagi.vehiclemonitor.analysis.savedEvidence(sessions, profile?.id)
    val historyEconomy by economyHistory(database, savedHistory)
    val historicalEconomy = historyEconomy?.kmPerLiter
    val estimatedRange = FuelEstimator.estimatedRangeKm(remainingLiters, historicalEconomy)
    val sampleCountFlow = remember(database, state.activeSessionId) {
        state.activeSessionId?.let { database.telemetryDao().observeSessionSampleCount(it) } ?: flowOf(0L)
    }
    val activeSampleCount by sampleCountFlow.collectAsStateWithLifecycle(0L)
    var sensorQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var showAllSensors by remember { mutableStateOf(true) }
    var showCoverage by remember { mutableStateOf(false) }
    var selectedName by remember(initialPid, initialName) { mutableStateOf(initialName) }
    var selectedPid by remember(initialPid, initialName) { mutableStateOf(initialPid) }
    val prefs = remember { context.getSharedPreferences("live", 0) }
    val favoriteKey = "favorites/${profile?.id ?: "unassigned"}"
    var favorites by remember(favoriteKey) {
        val legacy = prefs.getStringSet("favorites", setOf("010C", "010D", "0105", "0142"))
        mutableStateOf(prefs.getStringSet(favoriteKey, legacy).orEmpty().toSet())
    }
    fun favKey(pid: String, name: String? = null): String =
        if (pid in setOf("0101", "0141") && !name.isNullOrBlank()) "$pid::$name" else pid
    fun isFav(pid: String, name: String? = null): Boolean {
        val specific = favKey(pid, name)
        return specific in favorites || (specific == pid && pid in favorites)
    }
    fun toggle(pid: String, name: String? = null) {
        val key = favKey(pid, name)
        favorites = if (key in favorites) favorites - key else favorites + key
        prefs.edit().putStringSet(favoriteKey, favorites).apply()
    }
    val pinned = readings.filter { isFav(it.reading.pid, it.reading.name) }
    var reportId by remember { mutableStateOf<Long?>(null) }
    savedHistory.firstOrNull { it.id == reportId }?.let { trip ->
        SessionDetailDialog(trip) { reportId = null }
    }
    val active = sessions.firstOrNull { it.id == state.activeSessionId }
    var chartRangeMillis by remember { mutableStateOf(60_000L) }

    val categories = listOf("All", "Favourites", "Engine", "Fuel", "Air", "Electrical", "Other")
    val visible = readings.filter { timed ->
        (timed.reading.name.contains(sensorQuery, true) || timed.reading.pid.contains(sensorQuery, true)) && when (selectedCategory) {
            "Favourites" -> timed.reading.pid in favorites
            else -> sensorCategory(timed.reading.pid) == selectedCategory || selectedCategory == "All"
        }
    }.sortedByDescending { it.reading.pid in favorites }
    val waiting = if (!live || !showAllSensors) emptyList() else
        state.supportedPids.intersect(SensorDecoder.knownPids()).filter { pid ->
            pid.takeLast(2).toInt(16) % 32 != 0 && reading(pid) == null && pid.contains(sensorQuery, true) && when (selectedCategory) {
                "Favourites" -> pid in favorites
                "All" -> true
                else -> sensorCategory(pid) == selectedCategory
            }
        }.sorted()
    val load = fresh("0104")?.reading?.value
    val throttle = fresh("0111")?.reading?.value

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Background).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Live Data", color = palette.text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text(
                        profile?.let { "${it.make} ${it.model} ${it.year.takeIf { year -> year > 0 } ?: ""}".trim() }
                            ?: "Vehicle profile not selected",
                        color = Muted,
                        fontSize = 12.sp
                    )
                }
                Text(
                    when (state.connectionState) {
                        ConnectionState.ECU_CONNECTED -> if (freshReadings.isNotEmpty()) "ECU verified" else "Stale telemetry"
                        ConnectionState.CONNECTING,
                        ConnectionState.CONNECTED_ADAPTER,
                        ConnectionState.INITIALIZING_ELM,
                        ConnectionState.DETECTING_PROTOCOL -> "Connecting"
                        else -> "Offline"
                    },
                    color = if (live && freshReadings.isNotEmpty()) palette.positive else Muted,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Freeze Frame Snapshot", color = palette.text, fontWeight = FontWeight.Bold)
                    Text("Capture a live sensor snapshot for freeze frame analysis.", color = Muted, fontSize = 12.sp)
                    Button(
                        onClick = {
                            val intent = android.content.Intent(context, ObdForegroundService::class.java)
                                .setAction(ObdForegroundService.ACTION_TRIGGER_FREEZE_FRAME)
                            context.startService(intent)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Night),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Capture Freeze Frame", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    val seconds = (active?.durationMillis ?: 0L) / 1000
                    Text(when {
                        state.isRecording -> "● REC   %02d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
                        !live -> "Recorder offline"
                        else -> "Auto recording ready"
                    }, color = if (state.isRecording) palette.critical else Cyan, fontWeight = FontWeight.Bold)
                    Text(if (state.isRecording) "#${active?.id} · $activeSampleCount samples · ${active?.distanceKm?.fmt() ?: "—"} km"
                        else if (live) "Starts after sustained engine RPM" else "Connect an adapter to record", color = Muted)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                    when {
                        state.manualRecordingRequested && state.isRecording -> TextButton(onClick = {
                            context.startService(
                                android.content.Intent(context, ObdForegroundService::class.java)
                                    .setAction(ObdForegroundService.ACTION_STOP_RECORDING)
                            )
                        }) { Text("Stop") }
                        state.manualRecordingRequested -> TextButton(onClick = {}, enabled = false) { Text("Starting…") }
                        state.isRecording -> TextButton(onClick = {}, enabled = false) { Text("Auto") }
                        else -> Button(
                            enabled = live && !state.scanInProgress,
                            onClick = {
                                context.startService(
                                    android.content.Intent(context, ObdForegroundService::class.java)
                                        .setAction(ObdForegroundService.ACTION_START_RECORDING)
                                )
                            }
                        ) { Text("Record") }
                    }
                    TextButton(onClick = { navController.navigate("recorder") }) { Text("Recorder & CSV") }
                    }
                }
            }
        }
        item {
            InstrumentCluster(state, ageNow) { selectedPid = it }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Freeze Frame Snapshot", color = palette.text, fontWeight = FontWeight.Bold)
                    Text("Capture live telemetry snapshot for diagnostic freeze frame analysis.", color = Muted, fontSize = 12.sp)
                    Button(
                        onClick = {
                            val intent = android.content.Intent(context, ObdForegroundService::class.java)
                                .setAction(ObdForegroundService.ACTION_TRIGGER_FREEZE_FRAME)
                            context.startService(intent)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Night),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Capture Freeze Frame Snapshot", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (pinned.isNotEmpty()) item {
            ClusterFavorites(pinned, live, true, { selectedName = it.reading.name; selectedPid = it.reading.pid }, ::toggle)
        }
        if (live) item {
            val supported = recordingPids.keys.count { it in state.supportedPids }
            Card(colors = CardDefaults.cardColors(containerColor = Surface)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    TextButton(onClick = { showCoverage = !showCoverage }) {
                        Text("Engine & fuel PIDs · $supported/${recordingPids.size} advertised  ${if (showCoverage) "−" else "+"}")
                    }
                    if (showCoverage && "015E" !in state.supportedPids) {
                        Text(when {
                            !state.petrolProfile -> "Fuel estimate needs a matching petrol or gasoline profile in Garage."
                            "0110" in state.supportedPids -> "Estimated from airflow and petrol assumptions. Closed loop required when reported."
                            !state.supportedPids.containsAll(listOf("010B","010F","010C")) -> "Insufficient ECU readings for a fuel estimate."
                            state.displacementLiters == null -> "Enter engine displacement in Garage, e.g. 2.4 L or 2354 cc, then reconnect."
                            else -> "Approximate fuel use from manifold pressure, intake temperature and RPM. Assumes 80% volumetric efficiency."
                        }, color = Muted, fontSize = 12.sp)
                    }
                    if (showCoverage) recordingPids.forEach { (pid, label) ->
                        val status = when {
                            fresh(pid) != null -> "Live"
                            reading(pid) != null -> "Stale"
                            pid in state.supportedPids -> "Waiting for data"
                            else -> "Not advertised"
                        }
                        Text("$pid $label · $status", color = if (status == "Live") Cyan else Muted,
                            fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    if (showCoverage) state.activeSessionId?.let { id ->
                        val evidence by remember(id) { database.telemetryDao().observeSessionEvidence(id) }
                            .collectAsState(emptyList())
                        val rows = evidence.filter { it.sessionId == id }
                        Text("Recording #$id · diagnostic snapshots", color = Cyan, fontSize = 13.sp)
                        for ((command, label) in listOf("07" to "Pending", "0A" to "Permanent")) {
                            val result = rows.find { it.command == command }
                            Text("$command $label · ${result?.summary ?: "Waiting"}", color = Muted, fontSize = 12.sp)
                        }
                        val discovery = rows.find { it.command == "0600" }
                        val results = rows.filter { it.command.startsWith("06") && it.command.takeLast(2).toInt(16) % 32 != 0 }
                        val detail = when {
                            discovery == null -> "Waiting"
                            !discovery.successful -> discovery.summary
                            else -> "${results.count { it.successful }} captured · ${results.count { !it.successful }} unavailable"
                        }
                        Text("06 Monitors · $detail", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp))
                    }
                }
            }
        }
        if (reading("012F") != null) item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiveValueCard(
                    "Fuel level",
                    fuelLevel?.let { "${it.fmt()}%" } ?: unavailableText(live, reading("012F")),
                    remainingLiters?.let { "${it.fmt()} L • estimate" } ?: if (capacity == null || capacity <= 0) "Tank capacity not configured" else "No fresh fuel level",
                    Modifier.weight(1f)
                ) { selectedPid = "012F" }
            }
        }
        if (reading("0104") != null || reading("0111") != null || estimatedRange != null) item {
            Card(colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (reading("0104") != null) SensorBar("Calculated engine load", load)
                    if (reading("0111") != null) SensorBar("Throttle position", throttle)
                    if (estimatedRange != null) Text(
                        "Range estimate · ${estimatedRange.fmt()} km • based on matched trip data",
                        color = Muted,
                        fontSize = 11.sp
                    )
                }
            }
        }
        if (savedHistory.isNotEmpty()) {
            item { Text("Recent recordings", color = palette.text, fontWeight = FontWeight.Bold) }
            items(savedHistory.take(2), key = { "recent-${it.id}" }) { trip ->
                Card(Modifier.fillMaxWidth().clickable { reportId = trip.id },
                    colors = CardDefaults.cardColors(containerColor = Surface)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("#${trip.id} · ${trip.status} · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(trip.startTimeUtc))}", color = palette.text)
                        Text("${trip.durationMillis / 60000} min  ·  ${trip.distanceKm?.fmt() ?: "—"} km   ›   Report & CSV", color = Cyan)
                    }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Supported sensors", color = palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { showAllSensors = !showAllSensors }) {
                Text(if (showAllSensors) "Hide all (${readings.size})" else "Show all (${readings.size})")
                }
            }
            if (showAllSensors) OutlinedTextField(value = sensorQuery, onValueChange = { sensorQuery = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Search sensor or PID") })
            if (showAllSensors) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                categories.forEach { category ->
                    TextButton(onClick = { selectedCategory = category }) {
                        Text(category, color = if (category == selectedCategory) Cyan else Muted)
                    }
                }
            }
        }
        if (showAllSensors) {
            if (visible.isEmpty() && waiting.isEmpty()) {
                item {
                    EmptyStateCard(
                        title = "No fresh supported sensors",
                        detail = if (live) "No valid fresh samples match this category. Unsupported and stale values are not filled with defaults."
                        else "Connect to a verified ECU to see live values."
                    )
                }
            }
            items(visible, key = { "sensor-${it.reading.pid}-${it.reading.name}" }) { timed ->
                TelemetryReadingCard(
                    sample = timed,
                    connected = live,
                    isFavorite = isFav(timed.reading.pid, timed.reading.name),
                    onSelect = { selectedName = timed.reading.name; selectedPid = timed.reading.pid },
                    onToggleFavorite = {
                        toggle(timed.reading.pid, timed.reading.name)
                    }
                )
            }
            items(waiting, key = { "waiting-$it" }) { pid ->
                Text("$pid · ${recordingPids[pid] ?: "ECU sensor"} · awaiting first reading",
                    color = Muted, fontSize = 13.sp)
            }
        }
        item {
            TextButton(onClick = { navController.navigate("recorder") }) {
                Text("Trips · Export CSV · Share report")
            }
        }
    }
    selectedPid?.let { pid ->
        val history = remember(state.readingHistory, pid, selectedName) {
            sensorHistory(state.readingHistory, pid, selectedName)
        }
        val chartSamples = remember(history) {
            history.mapIndexed { index, s ->
                TelemetrySampleEntity(id = index.toLong() + 1, sessionId = null, vehicleId = state.vehicleId,
                    timestampUtc = s.timestampUtc, elapsedRealtimeMillis = s.elapsedRealtimeMillis,
                    pid = s.reading.pid, name = s.reading.name, value = s.reading.value.toDouble(),
                    unit = s.reading.unit, rawResponse = s.rawResponse, quality = s.quality,
                    source = if (s.quality == "valid") "ecu" else "estimated_maf_petrol", ecuId = null)
            }
        }
        fun closeHistory() {
            if (selectedPid == null) return
            selectedName = null
            selectedPid = null
            if (initialPid != null) navController.popBackStack()
        }
        AlertDialog(onDismissRequest = ::closeHistory,
            title = { Text(selectedName ?: history.lastOrNull()?.reading?.name ?: "Sensor $pid") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(history.lastOrNull()?.let {
                        val value = if (it.reading.unit == "readiness") readinessText(it.reading.value)
                            else if (pid == "0103") SensorDecoder.fuelStatus(it.reading.value.toInt())
                            else if (it.reading.unit == "boolean") (if (it.reading.value == 0f) "Off" else "On")
                            else if (it.reading.unit == "count") "${it.reading.value.toInt()} count"
                            else "${formatReading(it.reading.value)} ${it.reading.unit}"
                        "$value • ${sampleAge(it)}"
                    } ?: "Waiting for valid samples", color = Cyan)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(30_000L to "30s", 60_000L to "60s", 300_000L to "5m", Long.MAX_VALUE to "Buffer")
                            .forEach { (range, label) -> TextButton(onClick = { chartRangeMillis = range }) { Text(label, color = if (range == chartRangeMillis) Cyan else Muted) } }
                    }
                    TelemetryTimeSeriesChart(
                        samples = chartSamples,
                        pid = pid,
                        rangeMillis = chartRangeMillis,
                        liveMode = true,
                        liveNowMillis = ageNow
                    )
                    Text("Live history · up to 120 samples per sensor", color = Muted, fontSize = 11.sp)
                }
            }, dismissButton = { TextButton(onClick = { toggle(pid, selectedName) }) { Text(if (isFav(pid, selectedName)) "★ Unpin" else "☆ Pin") } },
            confirmButton = { TextButton(onClick = ::closeHistory) { Text("Close") } })
    }
}

@Composable
private fun LiveValueCard(title: String, value: String, detail: String, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = Muted, fontSize = 12.sp)
            Text(value, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun SensorBar(label: String, value: Float?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Muted, fontSize = 12.sp)
            Text(value?.let { "${it.fmt()}%" } ?: "Unavailable", color = palette.text, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { value?.takeIf { it.isFinite() && it in 0f..100f }?.div(100f) ?: 0f },
            modifier = Modifier.fillMaxWidth(),
            color = Cyan,
            trackColor = palette.edge
        )
    }
}

@Composable
internal fun TelemetryReadingCard(
    sample: TimedSensorReading,
    connected: Boolean,
    isFavorite: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val ageMillis = (SystemClock.elapsedRealtime() - sample.elapsedRealtimeMillis).coerceAtLeast(0L)
    val fresh = connected && ageMillis <= FRESHNESS_WINDOW_MILLIS
    val status = when {
        fresh -> "Live • ${ageMillis / 1000}s old • ${sample.quality}"
        connected -> "Stale • ${ageMillis / 1000}s old"
        else -> "Historical • ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(sample.timestampUtc))}"
    }
    Card(colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(14.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).clickable(onClick = onSelect), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (sample.reading.unit == "readiness") "Monitor · " + sample.reading.name.substringAfterLast(" · ") else sample.reading.name, color = Muted, fontSize = 12.sp)
                Text(
                    (if (sample.reading.unit == "readiness") readinessText(sample.reading.value) else if (sample.reading.pid == "0103") SensorDecoder.fuelStatus(sample.reading.value.toInt()) else if (sample.reading.unit == "boolean") { if (sample.reading.value == 0f) "Off" else "On" } else "${formatReading(sample.reading.value)} ${sample.reading.unit}") + if (connected && !fresh) " • last" else "",
                    color = if (fresh && sample.reading.unit != "readiness") palette.positive else palette.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text("$status • ECU PID ${sample.reading.pid}", color = Muted, fontSize = 10.sp)
            }
            TextButton(onClick = onToggleFavorite) { Text(if (isFavorite) "★" else "☆", color = Cyan, fontSize = 20.sp) }
        }
    }
}


internal fun readinessText(value: Float) = if (value == 1f) "Test ran this drive" else "Test pending this drive"

private fun unavailableText(live: Boolean, sample: TimedSensorReading?): String = when {
    sample != null && live -> "Stale"
    live -> "Unsupported / unavailable"
    else -> "—"
}

private fun sensorCategory(pid: String): String = when (pid) {
    "010C", "010D", "0105", "0104", "0111", "010E", "014C", "015C" -> "Engine"
    "0103", "0106", "0107", "0108", "0109", "012F", "015E", "EST-FUEL", "0124", "0144" -> "Fuel"
    "010A", "010B", "010F", "0110", "012C", "012D", "012E", "0133" -> "Air"
    "0142" -> "Electrical"
    else -> "Other"
}

private fun sampleAge(sample: TimedSensorReading): String {
    val age = (SystemClock.elapsedRealtime() - sample.elapsedRealtimeMillis).coerceAtLeast(0L)
    return if (age <= FRESHNESS_WINDOW_MILLIS) "Live • ${age / 1000}s old" else "Stale • ${age / 1000}s old"
}

private fun formatReading(value: Float): String =
    if (value % 1f == 0f) value.toLong().toString() else String.format(Locale.getDefault(), "%.1f", value)

private fun Float.fmt(): String = String.format(Locale.getDefault(), "%.1f", this)
private fun Double.fmt(): String = String.format(Locale.getDefault(), "%.1f", this)
