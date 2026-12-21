package com.autodiagi.vehiclemonitor.analysis

import kotlin.math.abs

internal fun idleComparison(records: List<SessionEvidence>): String {
    val rows = records.filter { it.session.status == "completed" && it.warmIdle.size >= 6 }
        .sortedByDescending { it.session.startTimeUtc }
    if (rows.size < 8) return "Trend learning · ${rows.size}/8 comparable sessions with at least 6 points"
    val reference = rows.drop(3).take(12)
    val engine = VehicleBaselineEngine()
    val baseline = engine.calculateBaseline(reference.flatMap { it.warmIdle.takeLast(100) }, reference.size)
        ?: return "Insufficient baseline"
    val medians = rows.take(3).map { it.warmIdle.sorted().let { sorted -> sorted[sorted.size/2] } }
    val delta = medians.map { it - baseline.baselineValue }
    val threshold = maxOf(100f, 3f * baseline.standardDeviation)
    val shift = when {
        delta.all { it > threshold } -> "Persistently higher warm idle"
        delta.all { it < -threshold } -> "Persistently lower warm idle"
        else -> "No consistent idle shift"
    }
    val confidence = if (reference.size >= 10 && rows.take(3).all { it.warmIdle.size >= 30 }) "higher" else "limited"
    return "$shift · $confidence evidence confidence\nRecent medians ${medians.joinToString { it.toInt().toString() }} RPM vs ${baseline.baselineValue.toInt()} RPM in ${reference.size} earlier sessions. A shift needs three readings above or below the reference by more than ${threshold.toInt()} RPM. Accessory load may vary."
}
