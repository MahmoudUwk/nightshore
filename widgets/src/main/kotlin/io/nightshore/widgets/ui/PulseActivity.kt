package io.nightshore.widgets.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.PulseRepo
import io.nightshore.widgets.data.PulseSnapshot
import io.nightshore.widgets.render.Ink
import io.nightshore.widgets.render.PulseRender
import io.nightshore.widgets.widget.Refresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

/**
 * Real-time System Pulse monitor sheet: live CPU (per-core frequency), RAM, Battery, Power, and
 * Temperature with smooth spring-damped animations and a live scrolling oscilloscope waveform.
 */
class PulseActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Ink.load(this)
        setContent { PulseSheet(onDismiss = { finish() }) }
    }

    companion object {
        fun intent(ctx: Context): Intent =
            Intent(ctx, PulseActivity::class.java).setData(Uri.parse("nightshore://pulse"))
    }
}

@Composable
private fun PulseSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val fahrenheit = remember { Prefs(ctx).fahrenheit }
    var snap by remember { mutableStateOf(PulseRepo.latest(ctx)) }
    val cpuWave = remember { mutableStateListOf<Float>().apply { addAll(snap.cpuHistory.map { it.toFloat() }.ifEmpty { listOf(snap.cpuPct.toFloat()) }) } }
    val ramWave = remember { mutableStateListOf<Float>().apply { add(snap.ramPct.toFloat()) } }
    var ramExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(ramExpanded) {
        val fresh = withContext(Dispatchers.IO) { PulseRepo.sample(ctx, recordHistory = false, includeRamDetail = ramExpanded) }
        snap = fresh
        while (true) {
            delay(1200L)
            val next = withContext(Dispatchers.IO) { PulseRepo.sample(ctx, recordHistory = false, includeRamDetail = ramExpanded) }
            snap = next
            cpuWave += next.cpuPct.toFloat()
            ramWave += next.ramPct.toFloat()
            while (cpuWave.size > 32) cpuWave.removeAt(0)
            while (ramWave.size > 32) ramWave.removeAt(0)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            Refresher.scope.launch {
                PulseRepo.sample(ctx, recordHistory = true)
                Refresher.redrawPulse(ctx)
            }
        }
    }

    val infinite = rememberInfiniteTransition(label = "pulse")
    val beaconPhase by infinite.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "beacon",
    )
    val chargeSpin by infinite.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(5000, easing = LinearEasing), RepeatMode.Restart),
        label = "spin",
    )

    val thermalTint by animateColorAsState(Color(PulseRender.thermalColor(snap.thermalLevel)), tween(450), label = "therm")
    val batSweep by animateFloatAsState(snap.batteryPct / 100f, spring(stiffness = Spring.StiffnessLow), label = "bat")
    val cpuSmooth by animateFloatAsState(snap.cpuPct / 100f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "cpu")
    val ramSmooth by animateFloatAsState(snap.ramPct / 100f, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow), label = "ram")
    val powerSmooth by animateFloatAsState((snap.powerW / 25f).coerceIn(0.04f, 1f), spring(stiffness = Spring.StiffnessLow), label = "pwr")
    val tempSmooth by animateFloatAsState(((snap.tempC - 20f) / 28f).coerceIn(0.06f, 1f), spring(stiffness = Spring.StiffnessLow), label = "tmp")

    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(Ui.sheet)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.size(38.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Ui.accent.copy(alpha = 0.35f)))

            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // ── Masthead
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(18.dp)) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val live = if (snap.isCharging) Ui.cream else Ui.accent
                        drawCircle(live.copy(alpha = (1f - beaconPhase) * 0.65f), radius = size.minDimension * (0.18f + beaconPhase * 0.34f), center = c, style = Stroke(1.6.dp.toPx()))
                        drawCircle(live, radius = size.minDimension * 0.19f, center = c)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("System Pulse", color = Ui.text, fontSize = 26.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light)
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Ui.accent.copy(alpha = 0.12f))
                            .border(1.dp, Ui.accent.copy(alpha = 0.30f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("LIVE", color = Ui.accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, fontFamily = Ui.inter)
                    }
                }

                // ── Hero Battery Ring Card
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(Ui.card)
                        .border(1.dp, Ui.border, RoundedCornerShape(24.dp))
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val strokeW = 10.dp.toPx()
                            val pad = strokeW / 2f + 4.dp.toPx()
                            val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                            val tl = Offset(pad, pad)
                            drawArc(Ui.accent.copy(alpha = 0.14f), 0f, 360f, false, tl, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))
                            val sweep = (batSweep * 360f).coerceIn(8f, 360f)
                            val ringColor = if (snap.batteryPct <= 20 && !snap.isCharging) Color(0xFFFF8A7A) else Ui.accent
                            drawArc(ringColor, -90f, sweep, false, tl, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))
                            if (snap.isCharging) {
                                drawArc(Ui.cream.copy(alpha = 0.55f), chargeSpin, 42f, false, tl, arcSize, style = Stroke(strokeW * 0.45f, cap = StrokeCap.Round))
                            }
                            // Glowing tip orb
                            val rad = Math.toRadians((-90f + sweep).toDouble())
                            val r = arcSize.width / 2f
                            val cx = size.width / 2f + r * cos(rad).toFloat()
                            val cy = size.height / 2f + r * sin(rad).toFloat()
                            drawCircle(Ui.cream.copy(alpha = 0.28f), 8.dp.toPx(), Offset(cx, cy))
                            drawCircle(Ui.cream, 3.8.dp.toPx(), Offset(cx, cy))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${snap.batteryPct}%", color = Ui.text, fontSize = 30.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light, style = Ui.tnum)
                            Text(if (snap.pluggedLabel.isNotEmpty()) snap.pluggedLabel else "Battery", color = Ui.text2, fontSize = 10.5.sp, fontFamily = Ui.inter)
                        }
                    }
                    Spacer(Modifier.width(20.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Battery", color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter)
                        Text(
                            snap.batteryStatus,
                            color = if (snap.isCharging) Ui.cream else Ui.text,
                            fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${String.format("%.2f V", snap.voltageV)}  \u00B7  ${PulseRepo.formatPower(snap.powerW)}",
                            color = Ui.text2, fontSize = 13.sp, style = Ui.tnum,
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(thermalTint))
                            Text(
                                "${PulseRepo.formatTemp(snap.tempC, fahrenheit)}  \u00B7  ${snap.thermalLabel}",
                                color = thermalTint, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, style = Ui.tnum,
                            )
                        }
                    }
                }

                // ── 2x2 Live Telemetry Grid
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PulseTile(
                        title = "CPU scaling",
                        value = "${snap.cpuPct}%",
                        sub = "${snap.cores.size} cores \u00B7 ${String.format("%.1f GHz", snap.peakGhz)}",
                        progress = cpuSmooth,
                        accent = Ui.accent,
                        modifier = Modifier.weight(1f),
                    )
                    PulseTile(
                        title = "RAM",
                        value = "${snap.ramPct}%",
                        sub = String.format("%.1f of %.1f GB", snap.ramUsedGb, snap.ramTotalGb),
                        progress = ramSmooth,
                        accent = Ui.accent,
                        badge = if (ramExpanded) "Hide \u25B4" else "Detail \u25BE",
                        onClick = { ramExpanded = !ramExpanded },
                        modifier = Modifier.weight(1f),
                    )
                }
                AnimatedVisibility(
                    visible = ramExpanded,
                    enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(200)),
                    exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut(tween(150)),
                ) {
                    RamBreakdownCard(snap, onOpenSystem = { openSystemMemory(ctx) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PulseTile(
                        title = "Temperature",
                        value = PulseRepo.formatTemp(snap.tempC, fahrenheit),
                        sub = snap.thermalLabel,
                        progress = tempSmooth,
                        accent = thermalTint,
                        valueColor = if (snap.thermalLevel >= 2) thermalTint else Ui.text,
                        modifier = Modifier.weight(1f),
                    )
                    PulseTile(
                        title = "Battery power",
                        value = PulseRepo.formatPower(snap.powerW),
                        sub = if (snap.isCharging) "Charging input" else "Active draw",
                        progress = powerSmooth,
                        accent = if (snap.isCharging) Ui.cream else Ui.accent,
                        valueColor = if (snap.isCharging) Ui.cream else Ui.text,
                        modifier = Modifier.weight(1f),
                    )
                }

                // ── 8-Core Live CPU Equalizer Card
                if (snap.cores.isNotEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(Ui.card)
                            .border(1.dp, Ui.border, RoundedCornerShape(22.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("CPU cores", color = Ui.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
                            Spacer(Modifier.weight(1f))
                            Text("Peak ${String.format("%.2f GHz", snap.peakGhz)}", color = Ui.accent, fontSize = 12.sp, style = Ui.tnum)
                        }
                        Row(Modifier.fillMaxWidth().height(72.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                            snap.cores.forEach { core ->
                                val barFrac by animateFloatAsState(
                                    core.ratio.coerceIn(0.10f, 1f),
                                    spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow),
                                    label = "core${core.index}",
                                )
                                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Ui.accent.copy(alpha = 0.11f)),
                                        contentAlignment = Alignment.BottomCenter,
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .fillMaxHeight(barFrac)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(
                                                            if (core.ratio > 0.72f) Ui.cream else Ui.accent,
                                                            Ui.accent.copy(alpha = 0.45f),
                                                        ),
                                                    ),
                                                ),
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text("C${core.index}", color = Ui.text2, fontSize = 9.5.sp, style = Ui.tnum)
                                }
                            }
                        }
                    }
                }

                // ── Live Real-Time Oscilloscope Waveform (CPU + RAM)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Ui.card)
                        .border(1.dp, Ui.border, RoundedCornerShape(22.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Live activity", color = Ui.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
                        Spacer(Modifier.weight(1f))
                        LegendDot(Ui.accent, "CPU ${snap.cpuPct}%")
                        Spacer(Modifier.width(12.dp))
                        LegendDot(Ui.cream, "RAM ${snap.ramPct}%")
                    }
                    Canvas(Modifier.fillMaxWidth().height(92.dp)) {
                        val w = size.width
                        val h = size.height
                        // Subtle reference lines (50% and baseline)
                        drawLine(Ui.accent.copy(alpha = 0.12f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), 1.dp.toPx())
                        drawLine(Ui.accent.copy(alpha = 0.18f), Offset(0f, h - 1f), Offset(w, h - 1f), 1.dp.toPx())

                        fun drawTrace(pts: List<Float>, color: Color, fillArea: Boolean) {
                            if (pts.size < 2) return
                            val n = pts.size
                            val xs = FloatArray(n) { w * it / (n - 1) }
                            val ys = FloatArray(n) { h - 4.dp.toPx() - (pts[it].coerceIn(0f, 100f) / 100f) * (h - 10.dp.toPx()) }
                            val path = Path().apply {
                                moveTo(xs[0], ys[0])
                                for (i in 1 until n) {
                                    val mx = (xs[i - 1] + xs[i]) / 2f
                                    cubicTo(mx, ys[i - 1], mx, ys[i], xs[i], ys[i])
                                }
                            }
                            if (fillArea) {
                                val area = Path().apply {
                                    addPath(path)
                                    lineTo(xs[n - 1], h)
                                    lineTo(xs[0], h)
                                    close()
                                }
                                drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0f))))
                            }
                            drawPath(path, color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
                            drawCircle(color.copy(alpha = 0.25f), 6.dp.toPx(), Offset(xs[n - 1], ys[n - 1]))
                            drawCircle(color, 3.dp.toPx(), Offset(xs[n - 1], ys[n - 1]))
                        }

                        drawTrace(ramWave.toList(), Ui.cream.copy(alpha = 0.85f), fillArea = false)
                        drawTrace(cpuWave.toList(), Ui.accent, fillArea = true)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, color = Ui.text2, fontSize = 11.5.sp, style = Ui.tnum)
    }
}

@Composable
private fun RamBreakdownCard(snap: PulseSnapshot, onOpenSystem: () -> Unit) {
    val d = snap.ramDetail
    val total = snap.ramTotalGb.coerceAtLeast(0.1f)
    val cApps = Ui.accent
    val cCache = Color(0xFF7CE3C3)
    val cKernel = Color(0xFFC7A8FA)
    val cSwap = Ui.cream

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Ui.card)
            .border(1.dp, Ui.accent.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Memory breakdown", color = Ui.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
            Spacer(Modifier.weight(1f))
            Text(String.format("%.1f GB free", d.availGb), color = Ui.accent, fontSize = 12.sp, style = Ui.tnum)
        }
        // Segmented live memory bar (Apps + File cache + Kernel over Total)
        Canvas(Modifier.fillMaxWidth().height(9.dp)) {
            val r = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(Ui.accent.copy(alpha = 0.14f), cornerRadius = r)
            val wApps = (size.width * (d.appsGb / total)).coerceIn(0f, size.width)
            val wCache = (size.width * (d.cacheGb / total)).coerceIn(0f, (size.width - wApps).coerceAtLeast(0f))
            val wKernel = (size.width * (d.kernelGb / total)).coerceIn(0f, (size.width - wApps - wCache).coerceAtLeast(0f))
            if (wApps > 1f) drawRoundRect(cApps, Offset.Zero, Size(wApps, size.height), r)
            if (wCache > 1f) drawRect(cCache, Offset(wApps, 0f), Size(wCache, size.height))
            if (wKernel > 1f) drawRect(cKernel, Offset(wApps + wCache, 0f), Size(wKernel, size.height))
        }
        RamRow(cApps, "App memory", "Active process heaps & stacks", String.format("%.2f GB", d.appsGb))
        RamRow(cCache, "File & app cache", "Instant-reclaimable memory", String.format("%.2f GB", d.cacheGb))
        RamRow(cKernel, "Kernel & drivers", "Slab, page tables, stacks", String.format("%.2f GB", d.kernelGb))
        if (d.swapTotalGb > 0.05f) {
            RamRow(cSwap, "ZRAM swap", "Compressed memory pool", String.format("%.2f / %.1f GB", d.swapUsedGb, d.swapTotalGb))
        }
        Text(
            "GrapheneOS & Android isolate per-app RAM from third-party apps for privacy. Open Android\u2019s system monitor for individual apps.",
            color = Ui.text2, fontSize = 11.5.sp, lineHeight = 16.sp, fontFamily = Ui.inter,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(Ui.accent.copy(alpha = 0.14f))
                .border(1.dp, Ui.accent.copy(alpha = 0.35f), RoundedCornerShape(50))
                .clickable(onClick = onOpenSystem)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Open Android app memory", color = Ui.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
        }
    }
}

@Composable
private fun RamRow(dot: Color, title: String, sub: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Ui.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter)
            Text(sub, color = Ui.text2, fontSize = 11.sp, fontFamily = Ui.inter)
        }
        Text(value, color = Ui.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, style = Ui.tnum)
    }
}

private fun openSystemMemory(ctx: Context) {
    val candidates = listOf(
        Intent("android.settings.MEMORY_CARD_SETTINGS"),
        Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        Intent(android.provider.Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS),
        Intent(android.provider.Settings.ACTION_SETTINGS),
    )
    for (i in candidates) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (i.resolveActivity(ctx.packageManager) != null) {
            runCatching { ctx.startActivity(i) }.onSuccess { return }
        }
    }
}

@Composable
private fun PulseTile(
    title: String,
    value: String,
    sub: String,
    progress: Float,
    accent: Color,
    valueColor: Color = Ui.text,
    badge: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Ui.card)
            .border(1.dp, if (badge != null) Ui.accent.copy(alpha = 0.35f) else Ui.border, RoundedCornerShape(20.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
            if (badge != null) {
                Text(badge, color = Ui.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter)
            }
        }
        Text(value, color = valueColor, fontSize = 26.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light, style = Ui.tnum)
        Text(sub, color = Ui.text2, fontSize = 11.5.sp, fontFamily = Ui.inter, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(5.dp)) {
            val r = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(accent.copy(alpha = 0.16f), cornerRadius = r)
            drawRoundRect(accent, size = Size((size.width * progress.coerceIn(0.06f, 1f)), size.height), cornerRadius = r)
        }
    }
}
