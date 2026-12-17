package com.autodiagi.vehiclemonitor.analysis

import java.io.BufferedReader
import java.io.StringReader

data class CsvPidSummary(
    val pid: String,
    val name: String,
    val unit: String,
    val sampleCount: Int,
    val minimum: Double,
    val maximum: Double,
    val mean: Double,
    val measuredRateHz: Double?,
    val coverageSeconds: Double
)

data class CsvAnalysisReport(
    val rowsAccepted: Int,
    val rowsRejected: Int,
    val duplicateRows: Int,
    val missingPids: Set<String>,
    val summaries: List<CsvPidSummary>,
    val warnings: List<String>,
    val timeSpanSeconds: Double?,
    val idleDurationSeconds: Double?,
    val idleFuelLiters: Double?,
    val speedFuelRateCorrelation: Double?
)

object CsvSessionAnalyzer {
    private const val MAX_CSV_BYTES = 10 * 1024 * 1024
    private val requiredHeaders = setOf(
        "timestamp_utc", "elapsed_realtime_ms", "pid", "name", "value", "unit", "quality", "source"
    )
    private val expectedPids = setOf("010C", "010D", "0105", "0110", "0142")
    private val expectedCoreUnits = mapOf("010C" to "RPM", "010D" to "km/h", "015E" to "L/h")

    fun analyze(csv: String): CsvAnalysisReport {
        require(csv.toByteArray(Charsets.UTF_8).size <= MAX_CSV_BYTES) { "CSV exceeds the 10 MiB analysis limit" }
        val reader = BufferedReader(StringReader(csv))
        val headerLine = reader.readLine() ?: throw IllegalArgumentException("CSV is empty")
        val headers = parseCsvRow(headerLine).map { it.trim().lowercase() }
        if (headers.size != headers.toSet().size) throw IllegalArgumentException("CSV contains duplicate column names")
        val missingHeaders = requiredHeaders - headers.toSet()
        if (missingHeaders.isNotEmpty()) throw IllegalArgumentException("CSV is missing required columns: ${missingHeaders.sorted().joinToString()}")
        val index = headers.withIndex().associate { it.value to it.index }
        val aggregates = linkedMapOf<Pair<String, String>, MutableList<Double>>()
        val sampleTimes = linkedMapOf<Pair<String, String>, MutableList<Long>>()
        val names = mutableMapOf<Pair<String, String>, String>()
        val timeline = linkedMapOf<Pair<String, Long>, MutableMap<String, Double>>()
        val seen = hashSetOf<String>()
        val warnings = linkedSetOf<String>()
        var accepted = 0
        var rejected = 0
        var duplicates = 0
        var wrongCoreUnits = false
        val previousElapsedBySession = mutableMapOf<String, Long>()
        val previousTimestampBySession = mutableMapOf<String, Long>()

        reader.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            val fields = try {
                parseCsvRow(line)
            } catch (_: IllegalArgumentException) {
                rejected++
                return@forEach
            }
            if (fields.size != headers.size) {
                rejected++
                warnings += "Rows with a field count different from the header were rejected."
                return@forEach
            }
            fun value(column: String): String? = index[column]?.let { fields.getOrNull(it)?.trim() }
            val timestamp = value("timestamp_utc")?.toLongOrNull()
            val elapsed = value("elapsed_realtime_ms")?.toLongOrNull()
            val pid = value("pid")?.uppercase()
            val sensorValue = value("value")?.toDoubleOrNull()
            val quality = value("quality")
            val unit = value("unit")
            val name = value("name")
            if (timestamp == null || timestamp < 0 || elapsed == null || elapsed < 0 ||
                pid == null || !pid.matches(Regex("01[0-9A-F]{2}")) ||
                sensorValue == null || !sensorValue.isFinite() ||
                quality == null || unit.isNullOrBlank() || name.isNullOrBlank() ||
                value("source").isNullOrBlank()
            ) {
                rejected++
                return@forEach
            }
            val sessionId = value("session_id").orEmpty().ifBlank { "import" }
            val previousElapsed = previousElapsedBySession[sessionId]
            val previousTimestamp = previousTimestampBySession[sessionId]
            if ((previousElapsed != null && elapsed < previousElapsed) ||
                (previousTimestamp != null && timestamp < previousTimestamp)
            ) {
                rejected++
                warnings += "Out-of-order elapsed or UTC timestamps were rejected."
                return@forEach
            }
            previousElapsedBySession[sessionId] = elapsed
            previousTimestampBySession[sessionId] = timestamp
            if (quality != "valid") {
                warnings += "Rows with non-valid quality were excluded from statistics."
                rejected++
                return@forEach
            }
            val key = "$sessionId|$timestamp|$elapsed|$pid|$unit"
            if (!seen.add(key)) {
                duplicates++
                return@forEach
            }
            val group = pid to unit
            aggregates.getOrPut(group) { mutableListOf() } += sensorValue
            sampleTimes.getOrPut(group) { mutableListOf() } += elapsed
            names.putIfAbsent(group, name)
            val expectedUnit = expectedCoreUnits[pid]
            if (expectedUnit != null && !unit.equals(expectedUnit, ignoreCase = true)) {
                wrongCoreUnits = true
            } else {
                timeline.getOrPut(sessionId to elapsed) { mutableMapOf() }[pid] = sensorValue
            }
            accepted++
        }
        val summaries = aggregates.map { (key, values) ->
            val times = sampleTimes.getValue(key).distinct().sorted()
            val intervals = times.zipWithNext().mapNotNull { (first, second) ->
                (second - first).takeIf { it in 1..5_000L }
            }
            CsvPidSummary(
                pid = key.first,
                name = names.getValue(key),
                unit = key.second,
                sampleCount = values.size,
                minimum = values.minOrNull()!!,
                maximum = values.maxOrNull()!!,
                mean = values.average(),
                measuredRateHz = intervals.takeIf { it.isNotEmpty() }?.let { 1000.0 / it.average() },
                coverageSeconds = intervals.sum() / 1000.0
            )
        }.sortedBy { it.pid }
        val observedPids = summaries.map { it.pid }.toSet()
        val missing = expectedPids - observedPids
        if (rejected > 0) warnings += "$rejected rows were rejected or excluded; inspect the source before relying on coverage."
        if (duplicates > 0) warnings += "$duplicates duplicate rows were ignored."
        if (wrongCoreUnits) warnings += "Core PID values with unexpected units were excluded from combined calculations."
        val orderedTimeline = timeline.entries.groupBy { it.key.first }.values.flatMap { session ->
            session.sortedBy { it.key.second }.zipWithNext()
        }
        var idleMillis = 0L
        var idleFuelLiters = 0.0
        val pairedSpeedFuel = timeline.values.mapNotNull { row ->
            val speed = row["010D"]
            val flow = row["015E"]
            if (speed != null && flow != null) speed to flow else null
        }
        orderedTimeline.forEach { (first, second) ->
            val delta = second.key.second - first.key.second
            val a = first.value
            val b = second.value
            val isIdle = delta in 1..5_000L &&
                (a["010C"] ?: 0.0) > 0.0 && (b["010C"] ?: 0.0) > 0.0 &&
                (a["010D"] ?: Double.POSITIVE_INFINITY) <= 1.0 &&
                (b["010D"] ?: Double.POSITIVE_INFINITY) <= 1.0
            val firstFlow = a["015E"]
            val secondFlow = b["015E"]
            if (isIdle && firstFlow != null && secondFlow != null) {
                idleMillis += delta
                idleFuelLiters += (firstFlow + secondFlow) / 2.0 * delta / 3_600_000.0
            }
        }
        val correlation = pairedSpeedFuel.takeIf { it.size >= 3 }?.let(::pearsonCorrelation)
        val timeSpan = timeline.keys.groupBy { it.first }.values.mapNotNull { session ->
            val times = session.map { it.second }
            val first = times.minOrNull()
            val last = times.maxOrNull()
            if (first != null && last != null) (last - first) / 1000.0 else null
        }.maxOrNull()
        return CsvAnalysisReport(
            rowsAccepted = accepted,
            rowsRejected = rejected,
            duplicateRows = duplicates,
            missingPids = missing,
            summaries = summaries,
            warnings = warnings.toList(),
            timeSpanSeconds = timeSpan,
            idleDurationSeconds = idleMillis.takeIf { it > 0L }?.div(1000.0),
            idleFuelLiters = idleFuelLiters.takeIf { it > 0.0 },
            speedFuelRateCorrelation = correlation
        )
    }

    private fun pearsonCorrelation(pairs: List<Pair<Double, Double>>): Double? {
        val meanX = pairs.map { it.first }.average()
        val meanY = pairs.map { it.second }.average()
        val numerator = pairs.sumOf { (x, y) -> (x - meanX) * (y - meanY) }
        val denominatorX = pairs.sumOf { (x, _) -> (x - meanX) * (x - meanX) }
        val denominatorY = pairs.sumOf { (_, y) -> (y - meanY) * (y - meanY) }
        val denominator = kotlin.math.sqrt(denominatorX * denominatorY)
        return (numerator / denominator).takeIf { denominator > 0.0 }
    }

    private fun parseCsvRow(line: String): List<String> {
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        while (index < line.length) {
            val char = line[index]
            when {
                quoted && char == '"' && line.getOrNull(index + 1) == '"' -> {
                    field.append('"')
                    index++
                }
                char == '"' -> quoted = !quoted
                char == ',' && !quoted -> {
                    fields += field.toString()
                    field.clear()
                }
                else -> field.append(char)
            }
            index++
        }
        if (quoted) throw IllegalArgumentException("Unclosed quoted CSV field")
        fields += field.toString()
        return fields
    }
}
