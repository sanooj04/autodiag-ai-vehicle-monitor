package com.autodiagi.vehiclemonitor.vehiclehealth.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthReportDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveReport(report: HealthReportEntity)

    @Query("SELECT * FROM health_reports WHERE vehicleId = :vehicleId ORDER BY timestampUtc DESC")
    fun getReportsForVehicle(vehicleId: String): Flow<List<HealthReportEntity>>

    @Query("SELECT * FROM health_reports WHERE id = :id LIMIT 1")
    suspend fun getReportById(id: String): HealthReportEntity?
}
