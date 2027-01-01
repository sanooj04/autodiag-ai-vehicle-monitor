package com.autodiagi.vehiclemonitor.diagnostics.anomaly

import com.autodiagi.vehiclemonitor.obd.polling.TelemetryFrame

class EwmaDriftRule : AnomalyRule {
    private var ewmaVoltage: Float? = null
    private val alpha = 0.1f

    override fun evaluate(regime: OperatingRegime, frames: List<TelemetryFrame>): AnomalyFinding? {
        val voltage = frames.lastOrNull { it.pid == "0142" }?.value ?: return null
        val currentEwma = ewmaVoltage

        if (currentEwma == null) {
            ewmaVoltage = voltage
            return null
        }

        val updated = alpha * voltage + (1 - alpha) * currentEwma
        ewmaVoltage = updated

        if (voltage < 11.8f) {
            return AnomalyFinding(
                code = "VOLTAGE_SAG",
                severity = "HIGH",
                score = 0.85f,
                pids = listOf("0142"),
                reason = "Battery voltage dropped to " + voltage + "V"
            )
        }

        return null
    }
}
