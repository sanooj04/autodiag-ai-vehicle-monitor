package com.autodiagi.vehiclemonitor.obd.transport

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

class DemoTransport : ObdTransport {
    private val mutableConnectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<ConnectionState> = mutableConnectionState
    private var connected = false

    override suspend fun connect(address: String, port: Int): Boolean {
        mutableConnectionState.value = ConnectionState.CONNECTING
        delay(10)
        mutableConnectionState.value = ConnectionState.CONNECTED_ADAPTER
        connected = true
        return true
    }

    override suspend fun disconnect() {
        connected = false
        mutableConnectionState.value = ConnectionState.DISCONNECTED
    }

    override suspend fun sendCommand(command: String): String {
        check(connected) { "Test ECU is not connected" }
        return when (command.uppercase()) {
            "ATI" -> "ELM327 test fixture"
            "ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0" -> "OK"
            "0100" -> "41 00 08 00 00 01"
            "010C" -> {
                val value = 750 + Random.nextInt(50)
                val raw = value * 4
                "41 0C %02X %02X".format(raw shr 8, raw and 0xFF)
            }
            "010D" -> "41 0D 00"
            "0105" -> "41 05 5A"
            else -> "NO DATA"
        }
    }

    override fun isConnected(): Boolean = connected
}
