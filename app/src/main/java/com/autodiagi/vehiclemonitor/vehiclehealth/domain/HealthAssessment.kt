package com.autodiagi.vehiclemonitor.vehiclehealth.domain

enum class OverallHealthStatus {
    HEALTHY,
    ATTENTION_REQUIRED,
    WARNING,
    CRITICAL
}

data class SystemHealthDetail(
    val systemName: String,
    val severity: HealthSeverity,
    val measurements: List<String>,
    val explanation: String,
    val recommendations: List<String>
)

data class HealthAssessment(
    val reportId: String,
    val timestampUtc: Long,
    val vehicleId: String?,
    val sessionScopeText: String = "All-Time Vehicle History",
    val warmIdleReferenceText: String = "Warm idle baseline: 80–105 °C coolant • 0 km/h",
    val abnormalityHistoryText: String = "No historical abnormality events recorded",
    val overallStatus: OverallHealthStatus,
    val overallConfidence: EvidenceConfidence,
    val criticalCount: Int,
    val warningCount: Int,
    val attentionCount: Int,
    val normalCount: Int,
    val findings: List<DiagnosticFinding>,
    val normalObservations: List<String>,
    val detailedSystems: List<SystemHealthDetail>,
    val recommendedActions: List<DiagnosticRecommendation>,
    val confirmedIssues: List<String>,
    val suspectedIssues: List<String>,
    val itemsToMonitor: List<String>,
    val topNextSteps: List<String>
)
