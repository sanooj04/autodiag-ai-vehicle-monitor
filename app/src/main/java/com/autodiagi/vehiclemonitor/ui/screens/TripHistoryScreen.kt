package com.autodiagi.vehiclemonitor.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.window.Dialog
import com.autodiagi.vehiclemonitor.analysis.TelemetryPidSummary
import com.autodiagi.vehiclemonitor.analysis.TelemetrySummaryCalculator
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.data.RecordingSessionEntity
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TripHistoryScreen() {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val sessions by database.recordingSessionDao().getAllSessions().collectAsState(emptyList())
    val profiles by database.vehicleDao().getAllVehicleProfiles().collectAsState(emptyList())
    var selectedSession by remember { mutableStateOf<RecordingSessionEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0C1822)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Recorded Sessions", color = Color(0xFFF1F6FA), fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(
                "Only ECU-backed sessions are listed. Stationary engine-on sessions can have 0 km; unknown fuel or distance remains unavailable.",
                color = Color(0xFF90A6B6),
                modifier = Modifier.padding(top = 5.dp)
            )
        }
        if (sessions.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "No recorded sessions",
                    detail = "A session is saved after sustained, verified engine RPM. No sample trips are included."
                )
            }
        }
        items(sessions, key = { it.id }) { session ->
            SessionCard(
                session = session,
                vehicleName = profiles.firstOrNull { it.id == session.vehicleId }
                    ?.let { "${it.make} ${it.model}".trim() } ?: "Vehicle not identified",
                onClick = { selectedSession = session }
            )
        }
    }

    selectedSession?.let { session ->
        SessionDetailDialog(
            session = session,
            onDismiss = { selectedSession = null }
        )
    }
}

@Composable
private fun SessionCard(session: RecordingSessionEntity, vehicleName: String, onClick: () -> Unit) {
    val distance = session.distanceKm?.let { String.format(Locale.getDefault(), "%.2f km", it) } ?: "Unavailable"
    val fuel = session.fuelConsumedLiters?.let { String.format(Locale.getDefault(), "%.2f L", it) } ?: "Unavailable"
    val economy = if (session.distanceKm != null && session.fuelConsumedLiters != null && session.fuelConsumedLiters > 0.0) {
        String.format(Locale.getDefault(), "%.1f km/L", session.distanceKm / session.fuelConsumedLiters)
    } else {
        "Unavailable"
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF142530)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(session.startTimeUtc)), color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
            Text(vehicleName, color = Color(0xFF90A6B6), fontSize = 12.sp)
            Text("${session.status.replaceFirstChar { it.uppercase() }} • ${session.durationMillis / 60_000} min", color = Color(0xFF90A6B6))
            Text("Distance: $distance • Fuel: $fuel • Economy: $economy", color = Color(0xFF90A6B6), fontSize = 12.sp)
            Text("Tap to inspect actual samples", color = Color(0xFF42E3B3), fontSize = 12.sp)
        }
    }
}

@Composable
private fun SessionDetailDialog(session: RecordingSessionEntity, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val samples by database.telemetryDao().getSamplesForSession(session.id).collectAsState(emptyList())
    val summaries = remember(samples) { TelemetrySummaryCalculator.summarize(samples) }
    val scope = rememberCoroutineScope()
    var exportMessage by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val records = withContext(Dispatchers.IO) {
                        database.telemetryDao().getSamplesForSession(session.id).first()
                    }
                    withContext(Dispatchers.IO) { writeCsv(context, uri, records) }
                    exportMessage = "CSV saved with ${records.size} recorded samples"
                } catch (exception: Exception) {
                    exportMessage = exception.message ?: "CSV export failed"
                }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth().heightIn(max = 650.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0C1822)),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Session report", color = Color(0xFFF1F6FA), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${session.status} • ${DateFormat.getDateTimeInstance().format(Date(session.startTimeUtc))}",
                    color = Color(0xFF90A6B6)
                )
                Text(
                    "Elapsed ${session.durationMillis / 1000}s • Distance ${session.distanceKm?.let { "%.2f km".format(Locale.getDefault(), it) } ?: "unavailable"} • Fuel ${session.fuelConsumedLiters?.let { "%.2f L".format(Locale.getDefault(), it) } ?: "unavailable"}",
                    color = Color(0xFF90A6B6),
                    fontSize = 12.sp
                )
                Text(
                    "Samples: ${samples.size} • Distance coverage: ${session.distanceCoverageSeconds.toInt()}s • Fuel coverage: ${session.fuelCoverageSeconds.toInt()}s",
                    color = Color(0xFF90A6B6),
                    fontSize = 12.sp
                )
                if (summaries.isEmpty()) {
                    Text("No valid samples were recorded; this session has no successful telemetry report.", color = Color(0xFFE6B459))
                } else {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(summaries, key = { it.pid + it.name }) { summary ->
                            PidSummaryCard(summary)
                        }
                    }
                }
                exportMessage?.let { Text(it, color = Color(0xFF90A6B6), fontSize = 12.sp) }
                Button(onClick = { exportLauncher.launch("autodiag-session-${session.id}.csv") }) {
                    Text("Export actual samples as CSV")
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    }
}

@Composable
private fun PidSummaryCard(summary: TelemetryPidSummary) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530))) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("${summary.name} • PID ${summary.pid}", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(
                "n=${summary.sampleCount} • min ${summary.minimum.fmt()} • max ${summary.maximum.fmt()} • median ${summary.median.fmt()} ${summary.unit}",
                color = Color(0xFF90A6B6),
                fontSize = 11.sp
            )
            Text(
                "Mean ${summary.mean.fmt()} • SD ${summary.standardDeviation.fmt()} • rate ${summary.measuredRateHz?.fmt() ?: "unmeasurable"} Hz • span ${summary.coveredSeconds.fmt()}s",
                color = Color(0xFF90A6B6),
                fontSize = 11.sp
            )
        }
    }
}

private suspend fun writeCsv(context: Context, uri: android.net.Uri, samples: List<TelemetrySampleEntity>) {
    val output = context.contentResolver.openOutputStream(uri)
        ?: throw IOException("Could not open selected export destination")
    output.bufferedWriter().use { writer ->
        writer.appendLine("timestamp_utc,elapsed_realtime_ms,pid,name,value,unit,quality,source,ecu_id,raw_response")
        samples.forEach { sample ->
            val fields = listOf(
                sample.timestampUtc.toString(),
                sample.elapsedRealtimeMillis.toString(),
                sample.pid,
                sample.name,
                sample.value.toString(),
                sample.unit,
                sample.quality,
                sample.source,
                sample.ecuId.orEmpty(),
                sample.rawResponse
            )
            writer.appendLine(fields.joinToString(",") { csvField(it) })
        }
    }
}

private fun csvField(value: String): String = "\"${value.replace("\"", "\"\"")}\""

private fun Double.fmt(): String = String.format(Locale.getDefault(), "%.2f", this)
