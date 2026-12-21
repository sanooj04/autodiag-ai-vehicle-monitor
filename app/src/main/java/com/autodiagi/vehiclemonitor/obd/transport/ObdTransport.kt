package com.autodiagi.vehiclemonitor.obd.transport

import kotlinx.coroutines.flow.StateFlow

enum class ConnectionState {
    DISCONNECTED,
    CHECKING_PERMISSIONS,
    CONNECTING,
    CONNECTED_ADAPTER,
    INITIALIZING_ELM,
    DETECTING_PROTOCOL,
    ECU_CONNECTED,
    CONNECTION_FAILED
}

private val standardCommands = setOf("ATZ","ATE0","ATL0","ATS0","ATH0","ATH1","ATSP0","ATST7D","ATDPN","ATI",
    "03","04","07","0A","0200","0900","0902")
private val sensorRequest = Regex("0[16][0-9A-F]{2}|02(?:00|02|04|05|0C|0D|11)00|22[0-9A-F]{4}")
internal fun allowedAdapterRequest(command: String) = command in standardCommands || sensorRequest.matches(command)

interface ObdTransport {
    val connectionState: StateFlow<ConnectionState>
    suspend fun connect(address: String, port: Int): Boolean
    suspend fun disconnect()
    suspend fun sendCommand(command: String): String
    fun isConnected(): Boolean
}
