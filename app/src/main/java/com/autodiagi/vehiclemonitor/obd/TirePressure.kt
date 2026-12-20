package com.autodiagi.vehiclemonitor.obd

// Optional read-only DID for an adapter/vehicle with a documented four-byte layout.
// No default DID, probing, address changes or pressure inferred from unrelated PIDs.
internal class TirePressureProfile private constructor(val header: String, val command: String, val scale: Float) {
    companion object {
        private val format = Regex("""(7E[89A-F]|18DAF1[0-9A-F]{2}) ([0-9A-F]{4}) (0\.5|1|2|2\.5|4)""")
        fun parse(spec: String?): TirePressureProfile? {
            val match = format.matchEntire(spec?.trim()?.uppercase() ?: return null) ?: return null
            val (header, did, scale) = match.destructured
            return TirePressureProfile(header, "22$did", scale.toFloat())
        }
    }

    fun decode(reply: String): List<SensorReading> {
        val frame = ObdResponseParser.frames(reply).singleOrNull() ?: return emptyList()
        if (frame.header != header || frame.service != 0x62 || frame.pid != command.drop(2).toInt(16) ||
            frame.data.size != 4) return emptyList()
        return listOf("Front left", "Front right", "Rear left", "Rear right").mapIndexedNotNull { i, wheel ->
            val raw = frame.data[i]
            if (raw == 255) null else SensorReading("TPMS-${i+1}", "$wheel tire pressure", raw * scale, "kPa")
        }
    }
}
