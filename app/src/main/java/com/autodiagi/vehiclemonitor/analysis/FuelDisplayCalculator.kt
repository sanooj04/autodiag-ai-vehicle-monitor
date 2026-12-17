package com.autodiagi.vehiclemonitor.analysis

sealed interface FuelDisplay {
    data class ConsumptionRate(val litersPerHour: Double, val estimated: Boolean) : FuelDisplay
    data class Economy(val kilometersPerLiter: Double, val estimated: Boolean) : FuelDisplay
    data object FuelCut : FuelDisplay
    data object Unavailable : FuelDisplay
}

object FuelDisplayCalculator {
    fun calculate(
        speedKmh: Double?,
        fuelRateLph: Double?,
        estimated: Boolean = false,
        confirmedFuelCut: Boolean = false
    ): FuelDisplay {
        if (confirmedFuelCut) return FuelDisplay.FuelCut
        val speed = speedKmh?.takeIf { it.isFinite() && it >= 0.0 } ?: return FuelDisplay.Unavailable
        val flow = fuelRateLph?.takeIf { it.isFinite() && it >= 0.0 } ?: return FuelDisplay.Unavailable
        if (flow == 0.0) return FuelDisplay.Unavailable
        return if (speed == 0.0) {
            FuelDisplay.ConsumptionRate(flow, estimated)
        } else {
            FuelDisplay.Economy(speed / flow, estimated)
        }
    }
}
