package com.autodiagi.vehiclemonitor.data

import android.content.Context
import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.autodiagi.vehiclemonitor.vehiclehealth.data.HealthReportDao
import com.autodiagi.vehiclemonitor.vehiclehealth.data.HealthReportEntity

@Database(
    entities = [
        TripEntity::class,
        SensorSampleEntity::class,
        VehicleProfileEntity::class,
        BaselineEntity::class,
        MaintenanceEntity::class,
        RecordingSessionEntity::class,
        RecordingEvidence::class,
        FillUp::class,
        TelemetrySampleEntity::class,
        DiagnosticScanEntity::class,
        MaintenanceScheduleEntity::class,
        VehicleAlertEntity::class,
        VehicleServiceEventEntity::class,
        VehicleAbnormalityEventEntity::class,
        HealthReportEntity::class,
        FreezeFrameEntity::class
    ],
    version = 9,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun fuelDao(): FuelDao
    abstract fun tripDao(): TripDao
    abstract fun sensorDao(): SensorDao
    abstract fun vehicleDao(): VehicleDao
    abstract fun recordingSessionDao(): RecordingSessionDao
    abstract fun telemetryDao(): TelemetryDao
    abstract fun diagnosticScanDao(): DiagnosticScanDao
    abstract fun maintenanceDao(): MaintenanceDao
    abstract fun vehicleAlertDao(): VehicleAlertDao
    abstract fun vehicleAbnormalityDao(): VehicleAbnormalityDao
    abstract fun healthReportDao(): HealthReportDao
    abstract fun freezeFrameDao(): FreezeFrameDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicle_profile ADD COLUMN vin TEXT")
                db.execSQL("ALTER TABLE vehicle_profile ADD COLUMN fuelTankCapacityLiters REAL")
                db.execSQL("ALTER TABLE vehicle_profile ADD COLUMN fuelType TEXT")
                db.execSQL("ALTER TABLE vehicle_profile ADD COLUMN transmission TEXT")
                db.execSQL("ALTER TABLE vehicle_profile ADD COLUMN isSelected INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE vehicle_profile SET isSelected = 1 WHERE rowid = (SELECT rowid FROM vehicle_profile LIMIT 1)")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS recording_sessions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId TEXT,
                    startTimeUtc INTEGER NOT NULL, endTimeUtc INTEGER, durationMillis INTEGER NOT NULL,
                    status TEXT NOT NULL, distanceKm REAL, fuelConsumedLiters REAL)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_recording_sessions_vehicleId ON recording_sessions(vehicleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_recording_sessions_startTimeUtc ON recording_sessions(startTimeUtc)")

                db.execSQL("""CREATE TABLE IF NOT EXISTS telemetry_samples (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId INTEGER, vehicleId TEXT,
                    timestampUtc INTEGER NOT NULL, elapsedRealtimeMillis INTEGER NOT NULL, pid TEXT NOT NULL,
                    name TEXT NOT NULL, value REAL NOT NULL, unit TEXT NOT NULL, rawResponse TEXT NOT NULL,
                    quality TEXT NOT NULL, source TEXT NOT NULL, ecuId TEXT)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_telemetry_samples_sessionId ON telemetry_samples(sessionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_telemetry_samples_vehicleId ON telemetry_samples(vehicleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_telemetry_samples_timestampUtc ON telemetry_samples(timestampUtc)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_telemetry_samples_sessionId_pid_timestampUtc ON telemetry_samples(sessionId, pid, timestampUtc)")

                db.execSQL("""CREATE TABLE IF NOT EXISTS diagnostic_scans (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId TEXT, scannedAtUtc INTEGER NOT NULL,
                    mode TEXT NOT NULL, successful INTEGER NOT NULL, resultSummary TEXT NOT NULL, rawResponse TEXT NOT NULL)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_scans_vehicleId ON diagnostic_scans(vehicleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_scans_scannedAtUtc ON diagnostic_scans(scannedAtUtc)")

                db.execSQL("""CREATE TABLE IF NOT EXISTS maintenance_schedules (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId TEXT NOT NULL, component TEXT NOT NULL,
                    lastServiceDateUtc INTEGER, lastServiceOdometerKm REAL, lastServiceEngineHours REAL,
                    intervalDays INTEGER, intervalKm REAL, intervalEngineHours REAL, notes TEXT)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_maintenance_schedules_vehicleId ON maintenance_schedules(vehicleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_maintenance_schedules_component ON maintenance_schedules(component)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS vehicle_alerts (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId TEXT, sessionId INTEGER,
                    timestampUtc INTEGER NOT NULL, elapsedRealtimeMillis INTEGER NOT NULL, type TEXT NOT NULL,
                    severity TEXT NOT NULL, title TEXT NOT NULL, detail TEXT NOT NULL, sourcePid TEXT,
                    sourceValue REAL, acknowledgedAtUtc INTEGER, resolvedAtUtc INTEGER)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_alerts_vehicleId ON vehicle_alerts(vehicleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_alerts_sessionId ON vehicle_alerts(sessionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_alerts_timestampUtc ON vehicle_alerts(timestampUtc)")

                db.execSQL("""CREATE TABLE IF NOT EXISTS vehicle_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId TEXT NOT NULL, dateUtc INTEGER NOT NULL,
                    odometerKm REAL, engineHours REAL, component TEXT NOT NULL, description TEXT NOT NULL,
                    cost REAL, currencyCode TEXT, partBrand TEXT, notes TEXT)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_events_vehicleId ON vehicle_events(vehicleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_events_dateUtc ON vehicle_events(dateUtc)")

                db.execSQL("""CREATE TABLE IF NOT EXISTS vehicle_abnormality_events (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            vehicleId TEXT,
                            sessionId INTEGER,
                            type TEXT NOT NULL,
                            parameterPid TEXT NOT NULL,
                            startTimeUtc INTEGER NOT NULL,
                            endTimeUtc INTEGER,
                            observedMinimum REAL NOT NULL,
                            observedMaximum REAL NOT NULL,
                            expectedMinimum REAL,
                            expectedMaximum REAL,
                            severity TEXT NOT NULL,
                            sampleCount INTEGER NOT NULL,
                            ruleVersion TEXT NOT NULL,
                            dataQuality TEXT NOT NULL,
                            operatingContext TEXT NOT NULL
                        )""".trimIndent()
                    )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_abnormality_events_vehicleId ON vehicle_abnormality_events(vehicleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_abnormality_events_sessionId ON vehicle_abnormality_events(sessionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_abnormality_events_startTimeUtc ON vehicle_abnormality_events(startTimeUtc)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_abnormality_events_vehicleId_type_endTimeUtc ON vehicle_abnormality_events(vehicleId, type, endTimeUtc)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS recording_evidence (
                    sessionId INTEGER NOT NULL, command TEXT NOT NULL,
                    timestampUtc INTEGER NOT NULL, elapsedRealtimeMillis INTEGER NOT NULL,
                    successful INTEGER NOT NULL, summary TEXT NOT NULL, rawResponse TEXT NOT NULL,
                    PRIMARY KEY(sessionId, command))""")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS fill_ups (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, vehicleId TEXT NOT NULL,
                    recordedAt INTEGER NOT NULL, km REAL NOT NULL, liters REAL NOT NULL,
                    price REAL NOT NULL, currency TEXT NOT NULL, full INTEGER NOT NULL, indicated REAL)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_fill_ups_vehicleId ON fill_ups(vehicleId)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS health_reports (
                    id TEXT NOT NULL PRIMARY KEY,
                    vehicleId TEXT,
                    timestampUtc INTEGER NOT NULL,
                    overallStatus TEXT NOT NULL,
                    overallConfidence TEXT NOT NULL,
                    criticalCount INTEGER NOT NULL,
                    warningCount INTEGER NOT NULL,
                    attentionCount INTEGER NOT NULL,
                    normalCount INTEGER NOT NULL,
                    reportJsonPayload TEXT NOT NULL
                )""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_health_reports_vehicleId ON health_reports(vehicleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_health_reports_timestampUtc ON health_reports(timestampUtc)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicle_profile ADD COLUMN bodyStyle TEXT NOT NULL DEFAULT 'SEDAN'")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS freeze_frames (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    vehicleId TEXT,
                    timestampUtc INTEGER NOT NULL,
                    triggerSource TEXT NOT NULL,
                    snapshotJson TEXT NOT NULL
                )""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_freeze_frames_vehicleId ON freeze_frames(vehicleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_freeze_frames_timestampUtc ON freeze_frames(timestampUtc)")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE?.let { return@synchronized it }
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "autodiag_database"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                    .fallbackToDestructiveMigration()
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .addCallback(object : RoomDatabase.Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            db.execSQL("UPDATE recording_sessions SET status='interrupted', endTimeUtc=startTimeUtc+durationMillis WHERE status='recording'")
                        }
                    }).build()
                INSTANCE = instance
                instance
            }
        }
    }
}


