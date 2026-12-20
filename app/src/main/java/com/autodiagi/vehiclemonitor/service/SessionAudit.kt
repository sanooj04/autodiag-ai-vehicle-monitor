package com.autodiagi.vehiclemonitor.service

import android.os.SystemClock
import com.autodiagi.vehiclemonitor.data.RecordingEvidence
import com.autodiagi.vehiclemonitor.data.TelemetryDao
import com.autodiagi.vehiclemonitor.diagnostics.ReportQuality.ReplyStatus
import com.autodiagi.vehiclemonitor.obd.RequestResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Include the triggering poll in a new session. Never attribute prior idle polling to it.
internal class SessionAudit(private val dao: TelemetryDao) {
    private val lock = Mutex()
    private val pending = mutableListOf<RecordingEvidence>()
    private var session: Long? = null
    suspend fun beginCycle() = lock.withLock { pending.clear() }
    suspend fun record(event: RequestResult) = lock.withLock {
        val row = RecordingEvidence(session ?: 0L, "request/${event.number}/${event.command}",
            System.currentTimeMillis(), SystemClock.elapsedRealtime(),
            event.status == ReplyStatus.DECODED || event.status == ReplyStatus.RAW_ONLY,
            "${event.status.name} ${event.latencyMs}ms", event.raw)
        if (session == null) pending.add(row) else dao.saveEvidence(row)
        Unit
    }
    suspend fun start(id: Long) = lock.withLock {
        session = id
        if (pending.isNotEmpty()) dao.saveRawReplies(pending.map { it.copy(sessionId = id) })
        pending.clear()
    }
    suspend fun stop() = lock.withLock { session = null }
}
