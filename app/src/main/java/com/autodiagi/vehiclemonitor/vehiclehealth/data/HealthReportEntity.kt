package com.autodiagi.vehiclemonitor.vehiclehealth.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "health_reports",
    indices = [Index("vehicleId"), Index("timestampUtc")]
)
data class HealthReportEntity(
    @PrimaryKey val id: String,
    val vehicleId: String?,
    val timestampUtc: Long,
    val overallStatus: String,
    val overallConfidence: String,
    val criticalCount: Int,
    val warningCount: Int,
    val attentionCount: Int,
    val normalCount: Int,
    val reportJsonPayload: String
)
