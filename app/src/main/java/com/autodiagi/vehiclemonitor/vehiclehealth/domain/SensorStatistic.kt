package com.autodiagi.vehiclemonitor.vehiclehealth.domain

data class SensorStatistic(
    val pid: String,
    val name: String,
    val minimum: Float,
    val mean: Float,
    val maximum: Float,
    val unit: String,
    val sampleCount: Int,
    val isFresh: Boolean
)
