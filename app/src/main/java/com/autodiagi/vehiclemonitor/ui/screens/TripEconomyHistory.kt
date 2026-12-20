package com.autodiagi.vehiclemonitor.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import com.autodiagi.vehiclemonitor.analysis.TripEconomy
import com.autodiagi.vehiclemonitor.analysis.matchedEconomy
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.data.RecordingSessionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun <T> reportState(initial: T, key: Any?, load: suspend () -> T): State<T> {
    val result = remember(key) { mutableStateOf(initial) }
    LaunchedEffect(key) { result.value = load() }
    return result
}

@Composable
internal fun economyHistory(database: AppDatabase, completed: List<RecordingSessionEntity>) =
    reportState<TripEconomy?>(null, completed) {
        withContext(Dispatchers.IO) {
            val trips = completed.filter { it.status == "completed" }.mapNotNull { matchedEconomy(database.telemetryDao().benchmarkSamples(it.id), it.durationMillis) }
            val liters = trips.sumOf { it.liters }
            val distance = trips.sumOf { it.distance }
            if (liters > 0 && distance > 0) TripEconomy(distance, liters, trips.any { it.estimated }) else null
        }
    }
