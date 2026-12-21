package com.autodiagi.vehiclemonitor.ui.screens

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontWeight
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.OutputStream

internal fun privateSummary(text: String) = text
    .replace(Regex("(?i)\\b[A-HJ-NPR-Z0-9]{17}\\b"),"[VIN removed]")
    .replace(Regex("(?i)\\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\b"),"[ID removed]")
    .replace(Regex("(?i)\\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\\b"),"[adapter removed]")

internal fun exportReport(out: OutputStream, text: String) {
    val summary = privateSummary(text)
    val doc = PdfDocument()
    try {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f }
        val lines = summary.lines().flatMap { line ->
            val parts = mutableListOf<String>()
            var remaining = line
            do {
                val n = paint.breakText(remaining,true,511f,null).coerceAtLeast(1)
                parts += remaining.take(n)
                remaining = remaining.drop(n)
            } while (remaining.isNotEmpty())
            parts
        }
        lines.chunked(44).forEachIndexed { index, pageLines ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595,842,index+1).create())
            try {
                paint.color = 0xff102a43.toInt()
                page.canvas.drawRect(0f,0f,595f,60f,paint)
                paint.color = 0xffffffff.toInt()
                paint.textSize = 16f
                page.canvas.drawText("AutoDiag AI    /    Vehicle diagnostic report",42f,46f,paint)
                paint.textSize = 11f
                paint.color = 0xff192939.toInt()
                pageLines.forEachIndexed { i, line ->
                    paint.isFakeBoldText = i == 0 && index == 0 || line.startsWith("• ")
                    page.canvas.drawText(line,42f,80f+i*16f,paint)
                }
                paint.isFakeBoldText = false
                paint.color = 0xff006b79.toInt()
                page.canvas.drawLine(42f,792f,553f,792f,paint)
                page.canvas.drawText("Recorded evidence     •     Page "+(index+1),42f,810f,paint)
            } finally { doc.finishPage(page) }
        }
        doc.writeTo(out)
    } finally { doc.close() }
}

@Composable private fun ReportAction(icon: ImageVector, title: String, detail: String,
    enabled: Boolean = true, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button,
        onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = if (enabled) color.primary else color.outline)
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = if (enabled) color.onSurface else color.outline)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = color.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = color.onSurfaceVariant)
    }
}

@Composable internal fun AnalyzeButton(enabled: Boolean, onClick: () -> Unit) {
    ReportAction(Icons.Outlined.AutoAwesome, "Analyze with AI",
        if (enabled) "Review and share with an AI app" else "Requires recorded sensor readings", enabled, onClick)
}

@Composable internal fun TripActions(id: Long, text: String?, hasSamples: Boolean,
    onReport: () -> Unit, onCsv: () -> Unit, analysis: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var advanced by remember(id) { mutableStateOf(false) }
    var status by remember(id) { mutableStateOf("") }
    var busy by remember(id) { mutableStateOf(false) }
    val pdf = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri ->
        val content = text
        if (uri != null && content != null) {
            busy = true
            status = ""
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openOutputStream(uri)).use { exportReport(it, content) }
                    }
                    status = "PDF saved"
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { status = "Export failed. Check free space and destination." }
                finally { busy = false }
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Text("Vehicle diagnostic report", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp, top = 14.dp, bottom = 4.dp))
        ReportAction(Icons.Outlined.Assessment, "View full report", "See sensor readings and charts", onClick = onReport)
        HorizontalDivider()
        ReportAction(Icons.Outlined.PictureAsPdf, "Download PDF",
            if (busy) "Saving report…" else "Save a copy for your mechanic", !busy && text != null) {
            pdf.launch("AutoDiag-Trip-$id.pdf")
        }
        HorizontalDivider()
        analysis()
        HorizontalDivider()
        ReportAction(Icons.Outlined.Tune, "Advanced options", if (advanced) "Hide export options" else "Raw sensor data") {
            advanced = !advanced
        }
        if (advanced) ReportAction(Icons.Outlined.TableChart, "Export raw CSV",
            if (hasSamples) "For technical analysis" else "No recorded samples", hasSamples, onCsv)
    }
    if (status.isNotEmpty()) Text(status)
}
