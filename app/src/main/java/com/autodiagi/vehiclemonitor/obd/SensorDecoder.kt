package com.autodiagi.vehiclemonitor.obd

data class SensorReading(
    val pid: String,
    val name: String,
    val value: Float,
    val unit: String
)

object SensorDecoder {
    private val quality = com.autodiagi.vehiclemonitor.diagnostics.ReportQuality
    private fun readiness(bytes: List<Int>): List<SensorReading> {
        val raw = quality.driveCycle(bytes) ?: return emptyList()
        if (raw.a != 0) return emptyList()
        val diesel = raw.b and 8 != 0
        val types = if (diesel) listOf("NMHC catalyst","NOx/SCR",null,"Boost",null,"Exhaust sensor","PM filter","EGR/VVT")
            else listOf("Catalyst","Heated catalyst","EVAP","Secondary air","GPF","Oxygen sensor","Oxygen heater","EGR/VVT")
        val names = listOf("Misfire","Fuel system","Components") + types
        val enabled = (raw.b and 7) or (raw.c shl 3)
        val incomplete = ((raw.b shr 4) and 7) or (raw.d shl 3)
        val type = if (diesel) "compression" else "spark"
        return names.mapIndexedNotNull { i, name ->
            if (name == null || enabled and (1 shl i) == 0) null
            else SensorReading("0141", "Drive cycle · $type · $name", if (incomplete and (1 shl i) == 0) 1f else 0f, "readiness")
        }.ifEmpty { listOf(SensorReading("0141", "Drive cycle · $type · monitors enabled", 0f, "count")) }
    }
    private val definitions = mapOf(
        "0101" to SensorDefinition("MIL On", "boolean", 4) { a, _, _, _ -> if (a and 0x80 != 0) 1f else 0f },
        "0103" to SensorDefinition("Fuel system 1", "status", 2) { a, _, _, _ -> a.toFloat() },
        "0104" to SensorDefinition("Calculated Engine Load", "%", 1) { a, _, _, _ -> percent(a) },
        "0105" to SensorDefinition("Coolant Temp", "°C", 1) { a, _, _, _ -> a - 40f },
        "0106" to SensorDefinition("Short Term Fuel Trim Bank 1", "%", 1) { a, _, _, _ -> trim(a) },
        "0107" to SensorDefinition("Long Term Fuel Trim Bank 1", "%", 1) { a, _, _, _ -> trim(a) },
        "0108" to SensorDefinition("Short Term Fuel Trim Bank 2", "%", 1) { a, _, _, _ -> trim(a) },
        "0109" to SensorDefinition("Long Term Fuel Trim Bank 2", "%", 1) { a, _, _, _ -> trim(a) },
        "010A" to SensorDefinition("Fuel Pressure", "kPa", 1) { a, _, _, _ -> a * 3f },
        "010B" to SensorDefinition("Intake Manifold Pressure", "kPa", 1) { a, _, _, _ -> a.toFloat() },
        "010C" to SensorDefinition("Engine RPM", "RPM", 2) { a, b, _, _ -> (a * 256f + b) / 4f },
        "010D" to SensorDefinition("Vehicle Speed", "km/h", 1) { a, _, _, _ -> a.toFloat() },
        "010E" to SensorDefinition("Ignition timing advance", "°", 1) { a, _, _, _ -> a / 2f - 64f },
        "010F" to SensorDefinition("Intake Air Temp", "°C", 1) { a, _, _, _ -> a - 40f },
        "0110" to SensorDefinition("MAF Air Flow", "g/s", 2) { a, b, _, _ -> (a * 256f + b) / 100f },
        "0111" to SensorDefinition("Throttle Position", "%", 1) { a, _, _, _ -> percent(a) },
        "0112" to SensorDefinition("Commanded Secondary Air", "status", 1) { a, _, _, _ -> a.toFloat() },
        "011F" to SensorDefinition("Engine Run Time", "s", 2) { a, b, _, _ -> (a * 256f + b).toFloat() },
        "0120" to SensorDefinition("Supported PID Bitmap 21-40", "bitmap", 4) { a, b, c, d -> (((a.toLong() shl 24) or (b.toLong() shl 16) or (c.toLong() shl 8) or d.toLong())).toFloat() },
        "0121" to SensorDefinition("Distance With MIL On", "km", 2) { a, b, _, _ -> (a * 256f + b) },
        "0123" to SensorDefinition("Fuel Rail Pressure", "kPa", 2) { a, b, _, _ -> (a * 256f + b) * 10f },
        "012C" to SensorDefinition("EGR Commanded", "%", 1) { a, _, _, _ -> percent(a) },
        "012D" to SensorDefinition("EGR Error", "%", 1) { a, _, _, _ -> (a - 128f) * (100f / 128f) },
        "012E" to SensorDefinition("Evaporative Purge", "%", 1) { a, _, _, _ -> percent(a) },
        "012F" to SensorDefinition("Fuel Tank Level", "%", 1) { a, _, _, _ -> percentByte(a) },
        "0130" to SensorDefinition("Warm-ups Since Codes Cleared", "count", 1) { a, _, _, _ -> a.toFloat() },
        "0131" to SensorDefinition("Distance Since Codes Cleared", "km", 2) { a, b, _, _ -> (a * 256f + b) },
        "0133" to SensorDefinition("Barometric Pressure", "kPa", 1) { a, _, _, _ -> a.toFloat() },
        "0142" to SensorDefinition("Control Module Voltage", "V", 2) { a, b, _, _ -> (a * 256f + b) / 1000f },
        "0143" to SensorDefinition("Absolute Engine Load", "%", 2) { a, b, _, _ -> (a * 256f + b) * (100f / 255f) },
        "0144" to SensorDefinition("Commanded Equivalence Ratio", "ratio", 2) { a, b, _, _ -> (a * 256f + b) / 32768f },
        "0145" to SensorDefinition("Relative Throttle Position", "%", 1) { a, _, _, _ -> percent(a) },
        "0146" to SensorDefinition("Ambient Air Temp", "°C", 1) { a, _, _, _ -> a - 40f },
        "0149" to SensorDefinition("Accelerator Pedal Position D", "%", 1) { a, _, _, _ -> percent(a) },
        "014A" to SensorDefinition("Accelerator Pedal Position E", "%", 1) { a, _, _, _ -> percent(a) },
        "014B" to SensorDefinition("Accelerator Pedal Position F", "%", 1) { a, _, _, _ -> percent(a) },
        "014C" to SensorDefinition("Commanded Throttle Actuator", "%", 1) { a, _, _, _ -> percent(a) },
        "0151" to SensorDefinition("Fuel Type", "code", 1) { a, _, _, _ -> a.toFloat() },
        "015C" to SensorDefinition("Engine Oil Temperature", "°C", 1) { a, _, _, _ -> a - 40f },
        "015E" to SensorDefinition("Fuel Rate", "L/h", 2) { a, b, _, _ -> (a * 256f + b) * 0.05f },
        "01A6" to SensorDefinition("ECU Odometer", "km", 4) { a, b, c, d -> ((a.toLong() shl 24) or (b.toLong() shl 16) or (c.toLong() shl 8) or d.toLong()).toFloat() / 10f }
    )

    fun decode(pid: String, response: String): SensorReading? {
        return decodeAll(pid, response).firstOrNull()
    }

    fun decodeAll(pid: String, response: String): List<SensorReading> {
        val normalizedPid = pid.uppercase()
        if (normalizedPid.length != 4 || normalizedPid.take(2) != "01") return emptyList()
        val payload = ObdResponseParser.payload(response, 0x41, normalizedPid.substring(2).toIntOrNull(16) ?: return emptyList())
            ?: return emptyList()
        when (normalizedPid) {
            "0141" -> return readiness(payload)
            "0147" -> return quality.throttleB(payload)?.let { listOf(SensorReading("0147","Absolute throttle B", it.toFloat(), "%")) }.orEmpty()
            "0113" -> return quality.oxygenPresence(payload)?.let { positions ->
                val label = positions.joinToString { "B${it.bank}S${it.sensor}" }.ifEmpty { "none" }
                listOf(SensorReading("0113","Oxygen sensors · $label", positions.size.toFloat(), "count"))
            }.orEmpty()
        }
        val definition = definitions[normalizedPid] ?: oxygenDefinition(normalizedPid) ?: catalystDefinition(normalizedPid)
            ?: return emptyList()
        if (payload.size != definition.length) return emptyList()

        val value = definition.decode(
            payload[0],
            payload.getOrElse(1) { 0 },
            payload.getOrElse(2) { 0 },
            payload.getOrElse(3) { 0 }
        )
        if (!value.isFinite()) return emptyList()
        val readings = mutableListOf(SensorReading(normalizedPid, definition.name, value, definition.unit))
        val pidNumber = normalizedPid.substring(2).toIntOrNull(16) ?: return readings
        when (pidNumber) {
            0x03 -> if (payload[1] != 0) {
                readings += SensorReading(normalizedPid, "Fuel system 2", payload[1].toFloat(), "status")
            }
            0x01 -> readings += SensorReading(normalizedPid, "Stored DTC Count", (payload[0] and 0x7F).toFloat(), "count")
            in 0x14..0x1B -> quality.oxygenSensor(payload)?.trimPercent?.let { readings += SensorReading(
                normalizedPid,
                "Oxygen Sensor ${pidNumber - 0x13} Fuel Trim",
                it.toFloat(),
                "%"
            ) }
            in 0x24..0x2B -> readings += SensorReading(
                normalizedPid,
                "Wide Range O2 Sensor ${pidNumber - 0x23} Voltage",
                (payload[2] * 256f + payload[3]) / 8192f,
                "V"
            )
            in 0x34..0x3B -> readings += SensorReading(
                normalizedPid,
                "Wide Range O2 Sensor ${pidNumber - 0x33} Current",
                (payload[2] * 256f + payload[3]) / 256f - 128f,
                "mA"
            )
        }
        return readings
    }

    fun supportedPids(response: String, mode: Int = 0x01, basePid: Int = 0x00): Set<String>? {
        val replies = ObdResponseParser.frames(response)
        if (basePid !in 0..224 || basePid % 32 != 0 ||
            replies.any { it.service != mode + 0x40 || it.pid != basePid || it.data.size != 4 } ||
            replies.filter { it.header != null }.groupBy { it.header }.any { it.value.size > 1 }) return null
        if (replies.isEmpty()) return null
        return replies.flatMapTo(linkedSetOf()) { frame ->
            (0 until 32).filter { bit ->
                frame.data[bit / 8] and (0x80 ushr (bit % 8)) != 0 && basePid + bit < 255
            }.map { bit -> "%02X%02X".format(mode, basePid + bit + 1) }
        }
    }

    fun fuelStatus(code: Int): String = when (code) {
        0 -> "No status"
        1 -> "Open loop · warming up"
        2 -> "Closed loop · oxygen feedback"
        4 -> "Open loop · load or deceleration"
        8 -> "Open loop · system fault"
        16 -> "Closed loop · feedback fault"
        else -> "Unknown status ($code)"
    }

    fun knownPids(): Set<String> = buildSet {
        addAll(definitions.keys)
        addAll(listOf("0141","0147","0113"))
        addAll((0x14..0x1B).map { "01%02X".format(it) })
        addAll((0x24..0x2B).map { "01%02X".format(it) })
        addAll((0x34..0x3B).map { "01%02X".format(it) })
        addAll((0x3C..0x3F).map { "01%02X".format(it) })
    }

    private fun oxygenDefinition(pid: String): SensorDefinition? {
        val number = pid.substring(2).toIntOrNull(16) ?: return null
        return when (number) {
            in 0x14..0x1B -> {
                val sensor = number - 0x13
                SensorDefinition("Oxygen Sensor $sensor Voltage", "V", 2) { a, _, _, _ -> a / 200f }
            }
            in 0x24..0x2B -> {
                val sensor = number - 0x23
                SensorDefinition("Wide Range O2 Sensor $sensor Equivalence Ratio", "ratio", 4) { a, b, _, _ -> (a * 256f + b) / 32768f }
            }
            in 0x34..0x3B -> {
                val sensor = number - 0x33
                SensorDefinition("Wide Range O2 Sensor $sensor Equivalence Ratio", "ratio", 4) { a, b, _, _ -> (a * 256f + b) / 32768f }
            }
            else -> null
        }
    }

    private fun catalystDefinition(pid: String): SensorDefinition? {
        val number = pid.substring(2).toIntOrNull(16) ?: return null
        if (number !in 0x3C..0x3F) return null
        val bank = (number - 0x3B + 1) / 2
        val sensor = (number - 0x3C) % 2 + 1
        return SensorDefinition("Catalyst Temperature Bank $bank Sensor $sensor", "°C", 2) { a, b, _, _ ->
            (a * 256f + b) / 10f - 40f
        }
    }

    private data class SensorDefinition(
        val name: String,
        val unit: String,
        val length: Int,
        val decode: (Int, Int, Int, Int) -> Float
    )

    private fun percent(value: Int): Float = value * (100f / 255f)
    private fun percentByte(value: Int): Float = value * (100f / 255f)
    private fun trim(value: Int): Float = (value - 128f) * (100f / 128f)
}
