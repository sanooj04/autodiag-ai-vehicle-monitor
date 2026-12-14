package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.TelemetrySummaryCalculator
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TelemetrySummaryTest {
    @Test
    fun summarizesOnlyValidRecordedSamplesAndComputesMeasuredRate() {
        val samples = listOf(
            sample(1000, 10.0, "valid"),
            sample(2000, 20.0, "valid"),
            sample(3000, 30.0, "valid"),
            sample(4000, 99.0, "stale")
        )
        val summary = TelemetrySummaryCalculator.summarize(samples).single()

        assertEquals(3, summary.sampleCount)
        assertEquals(10.0, summary.minimum, 0.001)
        assertEquals(30.0, summary.maximum, 0.001)
        assertEquals(20.0, summary.mean, 0.001)
        assertEquals(20.0, summary.median, 0.001)
        assertEquals(1.0, summary.measuredRateHz!!, 0.001)
        assertEquals(2.0, summary.coveredSeconds, 0.001)
    }

    @Test
    fun oneSampleHasNoClaimedSamplingRate() {
        val summary = TelemetrySummaryCalculator.summarize(listOf(sample(1000, 10.0, "valid"))).single()
        assertNull(summary.measuredRateHz)
    }

    private fun sample(time: Long, value: Double, quality: String) = TelemetrySampleEntity(
        sessionId = 1,
        vehicleId = "vehicle",
        timestampUtc = time,
        elapsedRealtimeMillis = time,
        pid = "010C",
        name = "Engine RPM",
        value = value,
        unit = "RPM",
        rawResponse = "41 0C",
        quality = quality,
        source = "ecu",
        ecuId = null
    )
}
