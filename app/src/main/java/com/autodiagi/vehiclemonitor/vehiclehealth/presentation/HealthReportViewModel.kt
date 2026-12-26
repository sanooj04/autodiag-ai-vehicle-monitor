package com.autodiagi.vehiclemonitor.vehiclehealth.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.HealthAssessment
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.VehicleHealthEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class HealthReportUiState(
    val isLoading: Boolean = true,
    val assessment: HealthAssessment? = null
)

class HealthReportViewModel(
    private val database: AppDatabase,
    private val engine: VehicleHealthEngine = VehicleHealthEngine()
) : ViewModel() {

    private val _uiState = MutableStateFlow(HealthReportUiState())
    val uiState: StateFlow<HealthReportUiState> = _uiState.asStateFlow()

    fun loadAssessment(vehicleId: String?) {
        viewModelScope.launch {
            _uiState.value = HealthReportUiState(isLoading = true)
            val profile = database.vehicleDao().getSelectedProfileOnce()
            val sessions = database.recordingSessionDao().savedFor(vehicleId).first()
            val session = sessions.firstOrNull()
            val samples = session?.let { database.telemetryDao().getSamplesForSessionOnce(it.id) } ?: emptyList()
            val scans = database.diagnosticScanDao().getAllScans().first().filter { it.vehicleId == vehicleId }
            val abnormalities = vehicleId?.let { database.vehicleAbnormalityDao().getForVehicle(it).first() } ?: emptyList()

            val assessment = engine.assessHealth(
                profile = profile,
                session = session,
                samples = samples,
                scans = scans,
                abnormalityEvents = abnormalities,
                totalSessionCount = sessions.size
            )
            _uiState.value = HealthReportUiState(isLoading = false, assessment = assessment)
        }
    }
}
