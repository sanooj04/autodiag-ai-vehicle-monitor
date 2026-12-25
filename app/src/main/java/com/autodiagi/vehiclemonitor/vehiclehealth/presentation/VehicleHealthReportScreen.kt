package com.autodiagi.vehiclemonitor.vehiclehealth.presentation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.*
import com.autodiagi.vehiclemonitor.vehiclehealth.export.HealthReportPdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Night = Color(0xFF0B121D)
private val Panel = Color(0xFF161F2D)
private val MutedText = Color(0xFF94A3B8)
private val Electric = Color(0xFF04BCE5)
private val CriticalRed = Color(0xFFE53935)
private val WarningOrange = Color(0xFFFB8C00)
private val AttentionYellow = Color(0xFFFDD835)
private val NormalGreen = Color(0xFF43A047)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehicleHealthReportScreen(
    navController: NavController,
    vehicleId: String?
) {
    val context = LocalContext.current
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val viewModel = remember(context) { HealthReportViewModel(database) }
    val uiState by viewModel.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    var exportStatus by remember { mutableStateOf<String?>(null) }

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
                            val profile = database.vehicleDao().getSelectedProfileOnce()
                            HealthReportPdfExporter.exportPdf(currentAssessment, profile, out)
                        }
                    }
                    exportStatus = "PDF Report Saved"
                } catch (e: Exception) {
                    exportStatus = "Export failed: ${e.message}"
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vehicle Health Assessment", color = Color.White, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = { pdfLauncher.launch("AutoDiag-Health-Report.pdf") }) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Export PDF", tint = Electric)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Night)
            )
        },
        containerColor = Night
    ) { padding ->
        val assessment = uiState.assessment
        if (uiState.isLoading || assessment == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Electric)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                exportStatus?.let { msg ->
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                            Text(msg, modifier = Modifier.padding(12.dp), color = Electric, fontSize = 13.sp)
                        }
                    }
                }

                // 1. REPORT HEADER
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("AutoDiag — Health Assessment", color = Electric, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("Report ID: ${assessment.reportId.take(8)}", color = MutedText, fontSize = 12.sp)
                        }
                    }
                }

                // 2. OVERALL VEHICLE HEALTH
                item {
                    val statusColor = when (assessment.overallStatus) {
                        OverallHealthStatus.CRITICAL -> CriticalRed
                        OverallHealthStatus.WARNING -> WarningOrange
                        OverallHealthStatus.ATTENTION_REQUIRED -> AttentionYellow
                        OverallHealthStatus.HEALTHY -> NormalGreen
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("OVERALL VEHICLE HEALTH", color = MutedText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(assessment.overallStatus.name.replace("_", " "), color = statusColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text("(Confidence: ${assessment.overallConfidence.name})", color = MutedText, fontSize = 12.sp)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Critical: ${assessment.criticalCount}", color = CriticalRed, fontSize = 12.sp)
                                Text("Warnings: ${assessment.warningCount}", color = WarningOrange, fontSize = 12.sp)
                                Text("Attention: ${assessment.attentionCount}", color = AttentionYellow, fontSize = 12.sp)
                                Text("Normal: ${assessment.normalCount}", color = NormalGreen, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // 3. WARNINGS & ALARMS
                item {
                    Text("WARNINGS & ALARMS", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                if (assessment.findings.isEmpty()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                            Text("No immediate alarms detected in the recorded evidence.", modifier = Modifier.padding(14.dp), color = NormalGreen, fontSize = 13.sp)
                        }
                    }
                } else {
                    items(assessment.findings) { finding ->
                        val cardColor = when (finding.severity) {
                            HealthSeverity.CRITICAL -> CriticalRed
                            HealthSeverity.WARNING -> WarningOrange
                            HealthSeverity.ATTENTION -> AttentionYellow
                            else -> MutedText
                        }
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("[${finding.severity.name}] ${finding.title}", color = cardColor, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("System: ${finding.systemAffected} | Measured: ${finding.measuredValueText}", color = Color.White, fontSize = 13.sp)
                                Text("OEM Spec: ${finding.oemReferenceText}", color = MutedText, fontSize = 12.sp)
                                Text("Explanation: ${finding.explanation}", color = MutedText, fontSize = 12.sp)
                                Text("Action: ${finding.recommendedAction}", color = Electric, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // 4. NORMAL OBSERVATIONS
                item {
                    Text("NORMAL OBSERVATIONS", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (assessment.normalObservations.isEmpty()) {
                                Text("No verified normal baselines recorded in this session.", color = MutedText, fontSize = 12.sp)
                            } else {
                                assessment.normalObservations.forEach { obs ->
                                    Text("✓ $obs", color = NormalGreen, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                // 5. DETAILED HEALTH ANALYSIS (Expandable Cards)
                item {
                    Text("DETAILED HEALTH ANALYSIS", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                items(assessment.detailedSystems) { detail ->
                    var expanded by remember { mutableStateOf(false) }
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                        colors = CardDefaults.cardColors(containerColor = Panel),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(detail.systemName, color = Color.White, fontWeight = FontWeight.Bold)
                                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = Electric)
                            }
                            AnimatedVisibility(visible = expanded) {
                                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Status: ${detail.severity.name}", color = NormalGreen, fontSize = 12.sp)
                                    Text(detail.explanation, color = MutedText, fontSize = 12.sp)
                                    detail.measurements.forEach { m -> Text("• $m", color = Color.White, fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }

                // 6. RECOMMENDED ACTIONS
                item {
                    Text("RECOMMENDED ACTIONS", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            assessment.topNextSteps.forEachIndexed { index, step ->
                                Text("${index + 1}. $step", color = Color.White, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
