package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.analysis.FuelEstimator
import com.autodiagi.vehiclemonitor.analysis.TripAccumulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripAccumulatorTest {
    @Test
    fun integratesStationaryFuelWithoutInventingDistance() {
        val trip = TripAccumulator()
        trip.add(0, speedKmh = 0.0, fuelRateLph = 2.0)
        trip.add(10_000, speedKmh = 0.0, fuelRateLph = 2.0)

        val totals = trip.totals()
        assertEquals(0.0, totals.distanceKm, 0.0001)
        assertEquals(2.0 / 360.0, totals.fuelLiters, 0.0001)
        assertNull(totals.economyKmPerLiter)
    }

    @Test
    fun trapezoidalIntegrationIncludesIdleFuelAndSkipsLongGaps() {
        val trip = TripAccumulator(maximumIntegrationGapMillis = 15_000)
        trip.add(0, speedKmh = 0.0, fuelRateLph = 2.0)
        trip.add(3_600_000, speedKmh = 60.0, fuelRateLph = 4.0)
        trip.add(3_610_000, speedKmh = 60.0, fuelRateLph = 4.0)

        val totals = trip.totals()
        assertEquals(60.0 / 360.0, totals.distanceKm, 0.0001)
        assertEquals(4.0 / 360.0, totals.fuelLiters, 0.0001)
        assertEquals(10.0, totals.distanceCoverageSeconds, 0.001)
        assertEquals(10.0, totals.fuelCoverageSeconds, 0.001)
    }

    @Test
    fun estimatesFuelRateAndRangeOnlyWithValidInputs() {
        assertEquals(1.879, FuelEstimator.litersPerHourFromMaf(5.73)!!, 0.01)
        assertNull(FuelEstimator.litersPerHourFromMaf(null))
        assertNull(FuelEstimator.remainingLiters(30.0, null))
        assertEquals(15.0, FuelEstimator.remainingLiters(30.0, 50.0)!!, 0.001)
        assertEquals(150.0, FuelEstimator.estimatedRangeKm(15.0, 10.0)!!, 0.001)
        assertNull(FuelEstimator.estimatedRangeKm(null, 10.0))
    }
}
