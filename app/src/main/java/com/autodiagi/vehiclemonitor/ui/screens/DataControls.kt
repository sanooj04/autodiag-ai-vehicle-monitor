package com.autodiagi.vehiclemonitor.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.autodiagi.vehiclemonitor.BuildConfig
import com.autodiagi.vehiclemonitor.data.*
import com.autodiagi.vehiclemonitor.service.scheduleMaintenance
import com.autodiagi.vehiclemonitor.ui.*
import kotlinx.coroutines.*

@Composable internal fun DataControls(db: AppDatabase, offline: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("settings",0) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("maintenance",false)) }
    fun setReminders(on: Boolean) {
        prefs.edit().putBoolean("maintenance",on).apply()
        enabled = on
        scheduleMaintenance(context,on)
    }
    val permission = rememberLauncherForActivityResult(RequestPermission()) {
        setReminders(it)
        if (!it) message = "Notifications disabled. Reminders remain available in Garage."
    }
    fun handle(uri: Uri?, restore: Boolean) {
        if (uri == null) return
        if (!offline || password.length < 12) { message = "Disconnect and re-enter your password."; return }
        val key = password
        password = ""
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (restore) requireNotNull(context.contentResolver.openInputStream(uri)).use { LocalArchive.restore(db,key,it) }
                    else requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { LocalArchive.backup(db,key,it) }
                }
                message = if (restore) "Database restored" else "Encrypted backup saved"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                message = when {
                    e.message?.startsWith("Restore requires") == true -> "Existing records retained. Restore requires an empty database."
                    e.message?.startsWith("Archive too large") == true -> "Backup exceeds limit. Export recordings separately."
                    restore -> "Restore failed. Check password, archive and storage."
                    else -> "Backup failed. Check destination and available space."
                }
            } finally { busy = false }
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { handle(it,false) }
    val open = rememberLauncherForActivityResult(OpenDocument()) { handle(it,true) }
    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { expanded = !expanded; password = "" }, enabled = !busy) {
                Text(if (expanded) "Close data & support" else "Data, reminders & support")
            }
            if (expanded) {
                Row {
                    Checkbox(enabled, { on ->
                        if (on && Build.VERSION.SDK_INT >= 33) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else setReminders(on)
                    })
                    Text("Daily service reminders · selected vehicle", Modifier.padding(top=10.dp))
                }
                Text("Encrypted database backup",style = MaterialTheme.typography.titleMedium)
                Text("Includes VIN, vehicle records and diagnostic data. Excludes app settings and purchases. Restore into an empty installation only. Keep the password safe. Limit 16 MiB compressed.")
                if (!offline) Text("Disconnect OBD before backup or restore.",color = palette.warning)
                OutlinedTextField(password,{ password = it }, label = { Text("Password · 12+ characters") },
                    visualTransformation = PasswordVisualTransformation(),singleLine = true, enabled = !busy)
                Row {
                    TextButton(enabled = offline && !busy && password.length >= 12,onClick = { save.launch("AutoDiag.ad6") }) { Text("Back up") }
                    TextButton(enabled = offline && !busy && password.length >= 12,onClick = { open.launch(arrayOf("*/*")) }) { Text("Restore") }
                }
                if (busy) LinearProgressIndicator()
                Text(message, color = Electric)
                Text("Delete individual sessions in Recorder. To erase all local records use Android app storage settings. Exported files remain at their chosen destination.")
                TextButton(onClick = { context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:"+context.packageName))) }) { Text("Manage app storage & permissions") }
                Text("Technical support · review before sharing. No VIN, addresses or readings included.")
                val summary = "AutoDiag "+BuildConfig.VERSION_NAME+" · Android API "+Build.VERSION.SDK_INT+
                    " · "+(if (offline) "Offline" else "OBD connection active")
                Text(summary)
                OutlinedButton(onClick = { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(Intent.EXTRA_TEXT,summary),"Share support details")) }) { Text("Share support details") }
            }
        }
    }
}
