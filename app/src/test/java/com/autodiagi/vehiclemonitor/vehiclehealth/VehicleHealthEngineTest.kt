package com.autodiagi.vehiclemonitor.vehiclehealth

import com.autodiagi.vehiclemonitor.data.DiagnosticScanEntity
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.data.VehicleProfileEntity
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.HealthSeverity
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.OverallHealthStatus
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.VehicleHealthEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleHealthEngineTest {

    private val engine = VehicleHealthEngine()

    private val profile = VehicleProfileEntity(
        id = "v1",
        make = "Toyota",
        model = "Camry",
        year = 2020,
        engineSize = "2.5L",
        odometerKm = 50000f,
        fuelType = "Gasoline",
        transmission = "Automatic"
    )

    private fun sample(pid: String, name: String, value: Double, unit: String) = TelemetrySampleEntity(
        id = 0, sessionId = 1, vehicleId = "v1", timestampUtc = 1000, elapsedRealtimeMillis = 1000,
        pid = pid, name = name, value = value, unit = unit, rawResponse = "41", quality = "valid",
        source = "ecu", ecuId = "7E8"
    )

    @Test
    fun normalVoltageAndCoolantEvaluatesHealthy() {
        val samples = listOf(
            sample("0142", "Voltage", 14.2, "V"),
            sample("0105", "Coolant", 90.0, "°C"),
            sample("010C", "RPM", 800.0, "RPM")
        )
        val assessment = engine.assessHealth(profile, null, samples, emptyList())
        assertEquals(OverallHealthStatus.HEALTHY, assessment.overallStatus)
        assertEquals(0, assessment.criticalCount)
        assertEquals(0, assessment.warningCount)
        assertTrue(assessment.normalObservations.isNotEmpty())
    }

    @Test
    fun highCoolantEvaluatesCritical() {
        val samples = listOf(
            sample("0105", "Coolant", 112.0, "°C")
        )
        val assessment = engine.assessHealth(profile, null, samples, emptyList())
        assertEquals(OverallHealthStatus.CRITICAL, assessment.overallStatus)
        assertEquals(1, assessment.criticalCount)
        assertTrue(assessment.findings.any { it.severity == HealthSeverity.CRITICAL })
    }

    @Test
    fun activeDtcScanEvaluatesWarning() {
        val scan = DiagnosticScanEntity(
            id = 1,
            vehicleId = "v1",
            scannedAtUtc = System.currentTimeMillis(),
            mode = "STORED",
            successful = true,
            resultSummary = "P0100 - MAF Sensor",
            rawResponse = ""
        )
        val assessment = engine.assessHealth(profile, null, emptyList(), listOf(scan))
        assertEquals(OverallHealthStatus.WARNING, assessment.overallStatus)
        assertEquals(1, assessment.warningCount)
        assertTrue(assessment.findings.any { it.isDtcCode })
    }

    @Test
    fun acknowledgingFindingSubtractsFromOverallHealth() {
        val samples = listOf(
            sample("0105", "Coolant", 112.0, "°C")
        )
        val initial = engine.assessHealth(profile, null, samples, emptyList())
        assertEquals(OverallHealthStatus.CRITICAL, initial.overallStatus)
        assertEquals(1, initial.criticalCount)
        val findingId = initial.findings.first().id

        val acknowledged = engine.assessHealth(
            profile = profile,
            session = null,
            samples = samples,
            scans = emptyList(),
            acknowledgedFindingIds = setOf(findingId)
        )
        assertEquals(OverallHealthStatus.HEALTHY, acknowledged.overallStatus)
        assertEquals(0, acknowledged.criticalCount)
        assertEquals(1, acknowledged.findings.size)
        assertTrue(acknowledged.findings.first().isAcknowledged)
    }

    @Test
    fun resolvingFindingRemovesItAndClearsOverallHealth() {
        val scan = DiagnosticScanEntity(
            id = 1,
            vehicleId = "v1",
            scannedAtUtc = System.currentTimeMillis(),
            mode = "STORED",
            successful = true,
            resultSummary = "P0100 - MAF Sensor",
            rawResponse = ""
        )
        val initial = engine.assessHealth(profile, null, emptyList(), listOf(scan))
        assertEquals(OverallHealthStatus.WARNING, initial.overallStatus)
        assertEquals(1, initial.warningCount)
        val findingId = initial.findings.first().id

        val resolved = engine.assessHealth(
            profile = profile,
            session = null,
            samples = emptyList(),
            scans = listOf(scan),
            resolvedFindingIds = setOf(findingId)
        )
        assertEquals(OverallHealthStatus.HEALTHY, resolved.overallStatus)
        assertEquals(0, resolved.warningCount)
        assertTrue(resolved.findings.isEmpty())
    }
}
