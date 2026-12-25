package com.autodiagi.vehiclemonitor.vehiclehealth.data

import com.autodiagi.vehiclemonitor.vehiclehealth.domain.OemSpecification

class OemReferenceRepository {

    private val defaultSpecs = listOf(
        OemSpecification("Control Module Voltage", "0142", 13.2f, 14.8f, "V", "Engine Running (RPM > 0)", "Service Manual - Electrical", true),
        OemSpecification("Coolant Temperature", "0105", 80.0f, 105.0f, "°C", "Fully Warmed Up Engine", "Service Manual - Cooling System", true),
        OemSpecification("Engine Idle Speed", "010C", 600.0f, 900.0f, "RPM", "Warm Idle, Park/Neutral", "Service Manual - Engine Performance", true),
        OemSpecification("Short Term Fuel Trim Bank 1", "0106", -10.0f, 10.0f, "%", "Closed Loop Operation", "Service Manual - Fuel Systems", true),
        OemSpecification("Long Term Fuel Trim Bank 1", "0107", -10.0f, 10.0f, "%", "Closed Loop Operation", "Service Manual - Fuel Systems", true),
        OemSpecification("Calculated Engine Load", "0104", 15.0f, 40.0f, "%", "Warm Idle", "Service Manual - Engine Control", true),
        OemSpecification("Throttle Position", "0111", 0.0f, 20.0f, "%", "Idle", "Service Manual - Fuel Systems", true)
    )

    fun getSpecification(pid: String, make: String?, model: String?, year: Int?): OemSpecification? {
        val normalizedPid = pid.uppercase()
        return defaultSpecs.firstOrNull { it.pid == normalizedPid }
            ?: OemSpecification(
                parameterName = "Parameter $normalizedPid",
                pid = normalizedPid,
                minValue = null,
                maxValue = null,
                unit = "",
                requiredOperatingConditions = "General Reference",
                sourceDocument = "General Automotive Reference Range",
                isVerifiedOemSpec = false
            )
    }
}
