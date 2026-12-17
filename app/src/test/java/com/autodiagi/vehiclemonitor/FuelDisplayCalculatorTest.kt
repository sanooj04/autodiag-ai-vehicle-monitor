package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.FuelDisplay
import com.autodiagi.vehiclemonitor.analysis.FuelDisplayCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelDisplayCalculatorTest {
    @Test
    fun showsRateAtStandstillAndEconomyWhileMoving() {
        val idle = FuelDisplayCalculator.calculate(0.0, 1.2) as FuelDisplay.ConsumptionRate
        assertEquals(1.2, idle.litersPerHour, 0.0001)

        val moving = FuelDisplayCalculator.calculate(60.0, 5.0) as FuelDisplay.Economy
        assertEquals(12.0, moving.kilometersPerLiter, 0.0001)
    }

    @Test
    fun missingFlowIsUnavailableAndConfirmedFuelCutIsExplicit() {
        assertTrue(FuelDisplayCalculator.calculate(30.0, null) is FuelDisplay.Unavailable)
        assertTrue(FuelDisplayCalculator.calculate(30.0, 0.0) is FuelDisplay.Unavailable)
        assertTrue(FuelDisplayCalculator.calculate(30.0, null, confirmedFuelCut = true) is FuelDisplay.FuelCut)
    }
}
