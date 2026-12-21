package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.obd.*
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.*
import com.autodiagi.vehiclemonitor.ui.screens.clusterValues
import com.autodiagi.vehiclemonitor.ui.screens.milOn
import com.autodiagi.vehiclemonitor.ui.screens.fuelToDisplay
import com.autodiagi.vehiclemonitor.ui.screens.tankLevel
import com.autodiagi.vehiclemonitor.ui.screens.GaugeScale
import com.autodiagi.vehiclemonitor.ui.screens.ClusterValue
import org.junit.Assert.*
import org.junit.Test

class ClusterTest {
    @Test fun sessionSevenRpmCanConfirmRunningButMixtureMustMatchAirflow() {
        val maf = sample("0110", 17.32f, 1500).copy(ecuId = "18DAF111")
        val status = sample("0103", 2f, 2100).copy(ecuId = maf.ecuId)
        val rpm = sample("010C", 1842f, 2900).copy(ecuId = "18DAF11D")
        assertTrue(runningForMaf(maf, status, rpm))
        val live = connected(maf, status, rpm, sample("010D", 53f, 1400))
            .copy(petrolProfile = true, supportedPids = setOf("0103","0110","010C","010D"))
        assertEquals("EST-FUEL", live.clusterValues(3000)["fuel"]?.pid)
        assertFalse(runningForMaf(maf, status.copy(ecuId = rpm.ecuId), rpm))
        assertFalse(runningForMaf(maf, status, rpm.copy(elapsedRealtimeMillis = 4501)))
        assertFalse(runningForMaf(maf, status, rpm.copy(ecuId = "7E8")))
        assertFalse(runningForMaf(maf, status, rpm.copy(reading = rpm.reading.copy(value = 0f))))
        assertFalse(runningForMaf(maf, status.copy(reading = status.reading.copy(value = 4f)), rpm))
    }
    @Test fun homeOnlyShowsCurrentlyReportedTiresOfActiveVehicle() {
        fun tire(pid: String, value: Float) = TimedSensorReading(SensorReading(pid,pid,value,"kPa"),0,50,"")
        val left = tire("TPMS-1", 220f)
        val state = connected(left, tire("TPMS-2", 230f), tire("TPMS-3", Float.NaN),
            sample("010B", 38f, 50)).copy(vehicleId = "vehicle")
        assertEquals(2, state.homePressures("vehicle", 200).size)
        assertEquals(listOf(left), state.withoutMissingTires(listOf(left)).homePressures("vehicle", 200))
        assertTrue(state.withoutMissingTires(emptyList()).homePressures("vehicle", 200).isEmpty())
        assertTrue(state.homePressures("vehicle", 35051).isEmpty())
        assertTrue(state.homePressures("other", 200).isEmpty())
        assertTrue(state.copy(connectionState = ConnectionState.DISCONNECTED).homePressures("vehicle", 200).isEmpty())
    }
    @Test fun garageSelectionCannotBeOverriddenByAnotherVin() {
        assertTrue(vinConflict("a", "VIN-A", "VIN-B", "b"))
        assertTrue(vinConflict("a", null, "VIN-B", "b"))
        assertTrue(vinConflict("a", "VIN-A", "VIN-B", null))
        assertFalse(vinConflict("a", "vin-a", "VIN-A", "a"))
        assertFalse(vinConflict("a", "VIN-A", null, null))
        assertFalse(vinConflict("a", null, "VIN-A", null))
    }

    @Test fun changingVehicleHidesOldTelemetryAndScanState() {
        val state = connected(sample("010C", 1000f, 0)).copy(vehicleId = "one",
            activeSessionId = 81, lastDiagnosticAtUtc = 123, supportedPids = setOf("010C"))
        assertSame(state, state.forVehicle("one"))
        for (id in listOf("two", null)) {
            val other = state.forVehicle(id)
            assertTrue(other.readings.isEmpty())
            assertTrue(other.readingHistory.isEmpty())
            assertTrue(other.supportedPids.isEmpty())
            assertNull(other.activeSessionId)
            assertNull(other.lastDiagnosticAtUtc)
        }
    }
    @Test fun tirePressureNeedsExplicitProfileAndExactReply() {
        assertNull(TirePressureProfile.parse(""))
        assertNull(TirePressureProfile.parse("7E8 1234 2\\rATZ"))
        val spec = TirePressureProfile.parse("18DAF111 1234 2")!!
        assertEquals("221234", spec.command)
        assertEquals(listOf(220f,222f,224f), spec.decode("18DAF111076212346E6F70FF").map { it.value })
        assertTrue(spec.decode("18DAF11D076212346E6F7071").isEmpty())
        assertTrue(spec.decode("18DAF111076212356E6F7071").isEmpty())
        assertTrue(spec.decode("NO DATA").isEmpty())
    }
    @Test fun lastFuelIsBoundedAndNeverChangesUnits() {
        val idle = mapOf("010D" to ClusterValue(0f,false,"010D"))
        val last = fuelToDisplay(idle + ("fuel" to ClusterValue(1.9f,false,"EST-FUEL", 100)), null, 100)
        assertTrue(fuelToDisplay(idle, last, 15000)!!.reading.held)
        assertNull(fuelToDisplay(idle, last, 30101))
        assertNull(fuelToDisplay(idle + ("010D" to ClusterValue(12f,false,"010D")), last, 200))
        assertNull(fuelToDisplay(emptyMap(), last, 200))
    }

    @Test fun idleSmoothingDoesNotDelayRedZoneOrStop() {
        fun rpm(next: Float) = connected(sample("010C", 900f, 0), sample("010C", next, 800))
            .clusterValues(900)["010C"]!!.value
        assertEquals(925f, rpm(950f))
        assertEquals(0f, rpm(0f))
        assertEquals(6500f, rpm(6500f))
    }
    @Test fun slowFuelUpdatesKeepLastMatchedPairUntilModeChange() {
        val rows = arrayOf(sample("010D", 40f, 0), sample("015E", 4f, 100),
            sample("010D", 60f, 4000))
        val held = connected(*rows).clusterValues(4000)["fuel"]!!
        assertTrue(held.held)
        assertEquals(10f, held.value)
        assertNull(connected(*rows, sample("010D", 0f, 5000)).clusterValues(5000)["fuel"])
        assertNull(connected(*rows).clusterValues(10200)["fuel"])
    }

    @Test fun petrolOnlyDisplayFallbackUsesMatchingAirflowAndRunningEngine() {
        val rows = arrayOf(sample("010D", 0f, 1000), sample("0110", 3f, 1100), sample("010C", 850f, 1200))
        val state = connected(*rows)
        assertNull(state.clusterValues(1300)["fuel"])
        val petrol = state.copy(petrolProfile = true)
        assertEquals("EST-FUEL", petrol.clusterValues(1300)["fuel"]!!.pid)
        assertNull(petrol.copy(supportedPids = setOf("0103")).clusterValues(1300)["fuel"])
        assertNull(connected(*rows, sample("010C", 0f, 1400)).copy(petrolProfile = true).clusterValues(1500)["fuel"])
        assertTrue(petrol.readings.values.none { it.reading.pid == "EST-FUEL" })
    }

    @Test fun manifoldEstimateRequiresDisplacementAndSameEcu() {
        val rows = arrayOf(sample("010D", 0f, 1000), sample("010B", 35f, 1100),
            sample("010C", 850f, 1200), sample("010F", 30f, 1300))
        val state = connected(*rows).copy(petrolProfile = true)
        assertNull(state.clusterValues(1400)["fuel"])
        assertEquals(2.4, engineLiters("2400 cc")!!, 0.001)
        assertNull(engineLiters("V6"))
        val configured = state.copy(displacementLiters = engineLiters("2.4 L"))
        // At 35 kPa and 30 C the density is 0.4023 g/L. Air volume is 816 L/min.
        assertEquals(1.80f, configured.clusterValues(1400)["fuel"]!!.value, 0.01f)
        assertNull(configured.copy(readings = state.readings + ("010F" to rows.last().copy(ecuId = "7E9")))
            .clusterValues(1400)["fuel"])
    }
    @Test fun onlyFreshMilBitLightsCheckEngine() {
        val lamp = TimedSensorReading(SensorReading("0101","MIL",1f,"boolean"),0,0,"")
        val on = connected(lamp)
        assertTrue(on.milOn(10))
        assertFalse(on.milOn(10001))
        assertFalse(on.copy(connectionState = ConnectionState.DISCONNECTED).milOn(10))
        assertFalse(connected(lamp.copy(reading = lamp.reading.copy(unit = "count"))).milOn(10))
        assertFalse(connected(lamp.copy(reading = lamp.reading.copy(value = 0f))).copy(
            diagnosticCodes = listOf(DiagnosticTroubleCode("P0301", DiagnosticMode.STORED, null))).milOn(10))
    }
    @Test fun clockUsesLocalMidnightAndDeviceTimeFormat() {
        val dubai = java.time.ZoneId.of("Asia/Dubai")
        val midnight = java.time.Instant.parse("2026-12-19T20:00:00Z").toEpochMilli()
        fun at(ms: Long, use24: Boolean) = com.autodiagi.vehiclemonitor.ui.screens.clusterClockText(
            ms, dubai, java.util.Locale.US, use24)
        assertEquals("Dec 19, 2026" to "23:59", at(midnight - 1, true))
        assertEquals("Dec 20, 2026" to "00:00", at(midnight, true))
        assertEquals("12:00 AM", at(midnight, false).second)
        assertEquals("12:00 PM", at(midnight + 43_200_000L, false).second)
    }

    @Test fun fuelLeftIsMeasuredAndLitersRequireMatchingProfile() {
        val state = connected(sample("012F", 25f, 100)).copy(vehicleId = "car", supportedPids = setOf("012F"))
        assertEquals(25.0, state.tankLevel(101, null, null)!!.percent, 0.001)
        assertEquals(12.5, state.tankLevel(101, "car", 50.0)!!.liters!!, 0.001)
        assertNull(state.tankLevel(101, "other", 50.0)!!.liters)
        assertNull(state.tankLevel(101, "car", 0.0)!!.liters)
        assertNull(state.tankLevel(15101, "car", 50.0))
        assertNull(state.copy(supportedPids = emptySet()).tankLevel(101, "car", 50.0))
        assertNull(state.copy(connectionState = ConnectionState.DISCONNECTED).tankLevel(101, "car", 50.0))
    }

    @Test fun fuelLeftRejectsBadSamplesButPreservesEmptyTank() {
        fun level(value: Float) = connected(sample("012F", value, 0))
            .copy(supportedPids = setOf("012F")).tankLevel(100, null, null)
        assertNull(level(Float.NaN))
        assertNull(level(-1f))
        assertNull(level(101f))
        assertEquals(0.0, level(0f)!!.percent, 0.001)
    }

    private fun sample(pid: String, v: Float, ms: Long) =
        TimedSensorReading(SensorReading(pid, pid, v, ""), ms, ms, "")

    private fun connected(vararg samples: TimedSensorReading) = ObdServiceState(
        connectionState = ConnectionState.ECU_CONNECTED,
        readings = samples.associateBy { it.reading.name },
        readingHistory = samples.groupBy { it.reading.name }
    )

    @Test fun briefGapAndDisconnect() {
        val state = connected(sample("010C", 1000f, 0), sample("010D", 0f, 0), sample("EST-FUEL", 2f, 0))
        assertTrue(state.clusterValues(6000)["010C"]!!.held)
        assertTrue(state.clusterValues(6000)["fuel"]!!.held)
        assertTrue(state.clusterValues(10001).isEmpty())
        assertTrue(state.copy(connectionState = ConnectionState.DISCONNECTED).clusterValues(100).isEmpty())
    }

    @Test fun idleAverageAndMovingEconomy() {
        val stale = connected(sample("010D", 0f, 0), sample("EST-FUEL", 3f, 5000))
        assertNull(stale.clusterValues(5000)["fuel"])
        val idle = connected(sample("010D", 0f, 4900), sample("EST-FUEL", 10f, 0),
            sample("EST-FUEL", 1f, 3000), sample("EST-FUEL", 3f, 5000))
        assertEquals(2f, idle.clusterValues(5000)["fuel"]!!.value)
        val moving = connected(sample("010D", 0f, 0), sample("015E", 1f, 200),
            sample("010D", 40f, 1000), sample("015E", 4f, 1100))
        assertEquals(10f, moving.clusterValues(1100)["fuel"]!!.value)
        assertNull(connected(sample("010D", 20f, 0), sample("015E", 0f, 0)).clusterValues(0)["fuel"])
    }

    @Test fun coreRepeatsAndSecondarySensorsRotate() {
        val plan = RecordingPlan(SensorDecoder.knownPids())
        val seen = mutableSetOf<String>()
        do {
            val batch = plan.nextLiveBatch(true)
            assertTrue(batch.containsAll(listOf("010C", "010D", "0110")))
            assertTrue(batch.size <= 11)
            seen.addAll(batch)
        } while (!plan.completedSweep)
        assertTrue(seen.containsAll(plan.decoded))
    }
    @Test fun warningRangesMatchDigitalThresholds() {
        for ((scale, start) in listOf(GaugeScale.Speed to 16, GaugeScale.Engine to 26, GaugeScale.Coolant to 24)) {
            val atLimit = ClusterValue(scale.limit, false, "")
            assertFalse(scale.redSegment(start - 1))
            assertTrue(scale.redSegment(start))
            assertFalse(scale.high(atLimit.copy(value = scale.limit - 1)))
            assertTrue(scale.high(atLimit))
            assertTrue(scale.high(atLimit.copy(value = scale.maximum)))
            assertFalse(scale.high(atLimit.copy(held = true)))
            assertFalse(scale.high(null))
        }
    }
}
