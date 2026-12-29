package com.autodiagi.vehiclemonitor.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.autodiagi.vehiclemonitor.ui.*

import android.Manifest
import android.os.Build
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import com.autodiagi.vehiclemonitor.service.forVehicle

@Composable
fun DiagnosticsScreen() {
    val context = LocalContext.current
    val profile by remember(context) {
        com.autodiagi.vehiclemonitor.data.AppDatabase.getDatabase(context).vehicleDao().getVehicleProfile()
    }.collectAsStateWithLifecycle(null)
    val rawState by ObdForegroundService.state.collectAsStateWithLifecycle()
    val state = rawState.forVehicle(profile?.id)
    var ipAddress by remember { mutableStateOf(ObdForegroundService.DEFAULT_ADDRESS) }
    var port by remember { mutableStateOf(ObdForegroundService.DEFAULT_PORT.toString()) }
    var bluetoothAddress by remember { mutableStateOf("") }
    var showClearConfirmation by remember { mutableStateOf(false) }
    var inputError by remember { mutableStateOf<String?>(null) }
    val connected = state.connectionState == ConnectionState.ECU_CONNECTED
    val connecting = state.connectionState in setOf(
        ConnectionState.CONNECTING,
        ConnectionState.CONNECTED_ADAPTER,
        ConnectionState.INITIALIZING_ELM,
        ConnectionState.DETECTING_PROTOCOL
    )
    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        inputError = if (granted) "Bluetooth permission granted; tap Connect paired Bluetooth adapter again"
        else "Bluetooth connect permission is required for a paired adapter"
    }
    val connectBluetooth: () -> Unit = {
        val permissionMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        if (permissionMissing) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else if (!bluetoothAddress.matches(Regex("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}"))) {
            inputError = "Enter a paired adapter MAC address (for example 00:11:22:33:44:55)"
        } else {
            val intent = Intent(context, ObdForegroundService::class.java)
                .setAction(ObdForegroundService.ACTION_CONNECT)
                .putExtra(ObdForegroundService.EXTRA_ADDRESS, bluetoothAddress.trim())
                .putExtra(ObdForegroundService.EXTRA_TRANSPORT, "bluetooth")
            context.startForegroundService(intent)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Night).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Diagnostics & Connection", color = palette.text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(profile?.let { "${it.make} ${it.model}" } ?: "No Garage vehicle selected", color = Electric)
            Text(
                "Adapter connection is not live until the adapter handshake, ECU support response, and fresh PID data are verified.",
                color = MutedText,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Paired Bluetooth SPP adapter", color = palette.text, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = bluetoothAddress,
                        onValueChange = { bluetoothAddress = it; inputError = null },
                        label = { Text("Paired adapter MAC address") },
                        enabled = !connecting,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        enabled = !connected && !connecting,
                        onClick = connectBluetooth,
                        colors = ButtonDefaults.buttonColors(containerColor = Electric, contentColor = Night)
                    ) { Text("Connect paired Bluetooth adapter") }
                    Text("Pair the adapter in Android settings first. Live status still requires ECU verification.", color = MutedText, fontSize = 12.sp)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Wi-Fi TCP adapter", color = palette.text, fontWeight = FontWeight.Bold)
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
                    inputError?.let { Text(it, color = palette.warning) }
                    Text("Default: ${ObdForegroundService.DEFAULT_ADDRESS}:${ObdForegroundService.DEFAULT_PORT} • TCP only", color = MutedText, fontSize = 12.sp)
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
                            colors = ButtonDefaults.buttonColors(containerColor = Electric, contentColor = Night)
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
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = when (state.connectionState) {
                            ConnectionState.ECU_CONNECTED -> "ECU data verified"
                            ConnectionState.CONNECTED_ADAPTER -> "Adapter connected; ECU not yet verified"
                            ConnectionState.CONNECTION_FAILED -> "Connection failed"
                            else -> state.connectionState.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
                        },
                        color = if (connected) Electric else palette.warning,
                        fontWeight = FontWeight.Bold
                    )
                    Text(state.message, color = MutedText)
                    Text("Supported Mode 01 PIDs: ${state.supportedPidCount}", color = MutedText)
                    Text("ECU VIN: ${state.detectedVin ?: "Unavailable"}", color = MutedText)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = connected && !state.scanInProgress && !state.clearInProgress,
                        onClick = {
                            context.startService(
                                Intent(context, ObdForegroundService::class.java)
                                    .setAction(ObdForegroundService.ACTION_QUICK_SCAN)
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Quick Scan", fontSize = 12.sp, maxLines = 1) }
                    Button(
                        enabled = connected && !state.scanInProgress && !state.clearInProgress,
                        onClick = {
                            context.startService(
                                Intent(context, ObdForegroundService::class.java)
                                    .setAction(ObdForegroundService.ACTION_DEEP_SCAN)
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Deep Scan", fontSize = 12.sp, maxLines = 1) }
                }
                OutlinedButton(
                    enabled = connected && !state.scanInProgress && !state.clearInProgress,
                    onClick = { showClearConfirmation = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Clear DTCs / Reset ECU", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }
        }
        if (state.scanInProgress) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${state.scanLabel ?: "Scan"} • ${state.scanProgress}%",
                        color = palette.text,
                        fontWeight = FontWeight.SemiBold
                    )
                    LinearProgressIndicator(
                        progress = { state.scanProgress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = {
                        context.startService(
                            Intent(context, ObdForegroundService::class.java)
                                .setAction(ObdForegroundService.ACTION_CANCEL_SCAN)
                        )
                    }) { Text("Cancel scan") }
                }
            }
        }
        if (state.diagnosticCodes.isNotEmpty()) {
            item {
                Text("ECU-reported codes", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            items(state.diagnosticCodes, key = { "${it.mode}-${it.ecu}-${it.code}" }) { dtc ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(dtc.code, color = palette.text, fontWeight = FontWeight.Bold)
                        Text(
                            "${dtcCategory(dtc.code)} • ${dtc.mode.label} • ${dtc.ecu ?: "ECU not identified"}\n" +
                                com.autodiagi.vehiclemonitor.obd.codeMeaning(dtc.code),
                            color = MutedText
                        )
                    }
                }
            }
            item {
                Text(
                    "No verified code-description database is bundled; unknown definitions and repair causes are not inferred.",
                    color = MutedText,
                    fontSize = 12.sp
                )
            }
        } else if (state.lastDiagnosticAtUtc != null) {
            item {
                Text(
                    if (state.lastDiagnosticHadFailure) {
                        "The last scan was incomplete or unsuccessful. Empty results from failed services are not treated as no faults."
                    } else {
                        "The last completed scan reported no DTCs in the scanned modes."
                    },
                    color = if (state.lastDiagnosticHadFailure) palette.warning else MutedText
                )
            }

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

private fun dtcCategory(code: String): String = when (code.firstOrNull()) {
    'P' -> "Powertrain"
    'C' -> "Chassis"
    'B' -> "Body"
    'U' -> "Network"
    else -> "Unknown category"
}
