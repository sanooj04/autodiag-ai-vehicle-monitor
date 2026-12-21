package com.autodiagi.vehiclemonitor.obd

internal fun codeMeaning(code: String) = when (code) {
    "P0101" -> "Mass airflow range or performance"
    "P0117", "P0118" -> "Coolant temperature circuit input out of range"
    "P0128" -> "Coolant below thermostat regulating temperature"
    "P0135" -> "Oxygen sensor heater circuit · bank 1 sensor 1"
    "P0171", "P0174" -> "Mixture too lean · bank " + if (code == "P0171") "1" else "2"
    "P0172", "P0175" -> "Mixture too rich · bank " + if (code == "P0172") "1" else "2"
    "P0300" -> "Random or multiple cylinder misfire"
    "P0420", "P0430" -> "Catalyst efficiency below threshold · bank " + if (code == "P0420") "1" else "2"
    "P0442" -> "Small evaporative emissions leak"
    "P0455" -> "Large evaporative emissions leak"
    "P0562" -> "Low system voltage"
    "U0100" -> "Lost communication with engine control module"
    else -> if (code.matches(Regex("P030[1-9]"))) "Cylinder ${code.last()} misfire"
        else "Check the vehicle-specific service manual for this code"
}

internal fun readinessSummary(reply: String): String? {
    val rows = ObdResponseParser.frames(reply)
    if (rows.isEmpty() || rows.any { it.service != 0x41 || it.pid != 1 || it.data.size != 4 }) return null
    return rows.joinToString("\n") { frame ->
        val (a,b,c,d) = frame.data
        val supported = (b and 7) or (c shl 3)
        val pending = supported and (((b shr 4) and 7) or (d shl 3))
        val total = supported.countOneBits()
        "${frame.header ?: "ECU"} · MIL ${if (a and 128 != 0) "on" else "off"} · ${a and 127} codes · " +
            if (total == 0) "no monitor support reported" else
                "${total-pending.countOneBits()}/$total monitors complete since clearing · completion does not establish a pass"
    }
}

internal object FreezeFrame {
    val pids = listOf(2, 4, 5, 12, 13, 17)
    fun providers(reply: String, pid: Int): Set<String?> {
        if (pid !in pids) return emptySet()
        return ObdResponseParser.frames(reply).filter {
            it.service == 0x42 && it.pid == 0 && it.data.size == 5 && it.data.first() == 0 &&
                it.data[1 + (pid-1)/8] and (128 shr ((pid-1)%8)) != 0
        }.map { it.header }.toSet()
    }
    fun describe(reply: String, pid: Int, providers: Set<String?>): String? {
        val frames = ObdResponseParser.frames(reply)
        if (frames.isEmpty() || frames.groupBy { it.header }.any { it.value.size != 1 }) return null
        val values = frames.map { frame ->
            if (frame.service != 0x42 || frame.pid != pid || frame.header !in providers ||
                frame.data.firstOrNull() != 0) return null
            val data = frame.data.drop(1)
            val text = if (pid == 2) {
                if (data.size != 2) return null
                if (data.all { it == 0 }) "No triggering DTC" else DiagnosticParser.decodeCode(data[0],data[1])
            } else {
                val hex = "41%02X".format(pid) + data.joinToString("") { "%02X".format(it) }
                val value = SensorDecoder.decode("01%02X".format(pid), hex) ?: return null
                "${value.name} · %.1f ${value.unit.replace("%","%%")}".format(value.value)
            }
            "${frame.header ?: "ECU"} · $text"
        }
        return values.joinToString("\n")
    }
}
