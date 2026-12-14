package com.autodiagi.vehiclemonitor.analysis

data class MaintenanceObservation(
    val title: String,
    val description: String,
    val urgency: ObservationUrgency,
    val suggestedAction: String
)

enum class ObservationUrgency {
    NORMAL, ADVISORY, INSPECTION_RECOMMENDED, CRITICAL
}

class MaintenanceObservationEngine {

    fun evaluateVehicleHealth(
        avgRpm: Float?,
        coolantTemp: Float?,
        voltage: Float?,
        engineRunning: Boolean?
    ): List<MaintenanceObservation> {
        val observations = mutableListOf<MaintenanceObservation>()

        if (coolantTemp != null && coolantTemp.isFinite() && coolantTemp in -40f..200f && coolantTemp > 105f) {
            observations.add(
                MaintenanceObservation(
                    title = "Coolant Temperature Elevated",
                    description = "A fresh ECU coolant reading reached ${coolantTemp}°C. Vehicle-specific limits have not been verified.",
                    urgency = ObservationUrgency.INSPECTION_RECOMMENDED,
                    suggestedAction = "Stop safely if the vehicle warning lamp is on and follow the manufacturer's guidance."
                )
            )
        }

        if (engineRunning == true && avgRpm != null && avgRpm.isFinite() && avgRpm > 0f &&
            voltage != null && voltage.isFinite() && voltage in 1f..18f && voltage < 13.2f
        ) {
            observations.add(
                MaintenanceObservation(
                    title = "ECU Voltage Below Reference",
                    description = "A fresh ECU voltage reading was ${voltage}V while the engine was running; this alone does not diagnose the charging system.",
                    urgency = ObservationUrgency.ADVISORY,
                    suggestedAction = "Compare with a reliable meter and vehicle service information."
                )
            )
        }

        return observations
    }
}
