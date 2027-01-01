package com.autodiagi.vehiclemonitor.diagnostics.anomaly

import com.autodiagi.vehiclemonitor.obd.polling.TelemetryFrame

class CrossSignalConsistencyRule : AnomalyRule {
    override fun evaluate(regime: OperatingRegime, frames: List<TelemetryFrame>): AnomalyFinding? {
        val stft = frames.lastOrNull { it.pid == "0106" }?.value
        val ltft = frames.lastOrNull { it.pid == "0107" }?.value

        if (stft != null && ltft != null) {
            val totalTrim = stft + ltft
            if (totalTrim > 25f || totalTrim < -25f) {
                return AnomalyFinding(
                    code = "FUEL_TRIM_IMBALANCE",
                    severity = "MEDIUM",
                    score = 0.75f,
                    pids = listOf("0106", "0107"),
                    reason = "Total fuel trim out of bounds: " + totalTrim + "%"
                )
            }
        }
        return null
    }
}
