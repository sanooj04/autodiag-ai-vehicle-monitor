package com.autodiagi.vehiclemonitor.vehiclehealth.domain

data class OemSpecification(
    val parameterName: String,
    val pid: String,
    val minValue: Float?,
    val maxValue: Float?,
    val unit: String,
    val requiredOperatingConditions: String,
    val sourceDocument: String,
    val isVerifiedOemSpec: Boolean
)
