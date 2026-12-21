package com.autodiagi.vehiclemonitor.obd

import com.autodiagi.vehiclemonitor.obd.transport.ObdTransport
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import com.autodiagi.vehiclemonitor.diagnostics.ReportQuality.ReplyStatus

sealed interface DtcClearResult {
    data object Rejected : DtcClearResult
    data object Acknowledged : DtcClearResult
    data object Unknown : DtcClearResult
}

class Elm327Engine(private val transport: ObdTransport,
    private val record: suspend (RequestResult) -> Unit = {}) {
    private val commandLock = kotlinx.coroutines.sync.Mutex()
    private var sequence = 0L
    private val support = mutableMapOf<String?, MutableSet<String>>()
    internal val pacing = PollPacing()
    private var headers = false
    private var lateDiscoveryUsed = false
    internal var needsDiscovery = false
        private set
    private var can = false
    private fun clock() = System.nanoTime() / 1_000_000L

    private suspend fun send(command: String, tires: TirePressureProfile? = null): String = commandLock.withLock {
        val start = clock()
        var reply = ""
        var failure: Exception? = null
        try {
            reply = transport.sendCommand(command)
        } catch (e: Exception) {
            failure = e
            throw e
        } finally {
            val now = clock()
            val original = reply
            if (headers && command in supportedPids && command.takeLast(2).toInt(16) % 32 != 0) {
                // A different ECU can reject a broadcast while the engine answers correctly.
                val frames = ObdResponseParser.frames(reply)
                val pid = command.takeLast(2).toInt(16)
                if (!lateDiscoveryUsed && frames.any { it.header != null && it.service == 0x41 &&
                        it.pid == pid && it.header !in support }) needsDiscovery = true
                val (positive, others) = frames.partition { it.service == 0x41 && it.pid == pid &&
                    it.header != null && command in support[it.header].orEmpty() }
                val responders = positive.mapNotNull { it.header }.toSet()
                if (positive.isNotEmpty() && others.isNotEmpty() && others.all {
                        it.header != null && it.header !in responders &&
                            (it.service == 0x7F && it.pid == 1 && it.data.size == 1 ||
                                it.service == 0x41 && it.pid == pid)
                    }) {
                    reply = reply.lines().filter { line ->
                        responders.any { line.trim().startsWith(it, true) }
                    }.joinToString("\r")
                }
            }
            var status = classifyReply(command, reply, failure)
            if (tires != null && failure == null && tires.decode(reply).isNotEmpty()) status = ReplyStatus.DECODED
            if (headers && command.startsWith("01") && (status == ReplyStatus.DECODED || status == ReplyStatus.RAW_ONLY)) {
                if (ObdResponseParser.frames(reply).any {
                    it.header == null || command != "0100" && command !in support[it.header].orEmpty()
                }) status = ReplyStatus.MALFORMED
            }
            if (command in setOf("03","07","0A") && status == ReplyStatus.DECODED) {
                val frames = ObdResponseParser.frames(reply)
                if (can && frames.any { it.data.size % 2 == 0 }) status = ReplyStatus.MALFORMED
                else if (headers && frames.map { it.header }.toSet() != support.keys)
                    status = ReplyStatus.PARTIAL
            }
            val event = RequestResult(++sequence, command, original, status, now, now - start)
            pacing.observe(event)
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { record(event) }
            if (failure == null && command.startsWith("01") &&
                status !in setOf(ReplyStatus.DECODED, ReplyStatus.RAW_ONLY)) reply = ""
        }
        reply
    }

    fun supportByEcu() = support.mapValues { it.value.toSet() }

    private fun mergePage(reply: String, base: Int): Set<String>? {
        val page = SensorDecoder.supportedPids(reply, basePid = base) ?: return null
        for (frame in ObdResponseParser.frames(reply)) {
            support.getOrPut(frame.header) { linkedSetOf() }.addAll(
                SensorDecoder.supportedPids(frame.hex(), basePid = base).orEmpty())
        }
        return page
    }

    // Only a verified support bitmap may authorize a new responder. Keep previous
    // capabilities when a module misses a broadcast. No adapter reset during a drive.
    internal suspend fun refreshSupport(): Boolean {
        if (!needsDiscovery || lateDiscoveryUsed || !headers || !verifiedAdapter || !transport.isConnected()) return false
        lateDiscoveryUsed = true
        needsDiscovery = false
        val before = supportByEcu()
        for (base in 0..224 step 32) {
            val page = mergePage(send("01%02X".format(base)), base) ?: break
            supportedPids = supportedPids + page
            if ("01%02X".format(base + 32) !in page) break
        }
        return before != support
    }

    private var supportedPids: Set<String> = emptySet()
    private var verifiedAdapter = false

    suspend fun initialize(): Boolean {
        lateDiscoveryUsed = false
        needsDiscovery = false
        support.clear()
        supportedPids = emptySet()
        headers = false
        can = false
        verifiedAdapter = false
        return try {
            send("ATZ")
            delay(200)
            for (command in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")) {
                send(command)
            }

            val adapterIdentity = send("ATI").uppercase()
            verifiedAdapter = listOf("ELM", "OBD", "STN", "VLINK").any(adapterIdentity::contains)
            if (!verifiedAdapter) return false
            // 125 four-millisecond units. Retain adaptive timing on compliant ELMs.
            send("ATST7D")

            val discovered = linkedSetOf<String>()
            for (basePid in 0x00..0xE0 step 0x20) {
                val request = "01%02X".format(basePid)
                var reply = send(request)
                if (basePid == 0) can = send("ATDPN").trim().uppercase().matches(Regex("A?[6-9]"))
                if (basePid == 0 && can) {
                    headers = send("ATH1").trim().equals("OK", true)
                    if (headers) {
                        val identified = send(request)
                        if (identified.isNotBlank()) reply = identified
                        else {
                            headers = false
                            send("ATH0")
                        }
                    }
                }
                // A single functional CAN request may hear only the transmission ECU.
                // Merge verified pages by responder, never copying another ECU's bitmap.
                val range = linkedSetOf<String>()
                var valid = false
                for (attempt in 0..2) {
                    if (attempt > 0) reply = send(request)
                    val page = mergePage(reply, basePid) ?: continue
                    valid = true
                    range += page
                    if (!headers || attempt >= 1 && (basePid != 0 || "0110" in range)) break
                }
                if (!valid) break
                discovered += range
                val continuationPid = "01%02X".format(basePid + 0x20)
                if (continuationPid !in range) break
            }
            supportedPids = discovered
            supportedPids.isNotEmpty()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            verifiedAdapter = false
            supportedPids = emptySet()
            throw cancelled
        } catch (_: Exception) {
            verifiedAdapter = false
            supportedPids = emptySet()
            false
        }
    }

    fun recordingDiagnostics(): RecordingDiagnostics {
        require(verifiedAdapter)
        return RecordingDiagnostics(if (headers) support.keys.toSet() else emptySet(), can) { command ->
            require(transport.isConnected())
            send(command)
        }
    }

    fun supports(pid: String): Boolean = pid.uppercase() in supportedPids

    fun supportedPids(): Set<String> = supportedPids

    fun isAdapterVerified(): Boolean = verifiedAdapter

    suspend fun readVin(): String? {
        if (!verifiedAdapter || !transport.isConnected()) return null
        val supported = SensorDecoder.supportedPids(send("0900"), mode = 0x09).orEmpty()
        if ("0902" !in supported) return null
        return VehicleIdentificationParser.parseVin(send("0902"))
    }

    internal suspend fun readTires(profile: TirePressureProfile): String? {
        if (!headers || !can || !verifiedAdapter || !transport.isConnected()) return null
        return send(profile.command, profile)
    }

    suspend fun queryPid(pid: String): String {
        val normalized = pid.uppercase()
        require(normalized.matches(Regex("01[0-9A-F]{2}"))) { "Only standard Mode 01 PID requests are allowed" }
        require(supports(normalized)) { "PID $normalized is not reported as supported by this ECU" }
        return send(normalized)
    }

    suspend fun queryStandardReadOnlyCommand(command: String): String {
        val normalized = command.trim().uppercase()
        require(normalized in setOf("0200", "020000", "0600", "0900", "0902") ||
            FreezeFrame.pids.any { normalized == "02%02X00".format(it) }) {
            "Only implemented standard read-only diagnostic requests are allowed"
        }
        require(verifiedAdapter && transport.isConnected()) { "Verified ECU connection required" }
        return send(normalized)
    }

    suspend fun scanTroubleCodes(mode: DiagnosticMode): DiagnosticScanResult {
        if (!verifiedAdapter || !transport.isConnected()) {
            return DiagnosticScanResult.Failed("Verified ECU connection required")
        }
        return try {
            val raw = send(mode.request)
            val result = DiagnosticParser.parse(raw, mode, can)
            if (result is DiagnosticScanResult.Success && headers && result.responders != support.keys)
                DiagnosticScanResult.Failed("Partial ECU coverage · " + result.codes.joinToString { it.code }, raw)
            else result
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (exception: Exception) {
            DiagnosticScanResult.Failed(exception.message ?: "DTC scan failed")
        }
    }

    suspend fun clearDiagnosticTroubleCodes(
        rpm: Float?,
        speedKmh: Float?,
        measurementsFresh: Boolean,
        userConfirmed: Boolean
    ): DtcClearResult {
        if (!verifiedAdapter || !transport.isConnected() || !measurementsFresh ||
            !userConfirmed || rpm == null || speedKmh == null ||
            !rpm.isFinite() || !speedKmh.isFinite() || rpm != 0f || speedKmh != 0f
        ) return DtcClearResult.Rejected

        return try {
            val response = send("04")
            if (classifyReply("04",response) == ReplyStatus.DECODED && (!headers || ObdResponseParser.frames(response).map { it.header }.toSet() == support.keys)) {
                DtcClearResult.Acknowledged
            } else {
                DtcClearResult.Unknown
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            DtcClearResult.Unknown
        }
    }
}
