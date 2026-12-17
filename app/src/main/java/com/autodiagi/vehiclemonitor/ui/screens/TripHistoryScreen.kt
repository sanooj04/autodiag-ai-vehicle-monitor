package com.autodiagi.vehiclemonitor.ui.screens

import com.autodiagi.vehiclemonitor.ui.*

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import com.autodiagi.vehiclemonitor.analysis.TelemetryPidSummary
import com.autodiagi.vehiclemonitor.analysis.TelemetrySummaryCalculator
import com.autodiagi.vehiclemonitor.analysis.SessionPerformanceCalculator
import com.autodiagi.vehiclemonitor.analysis.SessionPerformance
import com.autodiagi.vehiclemonitor.analysis.CsvAnalysisReport
import com.autodiagi.vehiclemonitor.analysis.CsvSessionAnalyzer
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.data.RecordingSessionEntity
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

private data class SessionDetailMetrics(
    val sourceSampleCount: Int,
    val summaries: List<TelemetryPidSummary>,
    val performance: SessionPerformance
)

private data class TelemetryChartData(
    val allSamples: List<TelemetrySampleEntity>,
    val drawSamples: List<TelemetrySampleEntity>,
    val minimum: Double?,
    val mean: Double?,
    val maximum: Double?
)

@Composable
fun TripHistoryScreen() {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val sessions by database.recordingSessionDao().getAllSessions().collectAsState(emptyList())
    val profiles by database.vehicleDao().getAllVehicleProfiles().collectAsState(emptyList())
    var selectedSession by remember { mutableStateOf<RecordingSessionEntity?>(null) }
    var sessionPerformance by remember { mutableStateOf<Map<Long, SessionPerformance>>(emptyMap()) }
    LaunchedEffect(sessions) {
        val completed = sessions.filter { it.status == "completed" }.take(10)
        sessionPerformance = withContext(Dispatchers.IO) {
            completed.associate { session ->
                session.id to SessionPerformanceCalculator.calculate(
                    database.telemetryDao().getSamplesForSessionLimited(session.id, 10_000)
                )
            }
        }
    }
    val bestZeroToSixty = sessionPerformance.values.mapNotNull { it.zeroTo60Seconds }.minOrNull()
    val peakRecordedRpm = sessionPerformance.values.mapNotNull { it.peakRpm }.maxOrNull()
    val peakRecordedLoad = sessionPerformance.values.mapNotNull { it.peakLoadPercent }.maxOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Night).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Recorded Sessions", color = Color(0xFFF1F6FA), fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(
                "Only ECU-backed sessions are listed. Stationary engine-on sessions can have 0 km; unknown fuel or distance remains unavailable.",
                color = MutedText,
                modifier = Modifier.padding(top = 5.dp)
            )
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Measured performance • last ${sessionPerformance.size} completed sessions", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
                    Text(
                        "0–60 km/h ${bestZeroToSixty?.let { "%.2f s (best measured)".format(Locale.getDefault(), it) } ?: "Unavailable"}",
                        color = MutedText
                    )
                    Text(
                        "Peak recorded RPM ${peakRecordedRpm?.toInt()?.toString() ?: "Unavailable"} • Peak load ${peakRecordedLoad?.let { "%.1f%%".format(Locale.getDefault(), it) } ?: "Unavailable"}",
                        color = MutedText,
                        fontSize = 12.sp
                    )
                    Text("Only completed sessions with contiguous valid speed samples qualify; no benchmark values are seeded.", color = MutedText, fontSize = 11.sp)
                }
            }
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
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(session.startTimeUtc)), color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
            Text(vehicleName, color = MutedText, fontSize = 12.sp)
            Text("${session.status.replaceFirstChar { it.uppercase() }} • ${session.durationMillis / 60_000} min", color = MutedText)
            Text("Distance: $distance • Fuel: $fuel • Economy: $economy", color = MutedText, fontSize = 12.sp)
            Text("Tap to inspect actual samples", color = Electric, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SessionDetailDialog(session: RecordingSessionEntity, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val samples by database.telemetryDao().getSamplesForSession(session.id).collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var csvReport by remember { mutableStateOf<CsvAnalysisReport?>(null) }
    var csvImportMessage by remember { mutableStateOf<String?>(null) }
    var selectedChartPid by remember { mutableStateOf("010C") }
    var selectedRangeMillis by remember { mutableStateOf(60_000L) }
    var sessionMetrics by remember(session.id) { mutableStateOf<SessionDetailMetrics?>(null) }
    LaunchedEffect(samples) {
        sessionMetrics = withContext(Dispatchers.Default) {
            SessionDetailMetrics(
                sourceSampleCount = samples.size,
                summaries = TelemetrySummaryCalculator.summarize(samples),
                performance = SessionPerformanceCalculator.calculate(samples)
            )
        }
    }
    val metricsReady = sessionMetrics?.sourceSampleCount == samples.size
    val summaries = if (metricsReady) sessionMetrics?.summaries.orEmpty() else emptyList()
    val performance = sessionMetrics?.performance.takeIf { metricsReady }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val content = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(16 * 1024)
                            var total = 0
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= 10 * 1024 * 1024) { "CSV exceeds the 10 MiB analysis limit" }
                                output.write(buffer, 0, count)
                            }
                            output.toString(Charsets.UTF_8.name())
                        } ?: throw IOException("Could not open the selected CSV")
                    }
                    csvReport = withContext(Dispatchers.Default) { CsvSessionAnalyzer.analyze(content) }
                    csvImportMessage = "CSV validated and analyzed locally on this device."
                } catch (exception: Exception) {
                    csvReport = null
                    csvImportMessage = exception.message ?: "CSV analysis failed"
                }
            }
        }
    }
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
            colors = CardDefaults.cardColors(containerColor = Night),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Session report", color = Color(0xFFF1F6FA), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${session.status} • ${DateFormat.getDateTimeInstance().format(Date(session.startTimeUtc))}",
                    color = MutedText
                )
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Measured session benchmarks", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            "0–60 ${performance?.zeroTo60Seconds?.let { "%.2f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                "0–100 ${performance?.zeroTo100Seconds?.let { "%.2f s".format(Locale.getDefault(), it) } ?: "unavailable"}",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                        Text(
                            "40–80 ${performance?.fortyToEightySeconds?.let { "%.2f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                "80–120 ${performance?.eightyToOneHundredTwentySeconds?.let { "%.2f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                "max speed ${performance?.maximumSpeedKmh?.let { "%.1f km/h".format(Locale.getDefault(), it) } ?: "unavailable"}",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                        Text(
                            "Avg speed ${performance?.averageSpeedKmh?.let { "%.1f km/h".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                "RPM peak/mean ${performance?.peakRpm?.toInt() ?: "unavailable"}/${performance?.averageRpm?.toInt() ?: "unavailable"}",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                        Text(
                            "Coolant min/mean/max ${performance?.minimumCoolantC?.toInt() ?: "—"}/" +
                                "${performance?.meanCoolantC?.toInt() ?: "—"}/${performance?.maximumCoolantC?.toInt() ?: "—"} °C • " +
                                "module voltage ${performance?.minimumVoltageV?.fmt() ?: "—"}–${performance?.maximumVoltageV?.fmt() ?: "—"} V",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                        Text(
                            "Measured idle ${performance?.idleDurationSeconds?.let { "%.0f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                "idle fuel ${performance?.idleFuelLiters?.let { "%.3f L".format(Locale.getDefault(), it) } ?: "unavailable"}",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                        Text(
                            "Benchmarks require contiguous valid speed data with no gaps over 5s. No racing or road-speed recommendation.",
                            color = MutedText,
                            fontSize = 11.sp
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("010C" to "RPM", "010D" to "Speed", "0105" to "Coolant", "0142" to "Voltage").forEach { (pid, label) ->
                        TextButton(onClick = { selectedChartPid = pid }) { Text(label) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(30_000L to "30s", 60_000L to "60s", 300_000L to "5m", Long.MAX_VALUE to "Session")
                        .forEach { (range, label) ->
                            TextButton(onClick = { selectedRangeMillis = range }) { Text(label) }
                        }
                }
                TelemetryTimeSeriesChart(
                    samples = samples,
                    pid = selectedChartPid,
                    rangeMillis = selectedRangeMillis
                )
                Text(
                    "Elapsed ${session.durationMillis / 1000}s • Distance ${session.distanceKm?.let { "%.2f km".format(Locale.getDefault(), it) } ?: "unavailable"} • Fuel ${session.fuelConsumedLiters?.let { "%.2f L".format(Locale.getDefault(), it) } ?: "unavailable"}",
                    color = MutedText,
                    fontSize = 12.sp
                )
                Text(
                    "Samples: ${samples.size} • Distance coverage: ${session.distanceCoverageSeconds.toInt()}s • Fuel coverage: ${session.fuelCoverageSeconds.toInt()}s",
                    color = MutedText,
                    fontSize = 12.sp
                )
                Text(
                    "Session fuel totals use directly measured ECU fuel-rate PID 015E only; live MAF estimates are not mixed into trip totals.",
                    color = MutedText,
                    fontSize = 11.sp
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
                exportMessage?.let { Text(it, color = MutedText, fontSize = 12.sp) }
                csvImportMessage?.let { Text(it, color = MutedText, fontSize = 12.sp) }
                csvReport?.let { report ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Offline CSV analysis", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
                            Text(
                                "${report.rowsAccepted} accepted • ${report.rowsRejected} rejected • ${report.duplicateRows} duplicates",
                                color = MutedText,
                                fontSize = 12.sp
                            )
                            Text(
                                "Data span ${report.timeSpanSeconds?.let { "%.1f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                    "idle ${report.idleDurationSeconds?.let { "%.1f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                    "idle fuel ${report.idleFuelLiters?.let { "%.4f L".format(Locale.getDefault(), it) } ?: "unavailable"}",
                                color = MutedText,
                                fontSize = 11.sp
                            )
                            Text(
                                "Speed/fuel-rate correlation ${report.speedFuelRateCorrelation?.let { "r=${"%.2f".format(Locale.getDefault(), it)}" } ?: "unavailable"}; descriptive only, not causation.",
                                color = MutedText,
                                fontSize = 11.sp
                            )
                            report.summaries.take(12).forEach { summary ->
                                Text(
                                    "${summary.name}: min ${summary.minimum.fmt()} • mean ${summary.mean.fmt()} • max ${summary.maximum.fmt()} ${summary.unit} " +
                                        "(n=${summary.sampleCount}, ${summary.measuredRateHz?.fmt() ?: "rate unavailable"} Hz, ${summary.coverageSeconds.fmt()}s coverage)",
                                    color = MutedText,
                                    fontSize = 11.sp
                                )
                            }
                            Text(
                                if (report.missingPids.isEmpty()) "Expected core PIDs were present in the import."
                                else "Not present in import: ${report.missingPids.joinToString()}",
                                color = Color(0xFFE6B459),
                                fontSize = 11.sp
                            )
                            report.warnings.forEach { Text(it, color = Color(0xFFE6B459), fontSize = 11.sp) }
                            Text("Analysis is deterministic and offline. External AI interpretation is not configured.", color = MutedText, fontSize = 11.sp)
                        }
                    }
                }
                Button(onClick = { exportLauncher.launch("autodiag-session-${session.id}.csv") }) {
                    Text("Export actual samples as CSV")
                }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "application/vnd.ms-excel")) }) {
                    Text("Import and analyze CSV offline")
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    }
}

@Composable
private fun PidSummaryCard(summary: TelemetryPidSummary) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("${summary.name} • PID ${summary.pid}", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(
                "n=${summary.sampleCount} • min ${summary.minimum.fmt()} • max ${summary.maximum.fmt()} • median ${summary.median.fmt()} ${summary.unit}",
                color = MutedText,
                fontSize = 11.sp
            )
            Text(
                "Mean ${summary.mean.fmt()} • SD ${summary.standardDeviation.fmt()} • rate ${summary.measuredRateHz?.fmt() ?: "unmeasurable"} Hz • span ${summary.coveredSeconds.fmt()}s",
                color = MutedText,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun TelemetryTimeSeriesChart(
    samples: List<TelemetrySampleEntity>,
    pid: String,
    rangeMillis: Long
) {
    var chartData by remember(samples, pid, rangeMillis) { mutableStateOf<TelemetryChartData?>(null) }
    LaunchedEffect(samples, pid, rangeMillis) {
        chartData = withContext(Dispatchers.Default) {
            val valid = samples.asSequence()
                .filter { it.pid == pid && it.quality == "valid" && it.value.isFinite() }
                .sortedBy { it.elapsedRealtimeMillis }
                .toList()
            val end = valid.lastOrNull()?.elapsedRealtimeMillis ?: Long.MIN_VALUE
            val allSeries = valid.filter { sample ->
                rangeMillis == Long.MAX_VALUE || end - sample.elapsedRealtimeMillis <= rangeMillis
            }
            TelemetryChartData(
                allSamples = allSeries,
                drawSamples = downsample(allSeries),
                minimum = allSeries.minOfOrNull { it.value },
                mean = allSeries.takeIf { it.isNotEmpty() }?.map { it.value }?.average(),
                maximum = allSeries.maxOfOrNull { it.value }
            )
        }
    }
    val allSeries = chartData?.allSamples.orEmpty()
    val series = chartData?.drawSamples.orEmpty()
    var cursorSample by remember(samples, pid, rangeMillis) { mutableStateOf<TelemetrySampleEntity?>(null) }
    val unit = series.firstOrNull()?.unit.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            if (allSeries.size >= 2) "Recorded $pid • ${allSeries.size} valid points • $unit"
            else "No graph: fewer than two valid recorded samples for PID $pid",
            color = MutedText,
            fontSize = 11.sp
        )
        chartData?.let { data ->
            if (data.minimum != null && data.mean != null && data.maximum != null) {
                Text(
                    "Min ${data.minimum.fmt()} • mean ${data.mean.fmt()} • max ${data.maximum.fmt()} $unit",
                    color = MutedText,
                    fontSize = 11.sp
                )
            }
        }
        cursorSample?.let { sample ->
            Text(
                "Cursor ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(sample.timestampUtc))} • ${sample.value.fmt()} $unit",
                color = Electric,
                fontSize = 11.sp
            )
        }
        Canvas(
            Modifier.fillMaxWidth().height(130.dp).pointerInput(series) {
                val canvasWidth = size.width.toFloat()
                detectTapGestures { point ->
                    if (canvasWidth > 0f && series.isNotEmpty()) {
                        val firstTime = series.first().elapsedRealtimeMillis
                        val lastTime = series.last().elapsedRealtimeMillis
                        val targetTime = firstTime + ((point.x / canvasWidth).coerceIn(0f, 1f) * (lastTime - firstTime)).toLong()
                        cursorSample = series.minByOrNull { abs(it.elapsedRealtimeMillis - targetTime) }
                    }
                }
            }
        ) {
            if (series.size < 2) return@Canvas
            val minTime = series.first().elapsedRealtimeMillis.toDouble()
            val maxTime = series.last().elapsedRealtimeMillis.toDouble()
            val minValue = series.minOf { it.value }
            val maxValue = series.maxOf { it.value }
            val timeSpan = (maxTime - minTime).takeIf { it > 0.0 } ?: return@Canvas
            val valueSpan = (maxValue - minValue).takeIf { it > 0.0 } ?: 1.0
            drawLine(Color(0xFF2C3A49), Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), 1.dp.toPx())
            drawLine(Color(0xFF2C3A49), Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
            series.zipWithNext().forEach { (first, second) ->
                val gap = second.elapsedRealtimeMillis - first.elapsedRealtimeMillis
                if (gap in 1..5_000L) {
                    fun point(sample: TelemetrySampleEntity) = Offset(
                        (((sample.elapsedRealtimeMillis - minTime) / timeSpan) * size.width).toFloat(),
                        (size.height - ((sample.value - minValue) / valueSpan * size.height)).toFloat()
                    )
                    drawLine(Electric, point(first), point(second), strokeWidth = 2.dp.toPx())
                }
            }
        }
    }
}

private fun downsample(samples: List<TelemetrySampleEntity>, maximumPoints: Int = 1_000): List<TelemetrySampleEntity> {
    if (samples.size <= maximumPoints) return samples
    val bucketSize = ceil(samples.size.toDouble() / (maximumPoints / 2)).toInt()
    return samples.chunked(bucketSize).flatMap { bucket ->
        listOfNotNull(
            bucket.minByOrNull { it.value },
            bucket.maxByOrNull { it.value }
        ).distinctBy { it.id }.sortedBy { it.elapsedRealtimeMillis }
    }
}

private suspend fun writeCsv(context: Context, uri: android.net.Uri, samples: List<TelemetrySampleEntity>) {
    val output = context.contentResolver.openOutputStream(uri)
        ?: throw IOException("Could not open selected export destination")
    output.bufferedWriter().use { writer ->
        writer.appendLine("timestamp_utc,elapsed_realtime_ms,session_id,vehicle_id,pid,name,value,unit,quality,source,ecu_id,raw_response")
        samples.forEach { sample ->
            val fields = listOf(
                sample.timestampUtc.toString(),
                sample.elapsedRealtimeMillis.toString(),
                sample.sessionId?.toString().orEmpty(),
                sample.vehicleId.orEmpty(),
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
