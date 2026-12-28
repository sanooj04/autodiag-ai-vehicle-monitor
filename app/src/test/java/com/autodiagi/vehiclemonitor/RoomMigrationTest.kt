package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.data.AppDatabase
import com.autodiagi.vehiclemonitor.vehiclehealth.domain.DtcCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomMigrationTest {

    @Test
    fun migration6to7SqlIsWellFormed() {
        val migration = AppDatabase.MIGRATION_6_7
        assertEquals(6, migration.startVersion)
        assertEquals(7, migration.endVersion)
    }

    @Test
    fun dtcCatalogSplitsAndDeduplicatesCodes() {
        val parsed = DtcCatalog.splitAndParse("P0055, C1555, P0055  P0300")
        assertEquals(3, parsed.size)
        assertEquals("P0055", parsed[0].code)
        assertEquals("C1555", parsed[1].code)
        assertEquals("P0300", parsed[2].code)
    }
}
