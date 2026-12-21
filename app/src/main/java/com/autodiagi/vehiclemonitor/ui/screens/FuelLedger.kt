package com.autodiagi.vehiclemonitor.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autodiagi.vehiclemonitor.data.*
import com.autodiagi.vehiclemonitor.ui.*
import kotlinx.coroutines.*
import java.util.Currency
import java.text.DateFormat
import java.util.Date

@Composable
internal fun FuelLedger(db: AppDatabase, vehicle: String, pro: Boolean) {
    val dao = db.fuelDao()
    val rows by remember(vehicle) { dao.history(vehicle) }.collectAsStateWithLifecycle(emptyList())
    val periods by reportState(emptyList<TankPeriod>(), rows) { withContext(Dispatchers.Default) { tankPeriods(rows) } }
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<FillUp?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Fuel log", style = MaterialTheme.typography.titleMedium)
            val latest = periods.firstOrNull()
            if (latest == null) Text("Record two full tanks to measure economy. Include every partial fill between them.", color = MutedText)
            else {
                Text("%.2f km/L · %.1f km · %.2f L".format(latest.economy, latest.distance, latest.liters), color = Electric)
                Text(latest.cost?.let { "%.2f %s · %.3f %s/km".format(it,latest.currency,it/latest.distance,latest.currency) }
                    ?: "Mixed currencies · cost unavailable")
                latest.factor?.let { factor ->
                    Text("Calibration ×%.3f · multiply indicated liters by this factor".format(factor))
                    var indicated by remember(factor) { mutableStateOf("") }
                    OutlinedTextField(indicated,{ indicated = it },label = { Text("Indicated usage (L)") }, singleLine = true)
                    indicated.amount()?.let { Text("Calibrated usage %.2f L".format(it*factor)) }
                }
                if (pro && periods.size > 1) {
                    val recent = periods.take(6)
                    Text("Pro · ${recent.size} tanks · %.2f km/L combined".format(recent.sumOf { it.distance } / recent.sumOf { it.liters }))
                    val peak = recent.maxOf { it.economy }
                    recent.forEachIndexed { i, tank ->
                        Text("${if (i == 0) "Latest" else "$i earlier"} · %.2f km/L".format(tank.economy))
                        LinearProgressIndicator(progress = { (tank.economy/peak).toFloat() }, modifier = Modifier.fillMaxWidth(), color = Electric)
                    }
                }
            }
            Row {
                TextButton(onClick = { adding = true }) { Text("Add fuel") }
                TextButton(onClick = { expanded = !expanded }) { Text("History (${rows.size})") }
            }
            if (failure.isNotBlank()) Text(failure, color = palette.warning)
            if (expanded && rows.isNotEmpty()) {
                var limit by remember { mutableIntStateOf(10) }
                rows.take(limit).forEach { fill ->
                    Text(DateFormat.getDateInstance().format(Date(fill.recordedAt)) + " · %.1f km · %.2f L · %.2f %s".format(
                        fill.km,fill.liters,fill.price*fill.liters,fill.currency) + if (fill.full) " · full" else " · partial")
                    TextButton(onClick = { remove = fill }) { Text("Remove fill") }
                }
                if (rows.size > limit) TextButton(onClick = { limit += 10 }) { Text("More") }
            }
        }
    }
    remove?.let { fill ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("Delete this fuel entry?") },
            text = { Text("Tank averages and costs will be recalculated.") },
            confirmButton = { TextButton(onClick = { remove = null; scope.launch {
                try { dao.delete(vehicle,fill.id) } catch (_: android.database.SQLException) { failure = "Could not delete entry" }
            } }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } })
    }
    if (adding) {
        var km by remember { mutableStateOf("") }
        var liters by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("") }
        var currency by remember { mutableStateOf(rows.firstOrNull()?.currency.orEmpty()) }
        var full by remember { mutableStateOf(true) }
        var indicated by remember { mutableStateOf("") }
        val valid = km.amount(true) != null && liters.amount() != null && price.amount(true) != null &&
            runCatching { Currency.getInstance(currency) }.isSuccess && (!full || indicated.isBlank() || indicated.amount() != null)
        AlertDialog(onDismissRequest = { adding = false },title = { Text("Refuelling") },text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { OutlinedTextField(km,{ km = it }, label = { Text("Odometer (km)") },singleLine = true) }
                item { OutlinedTextField(liters,{ liters = it },label = { Text("Liters added") },singleLine = true) }
                item { OutlinedTextField(price,{ price = it },label = { Text("Price per liter") },singleLine = true) }
                item { OutlinedTextField(currency,{ currency = it.trim().uppercase() },label = { Text("Currency code, e.g. AED") },singleLine = true) }
                item { Row { Checkbox(full,{ full = it }); Text("Full tank", Modifier.padding(top=12.dp)) } }
                if (full) item { OutlinedTextField(indicated,{ indicated = it },label = { Text("OBD liters since last full tank (optional)") },singleLine = true) }
            }
        }, confirmButton = { TextButton(enabled = valid, onClick = {
            val row = FillUp(vehicleId = vehicle, recordedAt = System.currentTimeMillis(), km = km.amount(true)!!,
                liters = liters.amount()!!, price = price.amount(true)!!, currency = currency, full = full,
                indicated = if (full) indicated.amount() else null)
            adding = false
            scope.launch { try { dao.insert(row); failure = "" } catch (_: android.database.SQLException) { failure = "Unable to save fuel entry" } }
        }) { Text("Save") } }, dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } })
    }
}

private fun String.amount(zero: Boolean = false) = trim().replace(',', '.').toDoubleOrNull()
    ?.takeIf { it.isFinite() && it <= 1e9 && (it >= 0.001 || zero && it == 0.0) }
