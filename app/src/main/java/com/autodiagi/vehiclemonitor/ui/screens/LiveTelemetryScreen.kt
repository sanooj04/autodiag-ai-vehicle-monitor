package com.autodiagi.vehiclemonitor.ui.screens

import com.autodiagi.vehiclemonitor.ui.*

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
import com.autodiagi.vehiclemonitor.analysis.FuelDisplay
import com.autodiagi.vehiclemonitor.analysis.FuelDisplayCalculator
import com.autodiagi.vehiclemonitor.analysis.FuelEstimator
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.obd.SensorReading
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import com.autodiagi.vehiclemonitor.service.TimedSensorReading
import kotlinx.coroutines.flow.flowOf
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private const val FRESHNESS_WINDOW_MILLIS = 10_000L
private val Background = Night
private val Surface = Panel
private val Muted = MutedText
private val Cyan = Electric

@Composable
fun LiveTelemetryScreen(navController: NavController, initialPid: String? = null) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profile by database.vehicleDao().getVehicleProfile().collectAsState(null)
    val sessions by database.recordingSessionDao().getAllSessions().collectAsState(emptyList())
    val state by ObdForegroundService.state.collectAsState()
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

    val rpm = fresh("010C")
    val speed = fresh("010D")
    val coolant = fresh("0105")
    val moduleVoltage = fresh("0142")
    val directFuelRate = fresh("015E")
    val estimatedFuelRate = readings.firstOrNull {
        it.reading.name.contains("Estimated Fuel Rate") &&
            live && (ageNow - it.elapsedRealtimeMillis).coerceAtLeast(0L) <= FRESHNESS_WINDOW_MILLIS
    }
    val fuelRate = directFuelRate ?: estimatedFuelRate
    val fuelDisplay = remember(speed?.reading?.value, fuelRate?.reading?.value, estimatedFuelRate) {
        FuelDisplayCalculator.calculate(
            speedKmh = speed?.reading?.value?.toDouble(),
            fuelRateLph = fuelRate?.reading?.value?.toDouble(),
            estimated = directFuelRate == null && estimatedFuelRate != null
        )
    }
    val fuelLevel = fresh("012F")?.reading?.value?.toDouble()
    val capacity = profile?.fuelTankCapacityLiters?.toDouble()
    val remainingLiters = FuelEstimator.remainingLiters(fuelLevel, capacity)
    val completed = sessions.filter { it.vehicleId == profile?.id && it.status == "completed" }
    val matchedFuelSessions = completed.filter {
        it.distanceKm != null && it.fuelConsumedLiters != null && it.fuelConsumedLiters > 0.0
    }
    val totalDistance = matchedFuelSessions.sumOf { it.distanceKm ?: 0.0 }
    val totalFuel = matchedFuelSessions.sumOf { it.fuelConsumedLiters ?: 0.0 }
    val historicalEconomy = if (totalDistance > 0 && totalFuel > 0) totalDistance / totalFuel else null
    val estimatedRange = FuelEstimator.estimatedRangeKm(remainingLiters, historicalEconomy)
    val sampleCountFlow = remember(database, state.activeSessionId) {
        state.activeSessionId?.let { database.telemetryDao().observeSessionSampleCount(it) } ?: flowOf(0L)
    }
    val activeSampleCount by sampleCountFlow.collectAsState(0L)
    var sensorQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var showAllSensors by remember { mutableStateOf(true) }
    var selectedPid by remember(initialPid) { mutableStateOf(initialPid) }
    var favorites by remember { mutableStateOf(setOf("010C", "010D", "0105", "0142")) }
    var chartRangeMillis by remember { mutableStateOf(60_000L) }

    val categories = listOf("All", "Favourites", "Engine", "Fuel", "Air", "Electrical", "Other")
    val visible = readings.filter { timed ->
        (timed.reading.name.contains(sensorQuery, true) || timed.reading.pid.contains(sensorQuery, true)) && when (selectedCategory) {
            "Favourites" -> timed.reading.pid in favorites
            else -> sensorCategory(timed.reading.pid) == selectedCategory || selectedCategory == "All"
        }
    }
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
                    Text("Live Data", color = Color(0xFFF1F6FA), fontSize = 23.sp, fontWeight = FontWeight.Bold)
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
                    color = if (live && freshReadings.isNotEmpty()) Color(0xFF35D9B1) else Muted,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(16.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (state.isRecording && state.manualRecordingRequested) "Recording manual session"
                            else if (state.isRecording) "Recording verified engine-on session"
                            else "Automatic recording armed while connected",
                            color = Color(0xFFF1F6FA),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (state.isRecording) "${activeSampleCount} persisted samples • session ${state.activeSessionId}"
                            else if (state.manualRecordingRequested) "Manual session is starting…"
                            else "Auto starts after sustained fresh RPM; engine-off ends it. Idle is included.",
                            color = Muted,
                            fontSize = 11.sp
                        )
                    }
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
                    TextButton(onClick = { navController.navigate("trips") }) { Text("History") }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiveGaugeCard("Engine RPM", rpm, "RPM", 0xFF04BCE5.toInt(), Modifier.weight(1f)) {
                    selectedPid = "010C"
                }
                LiveGaugeCard("Vehicle speed", speed, "km/h", 0xFF35D9B1.toInt(), Modifier.weight(1f)) {
                    selectedPid = "010D"
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiveValueCard("Instant fuel economy", fuelDisplayText(fuelDisplay), "015E / MAF provenance", Modifier.weight(1f)) {
                    selectedPid = fuelRate?.reading?.pid ?: "015E"
                }
                LiveValueCard(
                    "Coolant temperature",
                    coolant?.let { "${it.reading.value.toInt()} °C" } ?: unavailableText(live, reading("0105")),
                    "ECU PID 0105",
                    Modifier.weight(1f)
                ) { selectedPid = "0105" }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiveValueCard(
                    "Fuel level",
                    fuelLevel?.let { "${it.fmt()}%" } ?: unavailableText(live, reading("012F")),
                    remainingLiters?.let { "${it.fmt()} L • estimate" } ?: if (capacity == null || capacity <= 0) "Tank capacity not configured" else "No fresh fuel level",
                    Modifier.weight(1f)
                ) { selectedPid = "012F" }
                LiveValueCard(
                    "Module voltage",
                    moduleVoltage?.let { "${it.reading.value.fmt()} V" } ?: unavailableText(live, reading("0142")),
                    "ECU PID 0142 • not a battery health diagnosis",
                    Modifier.weight(1f)
                ) { selectedPid = "0142" }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SensorBar("Calculated engine load", load)
                    SensorBar("Throttle position", throttle)
                    Text(
                        "Range estimate: ${estimatedRange?.let { "${it.fmt()} km • based on recorded economy" } ?: "Unavailable; requires measured fuel level, entered tank capacity and recorded economy"}",
                        color = Muted,
                        fontSize = 11.sp
                    )
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Supported sensors", color = Color(0xFFF1F6FA), fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
            if (visible.isEmpty()) {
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
                    isFavorite = timed.reading.pid in favorites,
                    onSelect = { selectedPid = timed.reading.pid },
                    onToggleFavorite = {
                        favorites = if (timed.reading.pid in favorites) favorites - timed.reading.pid
                        else favorites + timed.reading.pid
                    }
                )
            }
        }
        item {
            TextButton(onClick = { navController.navigate("trips") }) {
                Text("Open saved sessions, reports and CSV export")
            }
        }
    }
    selectedPid?.let { pid ->
        val history = state.readingHistory.values.filter { it.firstOrNull()?.reading?.pid == pid }.firstOrNull().orEmpty()
        val chartSamples = remember(history) {
            history.mapIndexed { index, s ->
                TelemetrySampleEntity(id = index.toLong() + 1, sessionId = null, vehicleId = state.vehicleId,
                    timestampUtc = s.timestampUtc, elapsedRealtimeMillis = s.elapsedRealtimeMillis,
                    pid = s.reading.pid, name = s.reading.name, value = s.reading.value.toDouble(),
                    unit = s.reading.unit, rawResponse = s.rawResponse, quality = s.quality,
                    source = if (s.quality == "valid") "ecu" else "estimated_maf_petrol", ecuId = null)
            }
        }
        AlertDialog(onDismissRequest = { selectedPid = null },
            title = { Text(history.lastOrNull()?.reading?.name ?: "Sensor $pid") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(history.lastOrNull()?.let { "${formatReading(it.reading.value)} ${it.reading.unit} • ${sampleAge(it)}" } ?: "Waiting for valid samples", color = Cyan)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(30_000L to "30s", 60_000L to "60s", 300_000L to "5m", Long.MAX_VALUE to "Buffer")
                            .forEach { (range, label) -> TextButton(onClick = { chartRangeMillis = range }) { Text(label, color = if (range == chartRangeMillis) Cyan else Muted) } }
                    }
                    TelemetryTimeSeriesChart(chartSamples, pid, chartRangeMillis)
                    Text("Live history · up to 120 samples per sensor", color = Muted, fontSize = 11.sp)
                }
            }, confirmButton = { TextButton(onClick = { selectedPid = null }) { Text("Close") } })
    }
}

@Composable
private fun LiveGaugeCard(
    title: String,
    sample: TimedSensorReading?,
    unit: String,
    tint: Int,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Surface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, color = Muted, fontSize = 12.sp)
            Canvas(Modifier.size(104.dp)) {
                drawArc(Color(0xFF2C3A49), -215f, 250f, false, style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round))
                val valueColor = Color(tint)
                if (sample != null) {
                    val scale = if (unit == "RPM") 8000f else 240f
                    val sweep = (sample.reading.value / scale).coerceIn(0f, 1f) * 250f
                    if (sweep > 0f) drawArc(valueColor, -215f, sweep, false, style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            Text(
                sample?.let { formatReading(it.reading.value) } ?: "—",
                color = Color(0xFFF1F6FA),
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )
            Text(unit, color = if (sample == null) Muted else Color(tint), fontSize = 12.sp)
            Text(sample?.let { sampleAge(it) } ?: "Unavailable", color = Muted, fontSize = 10.sp)
        }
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
            Text(value, color = Color(0xFFF1F6FA), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun SensorBar(label: String, value: Float?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Muted, fontSize = 12.sp)
            Text(value?.let { "${it.fmt()}%" } ?: "Unavailable", color = Color(0xFFF1F6FA), fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { value?.takeIf { it.isFinite() && it in 0f..100f }?.div(100f) ?: 0f },
            modifier = Modifier.fillMaxWidth(),
            color = Cyan,
            trackColor = Color(0xFF2C3A49)
        )
    }
}

@Composable
private fun TelemetryReadingCard(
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
                Text(sample.reading.name, color = Muted, fontSize = 12.sp)
                Text(
                    (if (sample.reading.unit == "boolean") { if (sample.reading.value == 0f) "Off" else "On" } else "${formatReading(sample.reading.value)} ${sample.reading.unit}") + if (connected && !fresh) " • last" else "",
                    color = if (fresh) Color(0xFF35D9B1) else Color(0xFFF1F6FA),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text("$status • ECU PID ${sample.reading.pid}", color = Muted, fontSize = 10.sp)
            }
            TextButton(onClick = onToggleFavorite) { Text(if (isFavorite) "★" else "☆", color = Cyan, fontSize = 20.sp) }
        }
    }
}

private fun fuelDisplayText(display: FuelDisplay): String = when (display) {
    is FuelDisplay.ConsumptionRate -> "${display.litersPerHour.fmt()} L/h${if (display.estimated) " • estimate" else ""}"
    is FuelDisplay.Economy -> "${display.kilometersPerLiter.fmt()} km/L${if (display.estimated) " • estimate" else ""}"
    FuelDisplay.FuelCut -> "Fuel cut"
    FuelDisplay.Unavailable -> "Unavailable"
}

private fun unavailableText(live: Boolean, sample: TimedSensorReading?): String = when {
    sample != null && live -> "Stale"
    live -> "Unsupported / unavailable"
    else -> "—"
}

private fun sensorCategory(pid: String): String = when (pid) {
    "010C", "010D", "0105", "0104", "0111" -> "Engine"
    "0103", "0106", "0107", "0108", "0109", "012F", "015E" -> "Fuel"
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
