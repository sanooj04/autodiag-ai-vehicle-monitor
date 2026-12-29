package com.autodiagi.vehiclemonitor.vehiclehealth.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autodiagi.vehiclemonitor.ui.palette

enum class VehicleBodyStyle(val label: String) {
    SUV("SUV / Crossover"),
    SEDAN("Sedan"),
    HATCHBACK("Hatchback"),
    TRUCK("Pickup Truck"),
    COUPE("Coupe / Sport"),
    VAN("Van / MPV"),
    GENERIC("Vehicle")
}

fun detectVehicleBodyStyle(make: String?, model: String?): VehicleBodyStyle {
    val query = "${make.orEmpty()} ${model.orEmpty()}".lowercase()
    return when {
        query.contains("rav4") || query.contains("cr-v") || query.contains("crv") ||
            query.contains("suv") || query.contains("explorer") || query.contains("jeep") ||
            query.contains("tahoe") || query.contains("highlander") || query.contains("tucson") ||
            query.contains("sportage") || query.contains("outback") || query.contains("forester") ||
            query.contains("cx-") || query.contains("escape") || query.contains("rogue") -> VehicleBodyStyle.SUV

        query.contains("civic") || query.contains("camry") || query.contains("accord") ||
            query.contains("corolla") || query.contains("sedan") || query.contains("altima") ||
            query.contains("sonata") || query.contains("elantra") || query.contains("malibu") ||
            query.contains("fusion") || query.contains("jetta") || query.contains("passat") -> VehicleBodyStyle.SEDAN

        query.contains("golf") || query.contains("yaris") || query.contains("fit") ||
            query.contains("focus") || query.contains("hatch") || query.contains("prius") ||
            query.contains("mazda3") || query.contains("impreza") || query.contains("veloster") -> VehicleBodyStyle.HATCHBACK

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
    val accent = palette.accent
    val panel = palette.panel
    val text = palette.text

    Box(
        modifier = modifier.fillMaxWidth().height(160.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
            val w = size.width
            val h = size.height

            // Background subtle gradient card
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(panel, panel.copy(alpha = 0.8f))
                ),
                size = size
            )

            // Ground shadow
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent),
                    center = Offset(w / 2f, h * 0.85f),
                    radius = w * 0.4f
                ),
                topLeft = Offset(w * 0.1f, h * 0.75f),
                size = androidx.compose.ui.geometry.Size(w * 0.8f, h * 0.2f)
            )

            val bodyColor = Brush.horizontalGradient(
                colors = listOf(accent, accent.copy(alpha = 0.7f), accent.copy(alpha = 0.85f))
            )
            val windowColor = Color(0xFF0F172A).copy(alpha = 0.85f)
            val wheelColor = Color(0xFF1E293B)
            val rimColor = Color(0xFF94A3B8)

            when (bodyStyle) {
                VehicleBodyStyle.SUV -> drawSuv(w, h, bodyColor, windowColor, wheelColor, rimColor)
                VehicleBodyStyle.SEDAN -> drawSedan(w, h, bodyColor, windowColor, wheelColor, rimColor)
                VehicleBodyStyle.HATCHBACK -> drawHatchback(w, h, bodyColor, windowColor, wheelColor, rimColor)
                VehicleBodyStyle.TRUCK -> drawTruck(w, h, bodyColor, windowColor, wheelColor, rimColor)
                VehicleBodyStyle.COUPE -> drawCoupe(w, h, bodyColor, windowColor, wheelColor, rimColor)
                VehicleBodyStyle.VAN -> drawVan(w, h, bodyColor, windowColor, wheelColor, rimColor)
                VehicleBodyStyle.GENERIC -> drawSedan(w, h, bodyColor, windowColor, wheelColor, rimColor)
            }
        }

        Text(
            text = "${bodyStyle.label} • AI Vector Illustration",
            color = text.copy(alpha = 0.6f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
        )
    }
}

private fun DrawScope.drawSedan(w: Float, h: Float, bodyBrush: Brush, windowColor: Color, wheelColor: Color, rimColor: Color) {
    val path = Path().apply {
        moveTo(w * 0.15f, h * 0.65f)
        lineTo(w * 0.22f, h * 0.55f)
        lineTo(w * 0.38f, h * 0.35f)
        lineTo(w * 0.65f, h * 0.35f)
        lineTo(w * 0.82f, h * 0.50f)
        lineTo(w * 0.88f, h * 0.65f)
        lineTo(w * 0.15f, h * 0.65f)
        close()
    }
    drawPath(path, bodyBrush, style = Fill)
    drawPath(path, Color.White.copy(alpha = 0.3f), style = Stroke(width = 2f))

    val winPath = Path().apply {
        moveTo(w * 0.40f, h * 0.38f)
        lineTo(w * 0.63f, h * 0.38f)
        lineTo(w * 0.77f, h * 0.50f)
        lineTo(w * 0.38f, h * 0.50f)
        close()
    }
    drawPath(winPath, windowColor, style = Fill)

    drawWheel(w * 0.30f, h * 0.65f, w * 0.08f, wheelColor, rimColor)
    drawWheel(w * 0.72f, h * 0.65f, w * 0.08f, wheelColor, rimColor)
}

private fun DrawScope.drawSuv(w: Float, h: Float, bodyBrush: Brush, windowColor: Color, wheelColor: Color, rimColor: Color) {
    val path = Path().apply {
        moveTo(w * 0.15f, h * 0.65f)
        lineTo(w * 0.20f, h * 0.50f)
        lineTo(w * 0.35f, h * 0.30f)
        lineTo(w * 0.75f, h * 0.30f)
        lineTo(w * 0.85f, h * 0.45f)
        lineTo(w * 0.85f, h * 0.65f)
        close()
    }
    drawPath(path, bodyBrush, style = Fill)
    drawPath(path, Color.White.copy(alpha = 0.3f), style = Stroke(width = 2f))

    val winPath = Path().apply {
        moveTo(w * 0.37f, h * 0.33f)
        lineTo(w * 0.73f, h * 0.33f)
        lineTo(w * 0.81f, h * 0.45f)
        lineTo(w * 0.35f, h * 0.45f)
        close()
    }
    drawPath(winPath, windowColor, style = Fill)

    drawWheel(w * 0.30f, h * 0.65f, w * 0.09f, wheelColor, rimColor)
    drawWheel(w * 0.70f, h * 0.65f, w * 0.09f, wheelColor, rimColor)
}

private fun DrawScope.drawHatchback(w: Float, h: Float, bodyBrush: Brush, windowColor: Color, wheelColor: Color, rimColor: Color) {
    val path = Path().apply {
        moveTo(w * 0.15f, h * 0.65f)
        lineTo(w * 0.22f, h * 0.55f)
        lineTo(w * 0.38f, h * 0.35f)
        lineTo(w * 0.68f, h * 0.35f)
        lineTo(w * 0.80f, h * 0.65f)
        close()
    }
    drawPath(path, bodyBrush, style = Fill)
    drawPath(path, Color.White.copy(alpha = 0.3f), style = Stroke(width = 2f))

    val winPath = Path().apply {
        moveTo(w * 0.40f, h * 0.38f)
        lineTo(w * 0.66f, h * 0.38f)
        lineTo(w * 0.75f, h * 0.55f)
        lineTo(w * 0.38f, h * 0.55f)
        close()
    }
    drawPath(winPath, windowColor, style = Fill)

    drawWheel(w * 0.30f, h * 0.65f, w * 0.08f, wheelColor, rimColor)
    drawWheel(w * 0.70f, h * 0.65f, w * 0.08f, wheelColor, rimColor)
}

private fun DrawScope.drawTruck(w: Float, h: Float, bodyBrush: Brush, windowColor: Color, wheelColor: Color, rimColor: Color) {
    val path = Path().apply {
        moveTo(w * 0.15f, h * 0.65f)
        lineTo(w * 0.22f, h * 0.52f)
        lineTo(w * 0.38f, h * 0.35f)
        lineTo(w * 0.58f, h * 0.35f)
        lineTo(w * 0.62f, h * 0.52f)
        lineTo(w * 0.88f, h * 0.52f)
        lineTo(w * 0.88f, h * 0.65f)
        close()
    }
    drawPath(path, bodyBrush, style = Fill)
    drawPath(path, Color.White.copy(alpha = 0.3f), style = Stroke(width = 2f))

    val winPath = Path().apply {
        moveTo(w * 0.40f, h * 0.38f)
        lineTo(w * 0.56f, h * 0.38f)
        lineTo(w * 0.60f, h * 0.50f)
        lineTo(w * 0.38f, h * 0.50f)
        close()
    }
    drawPath(winPath, windowColor, style = Fill)

    drawWheel(w * 0.30f, h * 0.65f, w * 0.09f, wheelColor, rimColor)
    drawWheel(w * 0.75f, h * 0.65f, w * 0.09f, wheelColor, rimColor)
}

private fun DrawScope.drawCoupe(w: Float, h: Float, bodyBrush: Brush, windowColor: Color, wheelColor: Color, rimColor: Color) {
    val path = Path().apply {
        moveTo(w * 0.15f, h * 0.65f)
        lineTo(w * 0.22f, h * 0.58f)
        lineTo(w * 0.38f, h * 0.38f)
        lineTo(w * 0.62f, h * 0.38f)
        lineTo(w * 0.82f, h * 0.55f)
        lineTo(w * 0.88f, h * 0.65f)
        close()
    }
    drawPath(path, bodyBrush, style = Fill)
    drawPath(path, Color.White.copy(alpha = 0.3f), style = Stroke(width = 2f))

    val winPath = Path().apply {
        moveTo(w * 0.40f, h * 0.41f)
        lineTo(w * 0.60f, h * 0.41f)
        lineTo(w * 0.75f, h * 0.52f)
        lineTo(w * 0.38f, h * 0.52f)
        close()
    }
    drawPath(winPath, windowColor, style = Fill)

    drawWheel(w * 0.30f, h * 0.65f, w * 0.08f, wheelColor, rimColor)
    drawWheel(w * 0.72f, h * 0.65f, w * 0.08f, wheelColor, rimColor)
}

private fun DrawScope.drawVan(w: Float, h: Float, bodyBrush: Brush, windowColor: Color, wheelColor: Color, rimColor: Color) {
    val path = Path().apply {
        moveTo(w * 0.18f, h * 0.65f)
        lineTo(w * 0.25f, h * 0.35f)
        lineTo(w * 0.78f, h * 0.35f)
        lineTo(w * 0.85f, h * 0.65f)
        close()
    }
    drawPath(path, bodyBrush, style = Fill)
    drawPath(path, Color.White.copy(alpha = 0.3f), style = Stroke(width = 2f))

    val winPath = Path().apply {
        moveTo(w * 0.32f, h * 0.40f)
        lineTo(w * 0.75f, h * 0.40f)
        lineTo(w * 0.75f, h * 0.55f)
        lineTo(w * 0.30f, h * 0.55f)
        close()
    }
    drawPath(winPath, windowColor, style = Fill)

    drawWheel(w * 0.32f, h * 0.65f, w * 0.08f, wheelColor, rimColor)
    drawWheel(w * 0.72f, h * 0.65f, w * 0.08f, wheelColor, rimColor)
}

private fun DrawScope.drawWheel(cx: Float, cy: Float, radius: Float, wheelColor: Color, rimColor: Color) {
    drawCircle(color = wheelColor, radius = radius, center = Offset(cx, cy))
    drawCircle(color = rimColor, radius = radius * 0.55f, center = Offset(cx, cy))
    drawCircle(color = wheelColor, radius = radius * 0.2f, center = Offset(cx, cy))
}
