package com.autodiagi.vehiclemonitor.vehiclehealth.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autodiagi.vehiclemonitor.R
import com.autodiagi.vehiclemonitor.data.VehicleProfileEntity
import com.autodiagi.vehiclemonitor.ui.palette

enum class VehicleBodyStyle(val label: String, val drawableResId: Int) {
    SUV("SUV / Crossover", R.drawable.veh_suv),
    SEDAN("Sedan", R.drawable.veh_sedan),
    HATCHBACK("Hatchback", R.drawable.veh_hatchback),
    TRUCK("Pickup Truck", R.drawable.veh_truck),
    COUPE("Coupe / Sport", R.drawable.veh_coupe),
    VAN("Van / MPV", R.drawable.veh_van),
    GENERIC("Vehicle", R.drawable.veh_sedan)
}

fun resolveVehicleBodyStyle(profile: VehicleProfileEntity?): VehicleBodyStyle {
    if (profile == null) return VehicleBodyStyle.SEDAN
    val detected = detectVehicleBodyStyle(profile.make, profile.model)
    val storedStyle = profile.bodyStyle
    return if (storedStyle.isNotBlank() && storedStyle != "SEDAN") {
        runCatching { VehicleBodyStyle.valueOf(storedStyle) }.getOrNull() ?: detected
    } else {
        detected
    }
}

fun detectVehicleBodyStyle(make: String?, model: String?): VehicleBodyStyle {
    val query = "${make.orEmpty()} ${model.orEmpty()}".lowercase()
    return when {
        query.contains("rav4") || query.contains("cr-v") || query.contains("crv") ||
            query.contains("suv") || query.contains("explorer") || query.contains("jeep") ||
            query.contains("tahoe") || query.contains("highlander") || query.contains("tucson") ||
            query.contains("sportage") || query.contains("outback") || query.contains("forester") ||
            query.contains("cx-") || query.contains("escape") || query.contains("rogue") ||
            query.contains("defender") || query.contains("land rover") -> VehicleBodyStyle.SUV

        query.contains("golf") || query.contains("yaris") || query.contains("fit") ||
            query.contains("focus") || query.contains("hatch") || query.contains("prius") ||
            query.contains("i20") || query.contains("i10") || query.contains("polo") ||
            query.contains("mazda3") || query.contains("impreza") || query.contains("veloster") -> VehicleBodyStyle.HATCHBACK

        query.contains("civic") || query.contains("camry") || query.contains("accord") ||
            query.contains("corolla") || query.contains("sedan") || query.contains("altima") ||
            query.contains("sonata") || query.contains("elantra") || query.contains("malibu") ||
            query.contains("fusion") || query.contains("jetta") || query.contains("passat") -> VehicleBodyStyle.SEDAN

        query.contains("f-150") || query.contains("tacoma") || query.contains("tundra") ||
            query.contains("silverado") || query.contains("ram") || query.contains("truck") ||
            query.contains("ranger") || query.contains("colorado") -> VehicleBodyStyle.TRUCK

        query.contains("mustang") || query.contains("camaro") || query.contains("corvette") ||
            query.contains("coupe") || query.contains("sport") || query.contains("brz") ||
            query.contains("miata") || query.contains("challenger") -> VehicleBodyStyle.COUPE

        query.contains("van") || query.contains("sienna") || query.contains("odyssey") ||
            query.contains("caravan") || query.contains("transit") || query.contains("pacifica") -> VehicleBodyStyle.VAN

        else -> VehicleBodyStyle.SEDAN
    }
}

@Composable
fun VehicleBodyIllustration(
    modifier: Modifier = Modifier,
    bodyStyle: VehicleBodyStyle,
    vehicleTitle: String
) {
    val text = palette.text

    Card(
        colors = CardDefaults.cardColors(containerColor = palette.panel),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth().height(180.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(180.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = bodyStyle.drawableResId),
                contentDescription = "$vehicleTitle (${bodyStyle.label})",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp))
            )

            Text(
                text = "${bodyStyle.label} • Studio AI Graphic",
                color = text.copy(alpha = 0.85f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
            )
        }
    }
}
