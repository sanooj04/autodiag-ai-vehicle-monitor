package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.*
import com.autodiagi.vehiclemonitor.billing.*
import com.autodiagi.vehiclemonitor.data.*
import com.autodiagi.vehiclemonitor.obd.*
import com.autodiagi.vehiclemonitor.service.canRecord
import com.autodiagi.vehiclemonitor.ui.screens.privateSummary
import org.junit.Assert.*
import org.junit.Test

class ProductionReadinessTest {
    @Test fun transportsShareStrictCommandValidation() {
        for (command in listOf("010C","020C00","0600","0902","ATSP0","07","0A"))
            assertTrue(com.autodiagi.vehiclemonitor.obd.transport.allowedAdapterRequest(command))
        for (command in listOf("01","010C\r04","00","020D01","ATSH","2201\n"))
            assertFalse(com.autodiagi.vehiclemonitor.obd.transport.allowedAdapterRequest(command))
    }
    @Test fun proNeverGatesOwnerAccess() {
        assertEquals("autodiag_pro_annually",PRO_ID)
        for (feature in Feature.entries) {
            assertEquals(feature != Feature.TANK_TREND,Entitlements(pending=true).allows(feature))
            assertTrue(Entitlements(ownsPro=true).allows(feature))
        }
        assertFalse(qualifies(listOf(PRO_ID),false,true))
        assertFalse(qualifies(listOf(PRO_ID),true,false))
        assertFalse(qualifies(listOf("another"),true,true))
        assertTrue(qualifies(listOf(PRO_ID),true,true))
    }

    @Test fun freezeRequiresSameFrameAndResponder() {
        val providers = FreezeFrame.providers("7E80742000000100000",12)
        assertEquals(setOf("7E8"),providers)
        assertTrue(FreezeFrame.describe("7E805420C000FA0",12,providers)!!.contains("1000"))
        assertNull(FreezeFrame.describe("7E905420C000FA0",12,providers))
        assertNull(FreezeFrame.describe("7E805420C010FA0",12,providers))
        assertTrue(FreezeFrame.describe("4202000301",2,setOf(null))!!.contains("P0301"))
        assertTrue(codeMeaning("P0301").contains("Cylinder 1"))
        assertTrue(codeMeaning("P1999").contains("manual"))
        assertNull(readinessSummary("NO DATA"))
        assertTrue(readinessSummary("410181110000")!!.contains("0/1"))
    }

    @Test fun partialFillsAndCurrencyIsolation() {
        fun fill(km: Double, liters: Double, full: Boolean) =
            FillUp(0,"a",0,km,liters,3.0,"AED",full)
        val first = fill(100.0,55.0,true)
        val mid = fill(200.0,10.0,false)
        val last = fill(500.0,30.0,true).copy(indicated=32.0)
        val period = tankPeriods(listOf(last,mid,first)).single()
        assertEquals(10.0,period.economy,0.001)
        assertEquals(120.0,period.cost!!,0.001)
        assertEquals(1.25,period.factor!!,0.001)
        assertNull(tankPeriods(listOf(first,mid.copy(currency="USD"),last)).single().cost)
        assertTrue(tankPeriods(listOf(first,mid)).isEmpty())
        assertTrue(runCatching { tankPeriods(listOf(first,last.copy(vehicleId="b"))) }.isFailure)
    }

    @Test fun persistentIdleNeedsIndependentEarlierSessions() {
        fun row(i: Int) = SessionEvidence(RecordingSessionEntity(i.toLong(),"a",i.toLong(),null,1000,
            "completed",0.0,null,0.0,0.0),List(8) { if (i < 5) 800f else 1020f },0.0,null,null)
        val all = (0..7).map(::row)
        assertTrue(idleComparison(all).contains("Persistently higher"))
        assertTrue(idleComparison(all.dropLast(1)).contains("learning"))
        assertTrue(idleComparison(all.dropLast(1)+row(7).copy(warmIdle=List(8){800f})).contains("No consistent"))
    }

    @Test fun privacyStorageAndLatencyLimits() {
        val clean = privateSummary("1HGCM82633A004352 00:11:22:33:44:55 12345678-1234-1234-1234-123456789abc P0301")
        assertEquals("[VIN removed] [adapter removed] [ID removed] P0301",clean)
        assertFalse(canRecord(1024))
        assertTrue(canRecord(64L*1024*1024))
        val pacing = PollPacing()
        assertEquals(100L,pacing.cyclePauseMs)
        repeat(5) { pacing.observe(RequestResult(1,"010D","",com.autodiagi.vehiclemonitor.diagnostics.ReportQuality.ReplyStatus.TIMEOUT,0,4000)) }
        assertEquals(450L,pacing.cyclePauseMs)
        assertEquals(1,pacing.secondaryCount)
    }
}
