package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.MaintenanceDueCalculator
import com.autodiagi.vehiclemonitor.analysis.MaintenanceStatus
import com.autodiagi.vehiclemonitor.analysis.VehicleBaselineEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaintenanceRulesTest {
    @Test
    fun baselineRequiresMultipleTripsAndSufficientSamples() {
        val engine = VehicleBaselineEngine()
        val samples = List(30) { 750f + (it % 3) }
        assertNull(engine.calculateBaseline(samples, qualifyingTripCount = 4))
        assertNull(engine.calculateBaseline(samples.take(10), qualifyingTripCount = 5))

        val baseline = engine.calculateBaseline(samples, qualifyingTripCount = 5)
        assertEquals(751f, baseline!!.baselineValue, 0.001f)
        assertFalse(engine.detectDeviation(null, baseline))
        assertTrue(engine.detectDeviation(900f, baseline))
    }

    @Test
    fun scheduleUsesFirstConfiguredDueConditionAndDoesNotInventDefaults() {
        val unconfigured = MaintenanceDueCalculator.evaluate(
            null, null, null, null, null, null, 1000, null, null
        )
        assertEquals(MaintenanceStatus.NOT_CONFIGURED, unconfigured.status)

        val dueByDistance = MaintenanceDueCalculator.evaluate(
            lastServiceDateUtc = 0,
            lastServiceOdometerKm = 10_000.0,
            lastServiceEngineHours = null,
            intervalDays = 365,
            intervalDistanceKm = 5_000.0,
            intervalEngineHours = null,
            nowUtc = 10_000,
            currentOdometerKm = 15_100.0,
            currentEngineHours = null
        )
        assertEquals(MaintenanceStatus.OVERDUE, dueByDistance.status)
        assertEquals(setOf("distance"), dueByDistance.dueBy)

        val dueByTime = MaintenanceDueCalculator.evaluate(
            lastServiceDateUtc = 0,
            lastServiceOdometerKm = null,
            lastServiceEngineHours = null,
            intervalDays = 30,
            intervalDistanceKm = null,
            intervalEngineHours = null,
            nowUtc = 30L * 86_400_000L,
            currentOdometerKm = null,
            currentEngineHours = null
        )
        assertEquals(MaintenanceStatus.DUE, dueByTime.status)
    }
}
