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
    val isRefreshing: Boolean = false,
    val assessment: HealthAssessment? = null,
    val error: String? = null,
    val lastUpdatedUtc: Long? = null
)

class HealthReportViewModel(
    private val database: AppDatabase,
    private val engine: VehicleHealthEngine = VehicleHealthEngine()
) : ViewModel() {

    private val _uiState = MutableStateFlow(HealthReportUiState())
    val uiState: StateFlow<HealthReportUiState> = _uiState.asStateFlow()

    fun loadAssessment(vehicleId: String?, isRefresh: Boolean = false) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = !isRefresh && _uiState.value.assessment == null,
                isRefreshing = isRefresh,
                error = null
            )
            try {
                val profile = database.vehicleDao().getSelectedProfileOnce()
                val targetId = vehicleId ?: profile?.id
                val sessions = database.recordingSessionDao().savedFor(targetId).first()
                val session = sessions.firstOrNull()
                val samples = session?.let { database.telemetryDao().getSamplesForSessionOnce(it.id) } ?: emptyList()
                val scans = database.diagnosticScanDao().getAllScans().first().filter { it.vehicleId == targetId }
                val abnormalities = targetId?.let { database.vehicleAbnormalityDao().getForVehicle(it).first() } ?: emptyList()

                val assessment = engine.assessHealth(
                    profile = profile,
                    session = session,
                    samples = samples,
                    scans = scans,
                    abnormalityEvents = abnormalities,
                    totalSessionCount = sessions.size
                )
                _uiState.value = HealthReportUiState(
                    isLoading = false,
                    isRefreshing = false,
                    assessment = assessment,
                    error = null,
                    lastUpdatedUtc = System.currentTimeMillis()
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = e.message ?: "Failed to load vehicle health assessment."
                )
            }
        }
    }
}
