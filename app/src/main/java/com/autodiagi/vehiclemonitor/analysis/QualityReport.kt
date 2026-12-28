package com.autodiagi.vehiclemonitor.analysis

import com.autodiagi.vehiclemonitor.data.RecordingEvidence
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.diagnostics.ReportQuality
import com.autodiagi.vehiclemonitor.diagnostics.ReportQuality.ReplyStatus
import com.autodiagi.vehiclemonitor.obd.*

private fun Double?.show() = this?.takeIf { it.isFinite() }?.let { "%.2f".format(it) } ?: "—"

fun requestSummary(evidence: List<RecordingEvidence>): String {
    val events = evidence.filter { it.command.startsWith("request/") }
    if (events.isEmpty()) return "Request count unknown · no request log"
    val statuses = events.mapNotNull { row -> ReplyStatus.entries.find { it.name == row.summary.substringBefore(' ') } }
    if (statuses.size != events.size) return "Incomplete request log · success rate unknown"
    val acquisition = ReportQuality.Acquisition(events.size, statuses.groupingBy { it }.eachCount())
    val adapter = events.count { it.command.substringAfterLast('/').startsWith("AT") }
    return "${events.size} requests · ${events.size-adapter} OBD · $adapter adapter\n" +
        "${acquisition.valid} usable · ${acquisition.unusable} unusable\n" +
        acquisition.counts.entries.joinToString(" · ") { "${it.key.name.lowercase().replace('_',' ')} ${it.value}" }
}

fun qualityReport(samples: List<TelemetrySampleEntity>, evidence: List<RecordingEvidence>,
    durationMs: Long, summaries: List<TelemetryPidSummary>): Map<String,String> {
    val valid = samples.filter { it.quality == "valid" && it.value.isFinite() && it.elapsedRealtimeMillis >= 0 }
    val first = valid.minOfOrNull { it.elapsedRealtimeMillis } ?: 0L
    val origin = minOf(first, evidence.firstOrNull { it.command == "APP" }?.elapsedRealtimeMillis?.takeIf { it >= 0 } ?: first)
    val duration = maxOf(durationMs, (valid.maxOfOrNull { it.elapsedRealtimeMillis } ?: first) - origin)
    val speed = series(valid, "010D")
    val coverage = ReportQuality.integrate(speed.map { ReportQuality.Sample(it.elapsedRealtimeMillis-origin, it.value) }, duration, 5000)
    val sections = linkedMapOf<String,String>()
    val flow = series(valid, "015E")
    val measured = ReportQuality.integrate(flow.map { ReportQuality.Sample(it.elapsedRealtimeMillis - origin, it.value) }, duration, 5000)
    sections["Trip summary"] = buildString {
        appendLine("${(duration / 1000.0).show()} s · ${coverage.speedDistanceKm.show()} km covered")
        if (measured.coveredMs > 0) appendLine("ECU fuel · ${(measured.integralValueSeconds/3600).show()} L across ${measured.coveredMs / 1000.0} s")
        appendLine("Speed · ${coverage.weightedMean.show()} km/h time-weighted over covered intervals")
        appendLine("Sample mean · ${coverage.sampleMean.show()} km/h · n=${coverage.acceptedSamples}")
        if (duration > 0 && coverage.speedDistanceKm != null)
            append("Covered km ÷ full session time · ${((coverage.speedDistanceKm ?: 0.0) * 3600000 / duration).show()} km/h (gaps excluded from distance)")
    }
    sections["Quality & coverage"] = buildString {
        appendLine(requestSummary(evidence))
        appendLine("Speed · ${coverage.percent.show()}% · ${coverage.coveredMs / 1000.0} s covered · ${(duration-coverage.coveredMs)/1000.0} s gaps")
        appendLine("Maximum integration gap 5 s · ages at end of recording")
        val raw = evidence.filter { it.command.startsWith("raw/") && it.successful }.groupBy { it.command.split('/')[1] }
        val byPid = valid.groupBy { it.pid }
        val advertised = evidence.find { it.command == "01" }?.rawResponse.orEmpty().split(" ")
            .filter { it.matches(Regex("01[0-9A-F]{2}")) && it.takeLast(2).toInt(16) % 32 != 0 }
        for (pid in (advertised + byPid.keys + raw.keys).toSortedSet()) {
            val times = (byPid[pid].orEmpty().map { it.elapsedRealtimeMillis } +
                raw[pid].orEmpty().map { it.elapsedRealtimeMillis }).distinct()
            val last = times.maxOrNull()
            appendLine("$pid · ${if (pid in raw && pid !in byPid) "raw" else "valid"} n=${times.size} · " +
                if (last == null) "missing" else "${((origin+duration-last).coerceAtLeast(0L)/1000.0).show()} s old")
        }
    }
    val coolant = series(valid,"0105")
    val rpm = series(valid,"010C")
    var cold = 0L
    var stopped = 0L
    var moving = 0L
    speed.zipWithNext().forEach { (a,b) ->
        val dt = b.elapsedRealtimeMillis - a.elapsedRealtimeMillis
        if (dt !in 1..5000L) return@forEach
        val pair = listOf(a,b)
        if (pair.all { it.value > 0 }) moving += dt
        if (pair.all { it.value == 0.0 && (nearby(rpm,it.elapsedRealtimeMillis)?.value ?: 0.0) > 0 }) stopped += dt
        if (pair.all { (nearby(coolant,it.elapsedRealtimeMillis)?.value ?: 999.0) < 70 }) cold += dt
    }
    sections["Operating conditions"] = "Moving ${moving/1000.0} s · Stationary with RPM ${stopped/1000.0} s\n" +
        "Warm-up proxy below 70 °C · ${cold/1000.0} s (may overlap). Only matched intervals count. " +
        "Both endpoints must agree, within 2.5 s of supporting readings. Zero means no qualifying interval."
    val status = valid.filter { it.pid == "0103" && it.name == "Fuel system 1" }
    val trim = summaries.firstOrNull { it.pid == "0106" }
    val economy = matchedEconomy(samples, duration)
    sections["Findings & limitations"] = buildString {
        appendLine(if (trim == null) "STFT · insufficient evidence" else
            "STFT · sample mean ${trim.mean.show()}% · ${trim.minimum.show()} to ${trim.maximum.show()}% (n=${trim.sampleCount}). Observed samples only.")
        appendLine(if (status.isEmpty()) "Fuel control · unknown" else
            "Closed loop · ${status.count { it.value == 2.0 }}/${status.size} feedback snapshots, not time coverage.")
        if (valid.none { it.pid == "0107" }) appendLine("LTFT missing · persistent correction cannot be evaluated.")
        val upstream = valid.filter { it.pid in setOf("0124","0134") && it.unit == "ratio" }.map { it.pid }.distinct()
        appendLine("Sensor 1 ratio · ${upstream.joinToString().ifEmpty { "unavailable" }} · placement unverified")
        appendLine(when {
            economy == null -> "Economy unavailable · needs ≥0.10 km and ≥80% shared speed and fuel time."
            economy.estimated -> "Estimated ${economy.kmPerLiter.show()} km/L · limited confidence. Closed-loop petrol MAF assumes 14.7:1 AFR and 745 g/L."
            else -> "Measured inputs · ${economy.kmPerLiter.show()} km/L on shared speed and ECU flow intervals."
        })
        if (samples.any { it.pid == "EST-FUEL" } && economy?.estimated != true)
            appendLine("MAF estimates use petrol AFR 14.7:1 and 745 g/L. Older estimates without mixture verification are excluded.")
        append("Confidence is limited to the recorded conditions. No component diagnosis or change over time inferred.")
    }
    sections["Diagnostic status"] = listOf(DiagnosticMode.STORED, DiagnosticMode.PENDING, DiagnosticMode.PERMANENT).joinToString("\n") { mode ->
        val last = evidence.filter { it.command == mode.request || it.command.startsWith("request/") && it.command.endsWith("/" + mode.request) }
            .maxByOrNull { it.elapsedRealtimeMillis }
        val result = last?.let { DiagnosticParser.parse(it.rawResponse, mode) }
        if (mode == DiagnosticMode.PERMANENT && last?.rawResponse?.trim().equals("NO DATA", true))
            return@joinToString "Permanent · no ECU reply (support unknown)"
        if (last?.summary?.startsWith("PARTIAL") == true || last?.summary?.startsWith("Partial ECU coverage") == true)
            return@joinToString "${mode.label} · partial ECU coverage · " +
                (result as? DiagnosticScanResult.Success)?.codes.orEmpty().joinToString { it.code }.ifEmpty { "no codes from responding ECUs" }
        val codes = (result as? DiagnosticScanResult.Success)?.codes.orEmpty().map { "${it.code} [${it.ecu ?: "ECU unknown"}]" }
        val state = ReportQuality.scanState(last != null, last?.summary?.startsWith("UNSUPPORTED") == true ||
            (result as? DiagnosticScanResult.Failed)?.reason?.startsWith("Unsupported") == true,
            last?.successful == true && result is DiagnosticScanResult.Success, codes)
        "${mode.label} · ${state.name.lowercase().replace('_',' ')} ${codes.joinToString()}"
    } + "\nOnly responding ECUs are represented. Monitor words are raw, with no inferred verdict."
    sections["Next evidence to capture"] = buildList {
        if (coverage.coveredMs < duration) add("Repeat with a stable adapter connection to reduce gaps.")
        if (status.isEmpty() || trim == null) add("Capture supported fuel status and trim channels after warm-up.")
        add("Compare scans under similar conditions using an independent scan tool.")
    }.joinToString("\n")
    sections["Sensor inventory & diagnostic snapshots"] = recordingReport(summaries,evidence)
    return sections
}
