package com.autodiagi.vehiclemonitor.analysis

import com.autodiagi.vehiclemonitor.data.RecordingEvidence
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.obd.SensorDecoder
import com.autodiagi.vehiclemonitor.obd.recordingPids
import java.io.Writer

// Re-decode the two legacy fields from their ECU replies without modifying saved history.
fun correctedSamples(rows: List<TelemetrySampleEntity>): List<TelemetrySampleEntity> {
    val corrected = ArrayList<TelemetrySampleEntity>(rows.size)
    for (sample in rows) {
        if (sample.pid == "0115" && sample.name.contains("Fuel Trim") &&
            com.autodiagi.vehiclemonitor.obd.ObdResponseParser.payload(sample.rawResponse, 0x41, 0x15)?.getOrNull(1) == 255) continue
        if ((sample.pid == "010E" && sample.name == "Timing Advance") ||
            (sample.pid == "0103" && sample.name == "Fuel System Status")) {
            val decoded = SensorDecoder.decodeAll(sample.pid, sample.rawResponse)
            if (decoded.isEmpty()) corrected.add(sample.copy(quality = "legacy_unverified"))
            decoded.forEach { corrected.add(sample.copy(name = it.name, value = it.value.toDouble(), unit = it.unit)) }
        } else corrected.add(sample)
    }
    return corrected
}

fun recordingReport(summaries: List<TelemetryPidSummary>, evidence: List<RecordingEvidence>): String {
    val advertised = evidence.find { it.command == "01" }?.summary?.split(" ")
    val messages = mutableListOf<String>()
    val version = evidence.find { it.command == "APP" }?.summary
    messages += version?.let { "Recorded with AutoDiag $it" } ?: "Earlier recording · version unknown"
    val raw = evidence.filter { it.command.startsWith("raw/") }
    val rawOnly = raw.filter { it.successful }.groupingBy { it.command.split('/')[1] }.eachCount()
    val captured = summaries.map { it.pid }.toSet()
    val monitored = evidence.find { it.command == "01" }?.rawResponse?.split(" ").orEmpty()
        .distinct().filter { it.matches(Regex("01[0-9A-F]{2}")) && it.takeLast(2).toInt(16) % 32 != 0 }
    if (monitored.isNotEmpty()) {
        val missing = monitored - captured - rawOnly.keys
        messages += "${monitored.count { it in captured }}/${monitored.size} advertised PIDs decoded"
        messages += "${monitored.size - missing.size}/${monitored.size} advertised PIDs captured (including raw)"
        if (missing.isNotEmpty()) messages += "No valid reply recorded · ${missing.joinToString()}"
    }
    if (rawOnly.isNotEmpty()) messages += "Raw only in CSV · " + rawOnly.entries.joinToString { "${it.key} (n=${it.value})" }
    if (raw.any { !it.successful }) messages += "Unusable Mode 01 replies · ${raw.count { !it.successful }}"

    evidence.filter { it.command.startsWith("support/") }.forEach {
        messages += "ECU ${it.command.substringAfter('/')} · advertised ${it.summary}"
    }
    for ((pid, label) in recordingPids) {
        val n = summaries.filter { it.pid == pid }.maxOfOrNull { it.sampleCount }
        val detail = when {
            n != null -> "$n samples"
            advertised == null -> "No recorded evidence"
            pid !in advertised -> "Not advertised"
            else -> "Advertised · no valid sample"
        }
        messages += "$pid $label · $detail"
    }
    val modes = mapOf("07" to "Pending DTCs", "0A" to "Permanent DTCs", "0600" to "Monitor support")
    for ((cmd, label) in modes) {
        val row = evidence.find { it.command == cmd }
        messages += "$cmd $label · ${row?.summary ?: "Not queried"}"
    }
    val monitorRows = evidence.filter { it.command.startsWith("06") }
    val requested = monitorRows.map { it.command }.toSet()
    val missing = monitorRows.filter { it.successful && it.command.takeLast(2).toInt(16) % 32 == 0 }
        .flatMap { it.summary.split(" ") }.filter { it.matches(Regex("06[0-9A-F]{2}")) && it !in requested }
    if (missing.isNotEmpty()) messages += "Not queried before session ended · ${missing.joinToString()}"
    monitorRows.filter { it.command != "0600" }.forEach { row ->
        val summary = row.summary.replace(Regex("(General|Cylinder [0-9]+) misfire"), "Unverified monitor")
        messages += "${row.command} · $summary"
    }
    return messages.joinToString("\n")
}

fun writeRecordingCsv(writer: Writer, samples: List<TelemetrySampleEntity>, evidence: List<RecordingEvidence>) {
    fun field(text: String) = "\"" + text.replace("\"", "\"\"").replace("\r", "\\r").replace("\n", "\\n") + "\""
    fun row(vararg values: Any?) = writer.appendLine(values.joinToString(",") { field(it?.toString().orEmpty()) })
    writer.appendLine("timestamp_utc,elapsed_realtime_ms,session_id,vehicle_id,pid,name,value,unit,quality,source,ecu_id,raw_response,record_type,description")
    for (sample in samples) {
        val status = if (sample.unit == "readiness") { if (sample.value == 1.0) "Complete snapshot" else "Incomplete snapshot" }
        else if (sample.pid == "0103" && sample.quality == "valid")
            SensorDecoder.fuelStatus(sample.value.toInt()) else ""
        row(sample.timestampUtc, sample.elapsedRealtimeMillis, sample.sessionId, sample.vehicleId,
            sample.pid, sample.name, sample.value, sample.unit, sample.quality, sample.source,
            sample.ecuId, sample.rawResponse, "sensor", status)
    }
    for (item in evidence) {
        if (item.command.startsWith("request/")) {
            val cmd = item.command.substringAfterLast('/')
            row(item.timestampUtc, item.elapsedRealtimeMillis, item.sessionId, samples.firstOrNull()?.vehicleId,
                cmd, item.command, "", "", item.summary.substringBefore(' '), if (cmd.startsWith("AT")) "adapter" else "obd",
                "", item.rawResponse, "request", item.summary)
            continue
        }
        if (item.command.startsWith("raw/")) {
            row(item.timestampUtc, item.elapsedRealtimeMillis, item.sessionId, samples.firstOrNull()?.vehicleId,
                item.command.split('/')[1], "Mode 01 reply", "", "", if (item.successful) "raw" else "unavailable",
                "ecu", "", item.rawResponse, "raw", item.summary)
            continue
        }
        val label = when (item.command) {
            "APP" -> "AutoDiag version"
            "01" -> "Advertised recording PIDs"
            "07" -> "Pending DTCs"
            "0A" -> "Permanent DTCs"
            else -> if (item.command.startsWith("support/")) "ECU advertised PIDs" else "Mode 06 monitor"
        }
        row(item.timestampUtc, item.elapsedRealtimeMillis, item.sessionId, samples.firstOrNull()?.vehicleId,
            item.command, label, "", "", if (item.successful) "captured" else "unavailable",
            if (item.command == "APP") "app" else "ecu", "", item.rawResponse, "diagnostic", item.summary)
    }
    val meta = evidence.firstOrNull { it.command == "APP" } ?: return
    val advertised = evidence.find { it.command == "01" }?.summary?.split(" ").orEmpty()
    val observed = samples.filter { it.quality == "valid" }.mapTo(mutableSetOf()) { it.pid }
    fun absent(command: String, label: String, reason: String) {
        row(meta.timestampUtc, meta.elapsedRealtimeMillis, meta.sessionId, samples.firstOrNull()?.vehicleId,
            command, label, "", "", "unavailable", "app", "", "", "coverage", reason)
    }
    for ((pid, name) in recordingPids) {
        if (pid !in observed) absent(pid, name, if (pid in advertised) "No valid sample" else "Not advertised")
    }
    for ((command, name) in mapOf("07" to "Pending DTCs", "0A" to "Permanent DTCs", "0600" to "Mode 06 support")) {
        if (evidence.none { it.command == command }) absent(command, name, "Not queried")
    }
}
