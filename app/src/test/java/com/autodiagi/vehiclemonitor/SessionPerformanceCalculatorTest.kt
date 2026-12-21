package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.SessionPerformanceCalculator
import com.autodiagi.vehiclemonitor.analysis.matchedEconomy
import com.autodiagi.vehiclemonitor.analysis.TripBenchmarks
import com.autodiagi.vehiclemonitor.analysis.TripEconomy
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionPerformanceCalculatorTest {
    @Test fun partialEconomyAndShortRunsStaySeparateFromPersonalBests() {
        val drive = SessionPerformanceCalculator.calculate(listOf(speedSample(0,0.0),
            speedSample(4000,60.0),speedSample(8000,96.0)))
        val partial = TripEconomy(0.712,0.1,true,4)
        val stats = TripBenchmarks(listOf(drive to partial, drive to null))
        assertNull(stats.sprint)
        assertEquals(4.0, stats.shortSprint!!, 0.001)
        assertNull(stats.best)
        assertEquals(7.12, stats.partial!!.kmPerLiter, 0.001)
        val full = TripEconomy(6.0,1.0,false)
        val next = TripBenchmarks(listOf(drive to partial, drive to full,
            drive.copy(zeroTo100Seconds = 10.5) to partial.copy(partialPercent = 25)))
        assertEquals(full, next.best)
        assertEquals(25, next.partial?.partialPercent)
        assertEquals(10.5, next.sprint!!, 0.001)
        assertNull(next.sprintNote)
    }
    @Test fun mixedRespondersPreserveSpeedAndPartialEconomyWithoutBenchmark() {
        val rows = (0L..12000L step 1000L).flatMap {
            listOf(speedSample(it, 60.0).copy(ecuId = "18DAF111"), sample(it,"015E",4.0))
        } + speedSample(14000, 77.0).copy(ecuId = "18DAF11D")
        assertEquals(77.0, SessionPerformanceCalculator.calculate(rows).maximumSpeedKmh!!, 0.01)
        assertNull(matchedEconomy(rows, 30000))
        val result = matchedEconomy(rows, 30000, true)!!
        assertEquals(40, result.partialPercent)
        assertEquals(15.0, result.kmPerLiter, 0.01)
    }

    @Test
    fun fastestRunCanOccurLaterInSameTrip() {
        val rows = listOf(speedSample(0, 0.0), speedSample(4000, 100.0),
            speedSample(6000, 0.0), speedSample(9000, 100.0))
        assertEquals(3.0, SessionPerformanceCalculator.calculate(rows).zeroTo100Seconds!!, 0.001)
    }

    @Test
    fun sequentialMafEstimatesAreMarkedAndMatched() {
        val rows = (0L..8000L step 1000L).flatMap {
            listOf(speedSample(it, 60.0), sample(it + 120, "EST-FUEL", 4.0)
                .copy(quality = "estimated_assumption", source = "estimated_maf_petrol_closed_loop"))
        }
        val result = matchedEconomy(rows.reversed())!!
        assertEquals(15.0, result.kmPerLiter, 0.001)
        assertEquals(true, result.estimated)
    }

    @Test
    fun missingOrDisjointFuelCannotProduceMileage() {
        val rows = listOf(speedSample(0, 60.0), speedSample(1000, 60.0))
        assertNull(matchedEconomy(rows))
        assertNull(matchedEconomy(rows + sample(5000, "015E", 5.0)))
        assertNull(matchedEconomy(listOf(speedSample(0, 60.0), sample(0, "015E", 4.0),
            speedSample(8000, 60.0), sample(8000, "015E", 4.0))))
    }

    @Test
    fun computesOnlyContiguousMeasuredSpeedCrossings() {
        val samples = listOf(
            speedSample(0, 0.0), speedSample(1_000, 30.0), speedSample(2_000, 60.0),
            speedSample(3_000, 90.0), speedSample(4_000, 120.0)
        )
        val result = SessionPerformanceCalculator.calculate(samples)
        assertEquals(2.0, result.zeroTo60Seconds!!, 0.001)
        assertEquals(3.333, result.zeroTo100Seconds!!, 0.01)
        assertEquals(1.333, result.fortyToEightySeconds!!, 0.01)
        assertEquals(1.333, result.eightyToOneHundredTwentySeconds!!, 0.01)
    }

    @Test
    fun missingGapOrNonzeroStartDoesNotCreateAccelerationBenchmark() {
        val gap = listOf(speedSample(0, 0.0), speedSample(6_000, 80.0))
        assertNull(SessionPerformanceCalculator.calculate(gap).zeroTo60Seconds)

        val nonzero = listOf(speedSample(0, 20.0), speedSample(1_000, 70.0))
        assertNull(SessionPerformanceCalculator.calculate(nonzero).zeroTo60Seconds)
    }

    @Test
    fun interpolatesBothThresholdsInsideOneContiguousSampleInterval() {
        val result = SessionPerformanceCalculator.calculate(
            listOf(speedSample(0, 0.0), speedSample(2_000, 100.0))
        )

        assertEquals(1.2, result.zeroTo60Seconds!!, 0.001)
        assertEquals(0.8, result.fortyToEightySeconds!!, 0.001)
    }

    @Test
    fun computesSessionSummariesAndIdleFuelOnlyForMatchedContiguousSamples() {
        val samples = listOf(
            sample(0, "010C", 800.0), sample(0, "010D", 0.0), sample(0, "015E", 1.2),
            sample(0, "0105", 88.0), sample(0, "0142", 13.8),
            sample(1_000, "010C", 900.0), sample(1_000, "010D", 0.0), sample(1_000, "015E", 1.2),
            sample(1_000, "0105", 92.0), sample(1_000, "0142", 14.0),
            sample(7_000, "010C", 1_000.0), sample(7_000, "010D", 0.0), sample(7_000, "015E", 2.0)
        )

        val result = SessionPerformanceCalculator.calculate(samples)

        assertEquals(850.0, result.averageRpm!!, 0.001)
        assertEquals(0.0, result.averageSpeedKmh!!, 0.001)
        assertEquals(88.0, result.minimumCoolantC!!, 0.001)
        assertEquals(92.0, result.maximumCoolantC!!, 0.001)
        assertEquals(13.8, result.minimumVoltageV!!, 0.001)
        assertEquals(14.0, result.maximumVoltageV!!, 0.001)
        assertEquals(1.0, result.idleDurationSeconds!!, 0.001)
        assertEquals(1.2 / 3600.0, result.idleFuelLiters!!, 0.000001)
    }

    private fun speedSample(elapsed: Long, speed: Double) = TelemetrySampleEntity(
        sessionId = 1,
        vehicleId = "vehicle",
        timestampUtc = elapsed,
        elapsedRealtimeMillis = elapsed,
        pid = "010D",
        name = "Vehicle Speed",
        value = speed,
        unit = "km/h",
        rawResponse = "ECU data",
        quality = "valid",
        source = "ecu",
        ecuId = null
    )

    private fun sample(elapsed: Long, pid: String, value: Double) = TelemetrySampleEntity(
        sessionId = 1,
        vehicleId = "vehicle",
        timestampUtc = elapsed,
        elapsedRealtimeMillis = elapsed,
        pid = pid,
        name = pid,
        value = value,
        unit = "",
        rawResponse = "ECU data",
        quality = "valid",
        source = "ecu",
        ecuId = null
    )
}
