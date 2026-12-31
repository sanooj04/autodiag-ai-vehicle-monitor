package com.autodiagi.vehiclemonitor.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.ColumnInfo
import androidx.room.PrimaryKey

@Entity(tableName = "trips", indices = [Index("startTime")])
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTime: Long,
    val endTime: Long,
    val durationSeconds: Long,
    val distanceKm: Float,
    val averageSpeed: Float,
    val maxSpeed: Float,
    val averageRpm: Float,
    val fuelConsumedLiters: Float,
    val averageFuelEconomy: Float, // km/L
    val maxCoolantTemp: Float
)

@Entity(tableName = "sensor_samples", indices = [Index("tripId"), Index("timestamp")])
data class SensorSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val tripId: Long,
    val rpm: Float,
    val speed: Float,
    val coolantTemp: Float,
    val throttle: Float,
    val voltage: Float
)

@Entity(tableName = "vehicle_profile", indices = [Index(value = ["vin"], unique = true)])
data class VehicleProfileEntity(
    @PrimaryKey val id: String = "",
    val make: String,
    val model: String,
    val year: Int,
    val engineSize: String,
    val odometerKm: Float,
    val vin: String? = null,
    val fuelTankCapacityLiters: Float? = null,
    val fuelType: String? = null,
    val transmission: String? = null,
    @ColumnInfo(defaultValue = "SEDAN") val bodyStyle: String = "SEDAN",
    @ColumnInfo(defaultValue = "0") val isSelected: Boolean = false
)

@Entity(tableName = "baselines")
data class BaselineEntity(
    @PrimaryKey val parameterName: String,
    val baselineValue: Float,
    val standardDeviation: Float,
    val sampleCount: Int,
    val lastUpdated: Long
)

@Entity(tableName = "maintenance_logs")
data class MaintenanceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: Long,
    val odometerKm: Float,
    val component: String,
    val description: String,
    val costAed: Float
)

@Entity(
    tableName = "recording_sessions",
    indices = [Index("vehicleId"), Index("startTimeUtc")]
)
data class RecordingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String?,
    val startTimeUtc: Long,
    val endTimeUtc: Long?,
    val durationMillis: Long,
    val status: String,
    val distanceKm: Double?,
    val fuelConsumedLiters: Double?,
    val distanceCoverageSeconds: Double,
    val fuelCoverageSeconds: Double
)

@Entity(
    tableName = "telemetry_samples",
    indices = [Index("sessionId"), Index("vehicleId"), Index("timestampUtc"), Index(value = ["sessionId", "pid", "timestampUtc"])]
)
data class TelemetrySampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long?,
    val vehicleId: String?,
    val timestampUtc: Long,
    val elapsedRealtimeMillis: Long,
    val pid: String,
    val name: String,
    val value: Double,
    val unit: String,
    val rawResponse: String,
    val quality: String,
    val source: String,
    val ecuId: String?
)

@Entity(tableName = "diagnostic_scans", indices = [Index("vehicleId"), Index("scannedAtUtc")])
data class DiagnosticScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String?,
    val scannedAtUtc: Long,
    val mode: String,
    val successful: Boolean,
    val resultSummary: String,
    val rawResponse: String
)

@Entity(tableName = "maintenance_schedules", indices = [Index("vehicleId"), Index("component")])
data class MaintenanceScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String,
    val component: String,
    val lastServiceDateUtc: Long?,
    val lastServiceOdometerKm: Double?,
    val lastServiceEngineHours: Double?,
    val intervalDays: Int?,
    val intervalDistanceKm: Double?,
    val intervalEngineHours: Double?,
    val reminderEnabled: Boolean,
    val cost: Double?,
    val currencyCode: String?,
    val partBrand: String?,
    val notes: String?
)

@Entity(tableName = "vehicle_alerts", indices = [Index("vehicleId"), Index("createdAtUtc"), Index("resolvedAtUtc")])
data class VehicleAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String?,
    val createdAtUtc: Long,
    val type: String,
    val severity: String,
    val title: String,
    val detail: String,
    val sourcePid: String?,
    val sourceValue: Double?,
    val acknowledgedAtUtc: Long?,
    val resolvedAtUtc: Long?
)

@Entity(tableName = "maintenance_events", indices = [Index("vehicleId"), Index("dateUtc")])
data class VehicleServiceEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String,
    val dateUtc: Long,
    val odometerKm: Double?,
    val engineHours: Double?,
    val component: String,
    val description: String,
    val cost: Double?,
    val currencyCode: String?,
    val partBrand: String?,
    val notes: String?
)

@Entity(
    tableName = "vehicle_abnormality_events",
    indices = [
        Index("vehicleId"),
        Index("sessionId"),
        Index("startTimeUtc"),
        Index(value = ["vehicleId", "type", "endTimeUtc"])
    ]
)
data class VehicleAbnormalityEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String?,
    val sessionId: Long?,
    val type: String,
    val parameterPid: String,
    val startTimeUtc: Long,
    val lastSeenUtc: Long,
    val endTimeUtc: Long?,
    val observedMinimum: Double,
    val observedMaximum: Double,
    val expectedMinimum: Double?,
    val expectedMaximum: Double?,
    val severity: String,
    val sampleCount: Int,
    val ruleVersion: String,
    val dataQuality: String,
    val operatingContext: String
)

@Entity(tableName = "recording_evidence", primaryKeys = ["sessionId", "command"])
data class RecordingEvidence(
    val sessionId: Long,
    val command: String,
    val timestampUtc: Long,
    val elapsedRealtimeMillis: Long,
    val successful: Boolean,
    val summary: String,
    val rawResponse: String
)
@Entity(tableName = "freeze_frames", indices = [Index("vehicleId"), Index("timestampUtc")])
data class FreezeFrameEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String?,
    val timestampUtc: Long,
    val triggerSource: String,
    val snapshotJson: String
)
