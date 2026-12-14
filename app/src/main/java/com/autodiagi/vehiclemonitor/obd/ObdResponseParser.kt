package com.autodiagi.vehiclemonitor.obd

data class ObdFrame(
    val header: String?,
    val service: Int,
    val pid: Int?,
    val data: List<Int>
)

object ObdResponseParser {
    fun frames(response: String): List<ObdFrame> = response
        .split('\r', '\n', '>')
        .mapNotNull(::parseLine)

    fun payload(response: String, service: Int, pid: Int): List<Int>? =
        frames(response).firstOrNull { it.service == service && it.pid == pid }?.data

    private fun parseLine(line: String): ObdFrame? {
        val trimmed = line.trim().uppercase()
        if (trimmed.isEmpty() || trimmed.contains("NO DATA") || trimmed.contains("ERROR")) return null

        val tokens = if (trimmed.matches(Regex("[0-9A-F]+")) && trimmed.length % 2 == 0) {
            trimmed.chunked(2)
        } else {
            trimmed.split(Regex("\\s+"))
        }
        val byteTokens = tokens.mapNotNull { token ->
            token.takeIf { it.matches(Regex("[0-9A-F]{2}")) }?.toIntOrNull(16)
        }
        val serviceIndex = byteTokens.indexOfFirst { it in 0x40..0x7F }
        if (serviceIndex < 0) return null

        val service = byteTokens[serviceIndex]
        val dtcService = service == 0x43 || service == 0x47 || service == 0x4A
        val pid = if (dtcService) null else byteTokens.getOrNull(serviceIndex + 1)
        val data = byteTokens.drop(serviceIndex + if (dtcService) 1 else 2)
        val header = tokens.firstOrNull { it.matches(Regex("[0-9A-F]{3,8}")) }
        return ObdFrame(header, service, pid, data)
    }
}
