package com.autodiagi.vehiclemonitor.obd

enum class DiagnosticMode(val request: String, val responseService: Int, val label: String) {
    STORED("03", 0x43, "Stored"),
    PENDING("07", 0x47, "Pending"),
    PERMANENT("0A", 0x4A, "Permanent")
}

data class DiagnosticTroubleCode(
    val code: String,
    val mode: DiagnosticMode,
    val ecu: String?
)

sealed interface DiagnosticScanResult {
    data class Success(val codes: List<DiagnosticTroubleCode>, val rawResponse: String = "", val responders: Set<String?> = emptySet()) : DiagnosticScanResult
    data class Failed(val reason: String, val raw: String = "") : DiagnosticScanResult
}

object DiagnosticParser {
    fun parse(response: String, mode: DiagnosticMode, requireCount: Boolean = false): DiagnosticScanResult {
        val matchingFrames = ObdResponseParser.frames(response)
        fun fail(reason: String) = DiagnosticScanResult.Failed(reason, response)
        if (mode == DiagnosticMode.PERMANENT && response.trim().equals("NO DATA", true))
            return fail("Permanent codes unavailable · no ECU reply, support unknown")
        if (matchingFrames.isEmpty()) return fail("Unverified ${mode.label} response")
        if (matchingFrames.all { it.service == 0x7F && it.pid == mode.request.toInt(16) && it.data == listOf(0x11) })
            return fail("Unsupported ${mode.label} service")
        if (matchingFrames.any { it.service != mode.responseService } ||
            matchingFrames.groupBy { it.header }.any { it.value.size != 1 })
            return fail("Partial or ambiguous ${mode.label} response")
        val codes = matchingFrames.flatMap { frame ->
            val bytes = frame.data
            // CAN includes the DTC count. Legacy replies consist of pairs only.
            val payload = when {
                bytes.isEmpty() -> null
                bytes.size % 2 == 0 && frame.header == null && !requireCount -> bytes
                bytes.first() * 2 == bytes.size - 1 -> bytes.drop(1)
                else -> null
            }
            if (payload == null || bytes.size % 2 == 1 && payload.chunked(2).any { it == listOf(0,0) }) {
                return fail("Malformed ${mode.label.lowercase()} DTC response")
            }
            payload.chunked(2).mapNotNull { bytes ->
                if (bytes[0] == 0 && bytes[1] == 0) return@mapNotNull null
                DiagnosticTroubleCode(decodeCode(bytes[0], bytes[1]), mode, frame.header)
            }
        }
        return DiagnosticScanResult.Success(codes.distinctBy { Triple(it.code, it.mode, it.ecu) }, response, matchingFrames.map { it.header }.toSet())
    }

    internal fun decodeCode(first: Int, second: Int): String {
        val family = when (first ushr 6) {
            0 -> 'P'
            1 -> 'C'
            2 -> 'B'
            else -> 'U'
        }
        val firstDigit = (first ushr 4) and 0x03
        val secondDigit = first and 0x0F
        return "$family$firstDigit${secondDigit.toString(16).uppercase()}${second.toString(16).uppercase().padStart(2, '0')}"
    }
}
