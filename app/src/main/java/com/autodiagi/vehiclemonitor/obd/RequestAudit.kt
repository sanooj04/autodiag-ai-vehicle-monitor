package com.autodiagi.vehiclemonitor.obd

import com.autodiagi.vehiclemonitor.diagnostics.ReportQuality.ReplyStatus
import com.autodiagi.vehiclemonitor.diagnostics.ReportQuality
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException

data class RequestResult(val number: Long, val command: String, val raw: String,
    val status: ReplyStatus, val elapsedMs: Long, val latencyMs: Long)

internal fun classifyReply(cmd: String, raw: String, error: Exception? = null): ReplyStatus {
    if (error is CancellationException) return ReplyStatus.CANCELLED
    if (error is SocketTimeoutException) return ReplyStatus.TIMEOUT
    if (error != null) return ReplyStatus.TRANSPORT_ERROR
    val text = raw.trim().uppercase()
    if (text.contains("NO DATA")) return ReplyStatus.NO_DATA
    if (text.contains("ERROR") || text.contains("UNABLE TO CONNECT") || text.contains("STOPPED") || '?' in text)
        return ReplyStatus.ADAPTER_ERROR
    if (cmd.startsWith("AT")) {
        val ok = when (cmd) {
            "ATI" -> listOf("ELM","OBD","STN","VLINK").any(text::contains)
            "ATZ" -> text.isNotBlank()
            "ATDPN" -> text.matches(Regex("A?[0-9A-C]"))
            else -> text.lines().lastOrNull()?.trim() == "OK"
        }
        return if (ok) ReplyStatus.DECODED else ReplyStatus.ADAPTER_ERROR
    }
    val frames = ObdResponseParser.frames(text)
    val service = cmd.take(2).toInt(16)
    if (frames.isEmpty()) return ReplyStatus.MALFORMED
    val nrc = frames.firstOrNull { it.service == 0x7F && it.pid == service && it.data.size == 1 }
    if (nrc != null) return if (frames.size == 1 && nrc.data.first() in setOf(0x11,0x12,0x31))
        ReplyStatus.UNSUPPORTED else ReplyStatus.NEGATIVE_RESPONSE
    val pid = cmd.drop(2).toIntOrNull(16)
    if (frames.any { it.service != service + 64 || it.pid != pid }) return ReplyStatus.MALFORMED
    val mode = DiagnosticMode.entries.find { it.request == cmd }
    val valid = when {
        mode != null -> DiagnosticParser.parse(raw, mode) is DiagnosticScanResult.Success
        cmd == "04" -> frames.all { it.data.isEmpty() }
        cmd == "0200" -> frames.all { it.data.size in 4..5 }
        pid == null -> false
        pid % 32 == 0 -> SensorDecoder.supportedPids(raw, service, pid) != null
        service == 6 -> {
            if (frames.any { frame -> (listOf(pid) + frame.data).chunked(9).any {
                    ReportQuality.mode06Record(it)?.mid != pid } }) return ReplyStatus.MALFORMED
            return ReplyStatus.RAW_ONLY
        }
        cmd == "0902" -> VehicleIdentificationParser.parseVin(raw) != null
        service == 1 && cmd !in SensorDecoder.knownPids() ->
            return if (frames.all { it.data.isNotEmpty() }) ReplyStatus.RAW_ONLY else ReplyStatus.MALFORMED
        else -> SensorDecoder.decodeAll(cmd, raw).isNotEmpty() &&
            frames.all { SensorDecoder.decodeAll(cmd, it.hex()).isNotEmpty() }
    }
    return if (valid) ReplyStatus.DECODED else ReplyStatus.MALFORMED
}

internal class PollPacing {
    private val failures = mutableMapOf<String, Int>()
    private val resume = mutableMapOf<String, Long>()
    @Volatile private var latency = 0L
    @Synchronized fun ready(pid: String, now: Long) = now >= (resume[pid] ?: 0L)
    val secondaryCount get() = when {
        latency > 400 -> 1
        latency > 180 -> 2
        else -> 4
    }
    @Synchronized fun observe(result: RequestResult) {
        val pid = result.command
        if (!pid.startsWith("01")) return
        latency = (latency * 3 + result.latencyMs) / 4
        if (result.status in setOf(ReplyStatus.DECODED, ReplyStatus.RAW_ONLY)) {
            failures.remove(pid)
            resume.remove(pid)
        } else {
            val count = ((failures[pid] ?: 0) + 1).coerceAtMost(6)
            failures[pid] = count
            // An advertised channel can temporarily return NO DATA or a negative reply.
            if (pid in RecordingPlan.instruments) {
                if (count >= 2) resume[pid] = result.elapsedMs + if (result.latencyMs >= 1000) 3000L else 750L
            } else if (result.status == ReplyStatus.UNSUPPORTED) resume[pid] = result.elapsedMs + 15000L
            else if (count >= 2) resume[pid] = result.elapsedMs + (1000L shl count)
        }
    }
}
