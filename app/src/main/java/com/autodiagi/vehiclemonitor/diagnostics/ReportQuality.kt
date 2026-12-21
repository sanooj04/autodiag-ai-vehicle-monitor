package com.autodiagi.vehiclemonitor.diagnostics

/**
 * Pure report-quality helpers. Inputs must be validated, ECU-specific payloads
 * and monotonic session-relative timestamps. No transport or UI dependencies.
 */
object ReportQuality {
    enum class ReplyStatus {
        DECODED, RAW_ONLY, NO_DATA, TIMEOUT, MALFORMED, UNSUPPORTED, PARTIAL,
        NEGATIVE_RESPONSE, TRANSPORT_ERROR, ADAPTER_ERROR, CANCELLED
    }

    data class Acquisition(val attempted: Int, val counts: Map<ReplyStatus, Int>) {
        init {
            require(attempted >= 0 && counts.values.all { it >= 0 })
            require(counts.values.sumOf { it.toLong() } == attempted.toLong())
        }
        val valid: Int get() = (counts[ReplyStatus.DECODED] ?: 0) +
            (counts[ReplyStatus.RAW_ONLY] ?: 0)
        val decoded: Int get() = counts[ReplyStatus.DECODED] ?: 0
        val successPercent: Double? get() = if (attempted == 0) null else 100.0 * valid / attempted
        val unusable: Int get() = attempted - valid
    }

    data class Sample(val elapsedMs: Long, val value: Double)
    data class Coverage(
        val coveredMs: Long, val durationMs: Long, val integralValueSeconds: Double,
        val sampleMean: Double?, val acceptedSamples: Int
    ) {
        val percent: Double? get() = if (durationMs == 0L) null else 100.0 * coveredMs / durationMs
        val weightedMean: Double? get() = if (coveredMs == 0L) null else integralValueSeconds / (coveredMs / 1000.0)
        val speedDistanceKm: Double? get() = if (coveredMs == 0L) null else integralValueSeconds / 3600.0
    }

    // Do not extrapolate at session boundaries or bridge missing intervals.
    // Conflicting duplicate timestamps are dropped, not arbitrarily averaged.
    fun integrate(samples: List<Sample>, durationMs: Long, maxGapMs: Long): Coverage {
        require(durationMs >= 0 && maxGapMs > 0)
        val clean = samples.filter { it.elapsedMs in 0..durationMs && it.value.isFinite() }
            .groupBy { it.elapsedMs }.values
            .filter { group -> group.map { it.value }.distinct().size == 1 }
            .map { it.first() }.sortedBy { it.elapsedMs }
        var covered = 0L
        var integral = 0.0
        for ((a, b) in clean.zipWithNext()) {
            val gap = b.elapsedMs - a.elapsedMs
            if (gap in 1..maxGapMs) {
                covered += gap
                integral += (a.value / 2.0 + b.value / 2.0) * (gap / 1000.0)
                require(integral.isFinite()) { "Integral outside numeric range" }
            }
        }
        return Coverage(covered, durationMs, integral,
            clean.takeIf { it.isNotEmpty() }?.sumOf { it.value / clean.size }, clean.size)
    }

    enum class ScanState { NOT_REQUESTED, UNVERIFIED, UNSUPPORTED, VALID_EMPTY, VALID_CODES }
    // Caller must validate service, ECU identity, length and complete response.
    fun scanState(requested: Boolean, explicitlyUnsupported: Boolean,
                  completeValidatedResponse: Boolean, codes: List<String>): ScanState = when {
        !requested -> ScanState.NOT_REQUESTED
        explicitlyUnsupported && !completeValidatedResponse -> ScanState.UNSUPPORTED
        !completeValidatedResponse -> ScanState.UNVERIFIED
        codes.isEmpty() -> ScanState.VALID_EMPTY
        else -> ScanState.VALID_CODES
    }

    data class NarrowbandO2(val volts: Double, val trimPercent: Double?)
    fun oxygenSensor(payload: List<Int>): NarrowbandO2? {
        if (payload.size != 2 || payload.any { it !in 0..255 }) return null
        return NarrowbandO2(payload[0] / 200.0,
            payload[1].takeUnless { it == 255 }?.let { (it - 128) * 100.0 / 128.0 })
    }

    fun throttleB(payload: List<Int>): Double? =
        payload.singleOrNull()?.takeIf { it in 0..255 }?.let { it * 100.0 / 255.0 }

    // PID 13: two-bank oxygen sensor presence bitmap, four sensors per bank.
    data class OxygenPosition(val bank: Int, val sensor: Int)
    fun oxygenPresence(payload: List<Int>): Set<OxygenPosition>? {
        val mask = payload.singleOrNull()?.takeIf { it in 0..255 } ?: return null
        return (0..7).filter { mask and (1 shl it) != 0 }
            .map { OxygenPosition(it / 4 + 1, it % 4 + 1) }.toSet()
    }

    // PID 41: preserve the four distinct fields. Do not reuse PID 01 MIL/DTC
    // interpretation for byte A; monitor name mapping needs ignition type.
    data class DriveCycleRaw(val a: Int, val b: Int, val c: Int, val d: Int)
    fun driveCycle(payload: List<Int>): DriveCycleRaw? =
        if (payload.size == 4 && payload.all { it in 0..255 })
            DriveCycleRaw(payload[0], payload[1], payload[2], payload[3]) else null

    // CAN Mode 06 record after transport reassembly: MID,TID,UASID,value,min,max.
    // No pass/fail or engineering unit is inferred from an unknown UASID.
    data class MonitorRaw(val mid: Int, val tid: Int, val uasid: Int,
                          val value: Int, val min: Int, val max: Int)
    fun mode06Record(payload: List<Int>): MonitorRaw? {
        if (payload.size != 9 || payload.any { it !in 0..255 }) return null
        fun word(i: Int) = payload[i] * 256 + payload[i + 1]
        return MonitorRaw(payload[0], payload[1], payload[2], word(3), word(5), word(7))
    }
}
