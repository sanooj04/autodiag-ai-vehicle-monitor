package com.autodiagi.vehiclemonitor.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

internal enum class Appearance(val label: String) {
    DARK("Dark"), LIGHT("Light"), AUTOMATIC("Automatic");

    fun isDark(systemDark: Boolean) = this == DARK || (this == AUTOMATIC && systemDark)

    companion object {
        fun stored(value: String?) = entries.find { it.name == value } ?: DARK
    }
}

internal data class ThemeSelection(val mode: Appearance, val choose: (Appearance) -> Unit)
internal val LocalAppearance = staticCompositionLocalOf<ThemeSelection> { error("Missing AutoDiag theme") }

internal data class AutoPalette(
    val background: Color, val panel: Color, val text: Color, val muted: Color,
    val edge: Color, val accent: Color, val positive: Color, val warning: Color,
    val critical: Color, val redZone: Color, val rpm: Color, val coolant: Color,
    val selected: Color, val hero: Color, val heroBorder: Color, val gaugeEnd: Color,
    val sky: Color, val horizon: Color
)

internal val DarkPalette = AutoPalette(
    background = Color(0xFF080D16), panel = Color(0xFF151F2E), text = Color(0xFFF1F6FA),
    muted = Color(0xFFA5B6CB), edge = Color(0xFF293B52), accent = Color(0xFF43D9FA),
    positive = Color(0xFF35D9B1), warning = Color(0xFFF5C451), critical = Color(0xFFFF5267),
    redZone = Color(0xFFE34355), rpm = Color(0xFF68E5BD), coolant = Color(0xFF89BBFF),
    selected = Color(0xFF123F54), hero = Color(0xFF12384E), heroBorder = Color(0xFF24506A),
    gaugeEnd = Color(0xFF081421), sky = Color(0xFF102436), horizon = Color(0xFF091925)
)

internal val LightPalette = AutoPalette(
    background = Color(0xFFEDF2F7), panel = Color.White, text = Color(0xFF10243B),
    muted = Color(0xFF465971), edge = Color(0xFFB8CBDB), accent = Color(0xFF00549F),
    positive = Color(0xFF006449), warning = Color(0xFF834700), critical = Color(0xFFB10F2B),
    redZone = Color(0xFFCC203C), rpm = Color(0xFF00665F), coolant = Color(0xFF344EAB),
    selected = Color(0xFFD2E7FF), hero = Color(0xFFDCEEFF), heroBorder = Color(0xFFA2C7E7),
    gaugeEnd = Color(0xFFF5F9FD), sky = Color(0xFFFDFEFF), horizon = Color(0xFFE2EBF5)
)

internal val LocalPalette = staticCompositionLocalOf { DarkPalette }
internal val palette: AutoPalette @Composable get() = LocalPalette.current
internal val Night: Color @Composable get() = palette.background
internal val Panel: Color @Composable get() = palette.panel
internal val MutedText: Color @Composable get() = palette.muted
internal val Edge: Color @Composable get() = palette.edge
internal val Electric: Color @Composable get() = palette.accent