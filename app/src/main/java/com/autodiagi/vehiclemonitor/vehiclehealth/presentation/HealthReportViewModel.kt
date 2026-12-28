package com.autodiagi.vehiclemonitor.vehiclehealth.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.HealthAssessment
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.VehicleHealthEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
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
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    isLoading = !isRefresh && it.assessment == null,
                    isRefreshing = isRefresh,
                    error = null
                )
            }
            runCatching {
                val profile = database.vehicleDao().getSelectedProfileOnce()
                val targetId = vehicleId ?: profile?.id
                val sessions = if (targetId != null) {
                    database.recordingSessionDao().savedFor(targetId).firstOrNull() ?: emptyList()
                } else emptyList()
                val session = sessions.firstOrNull()
                val samples = session?.let { database.telemetryDao().getSamplesForSessionOnce(it.id) } ?: emptyList()
                val scans = database.diagnosticScanDao().getAllScans().firstOrNull()?.filter { it.vehicleId == targetId } ?: emptyList()
                val abnormalities = targetId?.let { database.vehicleAbnormalityDao().getForVehicle(it).firstOrNull() } ?: emptyList()

                engine.assessHealth(
                    profile = profile,
                    session = session,
                    samples = samples,
                    scans = scans,
                    abnormalityEvents = abnormalities,
                    totalSessionCount = sessions.size
                )
            }.onSuccess { assessment ->
                _uiState.update {
                    HealthReportUiState(
                        isLoading = false,
                        isRefreshing = false,
                        assessment = assessment,
                        error = null,
                        lastUpdatedUtc = System.currentTimeMillis()
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = e.message ?: "Failed to load vehicle health assessment."
                    )
                }
            }
        }
    }
}
