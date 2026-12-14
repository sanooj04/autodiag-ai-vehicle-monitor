package com.autodiagi.vehiclemonitor.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService

@Composable
fun DiagnosticsScreen() {
    val context = LocalContext.current
    val state by ObdForegroundService.state.collectAsState()
    var ipAddress by remember { mutableStateOf(ObdForegroundService.DEFAULT_ADDRESS) }
    var port by remember { mutableStateOf(ObdForegroundService.DEFAULT_PORT.toString()) }
    var showClearConfirmation by remember { mutableStateOf(false) }
    var inputError by remember { mutableStateOf<String?>(null) }
    val connected = state.connectionState == ConnectionState.ECU_CONNECTED
    val connecting = state.connectionState in setOf(
        ConnectionState.CONNECTING,
        ConnectionState.CONNECTED_ADAPTER,
        ConnectionState.INITIALIZING_ELM,
        ConnectionState.DETECTING_PROTOCOL
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0C1822)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Diagnostics & Connection", color = Color(0xFFF1F6FA), fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(
                "TCP adapter connection is not verified until an adapter handshake, ECU support response, and fresh PID data are received.",
                color = Color(0xFF90A6B6),
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Wi-Fi TCP adapter", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = ipAddress,
                        onValueChange = { ipAddress = it; inputError = null },
                        label = { Text("Adapter IP address") },
                        enabled = !connecting,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit); inputError = null },
                        label = { Text("TCP port") },
                        enabled = !connecting,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    inputError?.let { Text(it, color = Color(0xFFE6B459)) }
                    Text("Default: ${ObdForegroundService.DEFAULT_ADDRESS}:${ObdForegroundService.DEFAULT_PORT} • TCP only", color = Color(0xFF90A6B6), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !connected && !connecting,
                            onClick = {
                                val parsedPort = port.toIntOrNull()
                                if (ipAddress.isBlank() || parsedPort == null || parsedPort !in 1..65535) {
                                    inputError = "Enter a valid address and TCP port from 1 to 65535"
                                } else {
                                    val intent = Intent(context, ObdForegroundService::class.java)
                                        .setAction(ObdForegroundService.ACTION_CONNECT)
                                        .putExtra(ObdForegroundService.EXTRA_ADDRESS, ipAddress.trim())
                                        .putExtra(ObdForegroundService.EXTRA_PORT, parsedPort)
                                    context.startForegroundService(intent)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF42E3B3), contentColor = Color(0xFF0C1822))
                        ) {
                            Text(if (connecting) "Connecting…" else "Connect")
                        }
                        OutlinedButton(
                            enabled = connected || connecting,
                            onClick = {
                                context.startService(
                                    Intent(context, ObdForegroundService::class.java)
                                        .setAction(ObdForegroundService.ACTION_DISCONNECT)
                                )
                            }
                        ) { Text("Disconnect") }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = when (state.connectionState) {
                            ConnectionState.ECU_CONNECTED -> "ECU data verified"
                            ConnectionState.CONNECTED_ADAPTER -> "Adapter connected; ECU not yet verified"
                            ConnectionState.CONNECTION_FAILED -> "Connection failed"
                            else -> state.connectionState.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
                        },
                        color = if (connected) Color(0xFF42E3B3) else Color(0xFFE6B459),
                        fontWeight = FontWeight.Bold
                    )
                    Text(state.message, color = Color(0xFF90A6B6))
                    Text("Supported Mode 01 PIDs: ${state.supportedPidCount}", color = Color(0xFF90A6B6))
                    Text("ECU VIN: ${state.detectedVin ?: "Unavailable"}", color = Color(0xFF90A6B6))
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = connected,
                    onClick = {
                        context.startService(
                            Intent(context, ObdForegroundService::class.java)
                                .setAction(ObdForegroundService.ACTION_SCAN_DIAGNOSTICS)
                        )
                    }
                ) { Text("Scan DTCs") }
                OutlinedButton(
                    enabled = connected && state.diagnosticCodes.isNotEmpty(),
                    onClick = { showClearConfirmation = true }
                ) { Text("Clear codes…") }
            }
        }
        if (state.diagnosticCodes.isNotEmpty()) {
            item {
                Text("ECU-reported codes", color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            items(state.diagnosticCodes, key = { "${it.mode}-${it.ecu}-${it.code}" }) { dtc ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF142530))) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(dtc.code, color = Color(0xFFF1F6FA), fontWeight = FontWeight.Bold)
                        Text("${dtc.mode.label} • ${dtc.ecu ?: "ECU not identified"}", color = Color(0xFF90A6B6))
                    }
                }
            }
        } else if (state.lastDiagnosticAtUtc != null) {
            item { Text("The last completed scan reported no DTCs in the scanned modes.", color = Color(0xFF90A6B6)) }
        }
    }

    if (showClearConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearConfirmation = false },
            title = { Text("Clear emissions DTCs?") },
            text = {
                Text(
                    "Only continue while parked with ignition ON and engine OFF, after following the vehicle manufacturer's guidance. Mode 04 can erase diagnostic evidence and reset readiness monitors. Permanent codes cannot be directly cleared. The app will preserve a scan first, send one request, then rescan."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirmation = false
                    context.startService(
                        Intent(context, ObdForegroundService::class.java)
                            .setAction(ObdForegroundService.ACTION_CLEAR_CODES)
                    )
                }) { Text("I am parked; clear once") }
            },
            dismissButton = { TextButton(onClick = { showClearConfirmation = false }) { Text("Cancel") } }
        )
    }
}
