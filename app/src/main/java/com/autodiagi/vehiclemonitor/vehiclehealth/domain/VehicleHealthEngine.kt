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
        totalSessionCount: Int = 1,
        acknowledgedFindingIds: Set<String> = emptySet(),
        resolvedFindingIds: Set<String> = emptySet()
    ): HealthAssessment {
        val findings = mutableListOf<DiagnosticFinding>()
        val normalObs = mutableListOf<String>()
        val systemDetails = mutableListOf<SystemHealthDetail>()
        val recommendations = mutableListOf<DiagnosticRecommendation>()

        val make = profile?.make
        val model = profile?.model
        val year = profile?.year
        val engineSize = profile?.engineSize
        val fuelType = profile?.fuelType

        // 1. Session & History Scope Text
        val sessionScope = if (session != null) {
            val dateStr = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(session.startTimeUtc))
            "Scope: Current Session #${session.id} ($dateStr) | All-Time History ($totalSessionCount trips)"
        } else {
            "Scope: Selected Garage Vehicle | All-Time History ($totalSessionCount trips)"
        }

        // 2. Compute Sensor Statistics per PID
        val sensorStats = samples.groupBy { it.pid }.mapValues { (pid, list) ->
            val values = list.map { it.value.toFloat() }.filter { it.isFinite() }
            if (values.isEmpty()) null
            else {
                SensorStatistic(
                    pid = pid,
                    name = list.firstOrNull()?.name ?: pid,
                    minimum = values.minOrNull() ?: 0f,
                    mean = values.average().toFloat(),
                    maximum = values.maxOrNull() ?: 0f,
                    unit = list.firstOrNull()?.unit ?: "",
                    sampleCount = values.size,
                    isFresh = true
                )
            }
        }.filterValues { it != null }.mapValues { it.value!! }

        // 3. Warm Idle Calculation & OEM Specification Comparison
        val speedMap = samples.filter { it.pid == "010D" }.associateBy { it.elapsedRealtimeMillis }
        val idleRpmSamples = samples.filter { sample ->
            sample.pid == "010C" && sample.value in 500.0..1100.0 &&
                (speedMap[sample.elapsedRealtimeMillis]?.value ?: 0.0) == 0.0
        }.map { it.value.toFloat() }

        val idleSpec = oemRepository.getSpecification("010C", make, model, year, engineSize, fuelType)
        val idleMin = idleSpec.minValue ?: 650f
        val idleMax = idleSpec.maxValue ?: 750f

        val warmIdleMedian = if (idleRpmSamples.isNotEmpty()) {
            val sorted = idleRpmSamples.sorted()
            sorted[sorted.size / 2].toInt()
        } else null

        val warmIdleText = if (warmIdleMedian != null) {
            "Warm Idle Median: $warmIdleMedian RPM (Speed 0 km/h, 500–1100 RPM band, ${idleRpmSamples.size} valid idle points) | OEM Spec: ${idleMin.toInt()}–${idleMax.toInt()} RPM"
        } else {
            "Warm Idle: No stationary 0 km/h idle samples recorded in this session"
        }

        if (warmIdleMedian != null && warmIdleMedian > 850) {
            findings.add(
                DiagnosticFinding(
                    id = "warm_idle_elevated",
                    title = "Elevated Engine Warm Idle Speed",
                    systemAffected = "Engine & Idle Control",
                    severity = HealthSeverity.WARNING,
                    confidence = EvidenceConfidence.HIGH,
                    measuredValueText = "$warmIdleMedian RPM",
                    oemReferenceText = "${idleMin.toInt()}–${idleMax.toInt()} RPM (OEM Spec)",
                    explanation = "Measured warm idle speed is $warmIdleMedian RPM, significantly exceeding OEM specification range of ${idleMin.toInt()}–${idleMax.toInt()} RPM.",
                    impactText = "Increases idle fuel consumption and may indicate an intake vacuum leak, throttle body carbon buildup, or IACV malfunction.",
                    recommendedAction = "Inspect intake manifold for vacuum leaks, clean throttle body, and check IACV operation."
                )
            )
            recommendations.add(
                DiagnosticRecommendation(
                    priority = ActionPriority.INSPECTION_REQUIRED,
                    title = "Inspect Intake System & Throttle Body",
                    reason = "Warm idle RPM ($warmIdleMedian RPM) is higher than OEM specification (${idleMin.toInt()}–${idleMax.toInt()} RPM).",
                    recommendedNextStep = "Perform smoke test for vacuum leaks and clean throttle plate."
                )
            )
        } else if (warmIdleMedian != null) {
            normalObs.add("Warm idle speed normal ($warmIdleMedian RPM vs OEM ${idleMin.toInt()}–${idleMax.toInt()} RPM)")
        }

        // 4. Abnormality Events Processing (Coolant Over-Temp, Voltage Drops)
        val coolantAbnormalities = abnormalityEvents.filter { it.type.contains("COOLANT", ignoreCase = true) }
        val voltageAbnormalities = abnormalityEvents.filter { it.type.contains("VOLTAGE", ignoreCase = true) }

        if (coolantAbnormalities.isNotEmpty()) {
            val latest = coolantAbnormalities.maxByOrNull { it.startTimeUtc }
            findings.add(
                DiagnosticFinding(
                    id = "abnormality_coolant_over_temp",
                    title = "Historical Coolant Over-Temperature Recorded",
                    systemAffected = "Engine & Cooling",
                    severity = HealthSeverity.CRITICAL,
                    confidence = EvidenceConfidence.HIGH,
                    measuredValueText = "Peak %.1f °C".format(latest?.observedMaximum ?: 106.0),
                    oemReferenceText = "<= 103.0 °C (OEM Spec)",
                    explanation = "Coolant over-temperature event recorded ${coolantAbnormalities.size} time(s) across sessions.",
                    impactText = "Risk of engine overheating and head gasket damage.",
                    recommendedAction = "Check coolant level, thermostat, and cooling fan activation."
                )
            )
            recommendations.add(
                DiagnosticRecommendation(
                    priority = ActionPriority.IMMEDIATE_SAFETY,
                    title = "Cooling System Thermal Inspection",
                    reason = "Coolant over-temperature event logged in vehicle history.",
                    recommendedNextStep = "Inspect radiator, water pump, and cooling fan operation."
                )
            )
        }

        val abnormalityText = if (abnormalityEvents.isNotEmpty()) {
            abnormalityEvents.take(5).joinToString("\n") { ev ->
                val dt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ev.startTimeUtc))
                "[${ev.type.uppercase()}] PID ${ev.parameterPid} at $dt (Max: ${ev.observedMaximum})"
            }
        } else {
            "No historical abnormality events recorded."
        }

        // 5. Electrical & Charging System Evaluation
        val voltStat = sensorStats["0142"]
        val rpmStat = sensorStats["010C"]
        val engineRunning = (rpmStat?.maximum ?: 0f) > 400f
        val voltSpec = oemRepository.getSpecification("0142", make, model, year, engineSize, fuelType)
        val minVolt = voltSpec.minValue ?: 13.5f

        if (voltStat != null) {
            if (engineRunning && voltStat.mean < minVolt) {
                findings.add(
                    DiagnosticFinding(
                        id = "voltage_charging_low",
                        title = "Low Charging System Voltage",
                        systemAffected = "Electrical & Battery",
                        severity = HealthSeverity.WARNING,
                        confidence = EvidenceConfidence.HIGH,
                        measuredValueText = "Mean %.2f V (Min %.2f V)".format(voltStat.mean, voltStat.minimum),
                        oemReferenceText = ">= %.1f V (OEM Spec)".format(minVolt),
                        explanation = "Alternator output voltage is below the minimum specified threshold while engine is running.",
                        impactText = "Risk of battery discharge or electronic ECU instability.",
                        recommendedAction = "Test alternator charging output and check battery connections."
                    )
                )
                recommendations.add(
                    DiagnosticRecommendation(
                        priority = ActionPriority.INSPECTION_REQUIRED,
                        title = "Inspect Alternator & Battery",
                        reason = "Charging system mean voltage was %.2f V while engine was running.".format(voltStat.mean),
                        recommendedNextStep = "Perform a load test on the alternator and verify ground cable resistance."
                    )
                )
            } else {
                normalObs.add("Charging voltage normal (mean %.2f V, max %.2f V)".format(voltStat.mean, voltStat.maximum))
            }
        }

        // 6. Coolant Temperature Evaluation
        val coolantStat = sensorStats["0105"]
        val coolantSpec = oemRepository.getSpecification("0105", make, model, year, engineSize, fuelType)
        val maxCoolantLimit = coolantSpec.maxValue ?: 103.0f

        if (coolantStat != null && coolantAbnormalities.isEmpty()) {
            if (coolantStat.maximum > maxCoolantLimit) {
                findings.add(
                    DiagnosticFinding(
                        id = "coolant_over_temp",
                        title = "Engine Coolant Over-Temperature",
                        systemAffected = "Engine & Cooling",
                        severity = HealthSeverity.CRITICAL,
                        confidence = EvidenceConfidence.HIGH,
                        measuredValueText = "Max %.1f °C".format(coolantStat.maximum),
                        oemReferenceText = "<= %.1f °C (OEM Spec)".format(maxCoolantLimit),
                        explanation = "Coolant temperature reached peak of %.1f °C, exceeding safe limits.".format(coolantStat.maximum),
                        impactText = "High risk of thermal engine damage or head gasket failure.",
                        recommendedAction = "Inspect coolant level, radiator fan, thermostat, and system pressure."
                    )
                )
            } else {
                normalObs.add("Coolant temperature normal (peak %.1f °C vs OEM max %.1f °C)".format(coolantStat.maximum, maxCoolantLimit))
            }
        }

        // 7. DTC Processing (Split concatenated strings & deduplicate)
        val splitDtcs = mutableListOf<DtcDetail>()
        scans.filter { it.successful && it.mode in setOf("STORED", "PENDING", "PERMANENT") }.forEach { scan ->
            val parsed = DtcCatalog.splitAndParse(scan.resultSummary)
            splitDtcs.addAll(parsed)
        }
        val uniqueDtcs = splitDtcs.distinctBy { it.code }
        for (dtc in uniqueDtcs) {
            findings.add(
                DiagnosticFinding(
                    id = "dtc_${dtc.code}",
                    title = "${dtc.code}: ${dtc.description}",
                    systemAffected = dtc.system,
                    severity = dtc.severity,
                    confidence = EvidenceConfidence.HIGH,
                    measuredValueText = "DTC ${dtc.code} Stored",
                    oemReferenceText = "No fault codes active",
                    explanation = "ECU registered active trouble code ${dtc.code}.",
                    impactText = "System malfunction detected by vehicle ECU.",
                    recommendedAction = "Perform diagnostic troubleshooting for code ${dtc.code}.",
                    isDtcCode = true
                )
            )
            recommendations.add(
                DiagnosticRecommendation(
                    priority = ActionPriority.INSPECTION_REQUIRED,
                    title = "Troubleshoot DTC ${dtc.code}",
                    reason = "${dtc.code} (${dtc.description}) is present in ECU memory.",
                    recommendedNextStep = "Follow OEM service manual procedure for DTC ${dtc.code}."
                )
            )
        }

        // 8. System Details & Not-Evaluated Cards
        systemDetails.add(
            SystemHealthDetail(
                systemName = "Engine & Cooling",
                severity = if (coolantAbnormalities.isNotEmpty() || (coolantStat != null && coolantStat.maximum > 103f)) HealthSeverity.CRITICAL else HealthSeverity.NORMAL,
                measurements = listOf(
                    "Coolant Peak: ${coolantStat?.maximum?.toInt() ?: 0} °C",
                    "Warm Idle: ${warmIdleMedian ?: "Unmeasured"} RPM (OEM Spec: ${idleMin.toInt()}–${idleMax.toInt()} RPM)"
                ),
                explanation = "Cooling system thermal limits and engine operating RPM bounds.",
                recommendations = if (coolantAbnormalities.isNotEmpty() || (coolantStat != null && coolantStat.maximum > 103f)) listOf("Check radiator and coolant level.") else emptyList()
            )
        )

        systemDetails.add(
            SystemHealthDetail(
                systemName = "Electrical & Battery",
                severity = if (voltStat != null && engineRunning && voltStat.mean < minVolt) HealthSeverity.WARNING else HealthSeverity.NORMAL,
                measurements = listOf("Voltage Mean: ${"%.2f".format(voltStat?.mean ?: 0f)} V (OEM Spec: >= ${minVolt} V)"),
                explanation = "Alternator charging system voltage stability.",
                recommendations = if (voltStat != null && engineRunning && voltStat.mean < minVolt) listOf("Check alternator drive belt and connections.") else emptyList()
            )
        )

        systemDetails.add(
            SystemHealthDetail(
                systemName = "Systems Not Evaluated",
                severity = HealthSeverity.INCONCLUSIVE,
                measurements = listOf("Transmission Fluid Temp", "ABS Wheel Speed", "Airbag System"),
                explanation = "Sensors or diagnostic modes not supported or requested during this session.",
                recommendations = listOf("Connect advanced OEM tool for transmission and ABS module access.")
            )
        )

        // 9. Overall Assessment & Classification (subtracting acknowledged and resolved findings)
        val visibleFindings = findings
            .filterNot { it.id in resolvedFindingIds }
            .map { finding ->
                finding.copy(
                    isAcknowledged = finding.id in acknowledgedFindingIds,
                    isResolved = false
                )
            }
        val activeFindings = visibleFindings.filterNot { it.isAcknowledged }

        val criticals = activeFindings.count { it.severity == HealthSeverity.CRITICAL }
        val warnings = activeFindings.count { it.severity == HealthSeverity.WARNING }
        val attentions = activeFindings.count { it.severity == HealthSeverity.ATTENTION }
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

        val confirmed = activeFindings.filter { it.severity == HealthSeverity.CRITICAL || it.severity == HealthSeverity.WARNING }.map { it.title }
        val suspected = activeFindings.filter { it.severity == HealthSeverity.ATTENTION }.map { it.title }
        val topNextSteps = if (activeFindings.isEmpty()) {
            listOf("All active findings acknowledged or resolved. Continue routine monitoring.")
        } else if (recommendations.isNotEmpty()) {
            recommendations.take(3).map { "${it.title}: ${it.recommendedNextStep}" }
        } else {
            listOf("No urgent actions required. Perform standard routine maintenance.")
        }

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
            findings = visibleFindings,
            normalObservations = normalObs,
            detailedSystems = systemDetails,
            recommendedActions = recommendations,
            confirmedIssues = confirmed,
            suspectedIssues = suspected,
            itemsToMonitor = normalObs.take(3),
            topNextSteps = topNextSteps
        )
    }
}
