package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.*
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.diagnostics.ReportQuality
import com.autodiagi.vehiclemonitor.diagnostics.ReportQuality.ReplyStatus.*
import com.autodiagi.vehiclemonitor.obd.*
import com.autodiagi.vehiclemonitor.obd.transport.elmExchange
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.net.SocketTimeoutException

class SessionFiveTest {
    private val mid = "18DAF111101346029A0B028F\r18DAF11121000004F6029C0B\r18DAF11122028F0032FFFF55"
    private val voltage = "18DAF11D044142364C555555"
    private class Adapter : InputStream() {
        val rx = ArrayDeque<Char>()
        val tx = ByteArrayOutputStream()
        var reply = ""
        val output = object : OutputStream() {
            override fun write(b: Int) { tx.write(b) }
            override fun flush() {
                assertTrue(rx.isEmpty())
                rx.addAll(reply.toList())
            }
        }
        override fun available() = rx.size
        override fun read() = rx.removeFirst().code
    }

    @Test fun promptBoundariesAndLateReplies() = runTest {
        val a = Adapter()
        a.rx.addAll("old\r>".toList())
        a.reply = "$mid\r>DAF11122028F0032FFFF55\r>"
        assertEquals(mid, elmExchange(a, a.output,"0602"))
        assertEquals(RAW_ONLY, classifyReply("0602",mid))
        assertTrue(ObdResponseParser.frames(mid.substringBeforeLast('\r')).isEmpty())
        val wrongSequence = mid.replace("18DAF11121","18DAF11123")
        assertNotEquals(mid,wrongSequence)
        assertTrue(ObdResponseParser.frames(wrongSequence).isEmpty())
        a.reply = "DAF11122028F0032FFFF55\r>$voltage\r>"
        assertEquals(voltage, elmExchange(a,a.output,"0142"))
        a.reply = "$voltage\r>18DAF1110441030200555555\r>"
        assertEquals("18DAF1110441030200555555",elmExchange(a,a.output,"0103"))
        assertEquals("0602\r0142\r0103\r",a.tx.toString("US-ASCII"))
        a.reply = "$voltage\r"
        var time = 0L
        assertTrue(runCatching { elmExchange(a,a.output,"0142") { time.also { time += 10 } } }
            .exceptionOrNull() is SocketTimeoutException)
    }

    @Test fun replayAllSpeedSamplesWithoutFillingLongGaps() {
        val samples = requireNotNull(javaClass.getResourceAsStream("/session5-speed.csv"))
            .bufferedReader().useLines { lines -> lines.map { line ->
                val t = line.substringBefore(',').toLong()
                val raw = line.substringAfter(',').replace("\\r","\r")
                val speed = requireNotNull(SensorDecoder.decode("010D",raw))
                TelemetrySampleEntity(0,5,"vehicle",0,t,"010D","Speed",speed.value.toDouble(),
                    "km/h",raw,"valid","ecu",ObdResponseParser.frames(raw).first().header)
            }.toList() }
        val rows = series(samples + samples.first(),"010D")
        assertEquals(118,rows.size)
        assertEquals(2,rows.map { it.ecuId }.distinct().size)
        for (pair in listOf("18DAF11103410D1955555555" to "18DAF11D03410D1A55555555",
            "7E803410D19" to "7E903410D1A")) {
            for (raw in listOf(pair.first+"\r"+pair.second,pair.second+"\r"+pair.first))
                assertEquals(25f,SensorDecoder.decode("010D",raw)!!.value)
        }
        val start = rows.first().elapsedRealtimeMillis
        val points = rows.map { ReportQuality.Sample(it.elapsedRealtimeMillis-start,it.value) }
        val result = ReportQuality.integrate(points,points.last().elapsedMs,5000)
        assertEquals(250379L,result.coveredMs)
        assertEquals(0.684357361111111,result.speedDistanceKm!!,1e-9)
        val performance = SessionPerformanceCalculator.calculate(samples)
        assertEquals(result.weightedMean!!,performance.averageSpeedKmh!!,1e-8)
        assertTrue(series(samples + samples.first().copy(sessionId=6),"010D").isEmpty())
        val trip = TripAccumulator(5000)
        trip.addTimed(0,0,0,36.0,0,3.6)
        trip.addTimed(1000,2000,null,null,null,null)
        trip.addTimed(4000,4000,4000,36.0,4000,3.6)
        trip.addTimed(10000,10000,10000,36.0,10000,3.6)
        assertEquals(0.04,trip.totals().distanceKm,1e-8)
        assertEquals(0.004,trip.totals().fuelLiters,1e-8)
    }

    @Test fun diagnosticEvidenceAndAdvertisedMonitorQueue() = runTest {
        for (mode in DiagnosticMode.entries) {
            val raw = "18DAF11D02" + mode.responseService.toString(16) + "005555555555"
            assertTrue((DiagnosticParser.parse(raw,mode,true) as DiagnosticScanResult.Success).codes.isEmpty())
            assertEquals(DECODED,classifyReply(mode.request,raw))
        }
        assertEquals(NO_DATA,classifyReply("0A","NO DATA"))
        assertEquals(UNSUPPORTED,classifyReply("0A","18DAF111037F0A1155555555"))
        assertEquals(130f,SensorDecoder.decode("0130","18DAF1110341308255555555")!!.value)
        val sent = mutableListOf<String>()
        val diagnostics = RecordingDiagnostics {
            sent += it
            when (it) {
                "ATDPN" -> "A7"
                "0600" -> "18DAF111064600C000000155"
                "0620" -> "18DAF1110646200000080155"
                "0640" -> "18DAF1110646400000000155"
                "0602" -> mid
                else -> "NO DATA"
            }
        }
        val results = mutableListOf<DiagnosticSnapshot>()
        while (true) results.add(diagnostics.next() ?: break)
        assertTrue(results.single { it.command == "0602" }.successful)
        assertTrue("0601" in sent && "0635" !in sent)
    }

    @Test fun threeSilentCoreRoundsPauseAndRecover() {
        val p = PollPacing()
        repeat(3) { i ->
            assertFalse(p.paused)
            for (pid in listOf("010C","010D","0105"))
                p.observe(RequestResult(i.toLong(),pid,"NO DATA",NO_DATA,1000,200))
        }
        assertTrue(p.paused)
        p.observe(RequestResult(10,"010D","410D00",DECODED,9000,160))
        assertFalse(p.paused)
    }
}
