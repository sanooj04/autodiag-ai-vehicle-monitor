package com.autodiagi.vehiclemonitor.diagnostics.anomaly

import com.autodiagi.vehiclemonitor.obd.polling.TelemetryFrame

class StateGatedBoundsRule : AnomalyRule {
    override fun evaluate(regime: OperatingRegime, frames: List<TelemetryFrame>): AnomalyFinding? {
        val latestEct = frames.lastOrNull { it.pid == "0105" }?.value
        if (latestEct != null && latestEct > 115f) {
            return AnomalyFinding(
                code = "ECT_OVERHEAT",
                severity = "HIGH",
                score = 0.95f,
                pids = listOf("0105"),
                reason = "Coolant temperature critically high during " + regime
            )
        }
        return null
    }
}
