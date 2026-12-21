package com.autodiagi.vehiclemonitor.obd.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class WifiTcpTransport(private val context: Context? = null) : ObdTransport {
    private val _connectionState = kotlinx.coroutines.flow.MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: kotlinx.coroutines.flow.StateFlow<ConnectionState> = _connectionState

    @Volatile private var socket: Socket? = null
    @Volatile private var inputStream: InputStream? = null
    @Volatile private var outputStream: OutputStream? = null
    private val connected = AtomicBoolean(false)
    private val commandMutex = Mutex()

    override suspend fun connect(address: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        require(port in 1..65535) { "TCP port must be between 1 and 65535" }
        disconnect()
        _connectionState.value = ConnectionState.CONNECTING
        try {
            val network = findWifiNetwork()
            if (context != null && network == null) {
                throw IOException("Connect to the adapter's Wi-Fi network before starting TCP")
            }
            val candidate = network?.socketFactory?.createSocket() ?: Socket()
            socket = candidate
            candidate.connect(InetSocketAddress(address.trim(), port), CONNECT_TIMEOUT_MILLIS)
            candidate.soTimeout = READ_TIMEOUT_MILLIS
            inputStream = candidate.getInputStream()
            outputStream = candidate.getOutputStream()
            connected.set(true)
            _connectionState.value = ConnectionState.CONNECTED_ADAPTER
            true
        } catch (cancelled: CancellationException) {
            withContext(kotlinx.coroutines.NonCancellable) { disconnect() }
            throw cancelled
        } catch (_: Exception) {
            disconnect()
            _connectionState.value = ConnectionState.CONNECTION_FAILED
            false
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        connected.set(false)
        runCatching { inputStream?.close() }
        runCatching { outputStream?.close() }
        runCatching { socket?.close() }
        inputStream = null
        outputStream = null
        socket = null
        if (_connectionState.value != ConnectionState.CONNECTION_FAILED) {
            _connectionState.value = ConnectionState.DISCONNECTED
        }
    }

    override suspend fun sendCommand(command: String): String = commandMutex.withLock {
        withContext(Dispatchers.IO) {
            require(allowedAdapterRequest(command)) { "Unsupported OBD/ELM command" }
            val output = outputStream ?: throw IllegalStateException("Not connected to an OBD adapter")
            val input = inputStream ?: throw IllegalStateException("Not connected to an OBD adapter")
            if (!connected.get()) throw IllegalStateException("Not connected to an OBD adapter")

            try {
                elmExchange(input, output, command)
            } catch (exception: Exception) {
                withContext(kotlinx.coroutines.NonCancellable) { disconnect() }
                throw exception
            }
        }
    }

    override fun isConnected(): Boolean = connected.get() && socket?.isConnected == true && socket?.isClosed == false

    private fun findWifiNetwork(): Network? {
        val connectivityManager = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        return connectivityManager.allNetworks.firstOrNull { network ->
            connectivityManager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MILLIS = 5_000
        const val READ_TIMEOUT_MILLIS = 4_000
    }
}
