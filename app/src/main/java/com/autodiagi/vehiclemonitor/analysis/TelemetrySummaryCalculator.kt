package com.autodiagi.vehiclemonitor.analysis

import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import kotlin.math.sqrt

data class TelemetryPidSummary(
    val pid: String,
    val name: String,
    val unit: String,
    val sampleCount: Int,
    val minimum: Double,
    val maximum: Double,
    val mean: Double,
    val median: Double,
    val standardDeviation: Double,
    val measuredRateHz: Double?,
    val coveredSeconds: Double
)

object TelemetrySummaryCalculator {
    fun summarize(samples: List<TelemetrySampleEntity>): List<TelemetryPidSummary> =
        samples.asSequence()
            .filter { it.quality == "valid" && it.value.isFinite() }
            .groupBy { Triple(it.pid, it.name, it.unit) }
            .map { (key, rows) ->
                val ordered = rows.sortedBy { it.elapsedRealtimeMillis }
                val values = ordered.map { it.value }
                val mean = values.average()
                val variance = values.map { (it - mean) * (it - mean) }.average()
                val spanMillis = ordered.last().elapsedRealtimeMillis - ordered.first().elapsedRealtimeMillis
                val coveredSeconds = (spanMillis.coerceAtLeast(0L) / 1000.0)
                TelemetryPidSummary(
                    pid = key.first,
                    name = key.second,
                    unit = key.third,
                    sampleCount = values.size,
                    minimum = values.minOrNull()!!,
                    maximum = values.maxOrNull()!!,
                    mean = mean,
                    median = if (values.size % 2 == 0) {
                        (values.sorted()[values.size / 2 - 1] + values.sorted()[values.size / 2]) / 2.0
                    } else {
                        values.sorted()[values.size / 2]
                    },
                    standardDeviation = sqrt(variance),
                    measuredRateHz = if (spanMillis > 0) (values.size - 1) * 1000.0 / spanMillis else null,
                    coveredSeconds = coveredSeconds
                )
            }
            .sortedBy { it.pid }
}
