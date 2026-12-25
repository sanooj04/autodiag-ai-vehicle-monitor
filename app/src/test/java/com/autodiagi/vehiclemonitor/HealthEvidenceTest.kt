package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.*
import com.autodiagi.vehiclemonitor.data.*
import org.junit.Assert.*
import org.junit.Test

class HealthEvidenceTest {
    private val drive = RecordingSessionEntity(1, "Honda", 0, 10000, 10000, "interrupted", 0.4, null, 5.0, 0.0)
    private val idle = drive.copy(id = 2, distanceKm = 0.0, status = "completed")
    private val cycle = listOf(HealthPoint("010C", 920.0, 0), HealthPoint("010D", 0.0, 250),
        HealthPoint("0105", 82.0, 1400))

    @Test fun reportIncludesInterruptedAndKeepsVehicleScope() {
        val rows = listOf(drive, idle.copy(distanceKm = 1.35), drive.copy(vehicleId = "Other"),
            drive.copy(status = "recording"), drive.copy(distanceKm = null))
        assertEquals(1.75, savedDistanceKm(savedEvidence(rows, "Honda"))!!, 0.00001)
        assertNull(savedDistanceKm(emptyList()))
        val sessions = listOf(drive, idle, drive.copy(vehicleId = "Other"), idle.copy(status = "recording"))
        assertEquals(listOf(drive, idle), savedEvidence(sessions, "Honda"))
        assertTrue(savedEvidence(sessions, null).isEmpty())
        assertTrue(sessionEvidence(drive, cycle).moving)
        assertFalse(sessionEvidence(idle, cycle).moving)
    }

    @Test fun asynchronousReadingsQualifyOncePerCycle() {
        val readings = (0..5).flatMap { i -> cycle.map { it.copy(elapsedRealtimeMillis = it.elapsedRealtimeMillis + i * 4000) } }
        val warm = sessionEvidence(idle, readings).warmIdle
        assertEquals(6, warm.size)
        assertNotNull(VehicleBaselineEngine().calculateBaseline(List(5) { warm }.flatten(), 5))
        assertNull(VehicleBaselineEngine().calculateBaseline(List(5) { warm }.flatten(), 4))
    }

    @Test fun mismatchedCyclesAndInvalidIdleConditionsExcluded() {
        for (points in listOf(cycle.take(2) + cycle.last().copy(elapsedRealtimeMillis = 3001),
            cycle.take(2) + cycle.first().copy(elapsedRealtimeMillis = 900) + cycle.last(),
            cycle.map { if (it.pid == "010D") it.copy(value = 1.0) else it },
            cycle.map { if (it.pid == "010C") it.copy(value = 0.0) else it },
            cycle.take(2) + cycle.last().copy(value = 79.0))) {
            assertTrue(sessionEvidence(idle, points).warmIdle.isEmpty())
        }
    }

    @Test fun partialScanStillShowsOtherFaultsAndRemovesSupersededCodes() {
        val stored = DiagnosticScanEntity(1, "Honda", 100, "STORED", true, "P0055,C1555", "")
        val result = faultLines(listOf(stored, stored.copy(mode = "PERMANENT", successful = false),
            stored.copy(mode = "PENDING", resultSummary = "P0100"),
            stored.copy(scannedAtUtc = 50, resultSummary = "P1234"))) { "at $it" }
        assertTrue(result.contains("Stored · P0055, C1555"))
        assertTrue(result.contains("Pending · P0100"))
        assertTrue(result.contains("Permanent · Unavailable"))
        assertFalse(result.contains("P1234"))
    }
}
