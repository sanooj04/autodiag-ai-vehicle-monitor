package com.autodiagi.vehiclemonitor.vehiclehealth.domain

data class DtcDetail(
    val code: String,
    val description: String,
    val system: String,
    val severity: HealthSeverity
)

object DtcCatalog {

    private val knownCodes = mapOf(
        "P0100" to DtcDetail("P0100", "Mass Air Flow Circuit Malfunction", "Air Intake & Fuel", HealthSeverity.WARNING),
        "P0101" to DtcDetail("P0101", "Mass Air Flow Circuit Range/Performance Problem", "Air Intake & Fuel", HealthSeverity.WARNING),
        "P0102" to DtcDetail("P0102", "Mass Air Flow Circuit Low Input", "Air Intake & Fuel", HealthSeverity.WARNING),
        "P0103" to DtcDetail("P0103", "Mass Air Flow Circuit High Input", "Air Intake & Fuel", HealthSeverity.WARNING),
        "P0115" to DtcDetail("P0115", "Engine Coolant Temperature Circuit Malfunction", "Cooling System", HealthSeverity.WARNING),
        "P0116" to DtcDetail("P0116", "Engine Coolant Temperature Circuit Range/Performance", "Cooling System", HealthSeverity.WARNING),
        "P0117" to DtcDetail("P0117", "Engine Coolant Temperature Circuit Low Input", "Cooling System", HealthSeverity.WARNING),
        "P0118" to DtcDetail("P0118", "Engine Coolant Temperature Circuit High Input", "Cooling System", HealthSeverity.CRITICAL),
        "P0125" to DtcDetail("P0125", "Insufficient Coolant Temperature for Closed Loop Fuel Control", "Cooling System", HealthSeverity.WARNING),
        "P0128" to DtcDetail("P0128", "Coolant Thermostat Below Thermostat Regulating Temperature", "Cooling System", HealthSeverity.ATTENTION),
        "P0130" to DtcDetail("P0130", "O2 Sensor Circuit Malfunction (Bank 1 Sensor 1)", "Emissions & Fuel", HealthSeverity.WARNING),
        "P0171" to DtcDetail("P0171", "System Too Lean (Bank 1)", "Fuel System", HealthSeverity.WARNING),
        "P0172" to DtcDetail("P0172", "System Too Rich (Bank 1)", "Fuel System", HealthSeverity.WARNING),
        "P0300" to DtcDetail("P0300", "Random/Multiple Cylinder Misfire Detected", "Ignition & Combustion", HealthSeverity.CRITICAL),
        "P0301" to DtcDetail("P0301", "Cylinder 1 Misfire Detected", "Ignition & Combustion", HealthSeverity.WARNING),
        "P0302" to DtcDetail("P0302", "Cylinder 2 Misfire Detected", "Ignition & Combustion", HealthSeverity.WARNING),
        "P0303" to DtcDetail("P0303", "Cylinder 3 Misfire Detected", "Ignition & Combustion", HealthSeverity.WARNING),
        "P0304" to DtcDetail("P0304", "Cylinder 4 Misfire Detected", "Ignition & Combustion", HealthSeverity.WARNING),
        "P0055" to DtcDetail("P0055", "HO2S Heater Resistance (Bank 1 Sensor 3)", "Emissions", HealthSeverity.ATTENTION),
        "C1555" to DtcDetail("C1555", "Chassis Electronic Control Module Performance", "Chassis Electronics", HealthSeverity.ATTENTION)
    )

    fun splitAndParse(rawSummary: String): List<DtcDetail> {
        if (rawSummary.isBlank() || rawSummary.contains("No codes reported", ignoreCase = true)) {
            return emptyList()
        }
        val tokens = rawSummary.split(Regex("[,;\\|\\s]+")).map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val codeRegex = Regex("^[PCBU][0-9A-F]{4}$")
        val validCodes = tokens.filter { it.matches(codeRegex) }.distinct()

        return validCodes.map { code ->
            knownCodes[code] ?: DtcDetail(
                code = code,
                description = "Diagnostic Fault Code $code",
                system = when (code.firstOrNull()) {
                    'P' -> "Powertrain / Engine"
                    'C' -> "Chassis System"
                    'B' -> "Body Control System"
                    'U' -> "Network Communication"
                    else -> "Vehicle Systems"
                },
                severity = HealthSeverity.WARNING
            )
        }
    }
}
