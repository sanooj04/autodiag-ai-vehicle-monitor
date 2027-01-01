package com.autodiagi.vehiclemonitor.vehiclehealth.presentation

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavController
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import com.autodiagi.vehiclemonitor.ui.palette
import com.autodiagi.vehiclemonitor.vehiclehealth.data.OemReferenceRepository
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.*
import com.autodiagi.vehiclemonitor.vehiclehealth.export.HealthReportPdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehicleHealthReportScreen(
    navController: NavController,
    vehicleId: String?
) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val findingPrefs = remember(context) {
        context.getSharedPreferences("health_finding_states", android.content.Context.MODE_PRIVATE)
    }
    val viewModel = remember(context) {
        HealthReportViewModel(database, prefs = findingPrefs, appContext = context.applicationContext)
    }
    val uiState by viewModel.uiState.collectAsState()
    val rawState by ObdForegroundService.state.collectAsState()
    val scope = rememberCoroutineScope()
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var confirmClearCodes by remember { mutableStateOf(false) }
    var previewPhoto by remember { mutableStateOf<Triple<String, Bitmap, String?>?>(null) }

    val oemRepository = remember { OemReferenceRepository() }
    val profile by database.vehicleDao().getVehicleProfile().collectAsState(null)
    val oemSpecs = remember(profile) {
        oemRepository.generateOemSpecificationsForVehicle(
            profile?.make, profile?.model, profile?.year, profile?.engineSize, profile?.fuelType
        )
    }

    LaunchedEffect(vehicleId) {
        viewModel.loadAssessment(vehicleId)
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val currentAssessment = uiState.assessment
        if (uri != null && currentAssessment != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            val currentProfile = database.vehicleDao().getSelectedProfileOnce()
                            HealthReportPdfExporter.exportPdf(currentAssessment, currentProfile, out)
                        }
                    }
                    exportStatus = "PDF Report Saved Successfully"
                } catch (e: Exception) {
                    exportStatus = "Export failed: ${e.message}"
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vehicle Health Assessment", color = palette.text, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.text)
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.loadAssessment(vehicleId, isRefresh = true) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = palette.accent)
                    }
                    IconButton(onClick = { pdfLauncher.launch("AutoDiag-Health-Report.pdf") }) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Export PDF", tint = palette.accent)
                    }
                    IconButton(
                        enabled = uiState.assessment != null,
                        onClick = {
                            val currentAssessment = uiState.assessment ?: return@IconButton
                            scope.launch {
                                try {
                                    val uri = withContext(Dispatchers.IO) {
                                        val dir = java.io.File(context.cacheDir, "recording-exports").apply { mkdirs() }
                                        val file = java.io.File(dir, "AutoDiag-Health-Report.pdf")
                                        val currentProfile = database.vehicleDao().getSelectedProfileOnce()
                                        file.outputStream().use { out ->
                                            HealthReportPdfExporter.exportPdf(currentAssessment, currentProfile, out)
                                        }
                                        androidx.core.content.FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.recordings",
                                            file
                                        )
                                    }
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/pdf"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_SUBJECT, "AutoDiag Vehicle Health Assessment")
                                        putExtra(Intent.EXTRA_TEXT, "AutoDiag Vehicle Health Assessment (${currentAssessment.overallStatus.name.replace("_", " ")})")
                                        clipData = android.content.ClipData.newRawUri("Health Report", uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Share Health Report"))
                                } catch (e: Exception) {
                                    exportStatus = "Share failed: ${e.message}"
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Share Report", tint = palette.accent)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = palette.background)
            )
        },
        containerColor = palette.background
    ) { padding ->
        val assessment = uiState.assessment
        val error = uiState.error

        if (uiState.isLoading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.accent)
            }
        } else if (error != null) {
            Box(Modifier.fillMaxSize().padding(padding).padding(16.dp), contentAlignment = Alignment.Center) {
                Card(colors = CardDefaults.cardColors(containerColor = palette.panel)) {
                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Assessment Error", color = palette.critical, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(error, color = palette.text, fontSize = 13.sp)
                        Button(onClick = { viewModel.loadAssessment(vehicleId) }) { Text("Retry") }
                    }
                }
            }
        } else if (assessment != null) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                exportStatus?.let { msg ->
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = palette.panel)) {
                            Text(msg, modifier = Modifier.padding(12.dp), color = palette.accent, fontSize = 13.sp)
                        }
                    }
                }

                // 1. REPORT HEADER, VEHICLE MODEL & PHOTOS
                item {
                    val vehicleTitle = listOfNotNull(
                        profile?.year?.takeIf { it > 0 }?.toString(),
                        profile?.make?.ifBlank { null },
                        profile?.model?.ifBlank { null },
                        profile?.engineSize?.ifBlank { null },
                        profile?.fuelType?.ifBlank { null }
                    ).joinToString(" • ").ifBlank { "Selected Vehicle" }

                    var variantIndex by remember(profile?.id) { mutableStateOf(0) }
                    var isConfirmed by remember(profile?.id) { mutableStateOf(false) }

                    val bodyStyle = resolveVehicleBodyStyle(profile)
                    Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("AutoDiag — Health Assessment Report", color = palette.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Text(
                                        vehicleTitle,
                                        color = palette.text,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (isConfirmed) {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(Icons.Default.Check, contentDescription = "Confirmed vehicle model", tint = palette.positive, modifier = Modifier.size(18.dp))
                                    }
                                }
                                IconButton(
                                    onClick = { variantIndex = (variantIndex + 1) % bodyStyle.drawableResIds.size; isConfirmed = false },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Cycle vehicle photo variant", tint = palette.accent, modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { isConfirmed = true },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = "Confirm vehicle model", tint = if (isConfirmed) palette.positive else palette.muted, modifier = Modifier.size(18.dp))
                                }
                            }
                            VehicleBodyIllustration(
                                bodyStyle = bodyStyle,
                                variantIndex = variantIndex,
                                vehicleTitle = vehicleTitle
                            )
                            Text("Report ID: ${assessment.reportId.take(8)}", color = palette.muted, fontSize = 12.sp)
                            Text(assessment.sessionScopeText, color = palette.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { navController.navigate("trips") }) {
                                Text("View Source Trips & Full Telemetry →", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // 2. OBD SCAN & DTC CONTROLS
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("OBD SCAN & DTC CONTROLS", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (rawState.scanInProgress || rawState.clearInProgress) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = palette.accent)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (rawState.clearInProgress) "Clearing DTCs..." else "Scanning ECU...", color = palette.muted, fontSize = 12.sp)
                                    TextButton(onClick = {
                                        context.startForegroundService(Intent(context, ObdForegroundService::class.java).setAction(ObdForegroundService.ACTION_CANCEL_SCAN))
                                    }) { Text("Cancel") }
                                }
                            } else {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            context.startForegroundService(Intent(context, ObdForegroundService::class.java).setAction(ObdForegroundService.ACTION_QUICK_SCAN))
                                        },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                                    ) { Text("Quick Scan", fontSize = 12.sp) }

                                    OutlinedButton(
                                        onClick = {
                                            context.startForegroundService(Intent(context, ObdForegroundService::class.java).setAction(ObdForegroundService.ACTION_DEEP_SCAN))
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Deep Scan", fontSize = 12.sp) }

                                    OutlinedButton(
                                        onClick = { confirmClearCodes = true },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.critical)
                                    ) { Text("Clear DTCs", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }

                // 3. OVERALL VEHICLE HEALTH
                item {
                    val statusColor = when (assessment.overallStatus) {
                        OverallHealthStatus.CRITICAL -> palette.critical
                        OverallHealthStatus.WARNING -> palette.warning
                        OverallHealthStatus.ATTENTION_REQUIRED -> palette.warning
                        OverallHealthStatus.HEALTHY -> palette.positive
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("OVERALL VEHICLE HEALTH", color = palette.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(assessment.overallStatus.name.replace("_", " "), color = statusColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text("(Confidence: ${assessment.overallConfidence.name})", color = palette.muted, fontSize = 12.sp)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Critical: ${assessment.criticalCount}", color = palette.critical, fontSize = 12.sp)
                                Text("Warnings: ${assessment.warningCount}", color = palette.warning, fontSize = 12.sp)
                                Text("Attention: ${assessment.attentionCount}", color = palette.warning, fontSize = 12.sp)
                                Text("Normal: ${assessment.normalCount}", color = palette.positive, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // 4. WARM IDLE & ABNORMALITY HISTORY
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("WARM IDLE BASELINE & ABNORMALITIES", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(assessment.warmIdleReferenceText, color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            HorizontalDivider(color = palette.edge, modifier = Modifier.padding(vertical = 4.dp))
                            Text("Historical Abnormality Events:", color = palette.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(assessment.abnormalityHistoryText, color = palette.text, fontSize = 12.sp)
                        }
                    }
                }

                // ANOMALY DETECTION ENGINE & OPERATING REGIMES
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("OFFLINE ANOMALY DETECTION ENGINE", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text("Zero-AI-API Multi-Layered Sensor & Regime Rules", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            HorizontalDivider(color = palette.edge, modifier = Modifier.padding(vertical = 4.dp))
                            Text("• State-Gated Bounds Rule: Active", color = palette.positive, fontSize = 12.sp)
                            Text("• Cross-Signal Consistency Rule: Active (STFT + LTFT)", color = palette.positive, fontSize = 12.sp)
                            Text("• EWMA Sensor Drift Rule: Active (Voltage & ECT)", color = palette.positive, fontSize = 12.sp)
                            Text("• Automated Freeze-Frame Capture: Enabled", color = palette.accent, fontSize = 12.sp)
                        }
                    }
                }

                // 5. AUTOMATED OEM REFERENCE STANDARDS COMPARISON TABLE
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("AUTOMATED OEM REFERENCE SPECIFICATIONS", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text("Auto-generated reference bounds based on ${profile?.make ?: "Vehicle"} ${profile?.model ?: ""} (${profile?.engineSize ?: "Standard Displacement"}):", color = palette.muted, fontSize = 12.sp)
                            HorizontalDivider(color = palette.edge, modifier = Modifier.padding(vertical = 4.dp))
                            oemSpecs.values.forEach { spec ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(spec.parameterName, color = palette.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    val rangeText = if (spec.minValue != null && spec.maxValue != null) {
                                        "${spec.minValue?.toInt()}–${spec.maxValue?.toInt()} ${spec.unit}"
                                    } else if (spec.minValue != null) {
                                        ">= ${spec.minValue} ${spec.unit}"
                                    } else if (spec.maxValue != null) {
                                        "<= ${spec.maxValue} ${spec.unit}"
                                    } else "Reference Range"
                                    Text(rangeText, color = palette.accent, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // 6. WARNINGS & ALARMS
                item {
                    Text("WARNINGS & ALARMS", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                if (assessment.findings.isEmpty()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(12.dp)) {
                            Text("[OK] No active alarms, warnings, or attention items.", modifier = Modifier.padding(14.dp), color = palette.positive, fontSize = 13.sp)
                        }
                    }
                } else {
                    items(assessment.findings, key = { it.id }) { finding ->
                        val cardColor = if (finding.isAcknowledged) {
                            palette.muted
                        } else {
                            when (finding.severity) {
                                HealthSeverity.CRITICAL -> palette.critical
                                HealthSeverity.WARNING -> palette.warning
                                HealthSeverity.ATTENTION -> palette.warning
                                else -> palette.muted
                            }
                        }
                        Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "[${finding.severity.name}] ${finding.title}",
                                        color = cardColor,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (finding.isAcknowledged) {
                                        Text(
                                            "Acknowledged",
                                            color = palette.accent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(start = 8.dp)
                                        )
                                    }
                                }
                                Text("System: ${finding.systemAffected} | Measured: ${finding.measuredValueText}", color = palette.text, fontSize = 13.sp)
                                Text("OEM Spec: ${finding.oemReferenceText}", color = palette.muted, fontSize = 12.sp)
                                Text("Explanation: ${finding.explanation}", color = palette.muted, fontSize = 12.sp)
                                Text("Action: ${finding.recommendedAction}", color = palette.accent, fontSize = 12.sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (!finding.isAcknowledged) {
                                        OutlinedButton(
                                            onClick = { viewModel.acknowledgeFinding(vehicleId, finding.id) },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text("Acknowledge", fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                    Button(
                                        onClick = { viewModel.resolveFinding(vehicleId, finding.id) },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.positive),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("Resolve", fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }

                // 7. NORMAL OBSERVATIONS
                item {
                    Text("NORMAL OBSERVATIONS", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (assessment.normalObservations.isEmpty()) {
                                Text("No verified normal baselines recorded in this session.", color = palette.muted, fontSize = 12.sp)
                            } else {
                                assessment.normalObservations.forEach { obs ->
                                    Text("[OK] $obs", color = palette.positive, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                // 8. DETAILED HEALTH ANALYSIS (Expandable Cards)
                item {
                    Text("DETAILED HEALTH ANALYSIS", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                items(assessment.detailedSystems) { detail ->
                    var expanded by remember { mutableStateOf(false) }
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                        colors = CardDefaults.cardColors(containerColor = palette.panel),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(detail.systemName, color = palette.text, fontWeight = FontWeight.Bold)
                                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = palette.accent)
                            }
                            AnimatedVisibility(visible = expanded) {
                                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Status: ${detail.severity.name}", color = palette.positive, fontSize = 12.sp)
                                    Text(detail.explanation, color = palette.muted, fontSize = 12.sp)
                                    detail.measurements.forEach { m -> Text("* $m", color = palette.text, fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }

                // 9. RECOMMENDED ACTIONS
                item {
                    Text("RECOMMENDED ACTIONS", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            assessment.topNextSteps.forEachIndexed { index, step ->
                                Text("${index + 1}. $step", color = palette.text, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClearCodes) {
        AlertDialog(
            onDismissRequest = { confirmClearCodes = false },
            title = { Text("Clear Fault Codes (Mode 04)") },
            text = { Text("Only clear DTCs while parked with ignition ON and engine OFF. This resets emission monitor readiness.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearCodes = false
                    context.startForegroundService(Intent(context, ObdForegroundService::class.java).setAction(ObdForegroundService.ACTION_CLEAR_CODES))
                }) { Text("Clear Codes", color = palette.critical) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearCodes = false }) { Text("Cancel") }
            }
        )
    }

    previewPhoto?.let { (title, bitmap, source) ->
        Dialog(onDismissRequest = { previewPhoto = null }) {
            Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, color = palette.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    source?.let {
                        Text("Source: $it", color = palette.muted, fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { previewPhoto = null }) {
                            Text("Close", color = palette.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VehiclePhotoSlot(
    contentDesc: String,
    bitmap: Bitmap?,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(110.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.background)
            .clickable(enabled = bitmap != null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = contentDesc,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (isLoading) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), color = palette.accent, strokeWidth = 2.dp)
        } else {
            Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = palette.muted, modifier = Modifier.size(26.dp))
        }
    }
}
