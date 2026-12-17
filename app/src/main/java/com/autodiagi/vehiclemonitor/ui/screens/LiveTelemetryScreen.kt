package com.autodiagi.vehiclemonitor.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import com.autodiagi.vehiclemonitor.service.TimedSensorReading
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import kotlinx.coroutines.delay
import java.util.Locale

private val bg = Color(0xFF080D16)
private val panel = Color(0xFF151F2E)
private val cyan = Color(0xFF00C8FF)
private val teal = Color(0xFF22C997)
private val muted = Color(0xFF9AA8BA)
private val warning = Color(0xFFFFB547)
private val ink = Color(0xFFF5F7FA)

@Composable
fun LiveTelemetryScreen() {
    val state by ObdForegroundService.state.collectAsState()
    val live = state.connectionState == ConnectionState.ECU_CONNECTED
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(1000) } }
    var expanded by rememberSaveable { mutableStateOf(true) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var favorites by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var favoriteOnly by rememberSaveable { mutableStateOf(false) }
    val readings = state.readings.values.sortedBy { it.reading.name }
    fun sensor(pid: String) = readings.firstOrNull { it.reading.pid == pid && it.quality == "valid" }
    val rpm = sensor("010C")
    val speed = sensor("010D")
    val fuel = sensor("015E")?.takeIf { isFresh(it, live, now) }
        ?: readings.firstOrNull { it.quality == "estimated_assumption" && isFresh(it, live, now) }
    val movingSpeed = speed?.takeIf { isFresh(it, live, now) }?.reading?.value
    val rate = fuel?.reading?.value
    val economy = if (movingSpeed != null && movingSpeed > 0 && rate != null && rate > 0) movingSpeed / rate else null
    val filtered = readings.filter { (it.reading.name.contains(query, true) || it.reading.pid.contains(query, true)) && (!favoriteOnly || it.reading.name in favorites) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Live Data", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = ink)
                Text(if (live) "ECU connected" else "Not live", color = if (live) teal else muted)
            }
            Text(state.message, color = muted, fontSize = 12.sp)
            Text(if (state.isRecording) "● Recording" else "Automatic recording armed on verified connection", color = if (state.isRecording) warning else muted, fontSize = 12.sp)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GaugeTile("Engine RPM", rpm, 8000f, cyan, live, now, Modifier.weight(1f)) { selected = rpm?.reading?.name }
                GaugeTile("Vehicle speed", speed, 240f, teal, live, now, Modifier.weight(1f)) { selected = speed?.reading?.name }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val fuelText = when {
                    movingSpeed == 0f && rate != null -> formatValue(rate) + " L/h"
                    economy != null -> formatValue(economy) + " km/L"
                    else -> "—"
                }
                MetricTile("Fuel economy", fuelText, if (fuel?.quality == "estimated_assumption") "MAF estimate" else if (fuel != null) "ECU fuel rate" else "No fresh fuel rate", Modifier.weight(1f), cyan) { selected = fuel?.reading?.name }
                SensorTile("Coolant", sensor("0105"), live, now, Modifier.weight(1f), teal) { selected = sensor("0105")?.reading?.name }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SensorTile("Remaining fuel", sensor("012F"), live, now, Modifier.weight(1f), cyan) { selected = sensor("012F")?.reading?.name }
                SensorTile("Module voltage", sensor("0142"), live, now, Modifier.weight(1f), teal) { selected = sensor("0142")?.reading?.name }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf("0104" to "Engine load", "0111" to "Throttle position").forEach { (pid, label) ->
                        val s = sensor(pid)
                        Column(Modifier.fillMaxWidth().clickable(enabled = s != null) { selected = s?.reading?.name }) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label, color = muted)
                                Text(display(s, live, now), color = ink, fontWeight = FontWeight.Bold)
                            }
                            if (s != null && isFresh(s, live, now)) {
                                LinearProgressIndicator(progress = (s.reading.value / 100f).coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(7.dp), color = cyan, trackColor = bg)
                            }
                        }
                    }
                }
            }
        }
        item {
            Button(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = bg)) {
                Text((if (expanded) "Hide" else "Show") + " all sensors (" + state.supportedPidCount + " PIDs)")
            }
        }
        if (expanded) {
            item {
                OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Search sensors or PID") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !favoriteOnly, onClick = { favoriteOnly = false }, label = { Text("All") })
                    FilterChip(selected = favoriteOnly, onClick = { favoriteOnly = true }, label = { Text("Favourites") })
                }
                if (filtered.isEmpty()) Text(if (readings.isEmpty()) "No valid ECU samples yet" else "No matching sensors", color = muted)
            }
            items(filtered, key = { it.reading.name }) { sample ->
                Card(modifier = Modifier.fillMaxWidth().clickable { selected = sample.reading.name }, colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(sample.reading.name, color = muted, fontSize = 13.sp)
                            Text(display(sample, live, now), color = if (isFresh(sample, live, now)) teal else ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text(status(sample, live, now) + " · PID " + sample.reading.pid, color = muted, fontSize = 11.sp)
                        }
                        TextButton(onClick = { favorites = ArrayList(if (sample.reading.name in favorites) favorites.filterNot { it == sample.reading.name } else favorites + sample.reading.name) }) {
                            Text(if (sample.reading.name in favorites) "★" else "☆", color = cyan, fontSize = 22.sp)
                        }
                    }
                }
            }
        }
    }
    val detail = selected
    if (detail != null) {
        val sample = state.readings[detail]
        val history = state.readingHistory[detail].orEmpty()
        var seconds by remember(detail) { mutableIntStateOf(60) }
        val points = history.filter { it.elapsedRealtimeMillis >= (history.lastOrNull()?.elapsedRealtimeMillis ?: 0L) - seconds * 1000L }
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(detail) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(display(sample, live, now), fontSize = 28.sp, color = cyan, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(30, 60, 300).forEach { window ->
                        FilterChip(selected = seconds == window, onClick = { seconds = window }, label = { Text(if (window == 300) "5m" else "${window}s") })
                    }
                }
                if (points.size >= 2) {
                    Trend(points, Modifier.fillMaxWidth().height(160.dp))
                    val values = points.map { it.reading.value }
                    Text("Min ${formatValue(values.minOrNull()!!)} · Avg ${formatValue(values.average().toFloat())} · Max ${formatValue(values.maxOrNull()!!)}", fontSize = 12.sp)
                } else Text("Waiting for more valid samples", color = muted)
                Text("${points.size} samples · bounded in-memory history", fontSize = 12.sp, color = muted)
            }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } })
    }
}

private fun isFresh(s: TimedSensorReading, live: Boolean, now: Long): Boolean =
    live && (now - s.elapsedRealtimeMillis).coerceAtLeast(0L) <= 10_000L

private fun status(s: TimedSensorReading?, live: Boolean, now: Long): String {
    if (s == null) return "No valid reading"
    val age = (now - s.elapsedRealtimeMillis).coerceAtLeast(0L) / 1000
    val source = if (s.quality == "estimated_assumption") "Estimate" else "ECU"
    return when { !live -> "Historical · $source"; isFresh(s, live, now) -> "$source · ${age}s old"; else -> "Stale · ${age}s old" }
}

private fun display(s: TimedSensorReading?, live: Boolean, now: Long): String {
    if (s == null) return "—"
    val value = when (s.reading.unit) {
        "boolean" -> if (s.reading.value == 0f) "Off" else "On"
        else -> formatValue(s.reading.value) + " " + s.reading.unit
    }
    return if (isFresh(s, live, now)) value else "$value · last"
}

@Composable
private fun GaugeTile(title: String, s: TimedSensorReading?, scale: Float, color: Color, live: Boolean, now: Long, modifier: Modifier, onClick: () -> Unit) {
    Card(modifier = modifier.clickable(enabled = s != null, onClick = onClick), colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = muted, fontSize = 13.sp)
            Canvas(Modifier.fillMaxWidth().height(78.dp).padding(6.dp)) {
                val diameter = minOf(size.width, size.height * 2f)
                val left = (size.width - diameter) / 2f
                val topLeft = Offset(left, 4f)
                val arcSize = Size(diameter, diameter)
                drawArc(bg, 180f, 180f, false, topLeft, arcSize, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
                if (s != null && isFresh(s, live, now)) {
                    val sweep = (s.reading.value / scale).coerceIn(0f, 1f) * 180f
                    if (sweep > 0f) drawArc(color, 180f, sweep, false, topLeft, arcSize, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            Text(display(s, live, now), color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(status(s, live, now), color = muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SensorTile(title: String, s: TimedSensorReading?, live: Boolean, now: Long, modifier: Modifier, color: Color, onClick: () -> Unit) =
    MetricTile(title, display(s, live, now), status(s, live, now), modifier, color, onClick)

@Composable
private fun MetricTile(title: String, value: String, detail: String, modifier: Modifier, color: Color, onClick: () -> Unit) {
    Card(modifier = modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = muted, fontSize = 13.sp)
            Text(value, color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = color, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Trend(points: List<TimedSensorReading>, modifier: Modifier) {
    Canvas(modifier) {
        val lo = points.minOf { it.reading.value }
        val hi = points.maxOf { it.reading.value }
        val span = (hi - lo).coerceAtLeast(0.001f)
        val start = points.first().elapsedRealtimeMillis
        val duration = (points.last().elapsedRealtimeMillis - start).coerceAtLeast(1L)
        fun point(s: TimedSensorReading) = Offset(
            8f + (size.width - 16f) * ((s.elapsedRealtimeMillis - start).toFloat() / duration.toFloat()),
            if (hi == lo) size.height / 2 else 8f + (size.height - 16f) * (1f - (s.reading.value - lo) / span)
        )
        repeat(4) { i -> val y = size.height * i / 3f; drawLine(muted.copy(alpha = 0.18f), Offset(0f, y), Offset(size.width, y)) }
        points.zipWithNext().forEach { (a, b) ->
            if (b.elapsedRealtimeMillis - a.elapsedRealtimeMillis <= 15_000L) drawLine(cyan, point(a), point(b), 2.dp.toPx(), StrokeCap.Round)
        }
        points.forEach { drawCircle(cyan, 2.dp.toPx(), point(it)) }
    }
}

private fun formatValue(value: Float): String =
    if (value % 1f == 0f) value.toLong().toString() else String.format(Locale.getDefault(), "%.1f", value)
