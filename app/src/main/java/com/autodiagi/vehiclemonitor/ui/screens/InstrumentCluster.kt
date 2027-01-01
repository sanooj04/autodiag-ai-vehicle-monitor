package com.autodiagi.vehiclemonitor.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.autodiagi.vehiclemonitor.analysis.*
import com.autodiagi.vehiclemonitor.obd.transport.ConnectionState
import com.autodiagi.vehiclemonitor.service.*
import com.autodiagi.vehiclemonitor.ui.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.*

internal data class ClusterValue(val value: Float, val held: Boolean, val pid: String, val measuredAt: Long = 0L)

// Display only. Never write modeled consumption into trip evidence or recorded samples.
private fun ObdServiceState.airflowEstimate(now: Long): TimedSensorReading? {
    if (!petrolProfile) return null
    fun row(pid: String) = readings.values.firstOrNull { it.reading.pid == pid && it.quality == "valid" &&
        it.reading.value.isFinite() && now - it.elapsedRealtimeMillis <= 10000 }
    val rpm = row("010C")?.takeIf { it.reading.value > 0 } ?: return null
    fun paired(pid: String) = row(pid)?.takeIf { it.ecuId == rpm.ecuId &&
        abs(it.elapsedRealtimeMillis - rpm.elapsedRealtimeMillis) <= 3000 }
    val airFlow = row("0110")
    val status = readings["Fuel system 1"] ?: row("0103")
    if (airFlow != null && com.autodiagi.vehiclemonitor.service.runningForMaf(airFlow, status, rpm)) {
        val rate = FuelEstimator.litersPerHourFromMaf(airFlow.reading.value.toDouble()) ?: return null
        return airFlow.copy(reading = airFlow.reading.copy(pid = "EST-FUEL", value = rate.toFloat(), unit = "L/h"),
            quality = "estimated_assumption")
    }
    if (airFlow != null && "0103" in supportedPids) return null
    val mixture = paired("0103")
    if ("0103" in supportedPids && mixture?.reading?.value != 2f) return null
    val maf = paired("0110")
    val source = maf ?: paired("010B") ?: return null
    val grams = maf?.reading?.value?.toDouble() ?: run {
        if ("0110" in supportedPids || "015E" in supportedPids) return null
        val liters = displacementLiters ?: return null
        val air = paired("010F") ?: return null
        // Four-stroke speed-density approximation, 80% volumetric efficiency.
        val kelvin = air.reading.value + 273.15
        source.reading.value * liters * rpm.reading.value * 0.80 * 1000 / (120 * 287.05 * kelvin)
    }
    val rate = FuelEstimator.litersPerHourFromMaf(grams)?.toFloat() ?: return null
    return source.copy(reading = source.reading.copy(pid = "EST-FUEL", value = rate, unit = "L/h"),
        quality = "estimated_assumption")
}

internal fun ObdServiceState.clusterValues(now: Long): Map<String, ClusterValue> {
    if (connectionState != ConnectionState.ECU_CONNECTED) return emptyMap()
    val fallback = airflowEstimate(now)
    val rows = readings.values.filterNot { it.reading.pid == "EST-FUEL" && fallback != null &&
        fallback.elapsedRealtimeMillis > it.elapsedRealtimeMillis }.toMutableList()
    if (fallback != null && rows.none { it.reading.pid == "EST-FUEL" }) rows.add(fallback)
    val result = mutableMapOf<String, ClusterValue>()
    for (sample in rows) {
        val r = sample.reading
        val age = now - sample.elapsedRealtimeMillis
        if (age > 10000L || !r.value.isFinite() || (r.value < 0 && r.pid != "0105")) continue
        // Suppress small idle oscillations only. Preserve starts, stops, rapid changes and red zones.
        val tolerance = when (r.pid) {
            "010C" -> if (r.value in 400f..1500f) 100f else 0f
            "0142" -> 0.2f
            else -> 0f
        }
        val nearby = if (tolerance == 0f) emptyList() else
            readingHistory[r.name].orEmpty().asReversed().takeWhile {
                it.ecuId == sample.ecuId && sample.elapsedRealtimeMillis - it.elapsedRealtimeMillis in 0..2000L &&
                    abs(it.reading.value - r.value) <= tolerance
            }
        val shown = if (nearby.size > 1) nearby.map { it.reading.value }.average().toFloat() else r.value
        result[r.pid] = ClusterValue(shown, age > 5000L, r.pid)
    }
    if (result["010C"]?.value == 0f) return result
    val speed = result["010D"] ?: return result
    val speeds = readings.values.first { it.reading.pid == speed.pid }
    val speedHistory = readingHistory[speeds.reading.name].orEmpty()
    val lastOtherMode = speedHistory.lastOrNull { (it.reading.value == 0f) != (speed.value == 0f) }
    val boundary = lastOtherMode?.let { other ->
        speedHistory.firstOrNull { it.elapsedRealtimeMillis > other.elapsedRealtimeMillis }?.elapsedRealtimeMillis
            ?: speeds.elapsedRealtimeMillis
    } ?: Long.MIN_VALUE
    val flow = listOfNotNull(result["015E"], result["EST-FUEL"]).filter { candidate ->
        val row = rows.first { it.reading.pid == candidate.pid }
        val mixture = readings.values.firstOrNull { it.reading.pid == "0103" }
        val compatible = candidate.pid != "EST-FUEL" || mixture == null ||
            (mixture.reading.value == 2f && mixture.ecuId == row.ecuId &&
                abs(mixture.elapsedRealtimeMillis - row.elapsedRealtimeMillis) <= 10000)
        compatible && row.elapsedRealtimeMillis >= boundary &&
            (abs(speeds.elapsedRealtimeMillis - row.elapsedRealtimeMillis) <= 2500 ||
                speedHistory.any { it.elapsedRealtimeMillis >= boundary &&
                    abs(it.elapsedRealtimeMillis - row.elapsedRealtimeMillis) <= 2500 })
    }.minByOrNull { if (it.held) 1 else 0 } ?: return result
    if (flow.value <= 0f) return result
    val latest = rows.first { it.reading.pid == flow.pid }
    // Never blend fuel rates across a stop/start or a change of source.
    val rates = readingHistory[latest.reading.name].orEmpty().asReversed().takeWhile {
        latest.elapsedRealtimeMillis - it.elapsedRealtimeMillis in 0..4000L &&
            it.ecuId == latest.ecuId && it.elapsedRealtimeMillis >= boundary && it.reading.value.isFinite() && it.reading.value > 0f
    }
    if (latest.elapsedRealtimeMillis < boundary) return result
    val mean = when {
        rates.isEmpty() -> flow.value
        latest === fallback && rates.first().reading.pid == "0110" ->
            FuelEstimator.litersPerHourFromMaf(rates.map { it.reading.value }.average())?.toFloat() ?: flow.value
        latest === fallback -> flow.value * rates.map { it.reading.value }.average().toFloat() / rates.first().reading.value
        else -> rates.map { it.reading.value }.average().toFloat()
    }
    val matchedSpeed = if (abs(speeds.elapsedRealtimeMillis - latest.elapsedRealtimeMillis) <= 2500)
        speed.value else speedHistory.filter { it.elapsedRealtimeMillis >= boundary }
            .minByOrNull { abs(it.elapsedRealtimeMillis - latest.elapsedRealtimeMillis) }?.reading?.value ?: return result
    val display = FuelDisplayCalculator.calculate(matchedSpeed.toDouble(), mean.toDouble(), flow.pid == "EST-FUEL")
    val value = when (display) {
        is FuelDisplay.ConsumptionRate -> display.litersPerHour
        is FuelDisplay.Economy -> display.kilometersPerLiter
        else -> return result
    }
    result["fuel"] = flow.copy(value = value.toFloat(), measuredAt = minOf(latest.elapsedRealtimeMillis, speeds.elapsedRealtimeMillis), held = flow.held || speed.held ||
        abs(speeds.elapsedRealtimeMillis - latest.elapsedRealtimeMillis) > 2500)
    return result
}

internal data class FuelMemory(val idle: Boolean, val reading: ClusterValue)

internal fun fuelToDisplay(values: Map<String, ClusterValue>, previous: FuelMemory?, now: Long): FuelMemory? {
    val idle = values["010D"]?.let { it.value == 0f } ?: return null
    if (values["010C"]?.value == 0f || values["015E"]?.value == 0f) return null
    val current = values["fuel"]
    if (current != null) return FuelMemory(idle, current)
    if (previous == null || idle != previous.idle || now - previous.reading.measuredAt > 30000L) return null
    return previous.copy(reading = previous.reading.copy(held = true))
}

@Composable
private fun stableCluster(state: ObdServiceState, now: Long): Map<String, ClusterValue> {
    val values = remember(state, now) { state.clusterValues(now) }
    var previous by remember(state.vehicleId, state.connectionState) { mutableStateOf<FuelMemory?>(null) }
    val shown = fuelToDisplay(values, previous, now)
    SideEffect { previous = shown }
    return if (shown == null) values - "fuel" else values + ("fuel" to shown.reading)
}

@Composable
internal fun InstrumentCluster(state: ObdServiceState, now: Long, open: (String) -> Unit) {
    val values = stableCluster(state, now)
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Panel, palette.gaugeEnd)), shape)
        .border(1.dp, Edge, shape).padding(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val at = android.os.SystemClock.elapsedRealtime()
        val lamps = computeClusterLamps(state, values, at)
        if (lamps.anyVisible) {
            ClusterWarningRow(lamps, 1f, Modifier.align(Alignment.CenterHorizontally))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SignatureDial(GaugeScale.Engine, "RPM", values["010C"], Modifier.weight(1f), palette.rpm) { open("010C") }
            SignatureDial(GaugeScale.Speed, "km/h", values["010D"], Modifier.weight(1.65f), Electric) { open("010D") }
            SignatureDial(GaugeScale.Coolant, "°C", values["0105"], Modifier.weight(1f), palette.coolant) { open("0105") }
        }
        val fuel = values["fuel"]
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
            Readout("ECU voltage", values["0142"], "V", Modifier.weight(1f)) { open("0142") }
            Readout(if (fuel?.pid == "EST-FUEL") "Fuel · est." else "Fuel", fuel,
                if (values["010D"]?.value == 0f) "L/h" else "km/L", Modifier.weight(1f)) {
                fuel?.let { reading ->
                    val pid = if (reading.pid != "EST-FUEL" || state.readings.values.any { it.reading.pid == "EST-FUEL" })
                        reading.pid else if ("0110" in state.supportedPids) "0110" else "010B"
                    open(pid)
                }
            }
        }
    }
}

internal enum class GaugeScale(val maximum: Float, val limit: Float) {
    Speed(240f, 120f), Engine(8000f, 6500f), Coolant(140f, 105f);

    fun high(data: ClusterValue?) = data != null && !data.held && data.value >= limit
    fun redSegment(index: Int) = index * maximum >= limit * SEGMENTS

    companion object {
        // All three thresholds fall exactly on segment boundaries.
        const val SEGMENTS = 32
    }
}

private val HighReading: Color @Composable get() = palette.critical

@Composable
private fun SignatureDial(scale: GaugeScale, unit: String, data: ClusterValue?, modifier: Modifier,
    accent: Color, open: () -> Unit) {
    val main = scale == GaugeScale.Speed
    val high = scale.high(data)
    val ink = when {
        data == null || data.held -> MutedText
        high -> HighReading
        else -> accent
    }
    Column(modifier.clickable(onClickLabel = "Open ${scale.name} history", onClick = open).padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(when {
            high -> "HIGH"
            data?.held == true -> "Last"
            else -> scale.name
        }, color = if (high) HighReading else MutedText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        GaugeFace(scale, data, accent, ink, Modifier.fillMaxWidth().padding(top = 6.dp).aspectRatio(1.8f))
        Text(data?.value?.roundToInt()?.toString() ?: "—", color = ink,
            fontSize = if (main) 38.sp else 21.sp, fontWeight = FontWeight.Bold)
        Text(unit, color = MutedText, fontSize = 12.sp)
    }
}

@Composable
private fun Readout(title: String, data: ClusterValue?, unit: String, modifier: Modifier, open: () -> Unit) {
    Column(modifier.fillMaxHeight().background(Electric.copy(alpha = .065f), RoundedCornerShape(14.dp))
        .clickable(enabled = data != null, onClickLabel = "Open $title history", onClick = open).padding(10.dp)) {
        Text(title + if (data?.held == true) " · last" else "", color = MutedText, fontSize = 12.sp)
        Text(if (data == null) "—" else "%.1f %s".format(data.value, unit),
            color = if (data == null || data.held) MutedText else Electric, fontWeight = FontWeight.Bold, fontSize = 18.sp)
    }
}

@Composable
internal fun ClusterFavorites(samples: List<TimedSensorReading>, connected: Boolean,
    initiallyExpanded: Boolean, select: (TimedSensorReading) -> Unit, unpin: (String) -> Unit) {
    if (samples.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("★ Favourites · " + samples.size, color = Electric, fontWeight = FontWeight.Bold)
            Text(if (expanded) "Collapse −" else "Expand +", color = MutedText)
        }
        if (expanded) samples.forEach { sample ->
            TelemetryReadingCard(sample, connected, true, { select(sample) }, { unpin(sample.reading.pid) })
        }
    }
}
@Composable
private fun GaugeFace(scale: GaugeScale, data: ClusterValue?, accent: Color, ink: Color, modifier: Modifier) {
    val high = scale.high(data)
    val progress by animateFloatAsState(((data?.value ?: 0f) / scale.maximum).coerceIn(0f, 1f),
        tween(280), label = scale.name)
    val dialColors = palette
    Canvas(modifier) {
        val radius = min(size.width * .45f, size.height / 1.2f)
        val hub = Offset(size.width / 2, size.height / 2 + radius * .5f)
        val origin = hub - Offset(radius, radius)
        val bounds = Size(2 * radius, 2 * radius)
        fun point(t: Float, length: Float): Offset {
            val angle = PI * (1 + t)
            return hub + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * (radius * length)
        }
        drawArc(ink.copy(alpha = .10f), 180f, 180f, false, origin, bounds, style = Stroke(radius * .18f))
        val count = GaugeScale.SEGMENTS
        for (i in 0 until count) {
            val t = i.toFloat() / count
            val red = scale.redSegment(i)
            val active = data != null && t < progress
            val tint = when {
                red -> if (active && high) dialColors.critical else dialColors.redZone
                !active -> dialColors.edge
                data?.held == true -> dialColors.muted
                else -> accent
            }
            drawArc(tint, 180f + 180f * t, 165f / count, false, origin, bounds, style = Stroke(radius * .075f))
        }
        for (i in 0..16) {
            val t = i / 16f
            drawLine(if (scale.redSegment(i * 2)) dialColors.critical else dialColors.muted,
                point(t, .86f), point(t, if (i % 4 == 0) .68f else .78f), radius * .018f)
        }
        if (data != null) {
            drawLine(ink.copy(alpha = .22f), hub, point(progress, .86f), radius * .12f, StrokeCap.Round)
            drawLine(ink, hub, point(progress, .86f), radius * .048f, StrokeCap.Round)
            drawCircle(ink, radius * .085f, hub)
            drawCircle(dialColors.panel, radius * .04f, hub)
        }
    }
}

internal fun clusterClockText(epochMillis: Long, zone: java.time.ZoneId, locale: java.util.Locale,
    use24Hour: Boolean): Pair<String, String> {
    val local = java.time.Instant.ofEpochMilli(epochMillis).atZone(zone)
    val date = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
        .withLocale(locale).format(local)
    val time = java.time.format.DateTimeFormatter.ofPattern(if (use24Hour) "HH:mm" else "h:mm a", locale)
        .format(local)
    return date to time
}

@Composable
private fun ClusterClock(font: Float, vehicle: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    fun readClock() = clusterClockText(System.currentTimeMillis(), java.time.ZoneId.systemDefault(),
        locale, android.text.format.DateFormat.is24HourFormat(context))
    var clock by remember(context, locale) { mutableStateOf(readClock()) }
    LaunchedEffect(context, locale) {
        while (true) {
            clock = readClock()
            kotlinx.coroutines.delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(clock.first, Modifier.weight(1f), color = MutedText, fontSize = (17 * font).sp,
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(vehicle, Modifier.weight(2f), color = palette.text, fontSize = (21 * font).sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(clock.second, Modifier.weight(1f), color = palette.text, fontSize = (22 * font).sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.End, maxLines = 1)
    }
}

internal fun ObdServiceState.milOn(now: Long): Boolean =
    connectionState == ConnectionState.ECU_CONNECTED && readings.values.any {
        it.reading.pid == "0101" && it.quality == "valid" && it.reading.unit == "boolean" &&
            it.reading.value == 1f && now - it.elapsedRealtimeMillis in 0..10_000L
    }

@Composable
private fun EngineLamp(scale: Float, modifier: Modifier = Modifier) {
    val ink = palette.critical
    Row(modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((7 * scale).dp)) {
        Canvas(Modifier.size((34 * scale).dp, (26 * scale).dp)) {
            val u = size.width / 34f
            val outline = Path().apply {
                moveTo(6*u, 9*u)
                lineTo(10*u, 9*u)
                lineTo(13*u, 6*u)
                lineTo(22*u, 6*u)
                lineTo(25*u, 10*u)
                lineTo(27*u, 10*u)
                lineTo(27*u, 13*u)
                lineTo(30*u, 10*u)
                lineTo(32*u, 10*u)
                lineTo(32*u, 22*u)
                lineTo(30*u, 22*u)
                lineTo(27*u, 19*u)
                lineTo(25*u, 24*u)
                lineTo(14*u, 24*u)
                lineTo(10*u, 20*u)
                lineTo(6*u, 20*u)
                close()
            }
            drawPath(outline, ink.copy(alpha = .12f))
            drawPath(outline, ink, style = Stroke(2*u, join = StrokeJoin.Round))
            fun line(x: Float, y: Float, a: Float, b: Float) =
                drawLine(ink, Offset(x*u,y*u), Offset(a*u,b*u), 2*u, StrokeCap.Round)
            line(12f,2f,22f,2f)
            line(17f,2f,17f,6f)
            line(2f,10f,2f,19f)
            line(2f,15f,6f,15f)
            line(18f,11f,18f,16f)
            drawCircle(ink,1.2f*u,Offset(18*u,20*u))
        }
        Text("Check engine", color = ink, fontSize = (15 * scale).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

internal data class TankLevel(val percent: Double, val liters: Double?)

internal fun ObdServiceState.tankLevel(now: Long, profileId: String?, capacity: Double?): TankLevel? {
    if (connectionState != ConnectionState.ECU_CONNECTED || "012F" !in supportedPids) return null
    // Tank level is polled in the slower, rotating group. Never infer it from fuel rate.
    val row = readings.values.firstOrNull { it.reading.pid == "012F" } ?: return null
    if (row.quality != "valid" || now - row.elapsedRealtimeMillis !in 0L..15_000L) return null
    val percent = row.reading.value.toDouble().takeIf { it in 0.0..100.0 } ?: return null
    val matched = capacity?.takeIf { profileId != null && profileId == vehicleId }
    return TankLevel(percent, FuelEstimator.remainingLiters(percent, matched))
}

@Composable
internal fun LandscapeCluster() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val profiles by remember(context) {
        com.autodiagi.vehiclemonitor.data.AppDatabase.getDatabase(context).vehicleDao().getAllVehicleProfiles()
    }.collectAsStateWithLifecycle(emptyList())
    val rawState by ObdForegroundService.state.collectAsStateWithLifecycle()
    val profile = profiles.firstOrNull { it.isSelected }
    val state = rawState.forVehicle(profile?.id)
    val vehicle = profile?.let { listOf(it.make.trim(), it.model.trim()).filter(String::isNotEmpty).joinToString(" ") }
        .orEmpty().ifBlank { "AutoDiag" }
    var now by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(500)
            now = android.os.SystemClock.elapsedRealtime()
        }
    }
    val values = stableCluster(state, now)
    val fuel = values["fuel"]
    BoxWithConstraints(Modifier.fillMaxSize().background(
        Brush.verticalGradient(listOf(palette.sky, Night, palette.horizon))
    ).displayCutoutPadding()) {
        val factor = min(maxWidth.value / 740f, maxHeight.value / 340f)
        val font = factor / androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(Modifier.fillMaxSize().padding(horizontal = (20 * factor).dp, vertical = (12 * factor).dp),
            verticalArrangement = Arrangement.spacedBy((10 * factor).dp)) {
            ClusterClock(font, vehicle)
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy((14 * factor).dp)) {
                DrivingDial(GaugeScale.Engine, "RPM", values["010C"], palette.rpm, font, Modifier.weight(1f))
                DrivingDial(GaugeScale.Speed, "km/h", values["010D"], Electric, font, Modifier.weight(1.55f))
                DrivingDial(GaugeScale.Coolant, "°C", values["0105"], palette.coolant, font, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().height((66 * factor).dp),
                horizontalArrangement = Arrangement.spacedBy((14 * factor).dp)) {
                DrivingReading("ECU voltage", values["0142"], "V", font, Modifier.weight(1f))
                val at = android.os.SystemClock.elapsedRealtime()
                val remaining = state.tankLevel(at, profile?.id, profile?.fuelTankCapacityLiters?.toDouble())
                val lamps = computeClusterLamps(state, values, at)

                if (lamps.anyVisible || remaining != null) {
                    Column(Modifier.weight(1.2f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        if (lamps.anyVisible) ClusterWarningRow(lamps, font)
                        remaining?.let { tank ->
                            val liters = tank.liters?.let { " · %.1f L".format(it) }.orEmpty()
                            Text("Fuel %.1f%%".format(tank.percent) + liters, color = Electric,
                                fontSize = (13 * font).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
                DrivingReading(if (fuel?.pid == "EST-FUEL") "Fuel · est." else "Fuel usage", fuel,
                    if (values["010D"]?.value == 0f) "L/h" else "km/L", font, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().height((36 * factor).dp), horizontalArrangement = Arrangement.Center) {
                androidx.compose.material3.Button(
                    onClick = {
                        val intent = android.content.Intent(context, ObdForegroundService::class.java)
                            .setAction(ObdForegroundService.ACTION_TRIGGER_FREEZE_FRAME)
                        context.startService(intent)
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Electric, contentColor = Night),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Capture Freeze Frame Snapshot", fontSize = (13 * font).sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DrivingDial(scale: GaugeScale, unit: String, data: ClusterValue?, accent: Color,
    font: Float, modifier: Modifier) {
    val main = scale == GaugeScale.Speed
    val high = scale.high(data)
    val ink = when {
        data == null || data.held -> MutedText
        high -> HighReading
        else -> accent
    }
    val status = when {
        high -> " · HIGH"
        data?.held == true -> " · last"
        else -> ""
    }
    Column(modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(scale.name + status, color = if (high) ink else MutedText,
            fontWeight = FontWeight.Medium, fontSize = (16 * font).sp, maxLines = 1)
        GaugeFace(scale, data, accent, ink, Modifier.fillMaxWidth().weight(1f))
        Text(data?.value?.roundToInt()?.toString() ?: "—", color = ink, fontWeight = FontWeight.Bold,
            fontSize = ((if (main) 62 else 38) * font).sp, maxLines = 1)
        Text(unit, color = MutedText, fontSize = (16 * font).sp)
    }
}

@Composable
private fun DrivingReading(label: String, data: ClusterValue?, unit: String, font: Float, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxHeight().background(Panel, shape).border(1.dp, Edge, shape),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(label + if (data?.held == true) " · last" else "", color = MutedText, fontSize = (16 * font).sp)
        Text(if (data == null) "—" else "%.1f %s".format(data.value, unit),
            color = if (data == null || data.held) MutedText else Electric,
            fontSize = (26 * font).sp, fontWeight = FontWeight.Bold)
    }
}

private data class ClusterLampState(
    val milActive: Boolean,
    val isEco: Boolean,
    val isCoolantHigh: Boolean,
    val isVoltageLow: Boolean,
    val isVoltageHigh: Boolean,
    val isOilHigh: Boolean,
    val isShiftUp: Boolean
) {
    val anyVisible: Boolean
        get() = milActive || isEco || isCoolantHigh || isVoltageLow || isVoltageHigh || isOilHigh || isShiftUp
}

private fun computeClusterLamps(
    state: ObdServiceState,
    values: Map<String, ClusterValue>,
    at: Long
): ClusterLampState {
    val coolantTemp = values["0105"]?.value ?: 0f
    val voltage = values["0142"]?.value
    val speed = values["010D"]?.value ?: 0f
    val rpm = values["010C"]?.value ?: 0f
    val fuelVal = values["fuel"]?.value ?: 0f
    val oilTemp = values["015C"]?.value
    return ClusterLampState(
        milActive = state.milOn(at),
        isEco = speed > 20f && (fuelVal >= 12.0f || (speed > 40f && fuelVal > 0f && fuelVal < 5.0f)),
        isCoolantHigh = coolantTemp > 105f,
        isVoltageLow = voltage != null && voltage > 0f && voltage < 12.0f,
        isVoltageHigh = voltage != null && voltage > 15.0f,
        isOilHigh = oilTemp != null && oilTemp > 125f,
        isShiftUp = speed > 10f && rpm >= 2800f
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClusterWarningRow(lamps: ClusterLampState, font: Float, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (lamps.milActive) EngineLamp(font)
        if (lamps.isEco) ClusterLampBadge("ECO", Color(0xFF10B981), font)
        if (lamps.isShiftUp) ClusterLampBadge("SHIFT ↑", Electric, font)
        if (lamps.isCoolantHigh) ClusterLampBadge("TEMP HIGH", palette.critical, font)
        if (lamps.isOilHigh) ClusterLampBadge("OIL HIGH", palette.critical, font)
        if (lamps.isVoltageLow) ClusterLampBadge("LOW BATT", palette.warning, font)
        if (lamps.isVoltageHigh) ClusterLampBadge("OVER VOLT", palette.critical, font)
    }
}

@Composable
private fun ClusterLampBadge(label: String, color: Color, font: Float) {
    val scale = font.coerceIn(0.7f, 1.4f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(color.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
            .border(1.dp, color, RoundedCornerShape(8.dp))
            .padding(horizontal = (8 * scale).dp, vertical = (4 * scale).dp)
    ) {
        Text(label, color = color, fontSize = (13 * scale).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
