package com.autodiagi.vehiclemonitor.obd.polling

enum class PidPriority(val weight: Int, val intervalMs: Long) {
    FAST(weight = 4, intervalMs = 100L),
    MEDIUM(weight = 2, intervalMs = 500L),
    SLOW(weight = 1, intervalMs = 2000L)
}

