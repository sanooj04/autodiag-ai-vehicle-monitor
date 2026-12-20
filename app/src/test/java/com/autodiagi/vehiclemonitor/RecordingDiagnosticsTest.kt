package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.*
import com.autodiagi.vehiclemonitor.data.RecordingEvidence
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.obd.*
import com.autodiagi.vehiclemonitor.obd.transport.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter

class RecordingDiagnosticsTest {
    @Test fun requestedMode01Values() {
        val examples = mapOf(
            "0103" to ("0200" to 2f), "0106" to ("88" to 6.25f),
            "0107" to ("78" to -6.25f), "010E" to ("80" to 0f),
            "0110" to ("01F4" to 5f), "0124" to ("80002000" to 1f),
            "0144" to ("8000" to 1f), "014C" to ("FF" to 100f),
            "015C" to ("82" to 90f), "015E" to ("0032" to 2.5f)
        )
        assertEquals(recordingPids.keys, examples.keys)
        assertTrue(SensorDecoder.knownPids().containsAll(examples.keys))
        examples.forEach { (pid, pair) ->
            val response = "41" + pid.takeLast(2) + pair.first
            assertEquals(pid, pair.second, SensorDecoder.decode(pid, response)!!.value, 0.001f)
            assertTrue(SensorDecoder.decodeAll(pid, response.dropLast(2)).isEmpty())
            assertTrue(SensorDecoder.decodeAll(pid, "NO DATA").isEmpty())
        }
        assertEquals(-4f, SensorDecoder.decode("010E", "410E78")!!.value, 0f)
        assertEquals(listOf(2f, 4f), SensorDecoder.decodeAll("0103", "41030204").map { it.value })
        assertEquals(listOf("ratio", "V"), SensorDecoder.decodeAll("0124", "412480002000").map { it.unit })
    }

    @Test fun multipleEcusAndContinuationPages() = runTest {
        val sent = mutableListOf<String>()
        val transport = object : ObdTransport {
            override val connectionState = MutableStateFlow(ConnectionState.ECU_CONNECTED)
            override suspend fun connect(address: String, port: Int) = true
            override suspend fun disconnect() {}
            override fun isConnected() = true
            override suspend fun sendCommand(command: String): String {
                sent += command
                return when (command) {
                    "ATI" -> "ELM327"
                    "0100" -> "410020000001\r410006050000"
                    "0120" -> "412010000001"
                    "0140" -> "414010100014"
                    "010E" -> "410E80"
                    else -> "OK"
                }
            }
        }
        val elm = Elm327Engine(transport)
        assertTrue(elm.initialize())
        assertTrue(elm.supportedPids().containsAll(recordingPids.keys))
        assertEquals("410E80", elm.queryPid("010E"))
        assertTrue(runCatching { elm.queryPid("0108") }.isFailure)
        assertFalse("0108" in sent)
    }

    @Test fun monitorDiscoveryAndMultiLineResults() = runTest {
        val replies = linkedMapOf("07" to "47010301", "0A" to "4A00", "ATDPN" to "A6",
            "0600" to "460080000001", "0620" to "462000000000",
            "0601" to "00A\r0:460101240005\r1:0000000A")
        val sent = mutableListOf<String>()
        val scanner = RecordingDiagnostics { sent += it; replies.getValue(it) }
        assertEquals("P0301", scanner.next()!!.summary)
        assertEquals("No codes reported", scanner.next()!!.summary)
        assertTrue(scanner.next()!!.successful)
        assertTrue(scanner.next()!!.successful)
        val test = scanner.next()!!
        assertTrue(test.successful)
        assertTrue(test.summary.contains("raw 0005 min 0000 max 000A"))
        assertNull(scanner.next())
        assertEquals(replies.keys.toList(), sent)
    }

    @Test fun unsupportedModesAreNotZeroOrCleanScans() = runTest {
        val sent = mutableListOf<String>()
        val scanner = RecordingDiagnostics {
            sent += it
            when (it) {
                "07" -> "NO DATA"
                "0A" -> "7F0A11"
                else -> "A3"
            }
        }
        repeat(3) { assertFalse(scanner.next()!!.successful) }
        assertNull(scanner.next())
        assertEquals(listOf("07", "0A", "ATDPN"), sent)
        assertTrue(ObdResponseParser.frames("00A\r0:460101240005\r2:0000000A").isEmpty())
        assertTrue(DiagnosticParser.parse("47 02 03 01", DiagnosticMode.PENDING) is DiagnosticScanResult.Failed)
    }

    @Test fun misfireMonitoringReadsOnlyAdvertisedTests() = runTest {
        val sent = mutableListOf<String>()
        val scanner = RecordingDiagnostics {
            sent += it
            when (it) {
                "ATDPN" -> "6"
                "0600", "0620", "0640", "0660", "0680" -> "46" + it.takeLast(2) + "00000001"
                "06A0" -> "46A040000000"
                "06A2" -> "46A20B2400030000FFFFA20C2400010000FFFF"
                else -> "NO DATA"
            }
        }
        repeat(8) { scanner.next() }
        val result = scanner.next()!!
        assertTrue(result.summary.contains("MID A2"))
        assertFalse(result.summary.contains("misfire"))
        assertTrue(result.summary.contains("TID 0C"))
        assertEquals("06A2", sent.last())
        assertNull(scanner.next())
    }

    @Test fun exportAndReimportPreserveChannelsAndSeparateDiagnosticRows() {
        val old = TelemetrySampleEntity(1, 7, "demo", 1000, 100, "0103", "Fuel System Status",
            516.0, "status", "41030204", "valid", "ecu", null)
        val rows = correctedSamples(listOf(old, old.copy(pid = "010E", name = "Timing Advance",
            value = 32.0, rawResponse = "410E80", unit = "°")))
        val evidence = listOf(RecordingEvidence(7, "01", 1000, 100, true, "0103 010E 0110", "0103 010E 0110"),
            RecordingEvidence(7, "07", 1100, 200, true, "P0133", "07\r47 01 33"))
        assertEquals(listOf(2.0, 4.0, 0.0), rows.map { it.value })
        val report = recordingReport(TelemetrySummaryCalculator.summarize(rows), evidence)
        assertTrue(report.contains("Advertised · no valid sample"))
        assertTrue(report.contains("Not advertised"))
        assertTrue(report.contains("P0133"))
        val writer = StringWriter()
        writeRecordingCsv(writer, rows, evidence)
        assertTrue(writer.toString().contains("Closed loop"))
        val imported = CsvSessionAnalyzer.analyze(writer.toString())
        assertEquals(3, imported.rowsAccepted)
        assertEquals(0, imported.rowsRejected)
        assertEquals(3, imported.summaries.size)
        assertEquals(2, imported.diagnostics.size)
    }
}
