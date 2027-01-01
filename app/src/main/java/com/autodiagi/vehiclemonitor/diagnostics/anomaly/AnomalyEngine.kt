package com.autodiagi.vehiclemonitor.diagnostics.anomaly

import com.autodiagi.vehiclemonitor.obd.polling.TelemetryFrame
import java.util.concurrent.ConcurrentHashMap

class AnomalyEngine(
    private val rules: List<AnomalyRule> = listOf(
        StateGatedBoundsRule(),
        CrossSignalConsistencyRule(),
        EwmaDriftRule()
    )
) {
    private val cooldownMap = ConcurrentHashMap<String, Long>()
    private val cooldownPeriodMs = 30_000L

    fun process(regime: OperatingRegime, frames: List<TelemetryFrame>): List<AnomalyFinding> {
        val now = System.currentTimeMillis()
        val findings = mutableListOf<AnomalyFinding>()

        for (rule in rules) {
            val finding = rule.evaluate(regime, frames)
            if (finding != null) {
                val lastTriggered = cooldownMap[finding.code] ?: 0L
                if (now - lastTriggered > cooldownPeriodMs) {
                    cooldownMap[finding.code] = now
                    findings.add(finding)
                }
            }
        }
        return findings
    }
}
