package com.autodiagi.vehiclemonitor

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.autodiagi.vehiclemonitor.data.*
import com.autodiagi.vehiclemonitor.ui.screens.AbnormalityCard
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class WarningHistoryTest {
    @get:Rule val compose = createComposeRule()
    private val event = VehicleAbnormalityEventEntity(1, "vehicle", 7, "coolant_over_temperature",
        "0105", 50000, 51000, null, 106.0, 108.0, -40.0, 105.0, "Warning", 2, "v1", "valid", "Idle")

    private fun verifyHistory(linked: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.telemetryDao()
            val point = TelemetrySampleEntity(0, 7, "vehicle", 50000, 1000, "0105", "Coolant",
                106.0, "°C", "", "valid", "ecu", null)
            runBlocking {
                listOf(point, point.copy(timestampUtc = 51000, elapsedRealtimeMillis = 2000, value = 108.0),
                    point.copy(vehicleId = "other"), point.copy(sessionId = 8), point.copy(pid = "010C"),
                    point.copy(timestampUtc = 81000), point.copy(quality = "invalid")).forEach { dao.insertSample(it) }
            }
            compose.setContent { AbnormalityCard(if (linked) event else event.copy(sessionId = null), dao) }
            val card = compose.onNodeWithText("Warning: coolant over temperature")
            repeat(2) {
                card.performClick()
                compose.onNodeWithText("Recorded coolant temperature").assertIsDisplayed()
                compose.onNodeWithText("Max 108.0 °C", substring = true).assertExists()
                val expected = if (linked) "Recorded 0105 • 2 valid points" else "Too few saved readings"
                compose.waitUntil(5000) { compose.onAllNodesWithText(expected, substring = true).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("Close").performClick()
                compose.onNodeWithText("Recorded coolant temperature").assertDoesNotExist()
                card.assertIsDisplayed()
            }
        } finally {
            db.close()
        }
    }
    @Test fun offlineCoolantGraphUsesOnlyMatchingSamples() = verifyHistory(true)
    @Test fun unlinkedWarningRetainsSummaryAndCloses() = verifyHistory(false)
}
