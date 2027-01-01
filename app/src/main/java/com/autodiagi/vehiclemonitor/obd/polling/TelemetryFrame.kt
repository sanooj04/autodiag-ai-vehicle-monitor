package com.autodiagi.vehiclemonitor.obd.polling

data class TelemetryFrame(
    val pid: String,
    val value: Float,
    val unit: String,
    val quality: Int = 100,
    val regime: String = "UNKNOWN",
    val monotonicMs: Long = System.nanoTime() / 1_000_000,
    val timestamp: Long = System.currentTimeMillis()
)
