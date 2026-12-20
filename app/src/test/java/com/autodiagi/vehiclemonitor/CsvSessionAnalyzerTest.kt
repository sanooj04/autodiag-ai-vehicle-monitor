package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.CsvSessionAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvSessionAnalyzerTest {
    @Test
    fun summarizesValidatedRowsAndExcludesDuplicatesAndInvalidQuality() {
        val report = CsvSessionAnalyzer.analyze(
            "timestamp_utc,elapsed_realtime_ms,pid,name,value,unit,quality,source\n" +
                "1000,10,010C,Engine RPM,1000,RPM,valid,ecu\n" +
                "1000,10,010C,Engine RPM,1000,RPM,valid,ecu\n" +
                "2000,20,010C,Engine RPM,1200,RPM,stale,ecu\n"
        )
        assertEquals(1, report.rowsAccepted)
        assertEquals(1, report.duplicateRows)
        assertEquals(1, report.rowsRejected)
        assertEquals(1000.0, report.summaries.single().mean, 0.0)
        assertTrue(report.warnings.isNotEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingRequiredColumns() {
        CsvSessionAnalyzer.analyze("pid,value\n010C,1000")
    }

    @Test
    fun computesPerPidCoverageAndMatchedIdleAnalysisWithoutCrossingSessions() {
        val header = "timestamp_utc,elapsed_realtime_ms,session_id,pid,name,value,unit,quality,source\n"
        val rows = listOf(
            "1000,0,s1,010C,Engine RPM,800,RPM,valid,ecu",
            "1000,0,s1,010D,Vehicle Speed,0,km/h,valid,ecu",
            "1000,0,s1,015E,Fuel Rate,1,L/h,valid,ecu",
            "2000,1000,s1,010C,Engine RPM,900,RPM,valid,ecu",
            "2000,1000,s1,010D,Vehicle Speed,1,km/h,valid,ecu",
            "2000,1000,s1,015E,Fuel Rate,2,L/h,valid,ecu",
            "3000,2000,s1,010C,Engine RPM,900,RPM,valid,ecu",
            "3000,2000,s1,010D,Vehicle Speed,2,km/h,valid,ecu",
            "3000,2000,s1,015E,Fuel Rate,3,L/h,valid,ecu"
        ).joinToString("\n")

        val report = CsvSessionAnalyzer.analyze(header + rows)
        val speed = report.summaries.single { it.pid == "010D" }

        assertEquals(2.0, report.timeSpanSeconds!!, 0.001)
        assertEquals(1.0, speed.measuredRateHz!!, 0.001)
        assertEquals(2.0, speed.coverageSeconds, 0.001)
        // The second sample is moving at 1 km/h. No stationary interval was observed.
        org.junit.Assert.assertNull(report.idleDurationSeconds)
        org.junit.Assert.assertNull(report.idleFuelLiters)
        assertEquals(1.0, report.speedFuelRateCorrelation!!, 0.001)
    }

    @Test
    fun rejectsRowsWithIncorrectFieldCountAndExcludesUnexpectedCoreUnits() {
        val report = CsvSessionAnalyzer.analyze(
            "timestamp_utc,elapsed_realtime_ms,pid,name,value,unit,quality,source\n" +
                "1000,10,010D,Vehicle Speed,10,mph,valid,ecu\n" +
                "2000,20,010C,Engine RPM,900,RPM,valid,ecu,extra\n"
        )

        assertEquals(1, report.rowsAccepted)
        assertEquals(1, report.rowsRejected)
        assertTrue(report.speedFuelRateCorrelation == null)
        assertTrue(report.warnings.any { it.contains("unexpected units") })
    }
}
