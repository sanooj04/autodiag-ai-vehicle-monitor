package com.autodiagi.vehiclemonitor.analysis

enum class MaintenanceStatus {
    NOT_CONFIGURED,
    SCHEDULED,
    UPCOMING,
    DUE,
    OVERDUE
}

data class MaintenanceDueResult(
    val status: MaintenanceStatus,
    val dueBy: Set<String>
)

object MaintenanceDueCalculator {
    fun evaluate(
        lastServiceDateUtc: Long?,
        lastServiceOdometerKm: Double?,
        lastServiceEngineHours: Double?,
        intervalDays: Int?,
        intervalDistanceKm: Double?,
        intervalEngineHours: Double?,
        nowUtc: Long,
        currentOdometerKm: Double?,
        currentEngineHours: Double?
    ): MaintenanceDueResult {
        val dueBy = linkedSetOf<String>()
        var upcoming = false
        var overdue = false
        var dueNow = false
        var hasSchedule = false

        if (intervalDays != null && intervalDays > 0 && lastServiceDateUtc != null) {
            hasSchedule = true
            val dueDate = lastServiceDateUtc + intervalDays * MILLIS_PER_DAY
            if (nowUtc > dueDate) {
                dueBy += "time"
                overdue = true
            } else if (nowUtc == dueDate) {
                dueBy += "time"
                dueNow = true
            }
            else if (dueDate - nowUtc <= UPCOMING_WINDOW_MILLIS) upcoming = true
        }
        if (intervalDistanceKm != null && intervalDistanceKm > 0.0 &&
            lastServiceOdometerKm != null && currentOdometerKm != null &&
            lastServiceOdometerKm.isFinite() && currentOdometerKm.isFinite()
        ) {
            hasSchedule = true
            val dueOdometer = lastServiceOdometerKm + intervalDistanceKm
            if (currentOdometerKm > dueOdometer) {
                dueBy += "distance"
                overdue = true
            } else if (currentOdometerKm == dueOdometer) {
                dueBy += "distance"
                dueNow = true
            }
            else if (dueOdometer - currentOdometerKm <= UPCOMING_DISTANCE_KM) upcoming = true
        }
        if (intervalEngineHours != null && intervalEngineHours > 0.0 &&
            lastServiceEngineHours != null && currentEngineHours != null &&
            lastServiceEngineHours.isFinite() && currentEngineHours.isFinite()
        ) {
            hasSchedule = true
            val dueEngineHours = lastServiceEngineHours + intervalEngineHours
            if (currentEngineHours > dueEngineHours) {
                dueBy += "engine hours"
                overdue = true
            } else if (currentEngineHours == dueEngineHours) {
                dueBy += "engine hours"
                dueNow = true
            }
            else if (dueEngineHours - currentEngineHours <= UPCOMING_ENGINE_HOURS) upcoming = true
        }

        val status = when {
            overdue -> MaintenanceStatus.OVERDUE
            dueNow -> MaintenanceStatus.DUE
            upcoming -> MaintenanceStatus.UPCOMING
            hasSchedule -> MaintenanceStatus.SCHEDULED
            else -> MaintenanceStatus.NOT_CONFIGURED
        }
        return MaintenanceDueResult(status, dueBy)
    }

    private const val MILLIS_PER_DAY = 86_400_000L
    private const val UPCOMING_WINDOW_MILLIS = 7L * MILLIS_PER_DAY
    private const val UPCOMING_DISTANCE_KM = 500.0
    private const val UPCOMING_ENGINE_HOURS = 10.0
}
