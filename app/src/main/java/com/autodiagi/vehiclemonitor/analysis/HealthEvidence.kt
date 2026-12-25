package com.autodiagi.vehiclemonitor.analysis

import com.autodiagi.vehiclemonitor.data.DiagnosticScanEntity
import com.autodiagi.vehiclemonitor.data.RecordingSessionEntity

data class HealthPoint(val pid: String, val value: Double, val elapsedRealtimeMillis: Long)

data class SessionEvidence(
    val session: RecordingSessionEntity,
    val warmIdle: List<Float>,
    val peakSpeed: Double?,
    val peakRpm: Double?,
    val peakCoolant: Double?
) {
    val moving get() = (peakSpeed ?: 0.0) > 0 || (session.distanceKm ?: 0.0) > 0
}

fun sessionEvidence(session: RecordingSessionEntity, points: List<HealthPoint>): SessionEvidence {
    // The adapter polls RPM first. Never carry a speed or coolant reading into the next RPM cycle.
    val warm = mutableListOf<Float>()
    var rpm: HealthPoint? = null
    var stopped = false
    var hot = false
    var speedMax: Double? = null
    var rpmMax: Double? = null
    var coolantMax: Double? = null
    fun collect() {
        val sample = rpm ?: return
        if (stopped && hot && sample.value > 0) warm.add(sample.value.toFloat())
    }
    for (p in points) {
        if (!p.value.isFinite()) continue
        val close = rpm?.let { p.elapsedRealtimeMillis - it.elapsedRealtimeMillis in 0..3000L } == true
        when (p.pid) {
            "010C" -> {
                collect()
                rpm = p
                stopped = false
                hot = false
                rpmMax = maxOf(rpmMax ?: p.value, p.value)
            }
            "010D" -> {
                speedMax = maxOf(speedMax ?: p.value, p.value)
                stopped = close && p.value == 0.0
            }
            "0105" -> {
                coolantMax = maxOf(coolantMax ?: p.value, p.value)
                hot = close && p.value in 80.0..105.0
            }
        }
    }
    collect()
    return SessionEvidence(session, warm.takeLast(2000), speedMax, rpmMax, coolantMax)
}

fun savedEvidence(sessions: List<RecordingSessionEntity>, vehicle: String?) =
    sessions.filter { vehicle != null && it.vehicleId == vehicle &&
        (it.status == "completed" || it.status == "interrupted") }

fun savedDistanceKm(saved: List<RecordingSessionEntity>): Double? =
    saved.mapNotNull { it.distanceKm }.filter { it.isFinite() && it >= 0.0 }
        .takeIf { it.isNotEmpty() }?.sum()

fun faultLines(scans: List<DiagnosticScanEntity>, stamp: (Long) -> String): String {
    if (scans.isEmpty()) return "No saved scan"
    val modes = listOf("STORED", "PENDING", "PERMANENT")
    val rows = modes.map { mode ->
        val label = mode.lowercase().replaceFirstChar { it.uppercase() }
        val latest = scans.filter { it.mode == mode }
            .maxWithOrNull(compareBy<DiagnosticScanEntity> { it.scannedAtUtc }.thenBy { it.id })
        val result = when {
            latest == null -> "Not scanned"
            !latest.successful -> "Unavailable · ${latest.resultSummary}"
            else -> latest.resultSummary.split(",").distinct().joinToString(", ")
        }
        val found = latest?.successful == true && result != "No codes reported"
        found to "$label · $result" + (latest?.let { "  " + stamp(it.scannedAtUtc) } ?: "")
    }
    return rows.sortedByDescending { it.first }.joinToString("\n") { it.second }
}
