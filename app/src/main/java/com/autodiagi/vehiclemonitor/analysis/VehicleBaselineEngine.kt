package com.autodiagi.vehiclemonitor.analysis

import com.autodiagi.vehiclemonitor.data.BaselineEntity
import kotlin.math.abs

class VehicleBaselineEngine(
    private val minimumTrips: Int = 5,
    private val minimumSamples: Int = 30
) {
    fun calculateBaseline(samples: List<Float>, qualifyingTripCount: Int): BaselineEntity? {
        val validSamples = samples.filter { it.isFinite() && it >= 0f }
        if (qualifyingTripCount < minimumTrips || validSamples.size < minimumSamples) return null

        val median = median(validSamples)
        val medianAbsoluteDeviation = median(validSamples.map { abs(it - median) })
        val robustSpread = medianAbsoluteDeviation * 1.4826f
        return BaselineEntity(
            parameterName = "idle_rpm",
            baselineValue = median,
            standardDeviation = robustSpread,
            sampleCount = validSamples.size,
            lastUpdated = System.currentTimeMillis()
        )
    }

    fun detectDeviation(currentValue: Float?, baseline: BaselineEntity?): Boolean {
        if (currentValue == null || !currentValue.isFinite() || baseline == null ||
            baseline.sampleCount < minimumSamples || !baseline.baselineValue.isFinite() ||
            !baseline.standardDeviation.isFinite()
        ) return false

        val difference = abs(currentValue - baseline.baselineValue)
        val threshold = maxOf(2.5f * baseline.standardDeviation, baseline.baselineValue * 0.02f)
        return difference > threshold
    }

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2f
        } else {
            sorted[middle]
        }
    }
}
