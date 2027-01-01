package com.autodiagi.vehiclemonitor.diagnostics.anomaly

import com.autodiagi.vehiclemonitor.obd.polling.TelemetryFrame

data class AnomalyFinding(
    val code: String,
    val severity: String,
    val score: Float,
    val pids: List<String>,
    val reason: String,
    val timestampMs: Long = System.currentTimeMillis()
)

interface AnomalyRule {
    fun evaluate(
        regime: OperatingRegime,
        frames: List<TelemetryFrame>
    ): AnomalyFinding?
}

