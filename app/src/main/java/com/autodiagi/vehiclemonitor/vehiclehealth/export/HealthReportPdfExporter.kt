package com.autodiagi.vehiclemonitor.vehiclehealth.export

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.autodiagi.vehiclemonitor.data.VehicleProfileEntity
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.HealthAssessment
import java.io.OutputStream

object HealthReportPdfExporter {

    fun exportPdf(assessment: HealthAssessment, profile: VehicleProfileEntity?, outputStream: OutputStream) {
        val doc = PdfDocument()
        try {
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)

            // Header Banner
            paint.color = 0xFF0B121D.toInt()
            canvas.drawRect(0f, 0f, 595f, 70f, paint)

            paint.color = 0xFF04BCE5.toInt()
            paint.textSize = 18f
            paint.isFakeBoldText = true
            canvas.drawText("AutoDiag AI — Vehicle Health Assessment Report", 24f, 42f, paint)

            paint.textSize = 11f
            paint.isFakeBoldText = false
            paint.color = 0xFFF1F6FA.toInt()

            var y = 100f
            // Vehicle Details
            val vehicleTitle = profile?.let { "${it.year} ${it.make} ${it.model} ${it.engineSize}" } ?: "Vehicle Profile Unspecified"
            canvas.drawText("Vehicle: $vehicleTitle", 24f, y, paint)
            y += 20f
            canvas.drawText("Odometer: ${profile?.odometerKm?.toInt() ?: 0} km  |  Fuel: ${profile?.fuelType ?: "Unspecified"}", 24f, y, paint)
            y += 30f

            // Overall Status
            paint.isFakeBoldText = true
            paint.textSize = 14f
            canvas.drawText("Overall Health: ${assessment.overallStatus.name} (Confidence: ${assessment.overallConfidence.name})", 24f, y, paint)
            y += 25f

            // Summary Counters
            paint.isFakeBoldText = false
            paint.textSize = 11f
            canvas.drawText("Critical: ${assessment.criticalCount}  |  Warnings: ${assessment.warningCount}  |  Attention: ${assessment.attentionCount}  |  Normal: ${assessment.normalCount}", 24f, y, paint)
            y += 35f

            // Critical Warnings & Alarms
            paint.isFakeBoldText = true
            paint.textSize = 13f
            canvas.drawText("Warnings & Alarms:", 24f, y, paint)
            y += 20f
            paint.isFakeBoldText = false
            paint.textSize = 11f

            if (assessment.findings.isEmpty()) {
                canvas.drawText("No immediate alarms detected in recorded evidence.", 32f, y, paint)
                y += 20f
            } else {
                assessment.findings.forEach { finding ->
                    canvas.drawText("• [${finding.severity.name}] ${finding.title}: ${finding.measuredValueText} (OEM: ${finding.oemReferenceText})", 32f, y, paint)
                    y += 18f
                    canvas.drawText("  Explanation: ${finding.explanation}", 42f, y, paint)
                    y += 20f
                }
            }

            // Normal Observations
            y += 10f
            paint.isFakeBoldText = true
            paint.textSize = 13f
            canvas.drawText("Normal Observations:", 24f, y, paint)
            y += 20f
            paint.isFakeBoldText = false
            paint.textSize = 11f
            assessment.normalObservations.forEach { obs ->
                canvas.drawText("• $obs", 32f, y, paint)
                y += 18f
            }

            // Recommended Actions
            y += 10f
            paint.isFakeBoldText = true
            paint.textSize = 13f
            canvas.drawText("Recommended Actions:", 24f, y, paint)
            y += 20f
            paint.isFakeBoldText = false
            paint.textSize = 11f
            assessment.topNextSteps.forEachIndexed { idx, step ->
                canvas.drawText("${idx + 1}. $step", 32f, y, paint)
                y += 18f
            }

            doc.finishPage(page)
            doc.writeTo(outputStream)
        } finally {
            doc.close()
        }
    }
}
