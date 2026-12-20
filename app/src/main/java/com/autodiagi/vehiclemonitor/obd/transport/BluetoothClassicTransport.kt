package com.autodiagi.vehiclemonitor.obd.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class BluetoothClassicTransport(private val bluetoothAdapter: BluetoothAdapter?) : ObdTransport {
    private val TAG = "BtClassicTransport"
    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<ConnectionState> = _connectionState

    private var socket: BluetoothSocket? = null
    private var inputStream: InputStream? = null
    private var outputStream: OutputStream? = null
    private val connected = AtomicBoolean(false)

    private val SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val commandMutex = Mutex()

    @SuppressLint("MissingPermission")
    override suspend fun connect(address: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        _connectionState.value = ConnectionState.CONNECTING
        var pendingSocket: BluetoothSocket? = null
        try {
            if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
                _connectionState.value = ConnectionState.CONNECTION_FAILED
                return@withContext false
            }
            val device: BluetoothDevice = bluetoothAdapter.getRemoteDevice(address)
            val tmpSocket = device.createRfcommSocketToServiceRecord(SPP_UUID)
            pendingSocket = tmpSocket
            bluetoothAdapter.cancelDiscovery()
            tmpSocket.connect()
            socket = tmpSocket
            inputStream = tmpSocket.inputStream
            outputStream = tmpSocket.outputStream
            pendingSocket = null
            connected.set(true)
            _connectionState.value = ConnectionState.CONNECTED_ADAPTER
            true
        } catch (cancelled: CancellationException) {
            runCatching { pendingSocket?.close() }
            _connectionState.value = ConnectionState.CONNECTION_FAILED
            throw cancelled
        } catch (e: Exception) {
            runCatching { pendingSocket?.close() }
            Log.e(TAG, "Bluetooth connection failed", e)
            _connectionState.value = ConnectionState.CONNECTION_FAILED
            false
        }
    }

    override suspend fun disconnect(): Unit = withContext(Dispatchers.IO) {
        try {
            connected.set(false)
            inputStream?.close()
            outputStream?.close()
            socket?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error disconnecting BT", e)
        } finally {
            inputStream = null
            outputStream = null
            socket = null
            _connectionState.value = ConnectionState.DISCONNECTED
        }
    }

    override suspend fun sendCommand(command: String): String = commandMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!connected.get() || outputStream == null || inputStream == null) {
                throw IllegalStateException("Not connected to Bluetooth device")
            }
            val output = outputStream ?: throw IllegalStateException("Not connected to Bluetooth device")
            val input = inputStream ?: throw IllegalStateException("Not connected to Bluetooth device")
            try {
            output.write("$command\r".toByteArray(Charsets.US_ASCII))
            output.flush()

            val responseBuffer = StringBuilder()
            val deadline = SystemClock.elapsedRealtime() + 4000L
            while (SystemClock.elapsedRealtime() < deadline) {
                if (input.available() > 0) {
                    val nextByte = input.read()
                    if (nextByte < 0) throw IllegalStateException("Bluetooth adapter closed the connection")
                    if (nextByte.toChar() == '>') return@withContext responseBuffer.toString().trim()
                    responseBuffer.append(nextByte.toChar())
                } else {
                    delay(10)
                }
            }
            throw java.net.SocketTimeoutException("Timed out waiting for the ELM327 prompt")
            } catch (failure: Exception) {
                withContext(kotlinx.coroutines.NonCancellable) { disconnect() }
                throw failure
            }
        }
    }

    override fun isConnected(): Boolean = connected.get()
}
