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
    data class Success(val codes: List<DiagnosticTroubleCode>, val rawResponse: String = "") : DiagnosticScanResult
    data class Failed(val reason: String) : DiagnosticScanResult
}

object DiagnosticParser {
    fun parse(response: String, mode: DiagnosticMode): DiagnosticScanResult {
        val matchingFrames = ObdResponseParser.frames(response)
            .filter { it.service == mode.responseService }
        if (matchingFrames.isEmpty()) return DiagnosticScanResult.Failed("No valid ${mode.label.lowercase()} DTC response")

        val codes = matchingFrames.flatMap { frame ->
            val payload = frame.data
            val codeBytes = if (mode == DiagnosticMode.STORED && payload.size >= 4 &&
                payload[0] in 1..0x7F && payload.size == 1 + payload[0] * 2
            ) {
                payload.drop(1)
            } else {
                payload
            }
            if (codeBytes.isEmpty() || codeBytes.size % 2 != 0) {
                return DiagnosticScanResult.Failed("Malformed ${mode.label.lowercase()} DTC response")
            }
            codeBytes.chunked(2).mapNotNull { bytes ->
                if (bytes[0] == 0 && bytes[1] == 0) return@mapNotNull null
                DiagnosticTroubleCode(decodeCode(bytes[0], bytes[1]), mode, frame.header)
            }
        }
        return DiagnosticScanResult.Success(codes.distinctBy { Triple(it.code, it.mode, it.ecu) }, response)
    }

    private fun decodeCode(first: Int, second: Int): String {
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
