package com.autodiagi.vehiclemonitor.obd.transport

import com.autodiagi.vehiclemonitor.obd.ObdResponseParser
import kotlinx.coroutines.delay
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException

private const val MAX_RX = 65536

// Called under the transport's command mutex. On timeout the caller closes the socket.
internal suspend fun elmExchange(input: InputStream, output: OutputStream, command: String,
    now: () -> Long = { System.nanoTime() / 1_000_000L }): String {
    require(allowedAdapterRequest(command))
    var budget = MAX_RX
    suspend fun readByte(deadline: Long): Char {
        while (now() < deadline) {
            if (input.available() == 0) {
                delay(5)
                continue
            }
            if (--budget < 0) throw IOException("Adapter reply exceeded 64 KiB")
            val next = input.read()
            if (next < 0) throw IOException("Adapter closed the connection")
            return next.toChar()
        }
        throw SocketTimeoutException("Timed out waiting for the ELM327 prompt")
    }

    // A partial stale reply must finish before TX. Never send a blank command (ELM repeat).
    val drainDeadline = now() + 1000
    var partial = false
    while (partial || input.available() > 0) {
        val c = readByte(drainDeadline)
        if (c == '>') partial = false else if (!c.isWhitespace()) partial = true
    }
    output.write((command + "\r").toByteArray(Charsets.US_ASCII))
    output.flush()
    val deadline = now() + 4000
    budget = MAX_RX
    val response = StringBuilder()
    while (true) {
        val c = readByte(deadline)
        if (c != '>') {
            response.append(c)
            continue
        }
        val raw = response.toString().trim()
        // A delayed previous prompt can race TX. Only skip clearly unrelated Mode 01
        // replies. Keep the same deadline and never reissue the request.
        if (!command.startsWith("01") || !unrelated(command, raw)) return raw
        response.clear()
    }
}

private fun unrelated(command: String, raw: String): Boolean {
    if (raw.isEmpty()) return true
    val frames = ObdResponseParser.frames(raw)
    val pid = command.takeLast(2).toInt(16)
    if (frames.isNotEmpty()) return frames.all {
        it.service != 0x7F && (it.service != 0x41 || it.pid != pid)
    }
    // A truncated CAN continuation cannot be a complete Mode 01 reply.
    val hex = raw.replace(" ", "").uppercase()
    return hex.matches(Regex("(?:[0-9A-F]{1,8})2[0-9A-F](?:[0-9A-F]{2}){7}"))
}
