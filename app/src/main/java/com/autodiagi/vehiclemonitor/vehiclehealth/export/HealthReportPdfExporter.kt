package com.autodiagi.vehiclemonitor.vehiclehealth.export

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.autodiagi.vehiclemonitor.data.VehicleProfileEntity
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.HealthAssessment
import java.io.OutputStream
import java.text.DateFormat
import java.util.Date

object HealthReportPdfExporter {

    fun exportPdf(assessment: HealthAssessment, profile: VehicleProfileEntity?, outputStream: OutputStream) {
        val doc = PdfDocument()
        try {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f }
            val pageWidth = 595
            val pageHeight = 842
            val margin = 42f
            val printableWidth = pageWidth - (margin * 2)

            val dateStr = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(assessment.timestampUtc))
            val vehicleTitle = profile?.let { "${it.year} ${it.make} ${it.model} (${it.engineSize})" } ?: "Vehicle Profile Unspecified"

            val rawLines = mutableListOf<Pair<String, Boolean>>()

            fun addHeader(text: String) {
                rawLines.add("" to false)
                rawLines.add("=== $text ===" to true)
            }

            fun addLine(text: String, isBold: Boolean = false) {
                rawLines.add(text to isBold)
            }

            fun addWrapped(text: String, isBold: Boolean = false, indent: String = "") {
                var remaining = text
                do {
                    val availableWidth = printableWidth - paint.measureText(indent)
                    val count = paint.breakText(remaining, true, availableWidth, null).coerceAtLeast(1)
                    val chunk = remaining.take(count)
                    rawLines.add((indent + chunk) to isBold)
                    remaining = remaining.drop(count)
                } while (remaining.isNotEmpty())
            }

            // Header & Scope
            addLine("Vehicle: $vehicleTitle", true)
            addLine("Odometer: ${profile?.odometerKm?.toInt() ?: 0} km  |  Fuel: ${profile?.fuelType ?: "Gasoline"}  |  Date: $dateStr")
            addLine(assessment.sessionScopeText)
            addLine(assessment.warmIdleReferenceText)

            addHeader("OVERALL VEHICLE HEALTH")
            addLine("Status: ${assessment.overallStatus.name.replace("_", " ")} (Confidence: ${assessment.overallConfidence.name})", true)
            addLine("Critical: ${assessment.criticalCount}  |  Warnings: ${assessment.warningCount}  |  Attention: ${assessment.attentionCount}  |  Normal: ${assessment.normalCount}")

            addHeader("WARNINGS & ACTIVE FAULTS")
            if (assessment.findings.isEmpty()) {
                addLine("[OK] No immediate alarms detected in the recorded evidence.")
            } else {
                assessment.findings.forEach { finding ->
                    addWrapped("[!] [${finding.severity.name}] ${finding.title}", true)
                    addWrapped("    System: ${finding.systemAffected} | Measured: ${finding.measuredValueText} | OEM: ${finding.oemReferenceText}")
                    addWrapped("    Explanation: ${finding.explanation}")
                    addWrapped("    Action: ${finding.recommendedAction}")
                }
            }

            addHeader("NORMAL OBSERVATIONS")
            if (assessment.normalObservations.isEmpty()) {
                addLine("No verified normal baselines recorded.")
            } else {
                assessment.normalObservations.forEach { obs ->
                    addWrapped("[OK] $obs")
                }
            }

            addHeader("DETAILED SYSTEM ANALYSIS")
            assessment.detailedSystems.forEach { detail ->
                addWrapped("System: ${detail.systemName} (${detail.severity.name})", true)
                addWrapped("  ${detail.explanation}")
                detail.measurements.forEach { m -> addWrapped("  - $m") }
            }

            addHeader("RECOMMENDED ACTIONS")
            assessment.topNextSteps.forEachIndexed { idx, step ->
                addWrapped("${idx + 1}. $step")
            }

            val linesPerPage = 42
            val chunkedPages = rawLines.chunked(linesPerPage)
            val totalPages = chunkedPages.size

            chunkedPages.forEachIndexed { pageIndex, pageLines ->
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create()
                val page = doc.startPage(pageInfo)
                val canvas = page.canvas

                try {
                    // Header Banner
                    paint.color = 0xFF102A43.toInt()
                    canvas.drawRect(0f, 0f, 595f, 60f, paint)

                    paint.color = 0xFFFFFFFF.toInt()
                    paint.textSize = 15f
                    paint.isFakeBoldText = true
                    canvas.drawText("AutoDiag AI / Vehicle Health Assessment Report", margin, 40f, paint)

                    // Page Body Text (High Contrast Dark Navy on Crisp White Paper)
                    paint.textSize = 10.5f
                    paint.color = 0xFF192939.toInt()

                    var y = 85f
                    pageLines.forEach { (text, isBold) ->
                        paint.isFakeBoldText = isBold
                        if (text.startsWith("===")) {
                            paint.color = 0xFF00549F.toInt()
                            canvas.drawText(text.replace("===", "").trim(), margin, y, paint)
                            paint.color = 0xFF192939.toInt()
                        } else {
                            canvas.drawText(text, margin, y, paint)
                        }
                        y += 16f
                    }

                    // Footer Bar
                    paint.color = 0xFF006B79.toInt()
                    canvas.drawLine(margin, 792f, 553f, 792f, paint)
                    paint.textSize = 9.5f
                    paint.isFakeBoldText = false
                    canvas.drawText("AutoDiag AI Diagnostic Report   /   Page ${pageIndex + 1} of $totalPages", margin, 810f, paint)
                } finally {
                    doc.finishPage(page)
                }
            }

            doc.writeTo(outputStream)
        } finally {
            doc.close()
        }
    }
}
