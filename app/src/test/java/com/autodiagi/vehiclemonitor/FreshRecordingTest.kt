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

class FreshRecordingTest {
    private val original = mapOf(
        "0101" to "00000000", "0104" to "55", "0105" to "72", "010B" to "28",
        "010C" to "0FA0", "010D" to "23", "010F" to "41", "0111" to "25",
        "011F" to "0266", "0121" to "0000", "0131" to "034A", "0133" to "64",
        "0142" to "3520", "0145" to "12", "0149" to "35", "014A" to "20"
    )
    private val added = mapOf(
        "0103" to "0200", "0106" to "88", "0107" to "78", "010E" to "80",
        "0110" to "01F4", "0124" to "80002000", "0144" to "8000",
        "014C" to "35", "015C" to "79", "015E" to "0032"
    )

    @Test fun freshFullRecordingSurvivesCsvRoundTrip() = runTest {
        val responses = original + added + mapOf("015D" to "1020", "015B" to "42")
        val advertised = responses.keys + setOf("0120", "0140")
        val transport = object : ObdTransport {
            override val connectionState = MutableStateFlow(ConnectionState.ECU_CONNECTED)
            override suspend fun connect(address: String, port: Int) = true
            override suspend fun disconnect() {}
            override fun isConnected() = true
            override suspend fun sendCommand(command: String): String {
                return when (command) {
                    "ATI" -> "ELM327"
                    "0100", "0120", "0140" -> {
                        val base = command.takeLast(2).toInt(16)
                        var bitmap = 0L
                        for (pid in advertised) {
                            val bit = pid.takeLast(2).toInt(16) - base
                            if (bit in 1..32) bitmap = bitmap or (1L shl (32 - bit))
                        }
                        "41" + command.takeLast(2) + "%08X".format(bitmap)
                    }
                    "07" -> "47010301"
                    "0A" -> "4A00"
                    "ATDPN" -> "A6"
                    "0600" -> "460080000000"
                    "0601" -> "00A\r0:460101240005\r1:0000000A"
                    else -> if (command.startsWith("AT")) "OK" else "41" + command.takeLast(2) + responses.getValue(command)
                }
            }
        }
        val engine = Elm327Engine(transport)
        assertTrue(engine.initialize())
        val plan = RecordingPlan(engine.supportedPids())
        val scans = engine.recordingDiagnostics()
        val samples = mutableListOf<TelemetrySampleEntity>()
        val evidence = mutableListOf(
            RecordingEvidence(2, "APP", 0, 0, true, BuildConfig.VERSION_NAME, ""),
            RecordingEvidence(2, "01", 0, 0, true, added.keys.joinToString(" "), advertised.joinToString(" "))
        )
        var time = 0L
        repeat(4) {
            val batch = plan.nextBatch(true)
            assertEquals(batch.distinct(), batch)
            assertTrue(batch.containsAll(original.keys + added.keys))
            for (pid in batch) {
                time += 10
                val raw = engine.queryPid(pid)
                val values = SensorDecoder.decodeAll(pid, raw)
                if (values.isEmpty()) evidence += plan.rawEvidence(2, pid, time, time, raw)
                for (v in values) samples += TelemetrySampleEntity(
                    samples.size.toLong(), 2, "demo", time, time, pid, v.name,
                    v.value.toDouble(), v.unit, raw, "valid", "ecu", null)
            }
            val scan = scans.next()!!
            evidence += RecordingEvidence(2, scan.command, time, time, scan.successful, scan.summary, scan.raw)
        }
        val summary = TelemetrySummaryCalculator.summarize(samples)
        assertEquals(28, summary.size)
        assertTrue(summary.all { it.sampleCount == 4 })
        val report = recordingReport(summary, evidence)
        assertTrue(report.contains("28/28"))
        assertTrue(report.contains("P0301"))
        assertTrue(report.contains("TID 01"))
        assertTrue(report.contains("No codes reported"))
        val writer = StringWriter()
        writeRecordingCsv(writer, samples, evidence)
        val csv = writer.toString()
        assertTrue(csv.contains(BuildConfig.VERSION_NAME))
        for (pid in responses.keys + listOf("0601", "07", "0A")) assertTrue(pid, csv.contains("\"$pid\""))
        val imported = CsvSessionAnalyzer.analyze(csv)
        assertEquals(0, imported.rowsRejected)
        assertEquals(112, imported.rowsAccepted)
        assertEquals(summary.map { it.name }.toSet(), imported.summaries.map { it.name }.toSet())
    }

    @Test fun incompleteRecordingShowsGapsWithoutInventingSensorValues() {
        val plan = RecordingPlan(setOf("010D", "010E", "0120"))
        assertEquals(listOf("010D", "010E"), plan.nextBatch(true))
        val evidence = listOf(RecordingEvidence(3, "APP", 0, 0, true, BuildConfig.VERSION_NAME, ""),
            RecordingEvidence(3, "01", 0, 0, true, "010E", "010D 010E 0120"),
            plan.rawEvidence(3, "010E", 1, 1, "NO DATA"))
        val rows = listOf(TelemetrySampleEntity(1, 3, "demo", 1, 1, "010D", "Vehicle Speed",
            0.0, "km/h", "410D00", "valid", "ecu", null))
        val writer = StringWriter()
        writeRecordingCsv(writer, rows, evidence)
        val csv = writer.toString()
        for (pid in added.keys + listOf("0600", "07", "0A")) assertTrue(pid, csv.contains("\"$pid\""))
        assertTrue(csv.contains("No valid sample"))
        assertTrue(csv.contains("Not advertised"))
        assertTrue(csv.contains("Not queried"))
        assertEquals(1, CsvSessionAnalyzer.analyze(csv).rowsAccepted)
    }
}
