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
        val speeds = valid.asSequence()
            .filter { it.pid == "010D" && it.value in 0.0..400.0 }
            .distinctBy { it.elapsedRealtimeMillis }
            .sortedBy { it.elapsedRealtimeMillis }
            .toList()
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
        val elapsedSamples = valid.groupBy { it.elapsedRealtimeMillis }.mapValues { (_, rows) ->
            rows.associate { it.pid to it.value }
        }.toSortedMap()
        var idleMillis = 0L
        var idleFuelLiters = 0.0
        elapsedSamples.entries.zipWithNext().forEach { (first, second) ->
            val delta = second.key - first.key
            val a = first.value
            val b = second.value
            val idleAtBothEnds = delta in 1..MAX_CONTIGUOUS_GAP_MILLIS &&
                (a["010C"] ?: 0.0) > 0.0 && (b["010C"] ?: 0.0) > 0.0 &&
                (a["010D"] ?: Double.POSITIVE_INFINITY) <= 1.0 &&
                (b["010D"] ?: Double.POSITIVE_INFINITY) <= 1.0
            val flowA = a["015E"]
            val flowB = b["015E"]
            if (idleAtBothEnds && flowA != null && flowB != null) {
                idleMillis += delta
                idleFuelLiters += (flowA + flowB) / 2.0 * delta / 3_600_000.0
            }
        }
        return SessionPerformance(
            sampleCount = valid.size,
            measuredRateHz = sampleRate,
            peakRpm = rpm.maxOrNull(),
            averageRpm = timeWeightedMean(valid.filter { it.pid == "010C" }),
            peakLoadPercent = load.maxOrNull(),
            maximumSpeedKmh = speeds.maxOfOrNull { it.value },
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
        val ordered = samples.distinctBy { it.elapsedRealtimeMillis }.sortedBy { it.elapsedRealtimeMillis }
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
        for (index in 1 until samples.size) {
            val previous = samples[index - 1]
            val current = samples[index]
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
                if (sameSegmentDuration > 0.0) return sameSegmentDuration
            }
            for (endIndex in index + 1 until samples.size) {
                val beforeEnd = samples[endIndex - 1]
                val end = samples[endIndex]
                val endInterval = end.elapsedRealtimeMillis - beforeEnd.elapsedRealtimeMillis
                if (endInterval !in 1..MAX_CONTIGUOUS_GAP_MILLIS) break
                if (beforeEnd.value <= toKmh && end.value >= toKmh && end.value > beforeEnd.value) {
                    val endFraction = (toKmh - beforeEnd.value) / (end.value - beforeEnd.value)
                    val endTime = beforeEnd.elapsedRealtimeMillis + endInterval * endFraction
                    return ((endTime - startTime) / 1000.0).takeIf { it > 0.0 }
                }
                if (end.value < beforeEnd.value) break
            }
        }
        return null
    }
}
