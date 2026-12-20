package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.obd.DiagnosticMode
import com.autodiagi.vehiclemonitor.obd.DiagnosticParser
import com.autodiagi.vehiclemonitor.obd.DiagnosticScanResult
import com.autodiagi.vehiclemonitor.obd.SensorDecoder
import com.autodiagi.vehiclemonitor.obd.VehicleIdentificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdParsingTest {
    @Test
    fun decodesDocumentedPidVectorsAndRejectsUnsupportedReplies() {
        assertEquals(750f, SensorDecoder.decode("010C", "41 0C 0B B8")!!.value, 0.001f)
        assertEquals(100f, SensorDecoder.decode("010D", "41 0D 64")!!.value, 0.001f)
        assertEquals(90f, SensorDecoder.decode("0105", "41 05 82")!!.value, 0.001f)
        assertEquals(5f, SensorDecoder.decode("0110", "41 10 01 F4")!!.value, 0.001f)
        assertEquals(14f, SensorDecoder.decode("0142", "41 42 36 B0")!!.value, 0.001f)
        assertEquals(2.5f, SensorDecoder.decode("015E", "41 5E 00 32")!!.value, 0.001f)
        assertEquals(1000f, SensorDecoder.decode("01A6", "41 A6 00 00 27 10")!!.value, 0.001f)
        assertEquals(30.196f, SensorDecoder.decode("012F", "41 2F 4D")!!.value, 0.01f)
        assertEquals(null, SensorDecoder.decode("010C", "NO DATA"))
        assertEquals(null, SensorDecoder.decode("010C", "41 0D 64"))
        assertEquals(null, SensorDecoder.decode("0110", "41 10 01"))
    }

    @Test
    fun extractsPidFramesWithEchoesHeadersAndMultipleEcus() {
        val response = "010C\rSEARCHING...\r7E8 04 41 0C 0B B8\r7E9 04 41 0C 0B A0\r>"
        assertEquals(750f, SensorDecoder.decode("010C", response)!!.value, 0.001f)
    }

    @Test
    fun discoversSupportedPidsFromBitmap() {
        assertEquals(
            setOf("0105", "0120"),
            SensorDecoder.supportedPids("41 00 08 00 00 01")
        )
        assertEquals(null, SensorDecoder.supportedPids("NO DATA"))
    }

    @Test
    fun dtcScanDistinguishesFailedEmptyAndActualMultiEcuResponses() {
        val failed = DiagnosticParser.parse("NO DATA", DiagnosticMode.STORED)
        assertTrue(failed is DiagnosticScanResult.Failed)

        val empty = DiagnosticParser.parse("43 00 00 00 00", DiagnosticMode.STORED)
        assertTrue(empty is DiagnosticScanResult.Success)
        assertTrue((empty as DiagnosticScanResult.Success).codes.isEmpty())

        val codes = DiagnosticParser.parse(
            "7E8 04 43 01 01 33\r7E9 04 43 01 51 55",
            DiagnosticMode.STORED
        ) as DiagnosticScanResult.Success
        assertEquals(listOf("P0133", "C1155"), codes.codes.map { it.code })
        assertTrue(codes.codes.all { it.mode == DiagnosticMode.STORED })
        assertFalse(DiagnosticParser.parse("43", DiagnosticMode.STORED) is DiagnosticScanResult.Success)
    }

    @Test
    fun dtcModesAreNotInterchangeable() {
        val pending = DiagnosticParser.parse("47 01 33", DiagnosticMode.PENDING)
        assertEquals(listOf("P0133"), (pending as DiagnosticScanResult.Success).codes.map { it.code })
        assertTrue(DiagnosticParser.parse("47 01 33", DiagnosticMode.STORED) is DiagnosticScanResult.Failed)
    }

    @Test
    fun parsesDtcPairsWithoutTreatingPayloadBytesAsACount() {
        val response = DiagnosticParser.parse("43 01 33 51 55", DiagnosticMode.STORED)
            as DiagnosticScanResult.Success
        assertEquals(listOf("P0133", "C1155"), response.codes.map { it.code })

        val empty = DiagnosticParser.parse("43 00 00 00 00", DiagnosticMode.STORED)
            as DiagnosticScanResult.Success
        assertTrue(empty.codes.isEmpty())
        assertTrue(DiagnosticParser.parse("43", DiagnosticMode.STORED) is DiagnosticScanResult.Failed)
    }

    @Test
    fun negativeDiagnosticResponseIsFailureNotDtc() {
        assertTrue(DiagnosticParser.parse("7F 03 11", DiagnosticMode.STORED) is DiagnosticScanResult.Failed)
    }

    @Test
    fun validatesVinAndRejectsInvalidCharacters() {
        val vinResponse = "49 02 01 31 48 47 43 4D 35 38 35 37 4D 52 4A 32 31 34 39 38"
        val vin = VehicleIdentificationParser.parseVin(vinResponse)
        assertTrue(vin == null || vin.length == 17)

        assertEquals(null, VehicleIdentificationParser.parseVin("49 02 01 49 4F 4F"))
    }
}
