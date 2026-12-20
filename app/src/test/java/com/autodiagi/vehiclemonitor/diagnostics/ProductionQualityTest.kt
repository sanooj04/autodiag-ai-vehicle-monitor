package com.autodiagi.vehiclemonitor.diagnostics

import com.autodiagi.vehiclemonitor.analysis.*
import com.autodiagi.vehiclemonitor.data.*
import com.autodiagi.vehiclemonitor.obd.*
import com.autodiagi.vehiclemonitor.diagnostics.ReportQuality.ReplyStatus.*
import org.junit.Assert.*
import org.junit.Test
import com.autodiagi.vehiclemonitor.obd.transport.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import java.io.StringWriter
import java.net.SocketTimeoutException

class ProductionQualityTest {
    @Test fun sessionTenLate29BitResponderNeedsItsOwnSupportPage() = runTest {
        var late = false
        val transport = object : ObdTransport {
            override val connectionState = MutableStateFlow(ConnectionState.ECU_CONNECTED)
            override suspend fun connect(address: String, port: Int) = true
            override suspend fun disconnect() {}
            override fun isConnected() = true
            override suspend fun sendCommand(command: String) = when (command) {
                "ATI" -> "ELM327"
                "ATDPN" -> "A7"
                "0100" -> if (late) "18DAF1110641002039000055" else "18DAF11D0641000038000055"
                "010B" -> "18DAF11103410B2655555555"
                "010D" -> "18DAF11103410D0055555555"
                else -> "OK"
            }
        }
        val engine = Elm327Engine(transport)
        assertTrue(engine.initialize())
        assertFalse(engine.supports("0110"))
        assertEquals("", engine.queryPid("010B"))
        assertTrue(engine.needsDiscovery)
        late = true
        assertTrue(engine.refreshSupport())
        assertTrue(engine.supports("0110"))
        assertEquals(2, engine.supportByEcu().size)
        assertEquals(38f, SensorDecoder.decode("010B", engine.queryPid("010B"))!!.value)
        assertEquals(0f, SensorDecoder.decode("010D", engine.queryPid("010D"))!!.value)
        assertFalse(engine.needsDiscovery)
    }
    @Test fun retryCriticalSensorsWithinOneSecondAfterRepeatedNoData() {
        val pacing = PollPacing()
        repeat(8) { pacing.observe(RequestResult(it.toLong(), "010C", "", NO_DATA, 1000, 100)) }
        assertTrue(pacing.ready("010C", 2000))
    }

    @Test fun delayedEngineBitmapAndSeparateNegativeResponse() = runTest {
        var pages = 0
        val transport = object : ObdTransport {
            override val connectionState = MutableStateFlow(ConnectionState.ECU_CONNECTED)
            override suspend fun connect(address: String, port: Int) = true
            override suspend fun disconnect() {}
            override fun isConnected() = true
            override suspend fun sendCommand(command: String) = when (command) {
                "ATI" -> "ELM327"
                "ATDPN" -> "A6"
                "0100" -> when (++pages) {
                    1 -> "410000180000"
                    2 -> "7E906410000080000"
                    else -> "7E806410000110000"
                }
                "010C" -> "7E804410C0FA0\r7E9037F0111"
                else -> "OK"
            }
        }
        val engine = Elm327Engine(transport)
        assertTrue(engine.initialize())
        assertTrue(engine.supportedPids().containsAll(setOf("010C", "010D", "0110")))
        assertEquals(1000f, SensorDecoder.decode("010C", engine.queryPid("010C"))!!.value)
    }
    private fun point(pid: String, t: Long, value: Double) =
        TelemetrySampleEntity(0, 5, "synthetic", t, t, pid, pid, value, if (pid == "010D") "km/h" else "L/h",
            "", "valid", "ecu", "7E8")

    @Test fun perEcuSupportAndTerminalAccounting() = runTest {
        val events = mutableListOf<RequestResult>()
        var headers = false
        val commands = mutableListOf<String>()
        val transport = object : ObdTransport {
            override val connectionState = MutableStateFlow(ConnectionState.ECU_CONNECTED)
            override suspend fun connect(address: String, port: Int) = true
            override suspend fun disconnect() {}
            override fun isConnected() = true
            override suspend fun sendCommand(command: String): String {
                commands += command
                return when (command) {
                    "ATI" -> "ELM327"
                    "ATDPN" -> "A6"
                    "ATH1" -> { headers = true; "OK" }
                    "0100" -> if (headers) "7E806410000100000\r7E906410000080000" else "410000180000"
                    "010C" -> "7E904410C0100"
                    "010D" -> throw SocketTimeoutException()
                    "07" -> "7E8024700"
                    else -> "OK"
                }
            }
        }
        val engine = Elm327Engine(transport) { events += it }
        assertTrue(engine.initialize())
        assertEquals(setOf("010C"),engine.supportByEcu()["7E8"])
        assertEquals("",engine.queryPid("010C"))
        assertEquals(MALFORMED,events.last().status)
        assertTrue(engine.scanTroubleCodes(DiagnosticMode.PENDING) is DiagnosticScanResult.Failed)
        assertTrue(runCatching { engine.queryPid("010D") }.isFailure)
        assertEquals(TIMEOUT,events.last().status)
        assertTrue(runCatching { engine.queryPid("0107") }.isFailure)
        assertEquals(commands,events.map { it.command })
        assertFalse(commands.contains("04"))
        assertTrue(DiagnosticParser.parse("4300555555", DiagnosticMode.STORED,true) is DiagnosticScanResult.Failed)
    }

    @Test fun transportAndAdapterOutcomes() {
        assertEquals(TIMEOUT, classifyReply("010D", "", SocketTimeoutException()))
        assertEquals(TRANSPORT_ERROR, classifyReply("010D", "", java.io.IOException()))
        assertEquals(NO_DATA, classifyReply("010D", "NO DATA"))
        assertEquals(ADAPTER_ERROR, classifyReply("010D", "?"))
        assertEquals(UNSUPPORTED, classifyReply("010D", "7F 01 11"))
        assertEquals(NEGATIVE_RESPONSE, classifyReply("010D", "7F 01 78"))
        assertEquals(MALFORMED, classifyReply("010D", "41 0C 00"))
        assertEquals(RAW_ONLY, classifyReply("015B", "41 5B 20"))
        assertEquals(DECODED, classifyReply("010D", "41 0D 10"))
        val pacing = PollPacing()
        repeat(2) { pacing.observe(RequestResult(it.toLong(),"010D","",NO_DATA,1000,450)) }
        assertFalse(pacing.ready("010D",1200))
        assertTrue(pacing.ready("010D",6000))
    }

    @Test fun segmentedHeadersAndPartialScans() {
        val first = "7E8 10 0A 46 02 9A 0B 02 E7"
        val last = "7E8 21 00 00 04 F6 55 55 55"
        assertTrue(ObdResponseParser.frames(first).isEmpty())
        assertTrue(ObdResponseParser.frames("$first\r" + last.replace("21","22")).isEmpty())
        assertTrue(ObdResponseParser.frames("$first\r" + last.replace("7E8","7E9")).isEmpty())
        val frames = ObdResponseParser.frames("$first\r7E9 02 47 00\r$last")
        assertEquals(2,frames.size)
        assertEquals(0xF6,frames.first().data.last())
        assertEquals("18DAF110",ObdResponseParser.frames("18DAF11003410D2355555555").single().header)
        val pending = DiagnosticMode.PENDING
        for (bad in listOf("47","7E8 02 47 00\r7E9 03 47","47 00\r7F 07 11","7E8 04 47 02 01 33","NO DATA","7E8 03 47 00 55"))
            assertTrue(bad, DiagnosticParser.parse(bad,pending) is DiagnosticScanResult.Failed)
        val multi = DiagnosticParser.parse("7E8 02 47 00\r7E9 04 47 01 01 33",pending) as DiagnosticScanResult.Success
        assertEquals(setOf("7E8","7E9"),multi.responders)
        assertEquals("7E9",multi.codes.single().ecu)
    }

    @Test fun snapshotMappingsAndUnsupported() {
        assertEquals(1,SensorDecoder.decodeAll("0115","41157EFF").size)
        assertEquals(100f,SensorDecoder.decode("0147","4147FF")!!.value)
        assertTrue(SensorDecoder.decode("0113","411311")!!.name.contains("B2S1"))
        assertTrue(SensorDecoder.decode("0141","414100080800")!!.name.contains("Boost"))
        assertEquals(0f,SensorDecoder.decode("0141","414100000808")!!.value)
        assertNull(SensorDecoder.decode("0141","4141000008"))
        assertNull(SensorDecoder.supportedPids("41000000000100"))
        assertNull(SensorDecoder.decode("010D","410D0011"))
        assertEquals(1f,SensorDecoder.decode("0134","413480008000")!!.value)
    }

    @Test fun overlapRejectsGapsStaleValuesAndConflictingDuplicates() {
        val speed = (0L..12000L step 2000L).map { point("010D",it,60.0) }
        val fuel = speed.map { point("015E",it.elapsedRealtimeMillis+300,4.0) }
        val result = matchedEconomy((speed + fuel).reversed())!!
        assertEquals(11.7 * 60 / 3600, result.distance, 0.00001)
        assertNull(matchedEconomy(speed + fuel.take(2)))
        assertNull(matchedEconomy(speed + fuel, 30000))
        assertNull(matchedEconomy(speed.take(2) + fuel.take(2)))
        assertNull(nearby(speed,16000))
        assertEquals(6,series(speed+speed[0]+speed[1].copy(value=0.0),"010D").size)
        val timed = TripAccumulator(5000)
        timed.addTimed(0,300,100,36.0,250,4.0)
        timed.addTimed(900,1800,1100,36.0,1750,4.0)
        assertEquals(0.01,timed.totals().distanceKm,0.00001)
        assertEquals(1.5,timed.totals().fuelCoverageSeconds,0.00001)
    }

    @Test fun auditCsvDoesNotDoubleCount() {
        val evidence = listOf(RecordingEvidence(5,"request/1/010D",1,1,true,"DECODED 20ms","410D01"),
            RecordingEvidence(5,"request/2/010D",2,2,false,"TIMEOUT 4000ms",""))
        val csv = StringWriter()
        writeRecordingCsv(csv,listOf(point("010D",1,1.0)),evidence)
        assertEquals(1,CsvSessionAnalyzer.analyze(csv.toString()).rowsAccepted)
        assertTrue(csv.toString().contains("TIMEOUT"))
        assertTrue(requestSummary(evidence).contains("2 requests"))
        assertTrue(requestSummary(emptyList()).contains("unknown"))
    }

    // Summary-only field fixture. No reconstructed ECU time series.
    @Test fun previousReportHasUnknownRequestDenominator() {
        val fixture = """336 s / 1.03 km; speed 282 s; 24/24 captured; unusable 244; requests unknown
            raw 0141 n=11, 0147 n=12, 0113 n=9
            STFT n=27 mean -5.27% range -13.28 to +3.91; closed loop 24/26 snapshots
            not advertised 0107 015E 0124 0144 014C 015C; unverified 07 0A
            unavailable 0601 0635 0640; 0602 MID 02 TID 9A UASID 0B 02E7/0000/04F6 and 9C 02E7/0032/FFFF"""
        val coverage = ReportQuality.Coverage(282000,336000,1.03*3600,null,0)
        assertEquals(83.93,coverage.percent!!,0.005)
        assertEquals(54000L,coverage.durationMs-coverage.coveredMs)
        assertTrue(fixture.contains("requests unknown"))
        assertNull(ReportQuality.Acquisition(0,emptyMap()).successPercent)
        assertEquals(65535,ReportQuality.mode06Record(listOf(2,156,11,2,231,0,50,255,255))!!.max)
    }
}
