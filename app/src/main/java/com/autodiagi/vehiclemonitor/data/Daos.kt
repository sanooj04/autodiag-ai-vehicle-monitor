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

    @Query("SELECT * FROM vehicle_profile WHERE vin = :vin LIMIT 1")
    suspend fun findByVin(vin: String): VehicleProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProfile(profile: VehicleProfileEntity)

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
}

@Dao
interface TelemetryDao {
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

    @Query(
        """SELECT rpm.value FROM telemetry_samples AS rpm
        INNER JOIN telemetry_samples AS speed ON speed.sessionId = rpm.sessionId
            AND speed.elapsedRealtimeMillis = rpm.elapsedRealtimeMillis AND speed.pid = '010D'
        INNER JOIN telemetry_samples AS coolant ON coolant.sessionId = rpm.sessionId
            AND coolant.elapsedRealtimeMillis = rpm.elapsedRealtimeMillis AND coolant.pid = '0105'
        WHERE rpm.vehicleId = :vehicleId AND rpm.pid = '010C' AND rpm.quality = 'valid'
            AND speed.quality = 'valid' AND coolant.quality = 'valid'
            AND speed.value = 0 AND coolant.value >= 70 AND coolant.value <= 105
        ORDER BY rpm.timestampUtc DESC LIMIT 2000"""
    )
    fun getWarmIdleRpmSamples(vehicleId: String): Flow<List<Double>>

    @Query(
        """SELECT COUNT(DISTINCT rpm.sessionId) FROM telemetry_samples AS rpm
        INNER JOIN telemetry_samples AS speed ON speed.sessionId = rpm.sessionId
            AND speed.elapsedRealtimeMillis = rpm.elapsedRealtimeMillis AND speed.pid = '010D'
        INNER JOIN telemetry_samples AS coolant ON coolant.sessionId = rpm.sessionId
            AND coolant.elapsedRealtimeMillis = rpm.elapsedRealtimeMillis AND coolant.pid = '0105'
        WHERE rpm.vehicleId = :vehicleId AND rpm.pid = '010C' AND rpm.quality = 'valid'
            AND speed.quality = 'valid' AND coolant.quality = 'valid'
            AND speed.value = 0 AND coolant.value >= 70 AND coolant.value <= 105"""
    )
    fun getWarmIdleSessionCount(vehicleId: String): Flow<Int>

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
