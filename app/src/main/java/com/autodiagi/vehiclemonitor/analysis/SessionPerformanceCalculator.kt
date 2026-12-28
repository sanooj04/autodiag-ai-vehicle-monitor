package com.autodiagi.vehiclemonitor.analysis

import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity

data class SessionPerformance(
    val sampleCount: Int,
    val measuredRateHz: Double?,
    val peakRpm: Double?,
    val averageRpm: Double?,
    val peakLoadPercent: Double?,
    val maximumSpeedKmh: Double?,
    val averageSpeedKmh: Double?,
    val minimumCoolantC: Double?,
    val maximumCoolantC: Double?,
    val meanCoolantC: Double?,
    val minimumVoltageV: Double?,
    val maximumVoltageV: Double?,
    val idleDurationSeconds: Double?,
    val idleFuelLiters: Double?,
    val zeroTo60Seconds: Double?,
    val zeroTo100Seconds: Double?,
    val fortyToEightySeconds: Double?,
    val eightyToOneHundredTwentySeconds: Double?
)

internal class TripBenchmarks(completed: List<Pair<SessionPerformance, TripEconomy?>>) {
    val sprint = completed.mapNotNull { it.first.zeroTo100Seconds }.minOrNull()
    val shortSprint = completed.mapNotNull { it.first.zeroTo60Seconds }.minOrNull()
    val peak = completed.mapNotNull { it.first.maximumSpeedKmh }.maxOrNull()
    private val economy = completed.mapNotNull { it.second }.filter {
        it.distance >= 0.1 && it.liters > 0 && it.kmPerLiter.isFinite()
    }
    val best = economy.filter { it.partialPercent == null }.maxByOrNull { it.kmPerLiter }
    val partial = economy.filter { it.partialPercent != null }.maxByOrNull { it.partialPercent ?: 0 }
    val sprintNote = when {
        sprint != null -> null
        peak == null -> "No speed readings recorded."
        peak < 100 -> "0–100 unavailable · highest recorded speed was ${peak.toInt()} km/h."
        else -> "No continuous 0–100 run from rest on one speed source."
    }
}

object SessionPerformanceCalculator {
    private const val MAX_CONTIGUOUS_GAP_MILLIS = 5_000L

    fun calculate(samples: List<TelemetrySampleEntity>): SessionPerformance {
        val valid = samples.filter {
            it.quality == "valid" && it.value.isFinite()
        }
        val rpm = valid.filter { it.pid == "010C" }.map { it.value }
        val load = valid.filter { it.pid == "0104" }.map { it.value }
        val coolant = valid.filter { it.pid == "0105" }.map { it.value }
        val voltage = valid.filter { it.pid == "0142" }.map { it.value }
        val speeds = series(valid, "010D")
        val intervals = speeds.zipWithNext().mapNotNull { (first, second) ->
            val delta = second.elapsedRealtimeMillis - first.elapsedRealtimeMillis
            if (delta in 1..MAX_CONTIGUOUS_GAP_MILLIS) delta else null
        }
        val sampleRate = intervals.takeIf { it.isNotEmpty() }?.let {
            1000.0 / it.average()
        }
        val speedIntegral = speeds.zipWithNext().mapNotNull { (first, second) ->
            val delta = second.elapsedRealtimeMillis - first.elapsedRealtimeMillis
            if (delta in 1..MAX_CONTIGUOUS_GAP_MILLIS) ((first.value + second.value) / 2.0) * delta else null
        }.sum()
        val speedCoverageMillis = intervals.sum()
        val averageSpeed = (speedIntegral / speedCoverageMillis).takeIf { speedCoverageMillis > 0L }
        val rpmSeries = series(valid, "010C")
        val idle = overlap(speeds, series(valid, "015E")) { a, b ->
            a.value == 0.0 && b.value == 0.0 &&
                nearby(rpmSeries, a.elapsedRealtimeMillis)?.value?.let { it > 0 } == true &&
                nearby(rpmSeries, b.elapsedRealtimeMillis)?.value?.let { it > 0 } == true
        }
        val idleMillis = idle.ms
        val idleFuelLiters = idle.liters
        return SessionPerformance(
            sampleCount = valid.size,
            measuredRateHz = sampleRate,
            peakRpm = rpm.maxOrNull(),
            averageRpm = timeWeightedMean(valid.filter { it.pid == "010C" }),
            peakLoadPercent = load.maxOrNull(),
            // A maximum needs individual observations, not a continuous single-ECU trace.
            maximumSpeedKmh = valid.filter { it.pid == "010D" && it.elapsedRealtimeMillis >= 0 &&
                it.value in 0.0..255.0 }.groupBy { it.elapsedRealtimeMillis }.values
                .mapNotNull { group -> group.map { it.value }.distinct().singleOrNull() }.maxOrNull(),
            averageSpeedKmh = averageSpeed,
            minimumCoolantC = coolant.minOrNull(),
            maximumCoolantC = coolant.maxOrNull(),
            meanCoolantC = timeWeightedMean(valid.filter { it.pid == "0105" }),
            minimumVoltageV = voltage.minOrNull(),
            maximumVoltageV = voltage.maxOrNull(),
            idleDurationSeconds = idleMillis.takeIf { it > 0L }?.div(1000.0),
            idleFuelLiters = idleFuelLiters.takeIf { it > 0.0 },
            zeroTo60Seconds = elapsedBetweenCrossings(speeds, 0.0, 60.0, requireStationaryStart = true),
            zeroTo100Seconds = elapsedBetweenCrossings(speeds, 0.0, 100.0, requireStationaryStart = true),
            fortyToEightySeconds = elapsedBetweenCrossings(speeds, 40.0, 80.0, requireStationaryStart = false),
            eightyToOneHundredTwentySeconds = elapsedBetweenCrossings(speeds, 80.0, 120.0, requireStationaryStart = false)
        )
    }

    private fun timeWeightedMean(samples: List<TelemetrySampleEntity>): Double? {
        val ordered = series(samples, samples.firstOrNull()?.pid ?: return null)
        var weightedTotal = 0.0
        var coveredMillis = 0L
        ordered.zipWithNext().forEach { (first, second) ->
            val delta = second.elapsedRealtimeMillis - first.elapsedRealtimeMillis
            if (delta in 1..MAX_CONTIGUOUS_GAP_MILLIS) {
                weightedTotal += (first.value + second.value) / 2.0 * delta
                coveredMillis += delta
            }
        }
        return (weightedTotal / coveredMillis).takeIf { coveredMillis > 0L }
    }

    private fun elapsedBetweenCrossings(
        samples: List<TelemetrySampleEntity>,
        fromKmh: Double,
        toKmh: Double,
        requireStationaryStart: Boolean
    ): Double? {
        if (samples.size < 2) return null
        var best: Double? = null
        for (index in 1 until samples.size) {
            val previous = samples[index - 1]
            val current = samples[index]
            // A source transition can introduce a step. Do not time acceleration across it.
            if (current.ecuId != previous.ecuId) continue
            val interval = current.elapsedRealtimeMillis - previous.elapsedRealtimeMillis
            if (interval !in 1..MAX_CONTIGUOUS_GAP_MILLIS) continue
            if (previous.value > fromKmh || current.value < fromKmh || current.value <= previous.value) continue
            if (requireStationaryStart && previous.value > 1.0) continue

            val startFraction = ((fromKmh - previous.value) / (current.value - previous.value)).coerceIn(0.0, 1.0)
            val startTime = previous.elapsedRealtimeMillis + interval * startFraction
            if (current.value >= toKmh) {
                val endFraction = ((toKmh - previous.value) / (current.value - previous.value)).coerceIn(0.0, 1.0)
                val endTime = previous.elapsedRealtimeMillis + interval * endFraction
                val sameSegmentDuration = (endTime - startTime) / 1000.0
                if (sameSegmentDuration > 0.0) best = minOf(best ?: Double.MAX_VALUE, sameSegmentDuration)
                continue
            }
            for (endIndex in index + 1 until samples.size) {
                val beforeEnd = samples[endIndex - 1]
                val end = samples[endIndex]
                if (beforeEnd.ecuId != end.ecuId) break
                val endInterval = end.elapsedRealtimeMillis - beforeEnd.elapsedRealtimeMillis
                if (endInterval !in 1..MAX_CONTIGUOUS_GAP_MILLIS) break
                if (beforeEnd.value <= toKmh && end.value >= toKmh && end.value > beforeEnd.value) {
                    val endFraction = (toKmh - beforeEnd.value) / (end.value - beforeEnd.value)
                    val endTime = beforeEnd.elapsedRealtimeMillis + endInterval * endFraction
                    best = minOf(best ?: Double.MAX_VALUE, (endTime - startTime) / 1000.0)
                    break
                }
                if (end.value < beforeEnd.value) break
            }
        }
        return best
    }
}

data class TripEconomy(val distance: Double, val liters: Double, val estimated: Boolean, val partialPercent: Int? = null) {
    val kmPerLiter get() = distance / liters
}

internal fun series(samples: List<TelemetrySampleEntity>, pid: String): List<TelemetrySampleEntity> {
    val rows = samples.filter { it.pid == pid && it.elapsedRealtimeMillis >= 0 && it.value.isFinite() &&
        (if (pid == "EST-FUEL") it.quality == "estimated_assumption" && it.source == "estimated_maf_petrol_closed_loop"
        else it.quality == "valid") &&
        when (pid) {
            "010D" -> it.value in 0.0..255.0
            "010C", "015E", "EST-FUEL" -> it.value >= 0
            else -> true
        }
    }
    if (rows.map { it.sessionId to it.vehicleId }.distinct().size > 1) return emptyList()
    val sources = rows.map { it.ecuId }.toSet()
    if (sources.size > 1) {
        if (pid !in setOf("010D", "010C", "0105", "0142")) return emptyList()
        if (!sources.all { it?.matches(Regex("7E[89A-F]")) == true } &&
            !sources.all { it?.matches(Regex("18DAF1[0-9A-F]{2}")) == true }) return emptyList()
    }
    return rows.groupBy { it.elapsedRealtimeMillis }.values.mapNotNull { group ->
        group.first().takeIf { row -> group.all { it.value == row.value } }
    }.sortedBy { it.elapsedRealtimeMillis }
}

internal fun nearby(rows: List<TelemetrySampleEntity>, t: Long): TelemetrySampleEntity? {
    val index = rows.binarySearchBy(t) { it.elapsedRealtimeMillis }
    if (index >= 0) return rows[index]
    val after = -index - 1
    return listOfNotNull(rows.getOrNull(after - 1), rows.getOrNull(after))
        .minByOrNull { kotlin.math.abs(it.elapsedRealtimeMillis - t) }
        ?.takeIf { kotlin.math.abs(it.elapsedRealtimeMillis - t) <= 2500 }
}

private data class Shared(val ms: Long, val distance: Double, val liters: Double)

// Clip both linear segments to their actual intersection. Never project a sample beyond a boundary.
private fun overlap(speed: List<TelemetrySampleEntity>, flow: List<TelemetrySampleEntity>,
    accept: (TelemetrySampleEntity, TelemetrySampleEntity) -> Boolean = { _, _ -> true }): Shared {
    var i = 0
    var j = 0
    var ms = 0L
    var km = 0.0
    var liters = 0.0
    while (i < speed.lastIndex && j < flow.lastIndex) {
        val a = speed[i]
        val b = speed[i+1]
        val c = flow[j]
        val d = flow[j+1]
        val start = maxOf(a.elapsedRealtimeMillis, c.elapsedRealtimeMillis)
        val end = minOf(b.elapsedRealtimeMillis, d.elapsedRealtimeMillis)
        if (end > start && b.elapsedRealtimeMillis - a.elapsedRealtimeMillis <= 5000 &&
            d.elapsedRealtimeMillis - c.elapsedRealtimeMillis <= 5000 && accept(a,b)) {
            fun area(x: TelemetrySampleEntity, y: TelemetrySampleEntity): Double {
                val fraction = ((start - x.elapsedRealtimeMillis) + (end - start) / 2.0) /
                    (y.elapsedRealtimeMillis - x.elapsedRealtimeMillis)
                return (x.value + (y.value - x.value) * fraction) * (end - start) / 3600000.0
            }
            ms += end - start
            km += area(a,b)
            liters += area(c,d)
        }
        if (b.elapsedRealtimeMillis <= d.elapsedRealtimeMillis) i++ else j++
    }
    return Shared(ms,km,liters)
}

fun matchedEconomy(samples: List<TelemetrySampleEntity>, durationMs: Long = 0L,
    allowPartial: Boolean = false): TripEconomy? {
    if (samples.map { it.sessionId }.distinct().size != 1) return null
    // Speed is vehicle-wide. Fuel streams must still belong to one provider.
    fun streams(pid: String) = (if (pid == "010D") listOf(series(samples, pid))
        else samples.filter { it.pid == pid }.groupBy { it.ecuId }.values.map { series(it, pid) })
        .filter { it.size >= 2 }
    val speeds = streams("010D")
    val start = speeds.minOfOrNull { it.first().elapsedRealtimeMillis } ?: return null
    val duration = maxOf(durationMs, speeds.maxOf { it.last().elapsedRealtimeMillis } - start)
    var partial: TripEconomy? = null
    for (pid in listOf("015E", "EST-FUEL")) {
        val flows = streams(pid)
        val share = speeds.flatMap { speed -> flows.map { flow -> overlap(speed, flow) } }
            .filter { it.distance >= 0.1 && it.liters > 0 && (it.distance / it.liters).isFinite() }
            .maxByOrNull { it.ms } ?: continue
        val trip = TripEconomy(share.distance, share.liters, pid == "EST-FUEL")
        if (share.ms >= 0.8 * duration) return trip
        val percent = (100.0 * share.ms / duration).toInt()
        if (allowPartial && share.ms >= 10000L && percent > (partial?.partialPercent ?: 0))
            partial = trip.copy(partialPercent = percent)
    }
    return partial
}
