package com.autodiagi.vehiclemonitor.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.autodiagi.vehiclemonitor.ui.*

import android.content.Context
import com.autodiagi.vehiclemonitor.data.RecordingEvidence
import com.autodiagi.vehiclemonitor.obd.SensorDecoder
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.autodiagi.vehiclemonitor.analysis.*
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
    val mileage: TripEconomy?,
    val summaries: List<TelemetryPidSummary>,
    val performance: SessionPerformance,
    val sections: Map<String,String>
)

private data class TelemetryChartData(
    val breaks: Set<Long>,
    val allSamples: List<TelemetrySampleEntity>,
    val drawSamples: List<TelemetrySampleEntity>,
    val minimum: Double?,
    val mean: Double?,
    val maximum: Double?
)

@Composable
internal fun SessionDetailDialog(session: RecordingSessionEntity, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val samples by remember(session.id) { database.telemetryDao().getSamplesForSession(session.id)
        .map { correctedSamples(it) }.flowOn(Dispatchers.Default) }.collectAsStateWithLifecycle(emptyList())
    val evidence by reportState<List<RecordingEvidence>?>(null, session.id) {
        database.telemetryDao().sessionEvidence(session.id)
    }
    val scope = rememberCoroutineScope()
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var csvReport by remember { mutableStateOf<CsvAnalysisReport?>(null) }
    var csvImportMessage by remember { mutableStateOf<String?>(null) }
    var selectedChartName by remember { mutableStateOf("") }
    var selectedRangeMillis by remember { mutableStateOf(Long.MAX_VALUE) }
    var sessionMetrics by remember(session.id) { mutableStateOf<SessionDetailMetrics?>(null) }
    LaunchedEffect(samples, evidence) {
        sessionMetrics = withContext(Dispatchers.Default) {
            val stats = TelemetrySummaryCalculator.summarize(samples)
            SessionDetailMetrics(
                sourceSampleCount = samples.size,
                mileage = matchedEconomy(samples, session.durationMillis, allowPartial = true),
                summaries = stats,
                sections = com.autodiagi.vehiclemonitor.analysis.qualityReport(samples, evidence.orEmpty(), session.durationMillis, stats),
                performance = SessionPerformanceCalculator.calculate(samples)
            )
        }
    }
    val metricsReady = sessionMetrics?.sourceSampleCount == samples.size
    val summaries = if (metricsReady) sessionMetrics?.summaries.orEmpty() else emptyList()
    LaunchedEffect(summaries) {
        if (summaries.isNotEmpty() && summaries.none { it.name == selectedChartName }) {
            selectedChartName = (summaries.find { it.pid == "010C" } ?: summaries.first()).name
        }
    }
    val reportText = sessionMetrics?.sections?.entries?.joinToString("\n") { "${it.key}\n${it.value}" }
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
                        correctedSamples(database.telemetryDao().getSamplesForSessionOnce(session.id))
                    }
                    withContext(Dispatchers.IO) { writeCsv(context, uri, records, database.telemetryDao().sessionEvidence(session.id)) }
                    exportMessage = "CSV saved with ${records.size} recorded samples"
                } catch (exception: Exception) {
                    exportMessage = exception.message ?: "CSV export failed"
                }
            }
        }
    }

    var fullReport by remember(session.id) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    fun showReport(open: Boolean) {
        fullReport = open
        scope.launch { scroll.scrollTo(0) }
    }
    val seconds = session.durationMillis / 1000
    val overview = buildList {
        add("Duration  ${seconds / 60} min ${seconds % 60} s")
        session.distanceKm?.takeIf { session.distanceCoverageSeconds > 0 }?.let { add("Distance recorded  ${it.fmt()} km") }
        performance?.maximumSpeedKmh?.let { add("Top speed  ${it.fmt()} km/h") }
        sessionMetrics?.mileage?.takeIf { metricsReady }?.let { add("Fuel economy  ${it.label()}") }
        performance?.maximumCoolantC?.let { add("Peak coolant temperature  ${it.fmt()} °C") }
        if (metricsReady && performance?.maximumSpeedKmh == null && session.distanceCoverageSeconds <= 0) {
            add("No usable speed readings. Speed and distance could not be calculated.")
        }
    }.joinToString("\n")
    val ready = metricsReady && evidence != null
    val pdfText = reportText?.takeIf { ready }?.let {
        "Trip #${session.id}    •    ${DateFormat.getDateTimeInstance().format(Date(session.startTimeUtc))}\n\n$overview\n\n" +
            sessionMetrics?.sections?.entries.orEmpty().joinToString("\n\n") { (title, body) -> "• $title\n${body.trim()}" }
    }
    Dialog(onDismissRequest = { if (fullReport) showReport(false) else onDismiss() }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Card(
            modifier = Modifier.fillMaxSize(),
            colors = CardDefaults.cardColors(containerColor = Night),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Trip #${session.id}", color = palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("${session.status} • ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(session.startTimeUtc))}",
                            color = MutedText, fontSize = 13.sp)
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                evidence?.let { rows ->
                    val version = rows.firstOrNull { it.command == "APP" }?.summary
                    Text(version?.let { "Recorded with AutoDiag $it" } ?: "Earlier recording · version unknown",
                        color = MutedText, fontSize = 12.sp)
                }
                if (!fullReport) {
                    Text(if (ready) overview else "Preparing trip summary…", color = palette.text, fontSize = 14.sp)
                    TripActions(session.id, pdfText, samples.isNotEmpty(), onReport = { showReport(true) },
                        onCsv = { exportLauncher.launch("autodiag-session-${session.id}.csv") }) {
                        ShareReport(session, summaries, reportText.takeIf { ready }, samples, evidence.orEmpty())
                    }
                    exportMessage?.let { Text(it, color = Electric) }
                    return@Column
                }
                TextButton(onClick = { showReport(false) }) { Text("Back to trip summary") }
                if (metricsReady && evidence != null) {
                    sessionMetrics?.sections?.forEach { (heading, body) ->
                        Text(heading, color = Electric, fontWeight = FontWeight.Bold)
                        Text(body.trim(), color = MutedText, fontSize = 13.sp)
                    }
                }
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        sessionMetrics?.mileage?.let { economy ->
                            Text("Economy · ${economy.label()}" + (economy.partialPercent?.let { " ($it% coverage)" } ?: ""),
                                color = Electric, fontSize = 13.sp)
                        }
                        Text("Measured session benchmarks", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            "0–60 km/h ${performance?.zeroTo60Seconds?.let { "%.2f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                "0–100 km/h ${performance?.zeroTo100Seconds?.let { "%.2f s".format(Locale.getDefault(), it) } ?: "unavailable"}",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                        Text(
                            "40–80 km/h ${performance?.fortyToEightySeconds?.let { "%.2f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                "80–120 km/h ${performance?.eightyToOneHundredTwentySeconds?.let { "%.2f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                "max speed ${performance?.maximumSpeedKmh?.let { "%.1f km/h".format(Locale.getDefault(), it) } ?: "unavailable"}",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                        Text(
                            "Covered-time mean speed ${performance?.averageSpeedKmh?.let { "%.1f km/h".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
                                "RPM peak/time mean ${performance?.peakRpm?.toInt() ?: "unavailable"}/${performance?.averageRpm?.toInt() ?: "unavailable"}",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                        Text(
                            "Coolant min/time mean/max ${performance?.minimumCoolantC?.toInt() ?: "—"}/" +
                                "${performance?.meanCoolantC?.toInt() ?: "—"}/${performance?.maximumCoolantC?.toInt() ?: "—"} °C • " +
                                "module voltage ${performance?.minimumVoltageV?.fmt() ?: "—"}–${performance?.maximumVoltageV?.fmt() ?: "—"} V",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                        Text(
                            "Stationary with flow coverage ${performance?.idleDurationSeconds?.let { "%.0f s".format(Locale.getDefault(), it) } ?: "unavailable"} • " +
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
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    summaries.map { it.name }.forEach { label ->
                        TextButton(onClick = { selectedChartName = label }) { Text(label, color = if (label == selectedChartName) Electric else MutedText) }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(30_000L to "30s", 60_000L to "60s", 300_000L to "5m", Long.MAX_VALUE to "Session")
                        .forEach { (range, label) ->
                            TextButton(onClick = { selectedRangeMillis = range }) { Text(label, color = if (range == selectedRangeMillis) Electric else MutedText) }
                        }
                }
                summaries.firstOrNull { it.name == selectedChartName }?.let { selected ->
                    val series = remember(samples, selected) { samples.filter { it.name == selected.name } }
                    TelemetryTimeSeriesChart(series, selected.pid, selectedRangeMillis)
                }
                if (summaries.isEmpty()) {
                    Text("No valid samples were recorded; this session has no successful telemetry report.", color = palette.warning)
                } else {
                    summaries.forEach { PidSummaryCard(it) }
                }
                csvImportMessage?.let { Text(it, color = MutedText, fontSize = 12.sp) }
                csvReport?.let { report ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Offline CSV analysis", color = palette.text, fontWeight = FontWeight.Bold)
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
                            report.diagnostics.forEach { Text(it, color = MutedText, fontSize = 12.sp) }
                            report.summaries.forEach { summary ->
                                if (summary.pid == "0103") Text("${summary.name} · ${summary.sampleCount} status samples", color = MutedText) else Text(
                                    "${summary.name}: min ${summary.minimum.fmt()} • mean ${summary.mean.fmt()} • max ${summary.maximum.fmt()} ${summary.unit} " +
                                        "(n=${summary.sampleCount}, ${summary.measuredRateHz?.fmt() ?: "rate unavailable"} Hz, ${summary.coverageSeconds.fmt()}s coverage)",
                                    color = MutedText,
                                    fontSize = 11.sp
                                )
                            }
                            Text(
                                if (report.missingPids.isEmpty()) "Expected core PIDs were present in the import."
                                else "Not present in import: ${report.missingPids.joinToString()}",
                                color = palette.warning,
                                fontSize = 11.sp
                            )
                            report.warnings.forEach { Text(it, color = palette.warning, fontSize = 11.sp) }
                            Text("Analysis is deterministic and offline. ", color = MutedText, fontSize = 11.sp)
                        }
                    }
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
            Text("${summary.name} • PID ${summary.pid}", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            if (summary.statusSummary != null) {
                Text(summary.statusSummary, color = MutedText)
                return@Column
            }
            Text(
                "n=${summary.sampleCount} • min ${summary.minimum.fmt()} • max ${summary.maximum.fmt()} • median ${summary.median.fmt()} ${summary.unit}",
                color = MutedText,
                fontSize = 11.sp
            )
            Text(
                "Sample mean ${summary.mean.fmt()} • SD ${summary.standardDeviation.fmt()} • rate ${summary.measuredRateHz?.fmt() ?: "unmeasurable"} Hz • span ${summary.coveredSeconds.fmt()}s",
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
    rangeMillis: Long,
    liveMode: Boolean = false,
    liveNowMillis: Long? = null
) {
    // Key retention on (pid, rangeMillis) — NOT samples — so incoming live polls update
    // the chart in place without resetting chartData to null and flashing the Canvas.
    var chartData by remember(pid, rangeMillis) { mutableStateOf<TelemetryChartData?>(null) }
    val gapThresholdMs = if (liveMode) 15_000L else 5_000L
    LaunchedEffect(samples, pid, rangeMillis, liveMode) {
        chartData = withContext(Dispatchers.Default) {
            val valid = samples.asSequence()
                .filter { it.pid == pid && (it.quality == "valid" || pid == "EST-FUEL" && it.quality == "estimated_assumption") && it.value.isFinite() }
                .sortedBy { it.elapsedRealtimeMillis }
                .toList()
            val end = if (liveMode && liveNowMillis != null) {
                maxOf(liveNowMillis, valid.lastOrNull()?.elapsedRealtimeMillis ?: Long.MIN_VALUE)
            } else {
                valid.lastOrNull()?.elapsedRealtimeMillis ?: Long.MIN_VALUE
            }
            val allSeries = valid.filter { sample ->
                rangeMillis == Long.MAX_VALUE || end - sample.elapsedRealtimeMillis <= rangeMillis
            }
            TelemetryChartData(
                allSamples = allSeries,
                drawSamples = downsample(allSeries),
                breaks = gapMarkers(allSeries, gapThresholdMs),
                minimum = allSeries.minOfOrNull { it.value },
                mean = allSeries.takeIf { it.isNotEmpty() }?.map { it.value }?.average(),
                maximum = allSeries.maxOfOrNull { it.value }
            )
        }
    }
    val allSeries = chartData?.allSamples.orEmpty()
    val series = chartData?.drawSamples.orEmpty()
    var cursorSample by remember(pid, rangeMillis) { mutableStateOf<TelemetrySampleEntity?>(null) }
    val unit = series.firstOrNull()?.unit.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            if (pid == "0103") "Fuel system states · ${allSeries.size} samples"
            else if (allSeries.size >= 2) "Recorded $pid • ${allSeries.size} valid points • $unit"
            else if (liveMode) "Collecting live points for $pid…"
            else "No graph: fewer than two valid recorded samples for PID $pid",
            color = MutedText,
            fontSize = 11.sp
        )
        if (pid == "0103") {
            val counts = remember(allSeries) { allSeries.groupingBy { it.value.toInt() }.eachCount() }
            counts.forEach { (code, n) ->
                Text("${SensorDecoder.fuelStatus(code)} · $n", color = MutedText, fontSize = 12.sp)
            }
            return@Column
        }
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
        val plot = palette
        if (series.size >= 2) Canvas(
            Modifier.fillMaxWidth().height(145.dp).pointerInput(series, liveNowMillis) {
                val canvasWidth = size.width.toFloat()
                detectTapGestures { point ->
                    if (canvasWidth > 0f && series.isNotEmpty()) {
                        val firstTime = if (liveMode && rangeMillis != Long.MAX_VALUE) {
                            (liveNowMillis ?: series.last().elapsedRealtimeMillis) - rangeMillis
                        } else {
                            series.first().elapsedRealtimeMillis
                        }
                        val lastTime = if (liveMode && liveNowMillis != null && rangeMillis != Long.MAX_VALUE) {
                            maxOf(liveNowMillis, series.last().elapsedRealtimeMillis)
                        } else {
                            series.last().elapsedRealtimeMillis
                        }
                        val targetTime = firstTime + ((point.x / canvasWidth).coerceIn(0f, 1f) * (lastTime - firstTime)).toLong()
                        cursorSample = allSeries.minByOrNull { abs(it.elapsedRealtimeMillis - targetTime) }
                    }
                }
            }
        ) {
            if (series.size < 2) return@Canvas
            val maxTime = if (liveMode && liveNowMillis != null && rangeMillis != Long.MAX_VALUE) {
                maxOf(liveNowMillis, series.last().elapsedRealtimeMillis).toDouble()
            } else {
                series.last().elapsedRealtimeMillis.toDouble()
            }
            val minTime = if (liveMode && rangeMillis != Long.MAX_VALUE) {
                maxTime - rangeMillis.toDouble()
            } else {
                series.first().elapsedRealtimeMillis.toDouble()
            }
            val minValue = series.minOf { it.value }
            val maxValue = series.maxOf { it.value }
            val timeSpan = (maxTime - minTime).takeIf { it > 0.0 } ?: return@Canvas
            val valueSpan = (maxValue - minValue).takeIf { it > 0.0 } ?: 1.0
            drawLine(plot.edge, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), 1.dp.toPx())
            drawLine(plot.edge, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
            val breaks = chartData?.breaks.orEmpty()
            fun point(sample: TelemetrySampleEntity) = Offset(
                (((sample.elapsedRealtimeMillis - minTime) / timeSpan).coerceIn(0.0, 1.0) * size.width).toFloat(),
                if (minValue == maxValue) size.height / 2 else
                    (size.height * (.94 - .88 * (sample.value - minValue) / valueSpan)).toFloat()
            )
            if (liveMode) {
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.2.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    join = androidx.compose.ui.graphics.StrokeJoin.Round
                )
                val path = androidx.compose.ui.graphics.Path()
                var segmentPoints = mutableListOf<Offset>()
                fun flushSegment() {
                    if (segmentPoints.size == 1) {
                        drawCircle(plot.accent, 2.5.dp.toPx(), segmentPoints.first())
                    } else if (segmentPoints.size >= 2) {
                        path.reset()
                        path.moveTo(segmentPoints.first().x, segmentPoints.first().y)
                        for (j in 0 until segmentPoints.size - 1) {
                            val p0 = segmentPoints[j]
                            val p1 = segmentPoints[j + 1]
                            val midX = (p0.x + p1.x) / 2f
                            path.cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                        }
                        drawPath(path, plot.accent, style = stroke)
                    }
                    segmentPoints = mutableListOf()
                }
                series.forEachIndexed { i, sample ->
                    if (i > 0 && sample.id in breaks) {
                        flushSegment()
                    }
                    segmentPoints.add(point(sample))
                }
                flushSegment()
                drawCircle(plot.accent, 3.5.dp.toPx(), point(series.last()))
            } else {
                series.forEachIndexed { i, sample ->
                    val previous = series.getOrNull(i - 1)
                    if (previous == null || sample.id in breaks) {
                        drawCircle(plot.accent, 2.dp.toPx(), point(sample))
                    } else {
                        drawLine(plot.accent, point(previous), point(sample), strokeWidth = 2.dp.toPx())
                    }
                }
            }
            cursorSample?.let {
                val p = point(it)
                drawLine(plot.muted, Offset(p.x, 0f), Offset(p.x, size.height), 1.dp.toPx())
                drawCircle(plot.text, 4.dp.toPx(), p)
            }
        }
    }
}

private fun gapMarkers(samples: List<TelemetrySampleEntity>, thresholdMillis: Long = 5_000L): Set<Long> =
    samples.zipWithNext().mapNotNull { (a, b) ->
        b.id.takeIf { b.elapsedRealtimeMillis - a.elapsedRealtimeMillis > thresholdMillis }
    }.toSet()

private fun downsample(samples: List<TelemetrySampleEntity>, maximumPoints: Int = 1_000): List<TelemetrySampleEntity> {
    if (samples.size <= maximumPoints) return samples
    val bucketSize = ceil(samples.size.toDouble() / (maximumPoints / 2)).toInt()
    val breaks = gapMarkers(samples)
    val boundaries = samples.filterIndexed { i, s -> i == 0 || i == samples.lastIndex ||
        s.id in breaks || samples.getOrNull(i + 1)?.id in breaks }
    return (boundaries + samples.chunked(bucketSize).flatMap { bucket ->
        listOfNotNull(
            bucket.minByOrNull { it.value },
            bucket.maxByOrNull { it.value }
        ).distinctBy { it.id }.sortedBy { it.elapsedRealtimeMillis }
    }).distinctBy { it.id }.sortedBy { it.elapsedRealtimeMillis }
}

internal fun writeCsv(context: Context, uri: android.net.Uri, samples: List<TelemetrySampleEntity>, evidence: List<RecordingEvidence>) {
    val output = context.contentResolver.openOutputStream(uri)
        ?: throw IOException("Could not open selected export destination")
    output.bufferedWriter().use { writeRecordingCsv(it, samples, evidence) }
}

private fun Double.fmt(): String = String.format(Locale.getDefault(), "%.2f", this)

internal fun TripEconomy.label() = "${kmPerLiter.fmt()} km/L" + (if (estimated) " est." else "") + (if (partialPercent != null) " partial" else "")

@Composable
private fun ShareReport(
    session: RecordingSessionEntity, summaries: List<TelemetryPidSummary>, reportText: String?,
    samples: List<TelemetrySampleEntity>, evidence: List<RecordingEvidence>
) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profile by database.vehicleDao().getVehicleProfile().collectAsState(null)
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<String?>(null) }
    var attach by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    AnalyzeButton(reportText != null && summaries.isNotEmpty()) {
        attach = false
        failure = null
        preview = privateSummary(buildString {
            appendLine("# AutoDiag — OEM-based vehicle health analysis")
            appendLine()
            appendLine("Act as an experienced automotive diagnostic engineer specializing in OEM service information, engine management and OBD-II diagnostics.")
            appendLine()
            appendLine("Analyze the attached AutoDiag report using the selected vehicle's Garage profile.")
            appendLine()
            appendLine("## Vehicle profile")
            if (profile != null) {
                appendLine("Make: ${profile?.make}, Model: ${profile?.model}, Year: ${profile?.year}, Engine: ${profile?.engineSize}, Odometer: ${profile?.odometerKm} km, Fuel: ${profile?.fuelType ?: "Unspecified"}, Transmission: ${profile?.transmission ?: "Unspecified"}")
            } else {
                appendLine("No vehicle profile selected in Garage.")
            }
            appendLine()
            appendLine("## Analysis requirements")
            appendLine("1. Identify the exact vehicle configuration. Do not assume that different engines, trims or regional specifications share identical reference values.")
            appendLine("2. Compare recorded sensor readings against verified OEM specifications, service manuals and manufacturer diagnostic procedures for the same vehicle configuration. Search for authoritative sources when browsing is available and provide citations or links.")
            appendLine("3. Account for operating conditions: cold start, warm idle, engine load, RPM, vehicle speed, ambient temperature, A/C status, transmission position and open-loop or closed-loop operation.")
            appendLine("4. Where exact OEM limits are unavailable, distinguish between: - Verified OEM specifications. - General engineering reference ranges. - Vehicle-specific learned baselines. - Unknown or insufficient reference information.")
            appendLine("5. Identify abnormal readings, potential faults and relationships between sensors. Do not diagnose a component from a single abnormal value or treat a missing PID as zero.")
            appendLine("6. Evaluate data quality, including sample count, stale readings, time coverage, communication errors and incomplete DTC scans. Do not infer healthy operation during unobserved intervals.")
            appendLine("7. Correlate findings with the vehicle's reported symptoms, mileage and previous repairs. Avoid recommending unnecessary parts replacement.")
            appendLine()
            appendLine("## Required output")
            appendLine("- **Overall vehicle health:** Findings and confidence level.")
            appendLine("- **OEM comparison table:** Parameter, measured value, applicable OEM reference, source, operating conditions and verdict.")
            appendLine("- **Potential issues:** Supporting evidence, alternative explanations and confidence.")
            appendLine("- **Diagnostic trouble codes:** Confirmed results and scan limitations.")
            appendLine("- **Recommended checks:** Prioritized tests to confirm or rule out each suspected issue.")
            appendLine("- **Missing evidence:** Additional PIDs or recording conditions required.")
            appendLine("- **Final conclusion:** Separate confirmed faults, suspected issues and normal observations.")
            appendLine()
            appendLine("Never fabricate OEM specifications, sources, diagnostic codes or missing sensor readings. If the exact vehicle specification cannot be verified, state that explicitly.")
            appendLine()
            appendLine("## OBD report")
            appendLine(reportText.orEmpty())
            summaries.forEach {
                val detail = it.statusSummary ?: "min ${it.minimum.fmt()}, mean ${it.mean.fmt()}, max ${it.maximum.fmt()} ${it.unit}"
                appendLine("${it.pid} ${it.name}: $detail (n=${it.sampleCount})")
            }
        })
    }
    preview?.let { prompt ->
        AlertDialog(onDismissRequest = { if (!preparing) preview = null }, title = { Text("Review before sharing") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Choose an AI app to analyze this report or share it with another app. Its privacy terms apply.\n")
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = attach, enabled = !preparing, onCheckedChange = { attach = it })
                    Text("Attach full CSV · ${samples.size} samples")
                }
                if (attach) Text("Includes vehicle ID, timestamps, raw ECU replies and diagnostic results. Choose an app that accepts CSV files.", color = MutedText)
                failure?.let { Text(it, color = palette.critical) }
                Text(prompt)
            } },
            confirmButton = { TextButton(enabled = !preparing, onClick = {
                preparing = true
                scope.launch {
                    try {
                        val share = android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, prompt)
                        if (attach) {
                            val uri = withContext(Dispatchers.IO) {
                                val dir = java.io.File(context.cacheDir, "recording-exports").apply { mkdirs() }
                                val file = java.io.File(dir, "autodiag-session-${session.id}.csv")
                                file.bufferedWriter().use { writeRecordingCsv(it, samples, evidence) }
                                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.recordings", file)
                            }
                            share.type = "text/csv"
                            share.putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            share.clipData = android.content.ClipData.newRawUri("Recording", uri)
                            share.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(android.content.Intent.createChooser(share, "Choose an app"))
                        preview = null
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        failure = error.message ?: "Unable to prepare the recording"
                    } finally {
                        preparing = false
                    }
                }
            }) { Text(if (preparing) "Preparing…" else "Choose app") } },
            dismissButton = { TextButton(enabled = !preparing, onClick = { preview = null }) { Text("Cancel") } })
    }
}
