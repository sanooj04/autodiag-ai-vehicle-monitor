package com.autodiagi.vehiclemonitor.obd

import com.autodiagi.vehiclemonitor.obd.transport.ObdTransport
import kotlinx.coroutines.delay

sealed interface DtcClearResult {
    data object Rejected : DtcClearResult
    data object Acknowledged : DtcClearResult
    data object Unknown : DtcClearResult
}

class Elm327Engine(private val transport: ObdTransport) {
    private var supportedPids: Set<String> = emptySet()
    private var verifiedAdapter = false

    suspend fun initialize(): Boolean {
        return try {
            transport.sendCommand("ATZ")
            delay(200)
            for (command in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")) {
                transport.sendCommand(command)
            }

            val adapterIdentity = transport.sendCommand("ATI").uppercase()
            verifiedAdapter = listOf("ELM", "OBD", "STN", "VLINK").any(adapterIdentity::contains)
            if (!verifiedAdapter) return false

            val discovered = linkedSetOf<String>()
            for (basePid in 0x00..0xE0 step 0x20) {
                val request = "01%02X".format(basePid)
                val reply = transport.sendCommand(request)
                val range = SensorDecoder.supportedPids(reply, basePid = basePid) ?: break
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

    fun supports(pid: String): Boolean = pid.uppercase() in supportedPids

    fun supportedPids(): Set<String> = supportedPids

    fun isAdapterVerified(): Boolean = verifiedAdapter

    suspend fun readVin(): String? {
        if (!verifiedAdapter || !transport.isConnected()) return null
        val supported = SensorDecoder.supportedPids(transport.sendCommand("0900"), mode = 0x09).orEmpty()
        if ("0902" !in supported) return null
        return VehicleIdentificationParser.parseVin(transport.sendCommand("0902"))
    }

    suspend fun queryPid(pid: String): String {
        val normalized = pid.uppercase()
        require(normalized.matches(Regex("01[0-9A-F]{2}"))) { "Only standard Mode 01 PID requests are allowed" }
        require(supports(normalized)) { "PID $normalized is not reported as supported by this ECU" }
        return transport.sendCommand(normalized)
    }

    suspend fun queryStandardReadOnlyCommand(command: String): String {
        val normalized = command.trim().uppercase()
        require(normalized in setOf("0200", "0600", "0900", "0902")) {
            "Only implemented standard read-only diagnostic requests are allowed"
        }
        require(verifiedAdapter && transport.isConnected()) { "Verified ECU connection required" }
        return transport.sendCommand(normalized)
    }

    suspend fun scanTroubleCodes(mode: DiagnosticMode): DiagnosticScanResult {
        if (!verifiedAdapter || !transport.isConnected()) {
            return DiagnosticScanResult.Failed("Verified ECU connection required")
        }
        return try {
            DiagnosticParser.parse(transport.sendCommand(mode.request), mode)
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
            val response = transport.sendCommand("04")
            if (ObdResponseParser.frames(response).any { it.service == 0x44 }) {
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
