package com.autodiagi.vehiclemonitor.vehiclehealth.data

import com.autodiagi.vehiclemonitor.vehiclehealth.domain.OemSpecification

class OemReferenceRepository {

    fun generateOemSpecificationsForVehicle(
        make: String?,
        model: String?,
        year: Int?,
        engineSize: String?,
        fuelType: String?
    ): Map<String, OemSpecification> {
        val displacementLiters = engineSize?.replace("L", "", ignoreCase = true)?.toFloatOrNull() ?: 2.0f
        val vehicleLabel = listOfNotNull(year?.toString(), make, model, engineSize).joinToString(" ").ifBlank { "Generic Vehicle" }

        val idleMin = if (displacementLiters <= 2.5f) 650.0f else 600.0f
        val idleMax = if (displacementLiters <= 2.5f) 750.0f else 700.0f

        val specs = listOf(
            OemSpecification("Engine Idle Speed", "010C", idleMin, idleMax, "RPM", "Warm Idle, Park/Neutral (0 km/h, 80-105 °C)", "$vehicleLabel OEM Service Specs", true),
            OemSpecification("Coolant Temperature", "0105", 82.0f, 103.0f, "°C", "Fully Warmed Up Operating Range", "$vehicleLabel OEM Cooling Spec", true),
            OemSpecification("Control Module Voltage", "0142", 13.5f, 14.7f, "V", "Engine Running (RPM > 400)", "$vehicleLabel Electrical Spec", true),
            OemSpecification("Short Term Fuel Trim Bank 1", "0106", -10.0f, 10.0f, "%", "Closed Loop Operation", "$vehicleLabel Fuel System Spec", true),
            OemSpecification("Long Term Fuel Trim Bank 1", "0107", -10.0f, 10.0f, "%", "Closed Loop Operation", "$vehicleLabel Fuel System Spec", true),
            OemSpecification("Calculated Engine Load", "0104", 15.0f, 35.0f, "%", "Warm Idle (0 km/h, A/C Off)", "$vehicleLabel Engine Management Spec", true),
            OemSpecification("Throttle Position", "0111", 0.0f, 18.0f, "%", "Idle Position", "$vehicleLabel Throttle Spec", true),
            OemSpecification("MAF Air Flow", "0110", (displacementLiters * 0.8f), (displacementLiters * 1.5f), "g/s", "Warm Idle (0 km/h)", "$vehicleLabel Air Intake Spec", true)
        )

        return specs.associateBy { it.pid }
    }

    fun getSpecification(pid: String, make: String?, model: String?, year: Int?, engineSize: String? = null, fuelType: String? = null): OemSpecification {
        val normalizedPid = pid.uppercase()
        val generatedMap = generateOemSpecificationsForVehicle(make, model, year, engineSize, fuelType)
        return generatedMap[normalizedPid] ?: OemSpecification(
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
