package com.autodiagi.vehiclemonitor.vehiclehealth.presentation

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.vehiclehealth.data.VehicleImageRepository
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
    val lastUpdatedUtc: Long? = null,
    val carPhoto: Bitmap? = null,
    val carPhotoSource: String? = null,
    val isLoadingPhotos: Boolean = false,
    val variantIndex: Int = 0,
    val isConfirmed: Boolean = false
)

class HealthReportViewModel(
    private val database: AppDatabase,
    private val engine: VehicleHealthEngine = VehicleHealthEngine(),
    private val prefs: SharedPreferences? = null,
    private val imageRepository: VehicleImageRepository = VehicleImageRepository(),
    private val appContext: Context? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(HealthReportUiState())
    val uiState: StateFlow<HealthReportUiState> = _uiState.asStateFlow()

    private fun ackKey(vehicleId: String?) = "ack_${vehicleId ?: "default"}"
    private fun resolvedKey(vehicleId: String?) = "resolved_${vehicleId ?: "default"}"
    private fun variantKey(vehicleId: String?) = "variant_${vehicleId ?: "default"}"
    private fun confirmedKey(vehicleId: String?) = "confirmed_${vehicleId ?: "default"}"

    private fun getStoredIds(key: String): Set<String> =
        prefs?.getStringSet(key, emptySet())?.toSet() ?: emptySet()

    fun acknowledgeFinding(vehicleId: String?, findingId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val targetId = vehicleId ?: database.vehicleDao().getSelectedProfileOnce()?.id
            val key = ackKey(targetId)
            val updated = getStoredIds(key) + findingId
            prefs?.edit()?.putStringSet(key, updated)?.apply()
            loadAssessment(targetId, isRefresh = true)
        }
    }

    fun resolveFinding(vehicleId: String?, findingId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val targetId = vehicleId ?: database.vehicleDao().getSelectedProfileOnce()?.id
            val rKey = resolvedKey(targetId)
            val aKey = ackKey(targetId)
            prefs?.edit()
                ?.putStringSet(rKey, getStoredIds(rKey) + findingId)
                ?.putStringSet(aKey, getStoredIds(aKey) - findingId)
                ?.apply()

            val now = System.currentTimeMillis()
            if (findingId == "abnormality_coolant_over_temp" || findingId == "coolant_over_temp") {
                database.vehicleAlertDao().resolveByType(targetId, "COOLANT_OVER_TEMPERATURE", now)
                database.vehicleAbnormalityDao().resolveOpen(targetId, "COOLANT_OVER_TEMPERATURE", now)
            } else if (findingId == "voltage_charging_low") {
                database.vehicleAlertDao().resolveByType(targetId, "LOW_VOLTAGE", now)
                database.vehicleAbnormalityDao().resolveOpen(targetId, "LOW_VOLTAGE", now)
            }

            loadAssessment(targetId, isRefresh = true)
        }
    }

    fun cycleVariant(vehicleId: String?, maxVariants: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val targetId = vehicleId ?: database.vehicleDao().getSelectedProfileOnce()?.id
            val current = prefs?.getInt(variantKey(targetId), 0) ?: 0
            val next = if (maxVariants > 0) (current + 1) % maxVariants else 0
            prefs?.edit()
                ?.putInt(variantKey(targetId), next)
                ?.putBoolean(confirmedKey(targetId), false)
                ?.apply()
            _uiState.update { it.copy(variantIndex = next, isConfirmed = false) }
        }
    }

    fun confirmVariant(vehicleId: String?, confirmed: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val targetId = vehicleId ?: database.vehicleDao().getSelectedProfileOnce()?.id
            prefs?.edit()?.putBoolean(confirmedKey(targetId), confirmed)?.apply()
            _uiState.update { it.copy(isConfirmed = confirmed) }
        }
    }

    fun loadAssessment(vehicleId: String?, isRefresh: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    isLoading = !isRefresh && it.assessment == null,
                    isRefreshing = isRefresh,
                    error = null
                )
            }
            val profile = runCatching { database.vehicleDao().getSelectedProfileOnce() }.getOrNull()
            val targetId = vehicleId ?: profile?.id
            val vIndex = prefs?.getInt(variantKey(targetId), 0) ?: 0
            val confirmed = prefs?.getBoolean(confirmedKey(targetId), false) ?: false

            runCatching {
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
                    totalSessionCount = sessions.size,
                    acknowledgedFindingIds = getStoredIds(ackKey(targetId)),
                    resolvedFindingIds = getStoredIds(resolvedKey(targetId))
                )
            }.onSuccess { assessment ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        assessment = assessment,
                        error = null,
                        lastUpdatedUtc = System.currentTimeMillis(),
                        variantIndex = vIndex,
                        isConfirmed = confirmed
                    )
                }
                if (appContext != null && _uiState.value.carPhoto == null) {
                    refreshVehiclePhotos(forceRefresh = false)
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

    fun refreshVehiclePhotos(forceRefresh: Boolean = true) {
        val ctx = appContext ?: return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingPhotos = true) }
            val profile = runCatching { database.vehicleDao().getSelectedProfileOnce() }.getOrNull()
            val photos = runCatching {
                imageRepository.fetchVehiclePhotos(
                    context = ctx,
                    year = profile?.year,
                    make = profile?.make,
                    model = profile?.model,
                    engineSize = profile?.engineSize,
                    bodyStyle = profile?.bodyStyle,
                    forceRefresh = forceRefresh
                )
            }.getOrNull()
            _uiState.update {
                it.copy(
                    carPhoto = photos?.carBitmap ?: it.carPhoto,
                    carPhotoSource = photos?.carSourceLabel ?: it.carPhotoSource,
                    isLoadingPhotos = false
                )
            }
        }
    }
}
