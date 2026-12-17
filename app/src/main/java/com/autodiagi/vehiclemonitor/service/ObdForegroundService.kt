package com.autodiagi.vehiclemonitor.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import com.autodiagi.vehiclemonitor.R
import com.autodiagi.vehiclemonitor.analysis.FuelEstimator
import com.autodiagi.vehiclemonitor.analysis.AlarmRuleEngine
import com.autodiagi.vehiclemonitor.analysis.AlarmRuleResult
import com.autodiagi.vehiclemonitor.analysis.TripAccumulator
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.data.DiagnosticScanEntity
import com.autodiagi.vehiclemonitor.data.RecordingSessionEntity
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.obd.DiagnosticMode
import com.autodiagi.vehiclemonitor.obd.DiagnosticScanResult
import com.autodiagi.vehiclemonitor.obd.DiagnosticTroubleCode
import com.autodiagi.vehiclemonitor.obd.Elm327Engine
import com.autodiagi.vehiclemonitor.obd.SensorDecoder
import com.autodiagi.vehiclemonitor.obd.SensorReading
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.obd.transport.ObdTransport
import com.autodiagi.vehiclemonitor.obd.transport.WifiTcpTransport
import com.autodiagi.vehiclemonitor.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.net.SocketTimeoutException

data class TimedSensorReading(
    val reading: SensorReading,
    val timestampUtc: Long,
    val elapsedRealtimeMillis: Long,
    val rawResponse: String,
    val quality: String = "valid"
)

data class ObdServiceState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val message: String = "Connect to a verified OBD-II adapter",
    val readings: Map<String, TimedSensorReading> = emptyMap(),
    val readingHistory: Map<String, List<TimedSensorReading>> = emptyMap(),
    val supportedPidCount: Int = 0,
    val detectedVin: String? = null,
    val vehicleId: String? = null,
    val isRecording: Boolean = false,
    val diagnosticCodes: List<DiagnosticTroubleCode> = emptyList(),
    val lastDiagnosticAtUtc: Long? = null
)

class ObdForegroundService : Service() {
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private val pollMutex = Mutex()
    private var transport: ObdTransport? = null
    private var engine: Elm327Engine? = null
    private var monitoringJob: Job? = null

    companion object {
        const val ACTION_CONNECT = "com.autodiagi.vehiclemonitor.action.CONNECT"
        const val ACTION_DISCONNECT = "com.autodiagi.vehiclemonitor.action.DISCONNECT"
        const val ACTION_SCAN_DIAGNOSTICS = "com.autodiagi.vehiclemonitor.action.SCAN_DIAGNOSTICS"
        const val ACTION_CLEAR_CODES = "com.autodiagi.vehiclemonitor.action.CLEAR_CODES"
        const val EXTRA_ADDRESS = "adapter_address"
        const val EXTRA_PORT = "adapter_port"
        const val DEFAULT_ADDRESS = "192.168.0.10"
        const val DEFAULT_PORT = 35000

        private const val NOTIFICATION_CHANNEL_ID = "obd_monitoring_channel"
        private const val NOTIFICATION_ID = 1001
        private const val ALERT_CHANNEL_ID = "vehicle_alerts"
        private const val POLL_INTERVAL_MILLIS = 250L
        private const val MAX_HISTORY_PER_SENSOR = 120
        private const val ENGINE_START_CONFIRMATION_POLLS = 3
        private const val ENGINE_STOP_CONFIRMATION_POLLS = 3
        private const val MAX_SAFE_SAMPLE_AGE_MILLIS = 5_000L
        private const val LOW_FUEL_TRIGGER_PERCENT = 10f
        private const val LOW_FUEL_RESOLVE_PERCENT = 15f
        private val pollPriority = listOf(
            "0101", "010C", "010D", "0105", "0110", "015E", "0142", "012F", "0111",
            "0103", "0104", "0106", "0107", "010A", "010B", "010F", "011F",
            "0121", "0123", "012C", "012D", "012E", "0131", "0133", "013C",
            "013D", "013E", "013F", "0143", "0144", "0145", "0146", "0149",
            "014A", "014B", "014C", "0151", "015C", "01A6"
        )
        private val bitmapPids = setOf("0120", "0140", "0160", "0180", "01A0", "01C0", "01E0")
        private val mutableState = MutableStateFlow(ObdServiceState())
        val state: StateFlow<ObdServiceState> = mutableState
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                serviceScope.launch { disconnectAndStop() }
                return START_NOT_STICKY
            }
            ACTION_SCAN_DIAGNOSTICS -> {
                serviceScope.launch { scanAllDiagnosticModes() }
                return START_NOT_STICKY
            }
            ACTION_CLEAR_CODES -> {
                serviceScope.launch { clearCodesAfterConfirmation() }
                return START_NOT_STICKY
            }
        }

        if (monitoringJob?.isActive == true) return START_NOT_STICKY

        startForeground(NOTIFICATION_ID, createNotification("Verifying OBD adapter and ECU"))
        val address = intent?.getStringExtra(EXTRA_ADDRESS)?.trim().orEmpty().ifEmpty { DEFAULT_ADDRESS }
        val port = intent?.getIntExtra(EXTRA_PORT, DEFAULT_PORT) ?: DEFAULT_PORT
        monitoringJob = serviceScope.launch { connectAndMonitor(address, port) }
        return START_NOT_STICKY
    }

    private suspend fun connectAndMonitor(address: String, port: Int) {
        val activeTransport = WifiTcpTransport(this)
        val elm = Elm327Engine(activeTransport)
        transport = activeTransport
        engine = elm
        mutableState.value = ObdServiceState(
            connectionState = ConnectionState.CONNECTING,
            message = "Connecting to Wi-Fi adapter at $address:$port"
        )

        try {
            if (!activeTransport.connect(address, port)) {
                failConnection("Could not open a TCP connection to the configured endpoint")
                return
            }
            mutableState.value = mutableState.value.copy(
                connectionState = ConnectionState.CONNECTED_ADAPTER,
                message = "TCP adapter connected; ECU authentication is still pending"
            )
            mutableState.value = mutableState.value.copy(
                connectionState = ConnectionState.INITIALIZING_ELM,
                message = "Checking adapter identity and ECU response"
            )
            if (!elm.initialize()) {
                failConnection("Adapter identity or Mode 01 PID support was not verified")
                return
            }
            mutableState.value = mutableState.value.copy(
                connectionState = ConnectionState.DETECTING_PROTOCOL,
                message = "Adapter responded; waiting for fresh ECU telemetry",
                supportedPidCount = elm.supportedPids().size
            )

            val database = AppDatabase.getDatabase(applicationContext)
            database.recordingSessionDao().markOpenSessionsInterrupted(System.currentTimeMillis())
            val detectedVin = try {
                elm.readVin()
            } catch (_: SocketTimeoutException) {
                null
            }
            val savedProfile = database.vehicleDao().getSelectedProfileOnce()
            val matchedProfile = detectedVin?.let { database.vehicleDao().findByVin(it) }
            val selectedProfile = when {
                matchedProfile != null -> {
                    database.vehicleDao().selectVehicle(matchedProfile.id)
                    matchedProfile
                }
                detectedVin != null -> null
                else -> savedProfile
            }
            mutableState.value = mutableState.value.copy(
                detectedVin = detectedVin,
                vehicleId = selectedProfile?.id,
                message = when {
                    detectedVin != null && matchedProfile == null -> "ECU VIN found; register or select this vehicle in Garage"
                    detectedVin != null -> "ECU VIN matched a saved vehicle"
                    selectedProfile != null -> "Using manually selected vehicle; ECU VIN is unavailable"
                    else -> "ECU verified; no vehicle profile selected"
                }
            )

            monitor(database, elm, activeTransport, selectedProfile)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (exception: Exception) {
            failConnection(exception.message ?: "OBD connection was interrupted")
        } finally {
            activeTransport.disconnect()
        }
    }

    private suspend fun monitor(
        database: AppDatabase,
        elm: Elm327Engine,
        activeTransport: ObdTransport,
        selectedProfile: com.autodiagi.vehiclemonitor.data.VehicleProfileEntity?
    ) {
        val vehicleId = selectedProfile?.id
        val supportedPids = elm.supportedPids()
        val pollPids = pollPriority.filter { it in supportedPids } +
            (supportedPids intersect SensorDecoder.knownPids()).filterNot { it in pollPriority || it in bitmapPids }
        if (pollPids.isEmpty()) {
            failConnection("The ECU reports no supported live-data PIDs")
            return
        }

        var activeSessionId: Long? = null
        var tripAccumulator = TripAccumulator()
        var positiveRpmPolls = 0
        var zeroRpmPolls = 0
        var coolantAlarmPolls = 0
        var voltageAlarmPolls = 0

        while (serviceScope.isActive && activeTransport.isConnected()) {
            val sampleTimeUtc = System.currentTimeMillis()
            val elapsedRealtime = SystemClock.elapsedRealtime()
            val currentReadings = linkedMapOf<String, TimedSensorReading>()

            // Publish each successful response immediately; a slow secondary PID must not
            // prevent the dashboard from receiving RPM or speed. The same mutex still
            // serializes every command with scans and clear operations.
            for (pid in pollPids) {
                if (!activeTransport.isConnected()) break
                try {
                    val decoded = pollMutex.withLock {
                        val response = elm.queryPid(pid)
                        val receivedUtc = System.currentTimeMillis()
                        val receivedElapsed = SystemClock.elapsedRealtime()
                        SensorDecoder.decodeAll(pid, response).map { reading ->
                            TimedSensorReading(reading, receivedUtc, receivedElapsed, response)
                        }
                    }
                    decoded.forEach { currentReadings[it.reading.name] = it }
                    if (decoded.isNotEmpty()) publishReadings(decoded)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    if (!activeTransport.isConnected()) throw exception
                }
            }
            if (!activeTransport.isConnected()) throw IllegalStateException("Adapter connection was lost")
            // Evaluate a fuel-level alert once per sweep, outside the command lock.
            updateLowFuelAlert(database, vehicleId, currentReadings.values.firstOrNull { it.reading.pid == "012F" })

            val rpm = currentReadings.values.firstOrNull { it.reading.pid == "010C" }?.reading?.value
            val speed = currentReadings.values.firstOrNull { it.reading.pid == "010D" }?.reading?.value
            val coolant = currentReadings.values.firstOrNull { it.reading.pid == "0105" }?.reading?.value
            val voltage = currentReadings.values.firstOrNull { it.reading.pid == "0142" }?.reading?.value
            val coolantRule = AlarmRuleEngine.coolant(coolant)
            val voltageRule = AlarmRuleEngine.voltage(rpm != null && rpm > 0f, voltage)
            coolantAlarmPolls = if (coolantRule.shouldTrigger) coolantAlarmPolls + 1 else 0
            voltageAlarmPolls = if (voltageRule.shouldTrigger) voltageAlarmPolls + 1 else 0
            if (coolantAlarmPolls >= 3) {
                updateEvidenceAlert(database, vehicleId, coolantRule, sampleTimeUtc)
            } else if (coolantRule.shouldResolve) {
                database.vehicleAlertDao().resolveByType(vehicleId, coolantRule.type, sampleTimeUtc)
            }
            if (voltageAlarmPolls >= 3) {
                updateEvidenceAlert(database, vehicleId, voltageRule, sampleTimeUtc)
            } else if (voltageRule.shouldResolve) {
                database.vehicleAlertDao().resolveByType(vehicleId, voltageRule.type, sampleTimeUtc)
            }
            val fuelRate = currentReadings.values.firstOrNull { it.reading.pid == "015E" }?.reading?.value
            val maf = currentReadings.values.firstOrNull { it.reading.pid == "0110" }?.reading?.value
            val estimatedFuelRate = fuelRate ?: maf?.let { FuelEstimator.litersPerHourFromMaf(it.toDouble())?.toFloat() }
            val eligibleFuelRate = when {
                fuelRate != null -> fuelRate
                selectedProfile?.fuelType?.contains("petrol", ignoreCase = true) == true ||
                    selectedProfile?.fuelType?.contains("gasoline", ignoreCase = true) == true -> estimatedFuelRate
                else -> null
            }
            if (fuelRate == null && eligibleFuelRate != null) {
                val mafSample = currentReadings.values.firstOrNull { it.reading.pid == "0110" }
                if (mafSample != null) {
                    val estimated = SensorReading(
                        pid = "0110",
                        name = "Estimated Fuel Rate (petrol assumption)",
                        value = eligibleFuelRate,
                        unit = "L/h"
                    )
                    val estimatedSample = mafSample.copy(reading = estimated, quality = "estimated_assumption")
                    currentReadings[estimated.name] = estimatedSample
                    publishReadings(listOf(estimatedSample))
                }
            }

            if (rpm != null && rpm > 0f) {
                positiveRpmPolls++
                zeroRpmPolls = 0
            } else if (rpm == 0f) {
                zeroRpmPolls++
                positiveRpmPolls = 0
            } else {
                positiveRpmPolls = 0
                zeroRpmPolls = 0
            }

            if (activeSessionId == null && positiveRpmPolls >= ENGINE_START_CONFIRMATION_POLLS) {
                tripAccumulator = TripAccumulator()
                activeSessionId = database.recordingSessionDao().insertSession(
                    RecordingSessionEntity(
                        vehicleId = vehicleId,
                        startTimeUtc = sampleTimeUtc,
                        endTimeUtc = null,
                        durationMillis = 0,
                        status = "recording",
                        distanceKm = null,
                        fuelConsumedLiters = null,
                        distanceCoverageSeconds = 0.0,
                        fuelCoverageSeconds = 0.0
                    )
                )
                mutableState.value = mutableState.value.copy(isRecording = true, message = "Engine-on session recording")
            }

            val sessionId = activeSessionId
            if (sessionId != null) {
                tripAccumulator.add(
                    elapsedRealtime,
                    speedKmh = speed?.toDouble(),
                    fuelRateLph = eligibleFuelRate?.toDouble()
                )
                val samples = currentReadings.values.map { timed ->
                    TelemetrySampleEntity(
                        sessionId = sessionId,
                        vehicleId = vehicleId,
                        timestampUtc = timed.timestampUtc,
                        elapsedRealtimeMillis = timed.elapsedRealtimeMillis,
                        pid = timed.reading.pid,
                        name = timed.reading.name,
                        value = timed.reading.value.toDouble(),
                        unit = timed.reading.unit,
                        rawResponse = timed.rawResponse,
                        quality = timed.quality,
                        source = if (timed.quality == "valid") "ecu" else "estimated_maf_petrol",
                        ecuId = null
                    )
                }
                val totals = tripAccumulator.totals()
                val session = database.recordingSessionDao().getSession(sessionId)
                if (session != null) {
                    database.withTransaction {
                        if (samples.isNotEmpty()) database.telemetryDao().insertSamples(samples)
                        database.recordingSessionDao().updateSession(
                            session.copy(
                                durationMillis = (totals.elapsedSeconds * 1000).toLong(),
                                distanceKm = totals.distanceKm.takeIf { totals.distanceCoverageSeconds > 0.0 },
                                fuelConsumedLiters = totals.fuelLiters.takeIf { totals.fuelCoverageSeconds > 0.0 },
                                distanceCoverageSeconds = totals.distanceCoverageSeconds,
                                fuelCoverageSeconds = totals.fuelCoverageSeconds
                            )
                        )
                    }
                }
                if (zeroRpmPolls >= ENGINE_STOP_CONFIRMATION_POLLS) {
                    database.recordingSessionDao().getSession(sessionId)?.let {
                        database.recordingSessionDao().updateSession(
                            it.copy(endTimeUtc = sampleTimeUtc, status = "completed")
                        )
                    }
                    activeSessionId = null
                    mutableState.value = mutableState.value.copy(isRecording = false, message = "Engine-off confirmed; session saved")
                }
            }

            delay(POLL_INTERVAL_MILLIS)
        }

        if (activeSessionId != null) {
            database.recordingSessionDao().getSession(activeSessionId)?.let {
                database.recordingSessionDao().updateSession(
                    it.copy(endTimeUtc = System.currentTimeMillis(), status = "interrupted")
                )
            }
        }
        if (mutableState.value.connectionState != ConnectionState.CONNECTION_FAILED) {
            mutableState.value = mutableState.value.copy(
                connectionState = ConnectionState.DISCONNECTED,
                isRecording = false,
                message = "OBD connection ended; active session retained as interrupted"
            )
        }
    }

    private fun publishReadings(samples: List<TimedSensorReading>) {
        mutableState.update { previous ->
            if (previous.connectionState != ConnectionState.ECU_CONNECTED) return@update previous
            val latest = previous.readings.toMutableMap()
            val history = previous.readingHistory.toMutableMap()
            for (sample in samples) {
                val key = sample.reading.name
                latest[key] = sample
                val prior = history[key].orEmpty()
                if (prior.lastOrNull()?.elapsedRealtimeMillis != sample.elapsedRealtimeMillis) {
                    history[key] = (prior + sample).takeLast(MAX_HISTORY_PER_SENSOR)
                }
                if (sample.reading.pid == "015E") {
                    latest.remove("Estimated Fuel Rate (petrol assumption)")
                }
            }
            previous.copy(readings = latest, readingHistory = history)
        }
    }

    private suspend fun scanAllDiagnosticModes() {
        val elm = engine ?: return
        if (mutableState.value.connectionState != ConnectionState.ECU_CONNECTED) {
            mutableState.value = mutableState.value.copy(message = "A live verified ECU connection is required to scan")
            return
        }
        pollMutex.withLock {
            val database = AppDatabase.getDatabase(applicationContext)
            val results = mutableListOf<DiagnosticTroubleCode>()
            var failure: String? = null
            DiagnosticMode.entries.forEach { mode ->
                val result = elm.scanTroubleCodes(mode)
                saveDiagnosticScan(database, mode, result)
                when (result) {
                    is DiagnosticScanResult.Success -> {
                        results += result.codes
                        syncDtcAlerts(database, mode, result.codes)
                    }
                    is DiagnosticScanResult.Failed -> failure = result.reason
                }
            }
            mutableState.value = mutableState.value.copy(
                diagnosticCodes = results.distinctBy { Triple(it.code, it.mode, it.ecu) },
                lastDiagnosticAtUtc = System.currentTimeMillis(),
                message = failure?.let { "Some diagnostic scans failed: $it" }
                    ?: "Diagnostic scan complete; modes are shown separately"
            )
        }
    }

    private suspend fun clearCodesAfterConfirmation() {
        val elm = engine ?: return
        val current = mutableState.value
        if (current.connectionState != ConnectionState.ECU_CONNECTED) {
            mutableState.value = current.copy(message = "A verified, live ECU connection is required")
            return
        }
        pollMutex.withLock {
            val database = AppDatabase.getDatabase(applicationContext)
            val preClear = elm.scanTroubleCodes(DiagnosticMode.STORED)
            saveDiagnosticScan(database, DiagnosticMode.STORED, preClear)
            if (preClear !is DiagnosticScanResult.Success) {
                mutableState.value = mutableState.value.copy(message = "Clear refused: a successful pre-clear scan could not be preserved")
                return
            }

            // Never authorize a clear from measurements captured before waiting for the
            // mutex or before the evidence scan. Query both again while holding it.
            val checkedAt = SystemClock.elapsedRealtime()
            val stationaryReadings = try {
                val rpm = SensorDecoder.decode("010C", elm.queryPid("010C"))?.value
                val speed = SensorDecoder.decode("010D", elm.queryPid("010D"))?.value
                rpm to speed
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                null to null
            }
            val fresh = SystemClock.elapsedRealtime() - checkedAt in 0..MAX_SAFE_SAMPLE_AGE_MILLIS
            when (elm.clearDiagnosticTroubleCodes(
                rpm = stationaryReadings.first,
                speedKmh = stationaryReadings.second,
                measurementsFresh = fresh,
                userConfirmed = true
            )) {
                com.autodiagi.vehiclemonitor.obd.DtcClearResult.Rejected -> {
                    mutableState.value = mutableState.value.copy(message = "Clear refused: fresh zero RPM and speed are required")
                }
                com.autodiagi.vehiclemonitor.obd.DtcClearResult.Unknown -> {
                    mutableState.value = mutableState.value.copy(message = "Clear acknowledgement was not verified; no retry was sent")
                }
                com.autodiagi.vehiclemonitor.obd.DtcClearResult.Acknowledged -> {
                    val postClearCodes = mutableListOf<DiagnosticTroubleCode>()
                    var scansSucceeded = true
                    DiagnosticMode.entries.forEach { mode ->
                        val result = elm.scanTroubleCodes(mode)
                        saveDiagnosticScan(database, mode, result)
                        when (result) {
                            is DiagnosticScanResult.Success -> {
                                postClearCodes += result.codes
                                syncDtcAlerts(database, mode, result.codes)
                            }
                            is DiagnosticScanResult.Failed -> scansSucceeded = false
                        }
                    }
                    if (elm.supports("0101")) {
                        try {
                            elm.queryPid("0101")
                        } catch (_: Exception) {
                            scansSucceeded = false
                        }
                    }
                    mutableState.value = mutableState.value.copy(
                        diagnosticCodes = postClearCodes,
                        lastDiagnosticAtUtc = System.currentTimeMillis(),
                        message = when {
                            !scansSucceeded -> "Mode 04 was acknowledged, but the follow-up scan was incomplete"
                            postClearCodes.any { it.mode == DiagnosticMode.PERMANENT } -> "Mode 04 acknowledged; permanent DTCs remain until the ECU's criteria are met"
                            postClearCodes.isNotEmpty() -> "Mode 04 acknowledged; DTCs remain or returned in the follow-up scan"
                            else -> "Mode 04 acknowledged; follow-up scans report no remaining DTCs"
                        }
                    )
                }
            }
        }
    }

    private suspend fun saveDiagnosticScan(
        database: AppDatabase,
        mode: DiagnosticMode,
        result: DiagnosticScanResult
    ) {
        val now = System.currentTimeMillis()
        val scan = when (result) {
            is DiagnosticScanResult.Success -> DiagnosticScanEntity(
                vehicleId = mutableState.value.vehicleId,
                scannedAtUtc = now,
                mode = mode.name,
                successful = true,
                resultSummary = result.codes.joinToString(",") { it.code }.ifEmpty { "No codes reported" },
                rawResponse = result.rawResponse
            )
            is DiagnosticScanResult.Failed -> DiagnosticScanEntity(
                vehicleId = mutableState.value.vehicleId,
                scannedAtUtc = now,
                mode = mode.name,
                successful = false,
                resultSummary = result.reason,
                rawResponse = ""
            )
        }
        database.diagnosticScanDao().insertScan(scan)
    }

    private suspend fun updateLowFuelAlert(
        database: AppDatabase,
        vehicleId: String?,
        sample: TimedSensorReading?
    ) {
        val dao = database.vehicleAlertDao()
        val alertType = "low_fuel"
        val percentage = sample?.reading?.value
        if (percentage == null) return
        when {
            percentage <= LOW_FUEL_TRIGGER_PERCENT -> {
                if (dao.findOpenAlert(vehicleId, alertType) == null) {
                    val id = dao.insertAlert(
                        com.autodiagi.vehiclemonitor.data.VehicleAlertEntity(
                            vehicleId = vehicleId,
                            createdAtUtc = sample.timestampUtc,
                            type = alertType,
                            severity = "Warning",
                            title = "Low fuel level reported by ECU",
                            detail = "Fuel tank level PID 012F reported ${percentage.toInt()}%. This is an ECU-reported level, not an estimated range.",
                            sourcePid = sample.reading.pid,
                            sourceValue = percentage.toDouble(),
                            acknowledgedAtUtc = null,
                            resolvedAtUtc = null
                        )
                    )
                    postAlertNotification(id, "Low fuel level", "ECU-reported fuel level is ${percentage.toInt()}%.")
                }
            }
            percentage >= LOW_FUEL_RESOLVE_PERCENT -> dao.resolveByType(vehicleId, alertType, sample.timestampUtc)
        }
    }

    private suspend fun updateEvidenceAlert(
        database: AppDatabase,
        vehicleId: String?,
        rule: AlarmRuleResult,
        timestampUtc: Long
    ) {
        if (!rule.shouldTrigger || rule.detail == null) return
        val dao = database.vehicleAlertDao()
        if (dao.findOpenAlert(vehicleId, rule.type) != null) return
        val sourcePid = when (rule.type) {
            "coolant_over_temperature" -> "0105"
            "low_running_voltage" -> "0142"
            else -> null
        }
        val title = when (rule.type) {
            "coolant_over_temperature" -> "Coolant temperature elevated"
            "low_running_voltage" -> "Low voltage reported while engine runs"
            else -> "Vehicle evidence alert"
        }
        val id = dao.insertAlert(
            com.autodiagi.vehiclemonitor.data.VehicleAlertEntity(
                vehicleId = vehicleId,
                createdAtUtc = timestampUtc,
                type = rule.type,
                severity = "Warning",
                title = title,
                detail = rule.detail + " This is an evidence-based local alert, not a vehicle-specific diagnosis.",
                sourcePid = sourcePid,
                sourceValue = null,
                acknowledgedAtUtc = null,
                resolvedAtUtc = null
            )
        )
        postAlertNotification(id, title, rule.detail)
    }

    private suspend fun syncDtcAlerts(
        database: AppDatabase,
        mode: DiagnosticMode,
        codes: List<DiagnosticTroubleCode>
    ) {
        val dao = database.vehicleAlertDao()
        val vehicleId = mutableState.value.vehicleId
        val modePrefix = "dtc_${mode.name}_"
        val currentTypes = codes.filter { it.mode == mode }.map { "$modePrefix${it.code}" }.toSet()
        val now = System.currentTimeMillis()
        dao.getOpenAlerts(vehicleId)
            .filter { it.type.startsWith(modePrefix) && it.type !in currentTypes }
            .forEach { dao.resolve(it.id, now) }

        currentTypes.forEach { type ->
            if (dao.findOpenAlert(vehicleId, type) == null) {
                val code = type.removePrefix(modePrefix)
                val id = dao.insertAlert(
                    com.autodiagi.vehiclemonitor.data.VehicleAlertEntity(
                        vehicleId = vehicleId,
                        createdAtUtc = now,
                        type = type,
                        severity = "Warning",
                        title = "${mode.label} DTC $code",
                        detail = "Reported by a successful Mode ${mode.request} scan. No generic diagnosis or repair is inferred.",
                        sourcePid = null,
                        sourceValue = null,
                        acknowledgedAtUtc = null,
                        resolvedAtUtc = null
                    )
                )
                postAlertNotification(id, "${mode.label} DTC $code", "A verified ECU scan reported diagnostic code $code.")
            }
        }
    }

    private fun postAlertNotification(id: Long, title: String, detail: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(detail)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(id.toInt(), notification)
    }

    private suspend fun disconnectAndStop() {
        monitoringJob?.cancelAndJoin()
        AppDatabase.getDatabase(applicationContext)
            .recordingSessionDao()
            .markOpenSessionsInterrupted(System.currentTimeMillis())
        transport?.disconnect()
        mutableState.value = mutableState.value.copy(
            connectionState = ConnectionState.DISCONNECTED,
            isRecording = false,
            message = "Disconnected by user"
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun failConnection(message: String) {
        mutableState.value = mutableState.value.copy(
            connectionState = ConnectionState.CONNECTION_FAILED,
            isRecording = false,
            message = message
        )
        stopSelf()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        val alertChannel = NotificationChannel(
            ALERT_CHANNEL_ID,
            "Vehicle alerts",
            NotificationManager.IMPORTANCE_DEFAULT
        )
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(alertChannel)
    }

    private fun createNotification(message: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        monitoringJob?.cancel()
        serviceScope.cancel()
        serviceJob.cancel()
        val activeTransport = transport
        if (activeTransport != null) {
            CoroutineScope(Dispatchers.IO).launch { activeTransport.disconnect() }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

}
