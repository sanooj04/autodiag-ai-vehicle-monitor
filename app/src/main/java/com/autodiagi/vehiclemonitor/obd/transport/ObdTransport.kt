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

interface ObdTransport {
    val connectionState: StateFlow<ConnectionState>
    suspend fun connect(address: String, port: Int): Boolean
    suspend fun disconnect()
    suspend fun sendCommand(command: String): String
    fun isConnected(): Boolean
}
