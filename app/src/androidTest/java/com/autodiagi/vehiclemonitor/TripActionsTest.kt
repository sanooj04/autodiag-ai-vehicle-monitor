package com.autodiagi.vehiclemonitor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.autodiagi.vehiclemonitor.ui.screens.AnalyzeButton
import com.autodiagi.vehiclemonitor.ui.screens.TripActions
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertTrue

class TripActionsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowTripActionsStayCompactAndExposeAllFormats() {
        var analyzed = false
        var opened = false
        compose.setContent {
            Column(Modifier.width(264.dp)) {
                TripActions(6L, "Summary", false, { opened = true }, {}) {
                    AnalyzeButton(true) { analyzed = true }
                }
            }
        }
        compose.onNodeWithText("Analyze with AI").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(analyzed) }
        compose.onNodeWithText("View full report").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(opened) }
        val summary = compose.onNodeWithText("Advanced options").getUnclippedBoundsInRoot()
        val button = compose.onNodeWithText("Analyze with AI").getUnclippedBoundsInRoot()
        assertTrue(summary.top - button.top < 130.dp)
        compose.onNodeWithText("JSON", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Download PDF").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Export raw CSV").assertDoesNotExist()
        compose.onNodeWithText("Advanced options").performClick()
        compose.onNodeWithText("Export raw CSV").assertIsDisplayed().assertIsNotEnabled()
    }
}
