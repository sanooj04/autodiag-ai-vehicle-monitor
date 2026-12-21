package com.autodiagi.vehiclemonitor

import android.content.Context
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.autodiagi.vehiclemonitor.data.*
import com.autodiagi.vehiclemonitor.ui.screens.exportReport
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StorageTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private fun memory() = Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).build()

    @Test fun migrateFiveRetainsExistingRows() = runBlocking {
        val name = "migration-"+java.util.UUID.randomUUID()
        try {
            val schema = inst.context.assets.open("com.autodiagi.vehiclemonitor.data.AppDatabase/5.json")
                .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database").getJSONArray("entities") }
            context.openOrCreateDatabase(name,Context.MODE_PRIVATE,null).use { db ->
                for (i in 0 until schema.length()) {
                    val table = schema.getJSONObject(i)
                    fun execute(item: JSONObject) = db.execSQL(item.getString("createSql").replace("\${TABLE_NAME}",table.getString("tableName")))
                    execute(table)
                    val indices = table.optJSONArray("indices")
                    if (indices != null) for (j in 0 until indices.length()) execute(indices.getJSONObject(j))
                }
                db.execSQL("INSERT INTO vehicle_profile(id,make,model,year,engineSize,odometerKm,isSelected) VALUES('v','Test','Vehicle',2020,'',100,1)")
                db.execSQL("INSERT INTO recording_sessions(id,vehicleId,startTimeUtc,durationMillis,status,distanceCoverageSeconds,fuelCoverageSeconds) VALUES(1,'v',0,4000,'completed',0,0)")
                db.execSQL("INSERT INTO maintenance_events(id,vehicleId,dateUtc,component,description) VALUES(1,'v',0,'Oil','Service')")
                db.version = 5
            }
            val migrated = Room.databaseBuilder(context,AppDatabase::class.java,name).addMigrations(AppDatabase.MIGRATION_5_6).build()
            try {
                assertEquals("v",migrated.vehicleDao().getSelectedProfileOnce()?.id)
                assertEquals(4000L,migrated.recordingSessionDao().getSession(1)!!.durationMillis)
                assertEquals("Oil",migrated.maintenanceDao().getVehicleServiceHistory("v").first().single().component)
                assertTrue(migrated.fuelDao().history("v").first().isEmpty())
            } finally { migrated.close() }
        } finally { context.deleteDatabase(name) }
    }

    @Test fun encryptedRestoreAndDeletion() = runBlocking {
        val db = memory()
        val dest = memory()
        try {
            val vehicle = VehicleProfileEntity("test","Test","Car",2019,"",10f)
            db.vehicleDao().saveActiveProfile(vehicle)
            db.fuelDao().insert(FillUp(0,"test",1,100.0,25.0,1.0,"USD",true))
            val sessions = db.recordingSessionDao()
            val session = RecordingSessionEntity(1,"test",1,2,1,"completed",0.0,null,0.0,0.0)
            sessions.insertSession(session)
            db.telemetryDao().saveEvidence(RecordingEvidence(1,"01",1,1,true,"ok",""))
            val bytes = ByteArrayOutputStream()
            val key = "test password only"
            LocalArchive.backup(db,key,bytes)
            assertTrue(runCatching { LocalArchive.restore(dest,key+"x",bytes.toByteArray().inputStream()) }.isFailure)
            assertNull(dest.vehicleDao().getSelectedProfileOnce())
            LocalArchive.restore(dest,key,bytes.toByteArray().inputStream())
            assertEquals("test",dest.vehicleDao().getSelectedProfileOnce()?.id)
            assertEquals(1,dest.fuelDao().history("test").first().size)
            assertTrue(runCatching { LocalArchive.restore(dest,key,bytes.toByteArray().inputStream()) }.isFailure)
            assertTrue(runCatching { sessions.deleteSaved(1,"other") }.isFailure)
            sessions.deleteSaved(1,"test")
            assertNull(sessions.getSession(1))
            assertTrue(db.telemetryDao().sessionEvidence(1).isEmpty())
            sessions.insertSession(session.copy(status="recording"))
            assertTrue(runCatching { sessions.deleteSaved(1,"test") }.isFailure)
        } finally { db.close(); dest.close() }
    }

    @Test fun exportFormats() {
        val out = ByteArrayOutputStream()
        exportReport(out,"Test\n".repeat(100))
        assertTrue(out.toString("ISO-8859-1").startsWith("%PDF"))
    }
}
