package com.autodiagi.vehiclemonitor.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TripDao {
    @Query("SELECT * FROM trips ORDER BY startTime DESC")
    fun getAllTrips(): Flow<List<TripEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrip(trip: TripEntity): Long

    @Query("SELECT SUM(distanceKm) FROM trips")
    fun getTotalDistance(): Flow<Float?>

    @Query("SELECT SUM(fuelConsumedLiters) FROM trips")
    fun getTotalFuel(): Flow<Float?>
}

@Dao
interface SensorDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSample(sample: SensorSampleEntity)

    @Query("SELECT * FROM sensor_samples WHERE tripId = :tripId ORDER BY timestamp ASC")
    fun getSamplesForTrip(tripId: Long): Flow<List<SensorSampleEntity>>
}

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicle_profile WHERE isSelected = 1 LIMIT 1")
    fun getVehicleProfile(): Flow<VehicleProfileEntity?>

    @Query("SELECT * FROM vehicle_profile WHERE isSelected = 1 LIMIT 1")
    suspend fun getSelectedProfileOnce(): VehicleProfileEntity?

    @Query("SELECT * FROM vehicle_profile ORDER BY isSelected DESC, make, model")
    fun getAllVehicleProfiles(): Flow<List<VehicleProfileEntity>>

    @Query("SELECT * FROM vehicle_profile WHERE vin = :vin COLLATE NOCASE LIMIT 1")
    suspend fun findByVin(vin: String): VehicleProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProfile(profile: VehicleProfileEntity)

    @Transaction
    suspend fun saveActiveProfile(profile: VehicleProfileEntity) {
        val existing = profile.vin?.let { findByVin(it) }
        require(existing == null || existing.id == profile.id) { "This VIN already belongs to another Garage vehicle." }
        clearSelected()
        saveProfile(profile.copy(isSelected = true))
    }

    @Query("UPDATE vehicle_profile SET isSelected = 0")
    suspend fun clearSelected()

    @Query("UPDATE vehicle_profile SET isSelected = 1 WHERE id = :id")
    suspend fun selectById(id: String)

    @Transaction
    suspend fun selectVehicle(id: String) {
        clearSelected()
        selectById(id)
    }

    @Query("DELETE FROM vehicle_profile WHERE id = :id")
    suspend fun deleteProfile(id: String)
}

@Dao
interface RecordingSessionDao {
    @Query("SELECT * FROM recording_sessions ORDER BY startTimeUtc DESC")
    fun getAllSessions(): Flow<List<RecordingSessionEntity>>

    @Query("SELECT * FROM recording_sessions WHERE vehicleId = :vehicle AND status IN ('completed','interrupted') ORDER BY startTimeUtc DESC")
    fun savedFor(vehicle: String?): Flow<List<RecordingSessionEntity>>

    @Query("SELECT * FROM recording_sessions WHERE id = :id LIMIT 1")
    suspend fun getSession(id: Long): RecordingSessionEntity?

    @Query("SELECT * FROM recording_sessions WHERE status = 'recording' ORDER BY startTimeUtc DESC LIMIT 1")
    suspend fun getActiveSession(): RecordingSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: RecordingSessionEntity): Long

    @Update
    suspend fun updateSession(session: RecordingSessionEntity)

    @Query("UPDATE recording_sessions SET status = 'interrupted', endTimeUtc = :endedAtUtc WHERE status = 'recording'")
    suspend fun markOpenSessionsInterrupted(endedAtUtc: Long)

    @Query("""UPDATE recording_sessions SET status = 'completed', endTimeUtc = :endedAtUtc
        WHERE id = :id AND status = 'recording'
        AND EXISTS (SELECT 1 FROM telemetry_samples WHERE sessionId = :id AND quality = 'valid')""")
    suspend fun finishOnDisconnect(id: Long, endedAtUtc: Long)

    @Query("DELETE FROM telemetry_samples WHERE sessionId = :id")
    suspend fun removeSamples(id: Long)
    @Query("DELETE FROM recording_evidence WHERE sessionId = :id")
    suspend fun removeEvidence(id: Long)
    @Query("DELETE FROM vehicle_abnormality_events WHERE sessionId = :id")
    suspend fun removeEvents(id: Long)
    @Query("DELETE FROM recording_sessions WHERE id = :id")
    suspend fun removeSession(id: Long)

    @Transaction
    suspend fun deleteSaved(id: Long, owner: String?) {
        val row = requireNotNull(getSession(id))
        require(row.vehicleId == owner && row.status in setOf("completed","interrupted"))
        removeSamples(id)
        removeEvidence(id)
        removeEvents(id)
        removeSession(id)
    }
}

@Dao
interface TelemetryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveEvidence(row: RecordingEvidence)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveRawReplies(rows: List<RecordingEvidence>)

    @Query("SELECT * FROM recording_evidence WHERE sessionId = :id ORDER BY elapsedRealtimeMillis, command")
    suspend fun sessionEvidence(id: Long): List<RecordingEvidence>

    @Query("SELECT * FROM recording_evidence WHERE sessionId = :id AND command NOT LIKE 'raw/%' AND command NOT LIKE 'request/%' ORDER BY elapsedRealtimeMillis, command")
    fun observeSessionEvidence(id: Long): Flow<List<RecordingEvidence>>

    @Query("SELECT * FROM telemetry_samples WHERE sessionId = :id AND pid IN ('010D','015E','EST-FUEL','010C','0104') ORDER BY elapsedRealtimeMillis, id")
    suspend fun performanceSamples(id: Long): List<TelemetrySampleEntity>

    @Query("SELECT * FROM telemetry_samples WHERE sessionId = :id AND pid IN ('010D','015E','EST-FUEL') ORDER BY elapsedRealtimeMillis, id")
    suspend fun benchmarkSamples(id: Long): List<TelemetrySampleEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSamples(samples: List<TelemetrySampleEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSample(sample: TelemetrySampleEntity)

    @Query("SELECT * FROM telemetry_samples WHERE sessionId = :sessionId ORDER BY timestampUtc ASC, id ASC")
    fun getSamplesForSession(sessionId: Long): Flow<List<TelemetrySampleEntity>>

    @Query("SELECT COUNT(*) FROM telemetry_samples WHERE sessionId = :sessionId")
    fun observeSessionSampleCount(sessionId: Long): Flow<Long>

    @Query("SELECT * FROM telemetry_samples WHERE sessionId = :sessionId ORDER BY timestampUtc ASC, id ASC")
    suspend fun getSamplesForSessionOnce(sessionId: Long): List<TelemetrySampleEntity>

    @Query("SELECT * FROM telemetry_samples WHERE sessionId = :sessionId ORDER BY elapsedRealtimeMillis ASC, id ASC LIMIT :limit")
    suspend fun getSamplesForSessionLimited(sessionId: Long, limit: Int): List<TelemetrySampleEntity>

    @Query("SELECT * FROM telemetry_samples WHERE sessionId = :sessionId ORDER BY timestampUtc DESC, id DESC LIMIT 1")
    suspend fun getLatestSample(sessionId: Long): TelemetrySampleEntity?

    @Query("""SELECT * FROM telemetry_samples
        WHERE sessionId = :session AND vehicleId = :vehicle AND pid = :pid AND quality = 'valid'
        AND timestampUtc BETWEEN :start AND :end ORDER BY timestampUtc, id LIMIT 1000""")
    suspend fun warningSamples(session: Long, vehicle: String, pid: String, start: Long, end: Long): List<TelemetrySampleEntity>

    @Query("""SELECT pid, value, elapsedRealtimeMillis FROM telemetry_samples
        WHERE sessionId = :sessionId AND vehicleId = :vehicleId
        AND pid IN ('010C','010D','0105') AND quality = 'valid'
        ORDER BY elapsedRealtimeMillis, CASE pid WHEN '010C' THEN 0 ELSE 1 END, id""")
    suspend fun healthPoints(sessionId: Long, vehicleId: String): List<com.autodiagi.vehiclemonitor.analysis.HealthPoint>

    @Query("DELETE FROM telemetry_samples WHERE timestampUtc < :beforeUtc")
    suspend fun deleteOlderThan(beforeUtc: Long): Int
}

@Dao
interface DiagnosticScanDao {
    @Insert
    suspend fun insertScan(scan: DiagnosticScanEntity): Long

    @Query("SELECT * FROM diagnostic_scans WHERE vehicleId = :vehicleId ORDER BY scannedAtUtc DESC")
    fun getScansForVehicle(vehicleId: String): Flow<List<DiagnosticScanEntity>>

    @Query("SELECT * FROM diagnostic_scans ORDER BY scannedAtUtc DESC")
    fun getAllScans(): Flow<List<DiagnosticScanEntity>>
}

@Dao
interface MaintenanceDao {
    @Query("SELECT * FROM maintenance_schedules WHERE vehicleId = :vehicleId ORDER BY component")
    fun getSchedules(vehicleId: String): Flow<List<MaintenanceScheduleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSchedule(schedule: MaintenanceScheduleEntity): Long

    @Query("DELETE FROM maintenance_schedules WHERE id = :id")
    suspend fun deleteSchedule(id: Long)

    @Insert
    suspend fun insertServiceEvent(event: MaintenanceEntity): Long

    @Query("SELECT * FROM maintenance_events WHERE vehicleId = :vehicleId ORDER BY dateUtc DESC")
    fun getVehicleServiceHistory(vehicleId: String): Flow<List<VehicleServiceEventEntity>>

    @Insert
    suspend fun insertVehicleServiceEvent(event: VehicleServiceEventEntity): Long

    @Query("SELECT * FROM maintenance_logs ORDER BY date DESC")
    fun getServiceHistory(): Flow<List<MaintenanceEntity>>
}

@Dao
interface VehicleAlertDao {
    @Query("SELECT * FROM vehicle_alerts WHERE vehicleId = :vehicleId ORDER BY createdAtUtc DESC")
    fun getAlerts(vehicleId: String): Flow<List<VehicleAlertEntity>>

    @Query("SELECT * FROM vehicle_alerts ORDER BY createdAtUtc DESC")
    fun getAllAlerts(): Flow<List<VehicleAlertEntity>>

    @Query("SELECT COUNT(*) FROM vehicle_alerts WHERE acknowledgedAtUtc IS NULL AND resolvedAtUtc IS NULL")
    fun getUnreadCount(): Flow<Int>

    @Insert
    suspend fun insertAlert(alert: VehicleAlertEntity): Long

    @Query("SELECT * FROM vehicle_alerts WHERE vehicleId IS :vehicleId AND type = :type AND resolvedAtUtc IS NULL ORDER BY createdAtUtc DESC LIMIT 1")
    suspend fun findOpenAlert(vehicleId: String?, type: String): VehicleAlertEntity?

    @Query("SELECT * FROM vehicle_alerts WHERE vehicleId IS :vehicleId AND resolvedAtUtc IS NULL")
    suspend fun getOpenAlerts(vehicleId: String?): List<VehicleAlertEntity>

    @Query("UPDATE vehicle_alerts SET acknowledgedAtUtc = :timestampUtc WHERE id = :id AND acknowledgedAtUtc IS NULL")
    suspend fun acknowledge(id: Long, timestampUtc: Long)

    @Query("UPDATE vehicle_alerts SET resolvedAtUtc = :timestampUtc WHERE id = :id AND resolvedAtUtc IS NULL")
    suspend fun resolve(id: Long, timestampUtc: Long)

    @Query("UPDATE vehicle_alerts SET resolvedAtUtc = :timestampUtc WHERE vehicleId IS :vehicleId AND type = :type AND resolvedAtUtc IS NULL")
    suspend fun resolveByType(vehicleId: String?, type: String, timestampUtc: Long)
}

@Dao
interface VehicleAbnormalityDao {
    @Insert
    suspend fun insert(event: VehicleAbnormalityEventEntity): Long

    @Update
    suspend fun update(event: VehicleAbnormalityEventEntity)

    @Query("SELECT * FROM vehicle_abnormality_events WHERE vehicleId IS :vehicleId ORDER BY startTimeUtc DESC")
    fun getForVehicle(vehicleId: String): Flow<List<VehicleAbnormalityEventEntity>>

    @Query(
        """SELECT * FROM vehicle_abnormality_events
        WHERE vehicleId IS :vehicleId AND type = :type AND sessionId IS :sessionId AND endTimeUtc IS NULL
        ORDER BY startTimeUtc DESC LIMIT 1"""
    )
    suspend fun findOpen(vehicleId: String?, type: String, sessionId: Long?): VehicleAbnormalityEventEntity?

    @Query(
        """UPDATE vehicle_abnormality_events SET endTimeUtc = :timestampUtc
        WHERE vehicleId IS :vehicleId AND type = :type AND endTimeUtc IS NULL"""
    )
    suspend fun resolveOpen(vehicleId: String?, type: String, timestampUtc: Long)
}
@Dao
interface FreezeFrameDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(freezeFrame: FreezeFrameEntity)

    @Query("SELECT * FROM freeze_frames ORDER BY timestampUtc DESC")
    fun getAllFreezeFrames(): Flow<List<FreezeFrameEntity>>
}
