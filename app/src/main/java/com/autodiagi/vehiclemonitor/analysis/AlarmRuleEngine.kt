package com.autodiagi.vehiclemonitor.analysis

data class AlarmRuleResult(
    val type: String,
    val shouldTrigger: Boolean,
    val shouldResolve: Boolean,
    val detail: String? = null
)

object AlarmRuleEngine {
    fun coolant(coolantTempC: Float?): AlarmRuleResult {
        val valid = coolantTempC?.takeIf { it.isFinite() && it in -40f..200f }
        return when {
            valid != null && valid > 105f -> AlarmRuleResult(
                type = "coolant_over_temperature",
                shouldTrigger = true,
                shouldResolve = false,
                detail = "Fresh ECU coolant temperature is ${valid.toInt()} °C."
            )
            valid != null && valid <= 98f -> AlarmRuleResult(
                type = "coolant_over_temperature",
                shouldTrigger = false,
                shouldResolve = true
            )
            else -> AlarmRuleResult(
                type = "coolant_over_temperature",
                shouldTrigger = false,
                shouldResolve = false
            )
        }
    }

    fun voltage(engineRunning: Boolean, voltageV: Float?): AlarmRuleResult {
        val valid = voltageV?.takeIf { it.isFinite() && it in 1f..18f }
        return when {
            engineRunning && valid != null && valid < 12.0f -> AlarmRuleResult(
                type = "low_running_voltage",
                shouldTrigger = true,
                shouldResolve = false,
                detail = "Fresh ECU voltage is ${"%.1f".format(valid)} V while engine RPM is non-zero."
            )
            engineRunning && valid != null && valid >= 12.8f -> AlarmRuleResult(
                type = "low_running_voltage",
                shouldTrigger = false,
                shouldResolve = true
            )
            else -> AlarmRuleResult(
                type = "low_running_voltage",
                shouldTrigger = false,
                shouldResolve = false
            )
        }
    }

    fun lowFuel(fuelPercent: Float?): AlarmRuleResult {
        val valid = fuelPercent?.takeIf { it.isFinite() && it in 0f..100f }
        return when {
            valid != null && valid <= 10f -> AlarmRuleResult(
                type = "low_fuel",
                shouldTrigger = true,
                shouldResolve = false,
                detail = "Fuel tank PID 012F reports ${valid.toInt()}%."
            )
            valid != null && valid >= 15f -> AlarmRuleResult(
                type = "low_fuel",
                shouldTrigger = false,
                shouldResolve = true
            )
            else -> AlarmRuleResult(
                type = "low_fuel",
                shouldTrigger = false,
                shouldResolve = false
            )
        }
    }
}
