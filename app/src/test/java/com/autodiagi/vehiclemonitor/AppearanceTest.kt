package com.autodiagi.vehiclemonitor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.autodiagi.vehiclemonitor.ui.*
import org.junit.Assert.*
import org.junit.Test

class AppearanceTest {
    @Test fun explicitChoicesOverrideSystemAndAutomaticTracksIt() {
        for (dark in listOf(true, false)) {
            assertTrue(Appearance.DARK.isDark(dark))
            assertFalse(Appearance.LIGHT.isDark(dark))
            assertEquals(dark, Appearance.AUTOMATIC.isDark(dark))
        }
    }

    @Test fun preferencesRoundTripWithSafeDefault() {
        for (mode in Appearance.entries) assertEquals(mode, Appearance.stored(mode.name))
        assertEquals(Appearance.DARK, Appearance.stored(null))
        assertEquals(Appearance.DARK, Appearance.stored("unknown"))
    }

    @Test fun dashboardTextAndWarningsRemainReadable() {
        fun contrast(a: Color, b: Color): Float {
            val x = a.luminance()
            val y = b.luminance()
            return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
        }
        for (p in listOf(DarkPalette, LightPalette)) {
            for (bg in listOf(p.background, p.panel, p.gaugeEnd, p.sky, p.horizon)) {
                for (fg in listOf(p.text,p.muted,p.accent,p.positive,p.warning,p.critical,p.rpm,p.coolant)) {
                    assertTrue("$fg on $bg", contrast(fg,bg) >= 4.5f)
                }
            }
            assertTrue(contrast(p.accent,p.selected) >= 4.5f)
        }
    }
}