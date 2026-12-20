package com.autodiagi.vehiclemonitor.diagnostics

import org.junit.Assert.*
import org.junit.Test

class ReportQualityTest {
    @Test fun partialCoverage() {
        val result = ReportQuality.integrate(
            (0..141).map { ReportQuality.Sample(it * 2000L, 1.03 * 3600 / 282) },
            336000, 3000)
        assertEquals(282000L, result.coveredMs)
        assertEquals(83.9285714286, result.percent!!, 0.00001)
        assertEquals(1.03, result.speedDistanceKm!!, 0.00001)
    }
    @Test fun gapsNotBridged() {
        val result = ReportQuality.integrate(listOf(
            ReportQuality.Sample(0, 0.0), ReportQuality.Sample(1000, 36.0),
            ReportQuality.Sample(10000, 36.0)), 10000, 2000)
        assertEquals(1000L, result.coveredMs)
        assertEquals(18.0, result.weightedMean!!, 0.00001)
        assertEquals(0.005, result.speedDistanceKm!!, 0.00001)
    }
    @Test fun noCoverageFromOneSample() {
        assertNull(ReportQuality.integrate(listOf(ReportQuality.Sample(0, 36.0)), 1000, 2000).speedDistanceKm)
    }
    @Test fun scanFailureNotZeroCodes() {
        assertEquals(ReportQuality.ScanState.UNVERIFIED, ReportQuality.scanState(true, false, false, emptyList()))
        assertEquals(ReportQuality.ScanState.VALID_EMPTY, ReportQuality.scanState(true, false, true, emptyList()))
    }
    @Test fun oxygenTrimSentinel() {
        val o2 = ReportQuality.oxygenSensor(listOf(126, 255))!!
        assertEquals(0.63, o2.volts, 0.00001)
        assertNull(o2.trimPercent)
        assertEquals(-12.5, ReportQuality.oxygenSensor(listOf(126,112))!!.trimPercent!!, 0.00001)
    }
    @Test fun rawMode06() {
        val m = ReportQuality.mode06Record(listOf(2,154,11,2,231,0,0,4,246))!!
        assertEquals(743, m.value)
        assertEquals(1270, m.max)
        assertNull(ReportQuality.mode06Record(listOf(2,154,11)))
    }
    @Test fun rawPids() {
        assertEquals(100.0, ReportQuality.throttleB(listOf(255))!!, 0.00001)
        assertEquals(setOf(ReportQuality.OxygenPosition(1,1), ReportQuality.OxygenPosition(1,2)),
            ReportQuality.oxygenPresence(listOf(3)))
        assertNotNull(ReportQuality.driveCycle(listOf(0,1,2,3)))
        assertNull(ReportQuality.driveCycle(listOf(0,1,2)))
    }
    @Test fun captureIsNotDecode() {
        val a = ReportQuality.Acquisition(250, mapOf(
            ReportQuality.ReplyStatus.DECODED to 3,
            ReportQuality.ReplyStatus.RAW_ONLY to 3,
            ReportQuality.ReplyStatus.TIMEOUT to 244))
        assertEquals(6, a.valid)
        assertEquals(3, a.decoded)
        assertEquals(244, a.unusable)
        assertEquals(2.4, a.successPercent!!, 0.00001)
    }
}
