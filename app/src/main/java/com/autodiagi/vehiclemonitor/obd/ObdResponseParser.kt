package com.autodiagi.vehiclemonitor.obd

data class ObdFrame(val header: String?, val service: Int, val pid: Int?, val data: List<Int>) {
    fun hex() = (listOfNotNull(service, pid) + data).joinToString("") { "%02X".format(it) }
}

object ObdResponseParser {
    private data class Assembly(val size: Int, var seq: Int, val bytes: MutableList<Int>)
    private val address = Regex("^(7E[89A-F]|18DAF1[0-9A-F]{2})")
    private val hex = Regex("(?:[0-9A-F]{2})+")
    private val echo = Regex("0[1234679A]([A-F0-9]{2})?")

    // Transports consume the prompt before returning. Reject the entire batch on damaged framing.
    fun frames(response: String): List<ObdFrame> {
        val result = mutableListOf<ObdFrame>()
        val pending = mutableMapOf<String?, Assembly>()
        fun emit(id: String?, bytes: List<Int>): Boolean {
            val service = bytes.firstOrNull() ?: return false
            if (service == 0x62) {
                if (id == null || bytes.size < 3) return false
                result += ObdFrame(id, service, bytes[1] * 256 + bytes[2], bytes.drop(3))
                return true
            }
            if (service !in setOf(0x41,0x42,0x43,0x44,0x46,0x47,0x49,0x4A,0x7F)) return false
            val hasPid = service in setOf(0x41,0x42,0x46,0x49,0x7F)
            if (hasPid && bytes.size < 2) return false
            result += ObdFrame(id, service, if (hasPid) bytes[1] else null, bytes.drop(if (hasPid) 2 else 1))
            return true
        }
        for (line in response.trim().removeSuffix(">").uppercase().split('\r','\n')) {
            var s = line.trim().replace(" ", "").removePrefix("SEARCHING...")
            if (s.isEmpty() || result.isEmpty() && pending.isEmpty() && echo.matches(s)) continue
            if (s.length == 3 && ':' !in s) {
                val n = s.toIntOrNull(16) ?: return emptyList()
                if (n < 1 || pending.containsKey(null)) return emptyList()
                pending[null] = Assembly(n, 0, mutableListOf())
                continue
            }
            val numbered = ':' in s
            val id = if (numbered) null else address.find(s)?.value
            val seq = if (numbered) s.substringBefore(':').toIntOrNull(16) ?: return emptyList() else -1
            s = if (numbered) s.substringAfter(':') else s.drop(id?.length ?: 0)
            if (s.length > 8190 || !hex.matches(s)) return emptyList()
            val bytes = s.chunked(2).map { it.toInt(16) }
            val pci = bytes.first()
            if (id != null && bytes.size > 8) return emptyList()
            when {
                numbered || id != null && pci in 32..47 -> {
                    val a = pending[id] ?: return emptyList()
                    if (a.seq != (if (numbered) seq else pci and 15)) return emptyList()
                    a.seq = (a.seq + 1) % 16
                    val part = if (numbered) bytes else bytes.drop(1)
                    if (part.isEmpty() || part.size > 7 || a.bytes.size + part.size < a.size &&
                        part.size != (if (a.bytes.isEmpty()) 6 else 7)) return emptyList()
                    a.bytes.addAll(part)
                    if (a.bytes.size >= a.size) {
                        if (!emit(id, a.bytes.take(a.size))) return emptyList()
                        pending.remove(id)
                    }
                }
                pending.containsKey(id) -> return emptyList()
                id == null -> if (!emit(null, bytes)) return emptyList()
                pci in 1..7 -> if (bytes.size <= pci || !emit(id, bytes.drop(1).take(pci))) return emptyList()
                pci in 16..31 && bytes.size == 8 -> {
                    val n = (pci and 15) * 256 + bytes[1]
                    if (n <= 7) return emptyList()
                    pending[id] = Assembly(n, 1, bytes.drop(2).toMutableList())
                }
                else -> return emptyList()
            }
        }
        if (pending.isNotEmpty() || result.map { it.header == null }.distinct().size > 1) return emptyList()
        return result.distinct().sortedBy { it.header }
    }

    fun payload(response: String, service: Int, pid: Int): List<Int>? {
        val all = frames(response)
        if (all.any { it.service != service || it.pid != pid } ||
            all.groupBy { it.header }.any { it.value.size > 1 }) return null
        return all.firstOrNull()?.data
    }
}
