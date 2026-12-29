package com.autodiagi.vehiclemonitor.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.autodiagi.vehiclemonitor.ui.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.room.withTransaction
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.data.MaintenanceScheduleEntity
import com.autodiagi.vehiclemonitor.data.VehicleServiceEventEntity
import com.autodiagi.vehiclemonitor.data.VehicleProfileEntity
import com.autodiagi.vehiclemonitor.analysis.MaintenanceDueCalculator
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.ObdForegroundService
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.Instant
import android.os.SystemClock
import java.text.DateFormat
import java.util.Date
import java.util.UUID

@Composable
fun VehicleSettingsScreen() {
    val context = LocalContext.current
    val store = (context.applicationContext as com.autodiagi.vehiclemonitor.AutoDiagApp).store
    val access by store.state.collectAsStateWithLifecycle()
    val database = remember(context) { AppDatabase.getDatabase(context) }
    val profiles by remember(database) { database.vehicleDao().getAllVehicleProfiles() }.collectAsStateWithLifecycle(emptyList())
    val selected by remember(database) { database.vehicleDao().getVehicleProfile() }.collectAsStateWithLifecycle(null)
    val schedulesFlow = remember(selected?.id) {
        selected?.id?.let { database.maintenanceDao().getSchedules(it) } ?: flowOf(emptyList<MaintenanceScheduleEntity>())
    }
    val schedules by schedulesFlow.collectAsStateWithLifecycle(emptyList())
    val serviceHistoryFlow = remember(selected?.id) {
        selected?.id?.let { database.maintenanceDao().getVehicleServiceHistory(it) } ?: flowOf(emptyList<VehicleServiceEventEntity>())
    }
    val serviceHistory by serviceHistoryFlow.collectAsStateWithLifecycle(emptyList())
    val obdState by ObdForegroundService.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<VehicleProfileEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<VehicleProfileEntity?>(null) }
    var editingSchedule by remember { mutableStateOf<MaintenanceScheduleEntity?>(null) }
    var showScheduleEditor by remember { mutableStateOf(false) }
    var deleteScheduleCandidate by remember { mutableStateOf<MaintenanceScheduleEntity?>(null) }
    var operationError by remember { mutableStateOf<String?>(null) }
    val offline = setOf(ConnectionState.DISCONNECTED, ConnectionState.CONNECTION_FAILED)
    val switchingEndsConnection = obdState.connectionState !in offline
    suspend fun endPreviousConnection() {
        if (ObdForegroundService.state.value.connectionState in offline) return
        context.startService(android.content.Intent(context, ObdForegroundService::class.java)
            .setAction(ObdForegroundService.ACTION_DISCONNECT))
        check(kotlinx.coroutines.withTimeoutOrNull(15000L) {
            ObdForegroundService.state.first { it.connectionState == ConnectionState.DISCONNECTED }
        } != null) { "Could not finish the previous connection. Try again." }
    }
    val liveOdometer = obdState.readings.values.firstOrNull {
        it.reading.pid == "01A6" &&
            SystemClock.elapsedRealtime() - it.elapsedRealtimeMillis in 0..10_000L &&
            obdState.vehicleId == selected?.id && obdState.connectionState == ConnectionState.ECU_CONNECTED
    }?.reading?.value?.toDouble()
    val currentOdometerKm = liveOdometer ?: selected?.odometerKm?.takeIf { it > 0f }?.toDouble()

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Night).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Garage", color = palette.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(
                if (switchingEndsConnection) "Changing the active vehicle ends this connection and saves the current recording. Reconnect to the selected car."
                else "Saving or selecting a vehicle makes it active throughout AutoDiag. Sensor availability depends on the vehicle and adapter.",
                color = MutedText,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        item { AppearanceSelector() }
        item { DataControls(database, !switchingEndsConnection) }
        operationError?.let { message ->
            item { Text(message, color = palette.warning) }
        }
        item {
            Button(
                onClick = {
                    editing = null
                    showEditor = true
                    operationError = null
                },
                colors = ButtonDefaults.buttonColors(containerColor = Electric, contentColor = Night)
            ) {
                Text("Add vehicle")
            }
        }
        if (profiles.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "No vehicles registered",
                    detail = "Add a vehicle profile to associate recorded sessions with a specific car."
                )
            }
        }
        items(profiles, key = { it.id }) { profile ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "${profile.make} ${profile.model}".trim().ifEmpty { "Vehicle profile" },
                        color = palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Text(
                        listOfNotNull(
                            profile.year.takeIf { it > 0 }?.toString(),
                            profile.engineSize.takeIf(String::isNotBlank),
                            profile.fuelType?.takeIf(String::isNotBlank)
                        ).joinToString(" • ").ifEmpty { "Details not provided" },
                        color = MutedText
                    )
                    Text(
                        "Manual odometer: ${profile.odometerKm.takeIf { it > 0f }?.let { "$it km" } ?: "Unknown"}",
                        color = MutedText
                    )
                    Text(
                        "VIN: ${profile.vin ?: "Unavailable"} • Tank capacity: ${profile.fuelTankCapacityLiters?.let { "$it L (entered)" } ?: "Not configured"}",
                        color = MutedText,
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selected?.id == profile.id) {
                            Text("Selected", color = Electric, modifier = Modifier.padding(vertical = 10.dp))
                        } else {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    try {
                                        endPreviousConnection()
                                        database.vehicleDao().selectVehicle(profile.id)
                                        operationError = null
                                    } catch (error: IllegalStateException) {
                                        operationError = error.message
                                    }
                                }
                            }) { Text("Select") }
                        }
                        OutlinedButton(onClick = {
                            editing = profile
                            showEditor = true
                            operationError = null
                        }) { Text("Edit") }
                        TextButton(onClick = { deleteCandidate = profile }) { Text("Remove") }
                    }
                }
            }
        }
        selected?.let { car ->
            item(key = "fuel-${car.id}") { FuelLedger(database,car.id,
                access.allows(com.autodiagi.vehiclemonitor.billing.Feature.TANK_TREND)) }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text("AutoDiag Pro · one-time purchase", fontWeight = FontWeight.Bold)
                    Text("Compare up to six full tanks. Your data, diagnostics and exports remain free.", color = MutedText)
                    if (access.message.isNotBlank()) Text(access.message, color = MutedText)
                    if (!access.ownsPro && !access.pending && access.price != null && context is android.app.Activity) {
                        Button(onClick = { store.purchase(context) }) { Text("Unlock · ${access.price}") }
                    }
                    TextButton(onClick = { store.refresh() }) { Text("Restore purchases") }
                }
            }
        }
                item {
                    Divider(color = Edge)
                    Text("Service & maintenance", color = palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Reminders are calculated only from service history and intervals you enter. No default lifespan or remaining-use estimate is assumed.",
                        color = MutedText,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                item {
                    Button(
                        enabled = selected != null,
                        onClick = {
                            editingSchedule = null
                            showScheduleEditor = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Electric, contentColor = Night)
                    ) { Text("Add service reminder") }
                }
                if (selected == null) {
                    item { Text("Select a vehicle before adding service records.", color = palette.warning) }
                }
                if (selected != null && schedules.isEmpty()) {
                    item { Text("No service intervals configured.", color = MutedText) }
                }
                items(schedules, key = { "schedule-${it.id}" }) { schedule ->
                    val due = MaintenanceDueCalculator.evaluate(
                        lastServiceDateUtc = schedule.lastServiceDateUtc,
                        lastServiceOdometerKm = schedule.lastServiceOdometerKm,
                        lastServiceEngineHours = schedule.lastServiceEngineHours,
                        intervalDays = schedule.intervalDays,
                        intervalDistanceKm = schedule.intervalDistanceKm,
                        intervalEngineHours = schedule.intervalEngineHours,
                        nowUtc = System.currentTimeMillis(),
                        currentOdometerKm = currentOdometerKm,
                        currentEngineHours = null
                    )
                    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(schedule.component, color = palette.text, fontWeight = FontWeight.Bold)
                            Text("Status: ${due.status.name.replace('_', ' ')}${due.dueBy.takeIf { it.isNotEmpty() }?.let { " • due by ${it.joinToString()}" }.orEmpty()}", color = palette.warning)
                            Text(
                                listOfNotNull(
                                    schedule.intervalDays?.let { "every $it days" },
                                    schedule.intervalDistanceKm?.let { "every ${it.toInt()} km" },
                                    schedule.intervalEngineHours?.let { "every ${it.toInt()} engine hours" }
                                ).joinToString(" • ").ifEmpty { "No interval configured" },
                                color = MutedText,
                                fontSize = 12.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = {
                                    val vehicle = selected ?: return@TextButton
                                    val now = System.currentTimeMillis()
                                    val currentOdo = currentOdometerKm
                                    val updated = schedule.copy(
                                        lastServiceDateUtc = now,
                                        lastServiceOdometerKm = currentOdo,
                                        lastServiceEngineHours = null
                                    )
                                    scope.launch {
                                        try {
                                            database.withTransaction {
                                                database.maintenanceDao().saveSchedule(updated)
                                                database.maintenanceDao().insertVehicleServiceEvent(
                                                    VehicleServiceEventEntity(
                                                        vehicleId = vehicle.id,
                                                        dateUtc = now,
                                                        odometerKm = currentOdo,
                                                        engineHours = null,
                                                        component = schedule.component,
                                                        description = "Service marked as completed in AutoDiag",
                                                        cost = schedule.cost,
                                                        currencyCode = schedule.currencyCode,
                                                        partBrand = schedule.partBrand,
                                                        notes = schedule.notes
                                                    )
                                                )
                                            }
                                            operationError = null
                                        } catch (exception: Exception) {
                                            operationError = exception.message ?: "Service event could not be saved"
                                        }
                                    }
                                }) { Text("Mark serviced now") }
                                TextButton(onClick = {
                                    editingSchedule = schedule
                                    showScheduleEditor = true
                                }) { Text("Edit") }
                                TextButton(onClick = { deleteScheduleCandidate = schedule }) { Text("Remove") }
                            }
                        }
                    }
                }
                if (serviceHistory.isNotEmpty()) {
                    item { Text("Service history", color = palette.text, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
                    items(serviceHistory.take(10), key = { "event-${it.id}" }) { event ->
                        Text(
                            "${DateFormat.getDateInstance().format(Date(event.dateUtc))} • ${event.component} • ${event.description}",
                            color = MutedText,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        )
                    }
        }
    }

    if (showEditor) {
        VehicleEditorDialog(
            profile = editing,
            detectedVin = obdState.detectedVin?.takeIf { editing == null && profiles.none { p -> p.vin.equals(it, true) } },
            connected = switchingEndsConnection,
            onDismiss = { showEditor = false },
            onSave = { updated, tireSpec ->
                scope.launch {
                    try {
                        val owner = updated.vin?.let { database.vehicleDao().findByVin(it) }
                        require(owner == null || owner.id == updated.id) { "This VIN already belongs to another Garage vehicle." }
                        endPreviousConnection()
                        database.vehicleDao().saveActiveProfile(updated)
                        context.getSharedPreferences("tpms", 0).edit().putString(updated.id, tireSpec).apply()
                        showEditor = false
                        operationError = null
                    } catch (exception: Exception) {
                        operationError = exception.message ?: "Vehicle could not be saved"
                    }
                }
            }
        )
    }

    deleteCandidate?.let { profile ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Remove vehicle?") },
            text = { Text("Recorded sessions and service history will be retained, but will no longer be grouped under this profile.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            if (profile.id == selected?.id) endPreviousConnection()
                            database.vehicleDao().deleteProfile(profile.id)
                            context.getSharedPreferences("tpms", 0).edit().remove(profile.id).apply()
                            deleteCandidate = null
                        } catch (exception: Exception) {
                            operationError = exception.message ?: "Vehicle could not be removed"
                        }
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Cancel") } }
        )
    }

    selected?.takeIf { showScheduleEditor }?.let { vehicle ->
        MaintenanceScheduleEditorDialog(
            schedule = editingSchedule,
            vehicleId = vehicle.id,
            onDismiss = { showScheduleEditor = false },
            onSave = { updated ->
                scope.launch {
                    try {
                        database.maintenanceDao().saveSchedule(updated)
                        showScheduleEditor = false
                        operationError = null
                    } catch (exception: Exception) {
                        operationError = exception.message ?: "Service reminder could not be saved"
                    }
                }
            }
        )
    }

    deleteScheduleCandidate?.let { schedule ->
        AlertDialog(
            onDismissRequest = { deleteScheduleCandidate = null },
            title = { Text("Remove service reminder?") },
            text = { Text("Saved service events will remain in history.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        database.maintenanceDao().deleteSchedule(schedule.id)
                        deleteScheduleCandidate = null
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleteScheduleCandidate = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun VehicleEditorDialog(
    profile: VehicleProfileEntity?,
    detectedVin: String?,
    connected: Boolean,
    onDismiss: () -> Unit,
    onSave: (VehicleProfileEntity, String) -> Unit
) {
    val settings = LocalContext.current.getSharedPreferences("tpms", 0)
    val vehicleKey = remember(profile?.id) { profile?.id ?: UUID.randomUUID().toString() }
    var make by remember(profile?.id) { mutableStateOf(profile?.make.orEmpty()) }
    var model by remember(profile?.id) { mutableStateOf(profile?.model.orEmpty()) }
    var year by remember(profile?.id) { mutableStateOf(profile?.year?.takeIf { it > 0 }?.toString().orEmpty()) }
    var engineSize by remember(profile?.id) { mutableStateOf(profile?.engineSize.orEmpty()) }
    var odometer by remember(profile?.id) { mutableStateOf(profile?.odometerKm?.takeIf { it > 0f }?.toString().orEmpty()) }
    var vin by remember(profile?.id, detectedVin) { mutableStateOf(profile?.vin ?: detectedVin.orEmpty()) }
    val sameVehicle = profile != null && make.trim().equals(profile.make, true) &&
        model.trim().equals(profile.model, true) && (year.toIntOrNull() ?: 0) == profile.year &&
        vin.trim().equals(profile.vin.orEmpty(), true)
    var spec by remember(vehicleKey, sameVehicle) {
        mutableStateOf(if (sameVehicle) settings.getString(vehicleKey, "").orEmpty() else "")
    }
    var advanced by remember(vehicleKey) { mutableStateOf(false) }
    var fuelType by remember(profile?.id) { mutableStateOf(profile?.fuelType.orEmpty()) }
    var capacity by remember(profile?.id) { mutableStateOf(profile?.fuelTankCapacityLiters?.toString().orEmpty()) }
    var transmission by remember(profile?.id) { mutableStateOf(profile?.transmission.orEmpty()) }
    var bodyStyle by remember(profile?.id) { mutableStateOf(profile?.bodyStyle ?: "SEDAN") }
    var error by remember(profile?.id) { mutableStateOf<String?>(null) }
    val bodyStyles = listOf("SEDAN" to "Sedan", "SUV" to "SUV / Crossover", "HATCHBACK" to "Hatchback", "TRUCK" to "Pickup Truck", "COUPE" to "Coupe / Sport", "VAN" to "Van / MPV")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (profile == null) "Register vehicle" else "Edit vehicle") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { OutlinedTextField(make, { make = it }, label = { Text("Make") }, singleLine = true) }
                item { OutlinedTextField(model, { model = it }, label = { Text("Model") }, singleLine = true) }
                item { OutlinedTextField(year, { year = it }, label = { Text("Year") }, singleLine = true) }
                item { OutlinedTextField(engineSize, { engineSize = it }, label = { Text("Engine / displacement") }, singleLine = true) }
                item { OutlinedTextField(odometer, { odometer = it }, label = { Text("Manual odometer (km)") }, singleLine = true) }
                item {
                    Text("Body Type", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        bodyStyles.forEach { (code, label) ->
                            FilterChip(
                                selected = bodyStyle == code,
                                onClick = { bodyStyle = code },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }
                }
                item { OutlinedTextField(vin, { vin = it.uppercase() }, label = { Text("VIN (optional)") }, singleLine = true) }
                item { OutlinedTextField(fuelType, { fuelType = it }, label = { Text("Fuel type (optional)") }, singleLine = true) }
                item { OutlinedTextField(capacity, { capacity = it }, label = { Text("Tank capacity (L, optional)") }, singleLine = true) }
                item {
                    TextButton(onClick = { advanced = !advanced }) {
                        Text("TPMS · " + (if (spec.isBlank()) "Vehicle-specific setup" else "Configured") +
                            if (advanced) " −" else " +")
                    }
                    if (advanced) OutlinedTextField(spec, { spec = it.uppercase() }, label = { Text("Advanced · TPMS (optional)") },
                        supportingText = { Text("Leave blank unless documented. CAN reply ID, Mode 22 DID and kPa per byte, space separated. Four bytes in FL FR RL RR order, FF unavailable. Reconnect after saving.") },
                        singleLine = true)
                }
                item { OutlinedTextField(transmission, { transmission = it }, label = { Text("Transmission (optional)") }, singleLine = true) }
                item { error?.let { Text(it, color = MaterialTheme.colorScheme.error) } }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsedYear = year.toIntOrNull() ?: 0
                val parsedOdometer = odometer.toFloatOrNull()
                val parsedCapacity = capacity.toFloatOrNull()
                val normalizedVin = vin.trim().ifEmpty { null }
                error = when {
                    spec.isNotBlank() && com.autodiagi.vehiclemonitor.obd.TirePressureProfile.parse(spec) == null ->
                        "Check the CAN ID, four-digit DID and scale (0.5, 1, 2, 2.5 or 4)"
                    make.isBlank() || model.isBlank() -> "Make and model are required"
                    year.isNotBlank() && parsedYear !in 1886..2100 -> "Enter a valid model year"
                    odometer.isNotBlank() && (parsedOdometer == null || parsedOdometer < 0f || !parsedOdometer.isFinite()) -> "Odometer must be a non-negative number"
                    capacity.isNotBlank() && (parsedCapacity == null || !parsedCapacity.isFinite() || parsedCapacity <= 0f) -> "Tank capacity must be positive"
                    normalizedVin != null && !normalizedVin.matches(Regex("[A-HJ-NPR-Z0-9]{17}")) -> "VIN must be 17 valid characters"
                    else -> null
                }
                if (error == null) {
                    onSave(
                        VehicleProfileEntity(
                            id = vehicleKey,
                            make = make.trim(),
                            model = model.trim(),
                            year = parsedYear,
                            engineSize = engineSize.trim(),
                            odometerKm = parsedOdometer ?: 0f,
                            vin = normalizedVin,
                            fuelTankCapacityLiters = parsedCapacity,
                            fuelType = fuelType.trim().ifEmpty { null },
                            transmission = transmission.trim().ifEmpty { null },
                            bodyStyle = bodyStyle,
                            isSelected = profile?.isSelected ?: false
                        ), spec.trim()
                    )
                }
            }) { Text(if (connected) "Disconnect, save & select" else "Save & select") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun MaintenanceScheduleEditorDialog(
    schedule: MaintenanceScheduleEntity?,
    vehicleId: String,
    onDismiss: () -> Unit,
    onSave: (MaintenanceScheduleEntity) -> Unit
) {
    var component by remember(schedule?.id) { mutableStateOf(schedule?.component.orEmpty()) }
    var lastServiceDate by remember(schedule?.id) {
        mutableStateOf(schedule?.lastServiceDateUtc?.let {
            Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()
        }.orEmpty())
    }
    var lastServiceOdometer by remember(schedule?.id) { mutableStateOf(schedule?.lastServiceOdometerKm?.toString().orEmpty()) }
    var lastServiceHours by remember(schedule?.id) { mutableStateOf(schedule?.lastServiceEngineHours?.toString().orEmpty()) }
    var intervalDays by remember(schedule?.id) { mutableStateOf(schedule?.intervalDays?.toString().orEmpty()) }
    var intervalDistance by remember(schedule?.id) { mutableStateOf(schedule?.intervalDistanceKm?.toString().orEmpty()) }
    var intervalHours by remember(schedule?.id) { mutableStateOf(schedule?.intervalEngineHours?.toString().orEmpty()) }
    var cost by remember(schedule?.id) { mutableStateOf(schedule?.cost?.toString().orEmpty()) }
    var currency by remember(schedule?.id) { mutableStateOf(schedule?.currencyCode.orEmpty()) }
    var partBrand by remember(schedule?.id) { mutableStateOf(schedule?.partBrand.orEmpty()) }
    var notes by remember(schedule?.id) { mutableStateOf(schedule?.notes.orEmpty()) }
    var error by remember(schedule?.id) { mutableStateOf<String?>(null) }
    val suggestions = MAINTENANCE_COMPONENTS.filter { it.contains(component, ignoreCase = true) }.take(6)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (schedule == null) "Add service reminder" else "Edit service reminder") },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                item {
                    OutlinedTextField(
                        component,
                        { component = it },
                        label = { Text("Component") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                items(suggestions, key = { "component-$it" }) { suggestion ->
                    TextButton(onClick = { component = suggestion }) { Text(suggestion) }
                }
                item { OutlinedTextField(lastServiceDate, { lastServiceDate = it }, label = { Text("Last service date (YYYY-MM-DD)") }, singleLine = true) }
                item { OutlinedTextField(lastServiceOdometer, { lastServiceOdometer = it }, label = { Text("Last service odometer (km)") }, singleLine = true) }
                item { OutlinedTextField(lastServiceHours, { lastServiceHours = it }, label = { Text("Last service engine hours") }, singleLine = true) }
                item { OutlinedTextField(intervalDays, { intervalDays = it }, label = { Text("Interval (days)") }, singleLine = true) }
                item { OutlinedTextField(intervalDistance, { intervalDistance = it }, label = { Text("Interval (km)") }, singleLine = true) }
                item { OutlinedTextField(intervalHours, { intervalHours = it }, label = { Text("Interval (engine hours)") }, singleLine = true) }
                item { OutlinedTextField(cost, { cost = it }, label = { Text("Service cost (optional)") }, singleLine = true) }
                item { OutlinedTextField(currency, { currency = it.uppercase() }, label = { Text("Currency code (optional)") }, singleLine = true) }
                item { OutlinedTextField(partBrand, { partBrand = it }, label = { Text("Part / brand (optional)") }, singleLine = true) }
                item { OutlinedTextField(notes, { notes = it }, label = { Text("Notes (optional)") }, minLines = 2) }
                item {
                    Text(
                        "Due is the first configured date, distance, or engine-hour interval reached. Without recorded last-service values, that interval remains unconfigured.",
                        color = MutedText,
                        fontSize = 12.sp
                    )
                }
                item { error?.let { Text(it, color = MaterialTheme.colorScheme.error) } }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = null
                val parsedDate = try {
                    lastServiceDate.trim().takeIf(String::isNotEmpty)?.let {
                        LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    }
                } catch (_: Exception) {
                    error = "Use an ISO date in YYYY-MM-DD format"
                    null
                }
                val parsedDays = intervalDays.toIntOrNull()
                val parsedDistance = intervalDistance.toDoubleOrNull()
                val parsedHours = intervalHours.toDoubleOrNull()
                val parsedOdometer = lastServiceOdometer.toDoubleOrNull()
                val parsedServiceHours = lastServiceHours.toDoubleOrNull()
                val parsedCost = cost.toDoubleOrNull()
                error = when {
                    component.isBlank() -> "Component is required"
                    error != null -> error
                    listOf(intervalDays, intervalDistance, intervalHours).all(String::isBlank) -> "Enter at least one service interval"
                    intervalDays.isNotBlank() && (parsedDays == null || parsedDays <= 0) -> "Interval days must be a positive whole number"
                    intervalDistance.isNotBlank() && (parsedDistance == null || !parsedDistance.isFinite() || parsedDistance <= 0.0) -> "Distance interval must be positive"
                    intervalHours.isNotBlank() && (parsedHours == null || !parsedHours.isFinite() || parsedHours <= 0.0) -> "Engine-hour interval must be positive"
                    lastServiceDate.isNotBlank() && parsedDate == null -> "Last service date is invalid"
                    lastServiceOdometer.isNotBlank() && (parsedOdometer == null || !parsedOdometer.isFinite() || parsedOdometer < 0.0) -> "Odometer must be non-negative"
                    lastServiceHours.isNotBlank() && (parsedServiceHours == null || !parsedServiceHours.isFinite() || parsedServiceHours < 0.0) -> "Engine hours must be non-negative"
                    cost.isNotBlank() && (parsedCost == null || !parsedCost.isFinite() || parsedCost < 0.0) -> "Cost must be non-negative"
                    else -> null
                }
                if (error == null) {
                    onSave(
                        MaintenanceScheduleEntity(
                            id = schedule?.id ?: 0,
                            vehicleId = vehicleId,
                            component = component.trim(),
                            lastServiceDateUtc = parsedDate,
                            lastServiceOdometerKm = parsedOdometer,
                            lastServiceEngineHours = parsedServiceHours,
                            intervalDays = parsedDays,
                            intervalDistanceKm = parsedDistance,
                            intervalEngineHours = parsedHours,
                            reminderEnabled = true,
                            cost = parsedCost,
                            currencyCode = currency.trim().takeIf(String::isNotEmpty),
                            partBrand = partBrand.trim().takeIf(String::isNotEmpty),
                            notes = notes.trim().takeIf(String::isNotEmpty)
                        )
                    )
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun EmptyStateCard(title: String, detail: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = palette.text, fontWeight = FontWeight.Bold)
            Text(detail, color = MutedText)
        }
    }
}

private val MAINTENANCE_COMPONENTS = listOf(
    "Engine oil and filter", "Air filter", "Cabin filter", "Fuel filter", "Spark plugs",
    "Ignition coils", "PCV valve", "Battery", "Alternator", "Starter", "Power steering fluid",
    "Radiator coolant", "Radiator cap", "Coolant hoses", "Thermostat", "Water pump",
    "Accessory belt", "Belt tensioner", "Timing belt / chain", "Automatic transmission fluid",
    "CVT fluid", "Manual transmission fluid", "Differential fluid", "Brake pads",
    "Brake discs / rotors", "Brake fluid", "Tyres", "Wheel alignment", "Suspension",
    "Air conditioning", "Wiper blades", "Exhaust", "Custom component"
)
