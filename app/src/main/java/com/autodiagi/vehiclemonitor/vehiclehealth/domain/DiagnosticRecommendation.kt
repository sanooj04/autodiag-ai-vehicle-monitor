package com.autodiagi.vehiclemonitor.vehiclehealth.domain

enum class ActionPriority {
    IMMEDIATE_SAFETY,
    INSPECTION_REQUIRED,
    PREVENTIVE_MAINTENANCE,
    ROUTINE_MONITORING
}

data class DiagnosticRecommendation(
    val priority: ActionPriority,
    val title: String,
    val reason: String,
    val recommendedNextStep: String
)
