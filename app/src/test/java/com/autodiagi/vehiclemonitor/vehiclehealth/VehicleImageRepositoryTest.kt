package com.autodiagi.vehiclemonitor.vehiclehealth

import com.autodiagi.vehiclemonitor.vehiclehealth.data.VehicleImageRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class VehicleImageRepositoryTest {

    @Test
    fun buildCacheKeyNormalizesVehicleFields() {
        val key = VehicleImageRepository.buildCacheKey(2012, "HONDA", "ACCORD", "2.4L")
        assertEquals("2012_honda_accord_2_4l", key)
    }

    @Test
    fun bodyStyleUrlsAreCurated() {
        assertNotNull(VehicleImageRepository.bodyStyleUrls["SUV"])
        assertNotNull(VehicleImageRepository.bodyStyleUrls["SEDAN"])
        assertNotNull(VehicleImageRepository.bodyStyleUrls["HATCHBACK"])
        assertNotNull(VehicleImageRepository.bodyStyleUrls["TRUCK"])
        assertNotNull(VehicleImageRepository.bodyStyleUrls["COUPE"])
        assertNotNull(VehicleImageRepository.bodyStyleUrls["VAN"])
    }
}
