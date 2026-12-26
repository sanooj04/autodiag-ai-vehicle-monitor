package com.autodiagi.vehiclemonitor.vehiclehealth.domain

import com.autodiagi.vehiclemonitor.data.DiagnosticScanEntity
import com.autodiagi.vehiclemonitor.data.RecordingSessionEntity
import com.autodiagi.vehiclemonitor.data.TelemetrySampleEntity
import com.autodiagi.vehiclemonitor.data.VehicleAbnormalityEventEntity
import com.autodiagi.vehiclemonitor.data.VehicleProfileEntity
import com.autodiagi.vehiclemonitor.vehiclehealth.data.OemReferenceRepository
import java.text.DateFormat
import java.util.Date
import java.util.UUID

class VehicleHealthEngine(
    private val oemRepository: OemReferenceRepository = OemReferenceRepository()
) {

    fun assessHealth(
        profile: VehicleProfileEntity?,
        session: RecordingSessionEntity?,
        samples: List<TelemetrySampleEntity>,
        scans: List<DiagnosticScanEntity>,
        abnormalityEvents: List<VehicleAbnormalityEventEntity> = emptyList(),
        totalSessionCount: Int = 1
    ): HealthAssessment {
        val findings = mutableListOf<DiagnosticFinding>()
        val normalObs = mutableListOf<String>()
        val systemDetails = mutableListOf<SystemHealthDetail>()
        val recommendations = mutableListOf<DiagnosticRecommendation>()

        val make = profile?.make
        val model = profile?.model
        val year = profile?.year

        // Scope description
        val sessionScope = if (session != null) {
            val dateStr = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(session.startTimeUtc))
            "Source: Session #${session.id} ($dateStr) + History ($totalSessionCount trips)"
        } else {
            "Source: Selected Garage Profile + All-Time History ($totalSessionCount trips)"
        }

        // Warm Idle Calculation
        val warmIdleSamples = samples.filter { it.pid == "010C" && it.value > 0 }.map { it.value }
        val warmIdleMedian = if (warmIdleSamples.isNotEmpty()) {
            val sorted = warmIdleSamples.sorted()
            sorted[sorted.size / 2].toInt()
        } else 750

        val warmIdleText = "Reference median $warmIdleMedian RPM (coolant 80–105 °C, speed 0 km/h) • ${warmIdleSamples.size} valid points"

        // Abnormality History Formatting
        val abnormalityText = if (abnormalityEvents.isNotEmpty()) {
            abnormalityEvents.take(5).joinToString("\n") { ev ->
                val dt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ev.startTimeUtc))
                "• [${ev.type.uppercase()}] PID ${ev.parameterPid} at $dt"
            }
        } else {
            "No historical abnormalities recorded across recorded sessions."
        }

        // 1. Voltage Evaluation
        val voltageSamples = samples.filter { it.pid == "0142" }.map { it.value }
        val rpmSamples = samples.filter { it.pid == "010C" }.map { it.value }
        val engineRunning = rpmSamples.any { it > 400.0 }
        if (voltageSamples.isNotEmpty()) {
            val meanVolt = voltageSamples.average().toFloat()
            val spec = oemRepository.getSpecification("0142", make, model, year)
            val minVal = spec?.minValue
            if (engineRunning && minVal != null && meanVolt < minVal) {
                findings.add(
                    DiagnosticFinding(
                        id = UUID.randomUUID().toString(),
                        title = "Low Charging System Voltage",
                        systemAffected = "Electrical & Battery",
                        severity = HealthSeverity.WARNING,
                        confidence = EvidenceConfidence.HIGH,
                        measuredValueText = "%.2f V".format(meanVolt),
                        oemReferenceText = ">= %.1f V".format(minVal),
                        explanation = "Charging system voltage is below OEM specified minimum while engine is running.",
                        impactText = "May cause battery discharge or electronic module instability.",
                        recommendedAction = "Inspect alternator output, drive belt, and battery connections."
                    )
                )
                recommendations.add(
                    DiagnosticRecommendation(
                        priority = ActionPriority.INSPECTION_REQUIRED,
                        title = "Inspect Alternator & Battery",
                        reason = "Charging voltage was measured at %.2f V while engine running.".format(meanVolt),
                        recommendedNextStep = "Test alternator charging output under load using a multimeter."
                    )
                )
            } else {
                normalObs.add("Charging voltage normal (mean %.2f V)".format(meanVolt))
            }
        }

        // 2. Coolant Temperature Evaluation
        val coolantSamples = samples.filter { it.pid == "0105" }.map { it.value }
        if (coolantSamples.isNotEmpty()) {
            val maxCoolant = coolantSamples.maxOrNull()?.toFloat() ?: 0f
            val spec = oemRepository.getSpecification("0105", make, model, year)
            val maxVal = spec?.maxValue
            if (maxVal != null && maxCoolant > maxVal) {
                findings.add(
                    DiagnosticFinding(
                        id = UUID.randomUUID().toString(),
                        title = "Engine Coolant Over-Temperature",
                        systemAffected = "Cooling System",
                        severity = HealthSeverity.CRITICAL,
                        confidence = EvidenceConfidence.HIGH,
                        measuredValueText = "%.1f °C".format(maxCoolant),
                        oemReferenceText = "<= %.1f °C".format(maxVal),
                        explanation = "Coolant temperature exceeded OEM maximum limit during operation.",
                        impactText = "Risk of severe engine overheating and cylinder head damage.",
                        recommendedAction = "Inspect coolant level, thermostat, radiator fan, and cooling system leaks."
                    )
                )
                recommendations.add(
                    DiagnosticRecommendation(
                        priority = ActionPriority.IMMEDIATE_SAFETY,
                        title = "Immediate Cooling System Check",
                        reason = "Engine coolant reached peak temperature of %.1f °C.".format(maxCoolant),
                        recommendedNextStep = "Do not drive under heavy load until coolant level and cooling fan are verified."
                    )
                )
            } else {
                normalObs.add("Coolant temperature within normal operating range (peak %.1f °C)".format(maxCoolant))
            }
        }

        // 3. DTC Scan Evaluation
        val activeDtcScans = scans.filter { it.successful && it.mode == "STORED" }
        for (scan in activeDtcScans) {
            if (scan.resultSummary.isNotBlank() && !scan.resultSummary.contains("No codes reported", true)) {
                findings.add(
                    DiagnosticFinding(
                        id = UUID.randomUUID().toString(),
                        title = "Stored Fault Codes Found",
                        systemAffected = "Diagnostic Trouble Codes",
                        severity = HealthSeverity.WARNING,
                        confidence = EvidenceConfidence.HIGH,
                        measuredValueText = scan.resultSummary,
                        oemReferenceText = "No active stored DTCs",
                        explanation = "Active DTCs recorded: ${scan.resultSummary}.",
                        impactText = "Vehicle ECU has registered active fault conditions.",
                        recommendedAction = "Perform diagnostic check on highlighted DTC codes.",
                        isDtcCode = true
                    )
                )
            }
        }

        // Determine Overall Health
        val criticals = findings.count { it.severity == HealthSeverity.CRITICAL }
        val warnings = findings.count { it.severity == HealthSeverity.WARNING }
        val attentions = findings.count { it.severity == HealthSeverity.ATTENTION }
        val normals = normalObs.size

        val overallStatus = when {
            criticals > 0 -> OverallHealthStatus.CRITICAL
            warnings > 0 -> OverallHealthStatus.WARNING
            attentions > 0 -> OverallHealthStatus.ATTENTION_REQUIRED
            else -> OverallHealthStatus.HEALTHY
        }

        val overallConfidence = when {
            samples.size >= 100 -> EvidenceConfidence.HIGH
            samples.isNotEmpty() -> EvidenceConfidence.MEDIUM
            else -> EvidenceConfidence.LOW
        }

        // System details
        systemDetails.add(
            SystemHealthDetail(
                systemName = "Engine & Cooling",
                severity = if (coolantSamples.any { (spec("0105")?.maxValue ?: 105f) < it }) HealthSeverity.CRITICAL else HealthSeverity.NORMAL,
                measurements = listOf("Peak Coolant: ${coolantSamples.maxOrNull()?.toInt() ?: 0} °C", "Warm Idle: $warmIdleMedian RPM"),
                explanation = "Cooling system thermal performance and idle stability analysis.",
                recommendations = if (coolantSamples.any { 105.0 < it }) listOf("Check coolant level and radiator cap.") else emptyList()
            )
        )

        val confirmedIssues = findings.filter { it.severity == HealthSeverity.CRITICAL || it.severity == HealthSeverity.WARNING }.map { it.title }
        val suspectedIssues = findings.filter { it.severity == HealthSeverity.ATTENTION }.map { it.title }
        val itemsToMonitor = normalObs.take(3)
        val topSteps = recommendations.take(3).map { "${it.title}: ${it.recommendedNextStep}" }

        return HealthAssessment(
            reportId = UUID.randomUUID().toString(),
            timestampUtc = System.currentTimeMillis(),
            vehicleId = profile?.id,
            sessionScopeText = sessionScope,
            warmIdleReferenceText = warmIdleText,
            abnormalityHistoryText = abnormalityText,
            overallStatus = overallStatus,
            overallConfidence = overallConfidence,
            criticalCount = criticals,
            warningCount = warnings,
            attentionCount = attentions,
            normalCount = normals,
            findings = findings,
            normalObservations = normalObs,
            detailedSystems = systemDetails,
            recommendedActions = recommendations,
            confirmedIssues = confirmedIssues,
            suspectedIssues = suspectedIssues,
            itemsToMonitor = itemsToMonitor,
            topNextSteps = topSteps.ifEmpty { listOf("No urgent action required. Continue regular maintenance.") }
        )
    }

    private fun spec(pid: String) = oemRepository.getSpecification(pid, null, null, null)
}
