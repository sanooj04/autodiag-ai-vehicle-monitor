package com.autodiagi.vehiclemonitor.diagnostics.anomaly

enum class OperatingRegime {
    IDLE,
    CRUISE,
    ACCEL_WOT,
    DECEL_OVERRUN,
    WARMUP,
    UNKNOWN
}

class OperatingRegimeClassifier {
    fun classify(
        rpm: Float?,
        vss: Float?,
        tps: Float?,
        ect: Float?
    ): OperatingRegime {
        if (rpm == null || vss == null) return OperatingRegime.UNKNOWN
        if (ect != null && ect < 60f) return OperatingRegime.WARMUP
        if (vss < 3f && rpm < 1000f) return OperatingRegime.IDLE
        if (tps != null && tps > 75f) return OperatingRegime.ACCEL_WOT
        if (tps != null && tps < 5f && vss > 30f) return OperatingRegime.DECEL_OVERRUN
        if (vss > 20f && rpm > 1000f) return OperatingRegime.CRUISE
        return OperatingRegime.UNKNOWN
    }
}

