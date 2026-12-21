package com.autodiagi.vehiclemonitor.obd

import kotlinx.coroutines.CancellationException

val recordingPids = linkedMapOf(
    "0103" to "Fuel system status",
    "0106" to "Short-term trim B1",
    "0107" to "Long-term trim B1",
    "010E" to "Ignition advance",
    "0110" to "Mass airflow",
    "0124" to "A/F sensor 1 ratio",
    "0144" to "Commanded ratio",
    "014C" to "Commanded throttle",
    "015C" to "Oil temperature",
    "015E" to "Fuel rate"
)

data class DiagnosticSnapshot(val command: String, val successful: Boolean, val summary: String, val raw: String)

// One bounded pass per session. Only the discovered CAN monitor IDs may enter the queue.
class RecordingDiagnostics internal constructor(private val expected: Set<String?> = emptySet(), private val requireCount: Boolean = false, private val send: suspend (String) -> String) {
    private val requests = ArrayDeque(listOf("07", "0A", "ATDPN"))
    private val monitors = linkedSetOf<String>()
    private val providers = mutableMapOf<String, MutableSet<String?>>()

    suspend fun next(): DiagnosticSnapshot? {
        val request = requests.removeFirstOrNull() ?: return null
        val raw = try {
            send(request)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return DiagnosticSnapshot(if (request == "ATDPN") "0600" else request, false, "Query failed", "")
        }
        if (request == "ATDPN") {
            val can = raw.uppercase().split('\r', '\n', '>').any { it.trim().matches(Regex("A?[6-9]")) }
            if (!can) return DiagnosticSnapshot("0600", false, "Mode 06 requires a verified ISO 15765 CAN protocol", raw)
            return discover("0600", sendDiscovery())
        }
        val mode = when (request) {
            "07" -> DiagnosticMode.PENDING
            "0A" -> DiagnosticMode.PERMANENT
            else -> null
        }
        if (mode != null) {
            val result = DiagnosticParser.parse(raw, mode, requireCount)
            if (result is DiagnosticScanResult.Success && expected.isNotEmpty() && result.responders != expected)
                return DiagnosticSnapshot(request, false, "Partial ECU coverage · " + result.codes.joinToString { it.code }, raw)
            return when (result) {
                is DiagnosticScanResult.Success -> DiagnosticSnapshot(request, true,
                    result.codes.joinToString { it.code + (it.ecu?.let { ecu -> " [$ecu]" } ?: "") }.ifEmpty { "No codes reported" }, raw)
                is DiagnosticScanResult.Failed -> DiagnosticSnapshot(request, false, result.reason, raw)
            }
        }
        val mid = request.takeLast(2).toInt(16)
        if (mid % 32 == 0) return discover(request, raw)
        val tests = monitorTests(raw, mid)
        val reason = when {
            tests.isNotEmpty() -> tests.joinToString(" | ")
            raw.isBlank() || raw.contains("NO DATA", true) -> "No monitor data"
            ObdResponseParser.frames(raw).isEmpty() -> "Malformed or incomplete transport"
            ObdResponseParser.frames(raw).any { it.service != 0x46 || it.pid != mid } -> "Wrong service or MID"
            ObdResponseParser.frames(raw).map { it.header }.toSet() != providers[request] -> "Partial or unexpected ECU response"
            else -> "Malformed nine-byte monitor record"
        }
        return DiagnosticSnapshot(request, tests.isNotEmpty(), reason, raw)
    }

    private suspend fun sendDiscovery(): String = try {
        send("0600")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ""
    }

    private fun discover(request: String, raw: String): DiagnosticSnapshot {
        val base = request.takeLast(2).toInt(16)
        val frames = ObdResponseParser.frames(raw)
        val ids = SensorDecoder.supportedPids(raw, 6, base)?.takeIf {
            if (base == 0) expected.isEmpty() || frames.all { it.header in expected }
            else frames.map { it.header }.toSet() == providers[request]
        }
        if (ids != null) for (f in frames) {
            for (id in SensorDecoder.supportedPids(f.hex(), 6, base).orEmpty())
                providers.getOrPut(id) { mutableSetOf() }.add(f.header)
        }
        val continuation = ids?.firstOrNull { it.takeLast(2).toInt(16) % 32 == 0 }
        // Preserve advertised MID 35 in the bitmap evidence but omit its standalone
        // query during automatic recording. Other supported monitors remain available.
        monitors += ids.orEmpty().filterNot { it == continuation || it == "0635" }
        if (continuation != null) requests.addLast(continuation)
        else {
            requests.addAll(monitors)
        }
        return DiagnosticSnapshot(request, ids != null, ids?.joinToString(" ")?.ifEmpty { "No monitors advertised" }
            ?: "Monitor support unavailable", raw)
    }

    private fun monitorTests(raw: String, mid: Int): List<String> {
        val tests = mutableListOf<String>()
        val frames = ObdResponseParser.frames(raw)
        if (frames.map { it.header }.toSet() != providers["06%02X".format(mid)]) return emptyList()
        if (frames.any { it.service != 0x46 || it.pid != mid ||
                it.header !in providers["06%02X".format(mid)].orEmpty() }) return emptyList()
        for (frame in frames) {
            val payload = listOf(mid) + frame.data
            if (payload.size % 9 != 0) return emptyList()
            for (row in payload.chunked(9)) {
                if (row[0] != mid) return emptyList()
                val m = com.autodiagi.vehiclemonitor.diagnostics.ReportQuality.mode06Record(row) ?: return emptyList()
                tests += "${frame.header ?: "ECU unknown"} MID %02X TID %02X UASID %02X raw %04X min %04X max %04X · unscaled, no verdict".format(
                    m.mid, m.tid, m.uasid, m.value, m.min, m.max)
            }
        }
        return tests
    }
}
