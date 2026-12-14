package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.obd.SensorDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SensorDecoderTest {

    @Test
    fun testDecodeRpm() {
        val reading = SensorDecoder.decode("010C", "41 0C 0B B8")
        assertNotNull(reading)
        assertEquals(750f, reading!!.value, 0.01f)
        assertEquals("RPM", reading.unit)
    }

    @Test
    fun testDecodeSpeed() {
        val reading = SensorDecoder.decode("010D", "41 0D 64")
        assertNotNull(reading)
        assertEquals(100f, reading!!.value, 0.01f)
        assertEquals("km/h", reading.unit)
    }

    @Test
    fun testDecodeCoolantTemp() {
        val reading = SensorDecoder.decode("0105", "41 05 82")
        assertNotNull(reading)
        assertEquals(90f, reading!!.value, 0.01f)
        assertEquals("°C", reading.unit)
    }

    @Test
    fun testDecodeEngineLoad() {
        val reading = SensorDecoder.decode("0104", "41 04 80")
        assertNotNull(reading)
        assertEquals(50.196f, reading!!.value, 0.1f)
        assertEquals("%", reading.unit)
    }

    @Test
    fun testDecodeMaf() {
        val reading = SensorDecoder.decode("0110", "41 10 01 F4")
        assertNotNull(reading)
        assertEquals(5.00f, reading!!.value, 0.01f)
        assertEquals("g/s", reading.unit)
    }
}
