package com.autodiagi.vehiclemonitor.obd

import java.nio.charset.StandardCharsets

object VehicleIdentificationParser {
    fun parseVin(response: String): String? {
        val vinBytes = ObdResponseParser.frames(response)
            .filter { it.service == 0x49 && it.pid == 0x02 }
            .flatMap { frame ->
                if (frame.data.isEmpty()) emptyList()
                else if (frame.data.first() in 1..3) frame.data.drop(1)
                else frame.data
            }
        val vin = String(vinBytes.map(Int::toByte).toByteArray(), StandardCharsets.US_ASCII)
            .filter(Char::isLetterOrDigit)
            .uppercase()
        return vin.takeIf { it.length == 17 && it.matches(Regex("[A-HJ-NPR-Z0-9]{17}")) }
    }
}
