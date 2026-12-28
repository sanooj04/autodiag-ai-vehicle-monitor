package com.autodiagi.vehiclemonitor.analysis

import kotlin.math.max

data class TripTotals(
    val distanceKm: Double,
    val fuelLiters: Double,
    val distanceCoverageSeconds: Double,
    val fuelCoverageSeconds: Double,
    val elapsedSeconds: Double
) {
    val economyKmPerLiter: Double?
        get() = distanceKm.takeIf { it > 0.0 }?.let { distance ->
            fuelLiters.takeIf { it > 0.0 }?.let(distance::div)
        }
}

class TripAccumulator(
    private val maximumIntegrationGapMillis: Long = 15_000L
) {
    private var previousTimeMillis: Long? = null
    private var previousSpeedKmh: Double? = null
    private var previousFuelRateLph: Double? = null
    private var distanceKm = 0.0
    private var fuelLiters = 0.0
    private var distanceCoverageSeconds = 0.0
    private var fuelCoverageSeconds = 0.0
    private var firstTimeMillis: Long? = null
    private var lastTimeMillis: Long? = null

    private var speedTime: Long? = null
    private var fuelTime: Long? = null

    fun addTimed(start: Long, end: Long, speedAt: Long?, speed: Double?, fuelAt: Long?, fuel: Double?) {
        if (firstTimeMillis == null) firstTimeMillis = start
        lastTimeMillis = end
        val ds = speedAt?.let { t -> speedTime?.let { t - it } }
        val df = fuelAt?.let { t -> fuelTime?.let { t - it } }
        val prevSpeed = previousSpeedKmh
        val prevFuel = previousFuelRateLph
        if (ds != null && ds in 1..maximumIntegrationGapMillis && speed != null && prevSpeed != null) {
            distanceKm += (prevSpeed + speed) * ds / 7200000.0
            distanceCoverageSeconds += ds / 1000.0
        }
        if (df != null && df in 1..maximumIntegrationGapMillis && fuel != null && prevFuel != null) {
            fuelLiters += (prevFuel + fuel) * df / 7200000.0
            fuelCoverageSeconds += df / 1000.0
        }
        if (speedAt != null) { speedTime = speedAt; previousSpeedKmh = speed }
        if (fuelAt != null) { fuelTime = fuelAt; previousFuelRateLph = fuel }
    }

    fun add(elapsedRealtimeMillis: Long, speedKmh: Double?, fuelRateLph: Double?) {
        require(elapsedRealtimeMillis >= 0L)
        val speed = speedKmh?.takeIf { it.isFinite() && it >= 0.0 }
        val fuelRate = fuelRateLph?.takeIf { it.isFinite() && it >= 0.0 }
        val previousTime = previousTimeMillis
        val intervalMillis = previousTime?.let { elapsedRealtimeMillis - it }

        if (previousTime != null && intervalMillis != null &&
            intervalMillis in 1..maximumIntegrationGapMillis
        ) {
            val hours = intervalMillis / 3_600_000.0
            val prevSpeed = previousSpeedKmh
            val prevFuel = previousFuelRateLph
            if (prevSpeed != null && speed != null) {
                distanceKm += (prevSpeed + speed) / 2.0 * hours
                distanceCoverageSeconds += intervalMillis / 1000.0
            }
            if (prevFuel != null && fuelRate != null) {
                fuelLiters += (prevFuel + fuelRate) / 2.0 * hours
                fuelCoverageSeconds += intervalMillis / 1000.0
            }
        }

        if (firstTimeMillis == null) firstTimeMillis = elapsedRealtimeMillis
        val currentLast = lastTimeMillis
        if (currentLast == null || elapsedRealtimeMillis > currentLast) {
            lastTimeMillis = elapsedRealtimeMillis
            previousTimeMillis = elapsedRealtimeMillis
            previousSpeedKmh = speed
            previousFuelRateLph = fuelRate
        }
    }

    fun totals(): TripTotals {
        val first = firstTimeMillis
        val last = lastTimeMillis
        val elapsed = if (first == null || last == null) 0.0
        else max(0L, last - first).toDouble() / 1000.0
        return TripTotals(distanceKm, fuelLiters, distanceCoverageSeconds, fuelCoverageSeconds, elapsed)
    }
}

object FuelEstimator {
    const val DEFAULT_AIR_FUEL_RATIO = 14.7
    const val GASOLINE_DENSITY_GRAMS_PER_LITER = 745.0

    fun litersPerHourFromMaf(
        mafGramsPerSecond: Double?,
        airFuelRatio: Double = DEFAULT_AIR_FUEL_RATIO,
        densityGramsPerLiter: Double = GASOLINE_DENSITY_GRAMS_PER_LITER
    ): Double? {
        if (mafGramsPerSecond == null || !mafGramsPerSecond.isFinite() || mafGramsPerSecond <= 0.0) return null
        if (!airFuelRatio.isFinite() || airFuelRatio <= 0.0 || !densityGramsPerLiter.isFinite() || densityGramsPerLiter <= 0.0) return null
        return mafGramsPerSecond * 3600.0 / (airFuelRatio * densityGramsPerLiter)
    }

    fun remainingLiters(levelPercent: Double?, capacityLiters: Double?): Double? {
        if (levelPercent == null || capacityLiters == null ||
            !levelPercent.isFinite() || !capacityLiters.isFinite() ||
            levelPercent !in 0.0..100.0 || capacityLiters <= 0.0
        ) return null
        return levelPercent * capacityLiters / 100.0
    }

    fun estimatedRangeKm(remainingLiters: Double?, historicalKmPerLiter: Double?): Double? {
        if (remainingLiters == null || historicalKmPerLiter == null ||
            !remainingLiters.isFinite() || !historicalKmPerLiter.isFinite() ||
            remainingLiters < 0.0 || historicalKmPerLiter <= 0.0
        ) return null
        return remainingLiters * historicalKmPerLiter
    }
}
