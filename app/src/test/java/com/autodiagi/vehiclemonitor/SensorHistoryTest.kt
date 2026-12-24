package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.obd.SensorReading
import com.autodiagi.vehiclemonitor.service.TimedSensorReading
import com.autodiagi.vehiclemonitor.ui.screens.sensorHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorHistoryTest {
    private val misfire = "Drive cycle · spark · Misfire"
    private val components = "Drive cycle · spark · Components"
    private fun sample(name: String, value: Float, pid: String = "0141") =
        TimedSensorReading(SensorReading(pid, name, value, "readiness"), 0, 50, "")

    @Test fun monitorSelectionIsIndependentOfPublicationOrder() {
        val first = listOf(sample(misfire, 0f))
        val second = listOf(sample(components, 1f))
        val histories = mapOf(misfire to first, components to second)
        assertEquals(second, sensorHistory(histories, "0141", components))
        assertEquals(first, sensorHistory(histories, "0141", misfire))
        assertTrue(sensorHistory(histories, "0141", null).isEmpty())
    }

    @Test fun missingMonitorDoesNotFallBackToAnotherMonitor() {
        val histories = mapOf(misfire to listOf(sample(misfire, 0f)))
        assertTrue(sensorHistory(histories, "0141", components).isEmpty())
        assertTrue(sensorHistory(histories, "0105", misfire).isEmpty())
    }

    @Test fun unnamedDialSelectsItsUniqueSeries() {
        val coolant = listOf(sample("Coolant", 93f, "0105"))
        assertEquals(coolant, sensorHistory(mapOf("Coolant" to coolant), "0105", null))
    }
}
