package com.autodiagi.vehiclemonitor.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import com.autodiagi.vehiclemonitor.service.TimedSensorReading
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LiveTelemetryScreen() {
    val state by ObdForegroundService.state.collectAsState()
    val live = state.connectionState == ConnectionState.ECU_CONNECTED
    val readings = state.readings.values.sortedBy { it.reading.name }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0C1822)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Live Data", color = Color(0xFFF1F6FA), fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(
                if (live) state.message else "No live ECU data • ${state.message}",
                color = if (live) Color(0xFF42E3B3) else Color(0xFF90A6B6),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530)), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        if (state.isRecording) "Automatic engine-on recording active" else "Automatic recording is armed by a verified connection",
                        color = Color(0xFFF1F6FA),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "A session starts only after sustained non-zero ECU RPM, includes stationary idle, and ends only after confirmed zero RPM. Missing fuel data is left unavailable.",
                        color = Color(0xFF90A6B6),
                        fontSize = 12.sp
                    )
                }
            }
        }
        item {
            Text("Telemetry", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        if (readings.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "No valid telemetry samples",
                    detail = "Connect a verified adapter and ECU. Unsupported, missing, or malformed readings are not replaced with sample values."
                )
            }
        }
        items(readings, key = { it.reading.name }) { sample ->
            TelemetryReadingCard(sample = sample, live = live)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Fuel", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
                    Text(
                        "Fuel rate is shown only when supported and valid. MAF estimates require an explicitly petrol/gasoline vehicle profile; economy is calculated from integrated trip distance and fuel, not from a stationary snapshot.",
                        color = Color(0xFF90A6B6),
                        fontSize = 12.sp
                    )
                }
            }
        }
        item {
            Text(
                "Gemini is optional and not configured in this build. Local recording does not depend on network AI.",
                color = Color(0xFF90A6B6),
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun TelemetryReadingCard(sample: TimedSensorReading, live: Boolean) {
    val ageMillis = (SystemClock.elapsedRealtime() - sample.elapsedRealtimeMillis).coerceAtLeast(0L)
    val fresh = live && ageMillis <= FRESHNESS_WINDOW_MILLIS
    val status = when {
        fresh -> "Live • ${ageMillis / 1000}s old"
        live -> "Stale • ${ageMillis / 1000}s old"
        else -> "Historical • ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(sample.timestampUtc))}"
    }
    val value = if (live && !fresh) "Unavailable" else formatValue(sample.reading.value)
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF142530)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(sample.reading.name, color = Color(0xFF90A6B6), fontSize = 13.sp)
            Text(
                "$value ${sample.reading.unit}".trim(),
                color = if (fresh) Color(0xFF42E3B3) else Color(0xFFF1F6FA),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text("$status • PID ${sample.reading.pid}", color = Color(0xFF90A6B6), fontSize = 11.sp)
        }
    }
}

private fun formatValue(value: Float): String {
    if (value % 1f == 0f) return value.toLong().toString()
    return String.format(Locale.getDefault(), "%.1f", value)
}

private const val FRESHNESS_WINDOW_MILLIS = 10_000L
