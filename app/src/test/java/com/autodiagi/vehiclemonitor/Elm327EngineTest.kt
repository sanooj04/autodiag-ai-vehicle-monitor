package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.obd.DtcClearResult
import com.autodiagi.vehiclemonitor.obd.Elm327Engine
import com.autodiagi.vehiclemonitor.obd.VehicleIdentificationParser
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.obd.transport.ObdTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Elm327EngineTest {
    @Test
    fun requiresAdapterIdentityAndAValidSupportBitmap() = runBlocking {
        val valid = FakeTransport()
        val engine = Elm327Engine(valid)
        assertTrue(engine.initialize())
        assertTrue(engine.supports("010C"))
        assertTrue(engine.supports("010D"))

        val router = FakeTransport(adapterIdentity = "Home router")
        assertFalse(Elm327Engine(router).initialize())
        assertFalse(router.commands.contains("0100"))
    }

    @Test
    fun mode04RequiresFreshConfirmedZeroStateAndAcceptsOnlyPositiveAcknowledgement() = runBlocking {
        val transport = FakeTransport()
        val engine = Elm327Engine(transport)
        assertTrue(engine.initialize())

        assertEquals(
            DtcClearResult.Rejected,
            engine.clearDiagnosticTroubleCodes(0f, 0f, measurementsFresh = false, userConfirmed = true)
        )
        assertFalse(transport.commands.contains("04"))

        assertEquals(
            DtcClearResult.Rejected,
            engine.clearDiagnosticTroubleCodes(700f, 0f, measurementsFresh = true, userConfirmed = true)
        )
        assertFalse(transport.commands.contains("04"))

        assertEquals(
            DtcClearResult.Acknowledged,
            engine.clearDiagnosticTroubleCodes(0f, 0f, measurementsFresh = true, userConfirmed = true)
        )
        assertEquals(1, transport.commands.count { it == "04" })

        transport.clearResponse = "OK"
        assertEquals(
            DtcClearResult.Unknown,
            engine.clearDiagnosticTroubleCodes(0f, 0f, measurementsFresh = true, userConfirmed = true)
        )
    }

    @Test
    fun validatesMode09VinAndRejectsMalformedValues() {
        assertEquals(
            "1HGCM82633A004352",
            VehicleIdentificationParser.parseVin("49 02 01 31 48 47 43 4D 38 32 36 33 33 41 30 30 34 33 35 32")
        )
        assertNull(VehicleIdentificationParser.parseVin("49 02 01 31 49 4F 51"))
    }

    private class FakeTransport(
        private val adapterIdentity: String = "ELM327 test fixture"
    ) : ObdTransport {
        private val mutableState = MutableStateFlow(ConnectionState.CONNECTED_ADAPTER)
        override val connectionState: StateFlow<ConnectionState> = mutableState
        val commands = mutableListOf<String>()
        var clearResponse = "44"

        override suspend fun connect(address: String, port: Int): Boolean = true
        override suspend fun disconnect() = Unit

        override suspend fun sendCommand(command: String): String {
            commands += command
            return when (command) {
                "ATI" -> adapterIdentity
                "0100" -> "41 00 00 18 00 01"
                "0120" -> "41 20 00 00 00 00"
                "04" -> clearResponse
                else -> "OK"
            }
        }

        override fun isConnected(): Boolean = true
    }
}
