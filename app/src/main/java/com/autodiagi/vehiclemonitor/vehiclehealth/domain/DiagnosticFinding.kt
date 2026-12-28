package com.autodiagi.vehiclemonitor.vehiclehealth.domain

data class DiagnosticFinding(
    val id: String,
    val title: String,
    val systemAffected: String,
    val severity: HealthSeverity,
    val confidence: EvidenceConfidence,
    val measuredValueText: String,
    val oemReferenceText: String,
    val explanation: String,
    val impactText: String,
    val recommendedAction: String,
    val isDtcCode: Boolean = false,
    val isAcknowledged: Boolean = false,
    val isResolved: Boolean = false
)
