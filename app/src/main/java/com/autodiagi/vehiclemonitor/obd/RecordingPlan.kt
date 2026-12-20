package com.autodiagi.vehiclemonitor.obd

import com.autodiagi.vehiclemonitor.data.RecordingEvidence

// Keep the fast channels first. Rotate extra Mode 01 requests to limit latency on slow adapters.
class RecordingPlan(advertised: Set<String>) {
    private val priority = listOf("010C", "010D", "0110", "015E", "0105", "0142", "0103", "010B", "0106", "010E") + recordingPids.keys
    private val sensors = advertised.filter { pid ->
        pid.matches(Regex("01[0-9A-F]{2}")) && pid.takeLast(2).toInt(16) % 32 != 0
    }.sorted()
    private val known = SensorDecoder.knownPids()
    val decoded = (priority + sensors).distinct().filter { it in sensors && it in known }
    private val extra = sensors.filterNot { it in known }
    private var index = 0

    companion object {
        val instruments = setOf("0101", "010C", "010D", "0110", "015E", "0105", "0142", "0103")
    }
    private val core = decoded.filter { it in instruments ||
        ("0110" !in decoded && "015E" !in decoded && it in setOf("010B", "010F")) }
    private val secondary = decoded - core.toSet()
    private var group = 0
    val completedSweep get() = group == 0

    fun nextLiveBatch(recording: Boolean, capacity: Int = 4): List<String> {
        val count = minOf(capacity.coerceIn(1,4), (10 - core.size).coerceAtLeast(1))
        val slice = secondary.drop(group).take(count)
        val batch = core + slice
        group = (group + slice.size).takeIf { it < secondary.size } ?: 0
        if (!completedSweep || !recording || extra.isEmpty()) return batch
        val request = extra[index]
        index = (index + 1) % extra.size
        return batch + request
    }

    fun nextBatch(recording: Boolean): List<String> {
        if (!recording || extra.isEmpty()) return decoded
        val request = extra[index]
        index = (index + 1) % extra.size
        return decoded + request
    }

    fun rawEvidence(sessionId: Long, pid: String, utc: Long, elapsed: Long, reply: String): RecordingEvidence {
        val payload = ObdResponseParser.payload(reply, 0x41, pid.takeLast(2).toInt(16))
        val captured = pid in extra && !payload.isNullOrEmpty()
        return RecordingEvidence(sessionId, "raw/$pid/$elapsed", utc, elapsed, captured,
            if (captured) "Raw ECU reply · no decoder" else "No valid reading", reply)
    }
}
