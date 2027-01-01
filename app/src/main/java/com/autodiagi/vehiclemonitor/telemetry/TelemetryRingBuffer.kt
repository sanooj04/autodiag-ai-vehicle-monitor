package com.autodiagi.vehiclemonitor.telemetry

import com.autodiagi.vehiclemonitor.obd.polling.TelemetryFrame
import java.util.concurrent.ConcurrentLinkedDeque

class TelemetryRingBuffer(private val capacityDurationMs: Long = 60_000L) {
    private val deque = ConcurrentLinkedDeque<TelemetryFrame>()

    fun push(frame: TelemetryFrame) {
        deque.addLast(frame)
        val cutoff = frame.timestamp - capacityDurationMs
        while (deque.isNotEmpty() && deque.peekFirst()?.timestamp ?: 0L < cutoff) {
            deque.pollFirst()
        }
    }

    fun getSnapshot(): List<TelemetryFrame> {
        return deque.toList()
    }

    fun clear() {
        deque.clear()
    }
}

