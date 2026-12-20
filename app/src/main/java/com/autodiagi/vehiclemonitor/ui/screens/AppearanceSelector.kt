package com.autodiagi.vehiclemonitor.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autodiagi.vehiclemonitor.ui.Appearance
import com.autodiagi.vehiclemonitor.ui.LocalAppearance
import com.autodiagi.vehiclemonitor.ui.palette

@Composable
internal fun AppearanceSelector() {
    val selection = LocalAppearance.current
    Card(colors = CardDefaults.cardColors(containerColor = palette.panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Appearance", color = palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().selectableGroup().clip(RoundedCornerShape(14.dp))
                .background(palette.background).padding(4.dp)) {
                for (mode in Appearance.entries) {
                    val active = selection.mode == mode
                    val ink = if (active) palette.accent else palette.muted
                    val icon = when (mode) {
                        Appearance.DARK -> Icons.Default.DarkMode
                        Appearance.LIGHT -> Icons.Default.LightMode
                        Appearance.AUTOMATIC -> Icons.Default.BrightnessAuto
                    }
                    Column(Modifier.weight(if (mode == Appearance.AUTOMATIC) 1.4f else 1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (active) palette.selected else palette.background)
                        .selectable(selected = active, role = Role.RadioButton) { selection.choose(mode) }
                        .padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
                        Text(mode.label, color = ink, fontSize = 13.sp, textAlign = TextAlign.Center,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
            Text("Automatic follows your phone’s theme, including the landscape cluster.",
                color = palette.muted, fontSize = 12.sp)
        }
    }
}