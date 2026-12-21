package io.nightshore.widgets.render

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.PulseRepo
import io.nightshore.widgets.data.PulseSnapshot
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TimeFmt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Live system telemetry widget: Battery %, charging power, temperature, RAM, and per-core CPU scaling,
 * drawn in Nightshore's glass/floating aesthetic with a live breathing beacon and charging shimmer.
 */
object PulseRender {
    private const val CORAL = 0xFFFF8A7A.toInt()

    fun thermalColor(level: Int): Int = when {
        level >= 3 -> CORAL
        level == 2 -> Ink.CREAM
        else -> Ink.ACCENT
    }

    fun render(ctx: Context, w: Float, h: Float, style: Style, snap: PulseSnapshot): Rendered {
        val p = Pane(ctx, w, h, style)
        p.background()
        val prefs = Prefs(ctx)
        val fahrenheit = prefs.fahrenheit
        val live = prefs.pulseLive
        if (h < 118f) compact(p, snap, fahrenheit, live)
        else full(p, snap, fahrenheit, live)
        val desc = "System Pulse, battery ${snap.batteryPct} percent ${snap.batteryStatus}, " +
            "CPU ${snap.cpuPct} percent, RAM ${snap.ramPct} percent, " +
            "temperature ${PulseRepo.formatTemp(snap.tempC, fahrenheit)}"
        return p.done(desc, Act.Pulse)
    }

    /** Single-row compact telemetry strip. */
    private fun compact(p: Pane, snap: PulseSnapshot, fahrenheit: Boolean, live: Boolean) {
        val pad = p.pad
        val cy = p.h / 2f
        val liveColor = if (snap.isCharging) Ink.CREAM else Ink.ACCENT
        // Left: beacon + big battery % + status + slim bar
        val dotX = pad + 6f
        p.c.drawCircle(dotX, cy - 11f, 2.3f, p.fill(liveColor))
        p.fx(FxKind.BEACON, dotX - 9f, cy - 20f, 18f, 18f, liveColor, always = true)

        // Top-right mini LIVE toggle switch so compact mode is visibly toggleable too
        liveSwitch(p, p.w - pad, 12f, live, snap.isCharging, compact = true)

        val pctP = p.tp(30f, Ink.TEXT, 320, display = true)
        val pctStr = "${snap.batteryPct}%"
        p.text(pctStr, pad + 13f, cy + 5f, pctP)
        val leftW = max(84f, 13f + pctP.measureText(pctStr) + 6f)
        val sub = if (snap.isCharging && snap.powerW >= 0.1f) "${snap.batteryStatus} \u00B7 ${PulseRepo.formatPower(snap.powerW)}"
        else if (live) "LIVE \u00B7 ${snap.batteryStatus}" else snap.batteryStatus
        p.text(p.fit(sub, p.tp(10f, if (live && !snap.isCharging) Ink.ACCENT else p.text2, 560), leftW), pad, cy + 19f,
            p.tp(10f, if (live && !snap.isCharging) Ink.ACCENT else p.text2, 560))

        // Compact battery bar under left block
        val barY = cy + 25f
        val barW = leftW - 4f
        if (barY + 3.5f < p.h - 3f) {
            drawBar(p, pad, barY, barW, 3.5f, snap.batteryPct / 100f, if (snap.batteryPct <= 20) CORAL else Ink.ACCENT, snap.isCharging)
        }

        // Right: 3 clean columns (CPU, RAM, TEMP)
        val x0 = pad + leftW + 10f
        val x1 = p.w - pad
        val metrics = listOf(
            Triple("${snap.cpuPct}%", "CPU", snap.cpuPct / 100f to Ink.ACCENT),
            Triple("${snap.ramPct}%", "RAM", snap.ramPct / 100f to Ink.ACCENT),
            Triple(PulseRepo.formatTemp(snap.tempC, fahrenheit), "TEMP", ((snap.tempC - 20f) / 28f).coerceIn(0.08f, 1f) to thermalColor(snap.thermalLevel)),
        )
        val colW = (x1 - x0) / metrics.size
        val valP = p.tp(14.5f, Ink.TEXT, 620)
        val lblP = p.tp(9.5f, p.text2, 600, spacing = 0.08f)
        for ((i, m) in metrics.withIndex()) {
            val cx = x0 + colW * (i + 0.5f)
            valP.color = if (i == 2 && snap.thermalLevel >= 2) m.third.second else Ink.TEXT
            p.text(m.first, cx, cy - 1f, valP, Paint.Align.CENTER)
            p.text(m.second, cx, cy + 12f, lblP, Paint.Align.CENTER)
            val bw = (colW - 14f).coerceAtLeast(18f)
            drawMiniBar(p, cx - bw / 2f, cy + 18f, bw, 3f, m.third.first, m.third.second)
        }
    }

    /** Standard 2-row and expanded 3+ row System Pulse card. */
    private fun full(p: Pane, snap: PulseSnapshot, fahrenheit: Boolean, live: Boolean) {
        val pad = p.pad
        val top = if (p.style == Style.TRANSPARENT) 5f else 12f
        val fmt = TimeFmt(p.ctx, TimeFmt.displayZone(p.ctx))
        val liveColor = if (snap.isCharging) Ink.CREAM else Ink.ACCENT

        // ── Masthead: beacon + title on left, time + LIVE toggle switch + refresh button on right
        val btn = 22f
        val headY = top + btn / 2f
        val rx = p.w - pad - btn / 2f
        val refreshHitLeft = rx - btn / 2f - 3f
        refreshButton(p, rx, headY, btn)
        p.hit(refreshHitLeft, 0f, btn + pad + 3f, top + btn + 12f, Act.PulseRefresh)

        val switchRight = rx - btn / 2f - 7f
        val switchLeft = liveSwitch(p, switchRight, headY, live, snap.isCharging, compact = false)
        val swHitLeft = switchLeft - 6f
        p.hit(swHitLeft, 0f, refreshHitLeft - swHitLeft, top + btn + 12f, Act.PulseToggleLive)

        val dotX = pad + 7f
        p.c.drawCircle(dotX, headY, 2.4f, p.fill(liveColor))
        p.fx(FxKind.BEACON, dotX - 10f, headY - 10f, 20f, 20f, liveColor, always = true)

        val titleP = p.tp(12.5f, Ink.TEXT, 640)
        val titleX = pad + 18f
        p.text("System Pulse", titleX, headY + 4.4f, titleP)
        val timeP = p.tp(10f, p.text2, 480)
        val timeStr = fmt.time(snap.sampledAt)
        val roomForTime = switchLeft - 8f - (titleX + titleP.measureText("System Pulse") + 6f)
        if (timeP.measureText(timeStr) <= roomForTime) {
            p.text(timeStr, switchLeft - 7f, headY + 4.0f, timeP, Paint.Align.RIGHT)
        }

        // ── Hero battery % + status + live CPU micro-sparkline
        val heroY = top + btn + 10f
        val pctP = p.tp(40f, Ink.TEXT, 300, display = true)
        val pctStr = "${snap.batteryPct}%"
        p.text(pctStr, pad, heroY + 32f, pctP)
        val pctW = pctP.measureText(pctStr)
        val stX = pad + pctW + 10f
        val stColor = if (snap.isCharging) Ink.CREAM else p.text2
        p.text(snap.batteryStatus, stX, heroY + 17f, p.tp(13f, stColor, 580))
        val detailLine = buildString {
            if (snap.powerW >= 0.05f) append(PulseRepo.formatPower(snap.powerW))
            if (snap.voltageV > 0.1f) {
                if (isNotEmpty()) append("  \u00B7  ")
                append(String.format("%.2fV", snap.voltageV))
            }
        }
        if (detailLine.isNotEmpty()) {
            p.text(detailLine, stX, heroY + 31.5f, p.tp(10.5f, p.text2, 460))
        }

        // Right-side micro CPU sparkline if there's room
        val sparkLeft = max(stX + 86f, p.w * 0.64f)
        val sparkRight = p.w - pad
        if (sparkRight - sparkLeft >= 54f && snap.cpuHistory.size >= 2) {
            drawMicroSparkline(p, snap.cpuHistory, RectF(sparkLeft, heroY + 3f, sparkRight, heroY + 33f))
        }

        // ── Full-width battery progress bar (with charging shimmer)
        val barY = heroY + 44f
        val barH = 7f
        val barColor = if (snap.batteryPct <= 20 && !snap.isCharging) CORAL else Ink.ACCENT
        drawBar(p, pad, barY, p.w - 2 * pad, barH, snap.batteryPct / 100f, barColor, snap.isCharging)

        // ── 4-column live telemetry metrics (CPU, RAM, Temp, Power)
        val expanded = p.h >= 212f
        val gridTop = barY + barH + 14f
        val gridBottom = if (expanded) gridTop + 52f else p.h - (if (p.style == Style.TRANSPARENT) 5f else 12f)
        val gridCy = (gridTop + gridBottom) / 2f

        val cols = listOf(
            Metric("CPU", "${snap.cpuPct}%", snap.cpuPct / 100f, Ink.ACCENT, Ink.TEXT),
            Metric("RAM", "${snap.ramPct}%", snap.ramPct / 100f, Ink.ACCENT, Ink.TEXT),
            Metric("Temp", PulseRepo.formatTemp(snap.tempC, fahrenheit), ((snap.tempC - 20f) / 28f).coerceIn(0.08f, 1f),
                thermalColor(snap.thermalLevel), if (snap.thermalLevel >= 2) thermalColor(snap.thermalLevel) else Ink.TEXT),
            Metric("Power", PulseRepo.formatPower(snap.powerW), (snap.powerW / 25f).coerceIn(0.06f, 1f),
                if (snap.isCharging) Ink.CREAM else Ink.ACCENT, if (snap.isCharging) Ink.CREAM else Ink.TEXT),
        )
        val innerW = p.w - 2 * pad
        val weights = floatArrayOf(0.22f, 0.22f, 0.31f, 0.25f)
        val valP = p.tp(15.5f, Ink.TEXT, 640)
        val lblP = p.tp(10.5f, p.text2, 480)
        var x = pad
        for ((i, m) in cols.withIndex()) {
            val colW = innerW * weights[i]
            valP.color = m.textColor
            p.text(m.value, x, gridCy - 2f, valP)
            p.text(m.label, x, gridCy + 12.5f, lblP)
            drawMiniBar(p, x, gridCy + 19f, (colW - 12f).coerceAtLeast(22f), 3f, m.fill, m.barColor)
            x += colW
        }

        // ── Expanded 3+ row band: 8-core CPU frequency equalizer + RAM GB / thermal detail
        if (expanded) {
            val divY = gridBottom + 8f
            if (!p.floating) p.c.drawLine(pad, divY, p.w - pad, divY, p.stroke(Ink.a(Ink.ACCENT, 0.13f), 0.8f, shadow = false))
            val exTop = divY + 10f
            val exBottom = p.h - (if (p.style == Style.TRANSPARENT) 5f else 12f)
            if (exBottom - exTop >= 36f) {
                val midX = p.w * 0.54f
                // Left: per-core CPU bars
                p.text(
                    "${snap.cores.size} CORES  \u00B7  ${String.format("%.1f GHz", snap.peakGhz)}",
                    pad, exTop + 9f, p.tp(9.5f, Ink.ACCENT, 660, spacing = 0.08f),
                )
                val eqTop = exTop + 16f
                val eqH = (exBottom - eqTop - 2f).coerceAtLeast(16f)
                val cores = snap.cores
                if (cores.isNotEmpty()) {
                    val eqW = midX - pad - 14f
                    val gap = 4f
                    val bw = ((eqW - gap * (cores.size - 1)) / cores.size).coerceIn(4f, 14f)
                    for ((idx, core) in cores.withIndex()) {
                        val bx = pad + idx * (bw + gap)
                        p.c.drawRoundRect(RectF(bx, eqTop, bx + bw, eqTop + eqH), bw / 2f, bw / 2f, p.fill(Ink.a(Ink.ACCENT, 0.14f)))
                        val fh = (eqH * max(0.14f, core.ratio)).coerceAtMost(eqH)
                        val barTint = if (core.ratio > 0.72f) Ink.CREAM else Ink.ACCENT
                        p.c.drawRoundRect(RectF(bx, eqTop + eqH - fh, bx + bw, eqTop + eqH), bw / 2f, bw / 2f, p.fill(barTint))
                    }
                }
                // Right: RAM GB + Thermal state + Plugged source
                val rx0 = midX + 2f
                p.text("MEMORY", rx0, exTop + 9f, p.tp(9.5f, p.text2, 650, spacing = 0.08f))
                p.text(
                    String.format("%.1f / %.1f GB", snap.ramUsedGb, snap.ramTotalGb),
                    rx0, exTop + 24f, p.tp(13f, Ink.TEXT, 580),
                )
                val thermDetail = buildString {
                    append(snap.thermalLabel)
                    if (snap.pluggedLabel.isNotEmpty()) append("  \u00B7  ${snap.pluggedLabel}")
                }
                p.text(thermDetail, rx0, exTop + 40f, p.tp(11f, thermalColor(snap.thermalLevel), 540))
            }
        }
    }

    private class Metric(val label: String, val value: String, val fill: Float, val barColor: Int, val textColor: Int)

    private fun drawBar(p: Pane, x: Float, y: Float, w: Float, h: Float, frac: Float, color: Int, charging: Boolean) {
        val r = h / 2f
        p.c.drawRoundRect(RectF(x, y, x + w, y + h), r, r, p.fill(Ink.a(color, if (p.floating) 0.24f else 0.16f)))
        val fw = (w * frac.coerceIn(0.03f, 1f)).coerceAtLeast(h)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                x, y, x + fw, y,
                Ink.a(color, 0.80f),
                if (charging) Ink.CREAM else color,
                Shader.TileMode.CLAMP,
            )
        }
        p.c.drawRoundRect(RectF(x, y, x + fw, y + h), r, r, fillPaint)
        if (charging && fw > 24f) {
            p.fx(FxKind.SHIMMER, x, y, fw, h, 0xFFFFFFFF.toInt(), always = true)
        }
    }

    private fun drawMiniBar(p: Pane, x: Float, y: Float, w: Float, h: Float, frac: Float, color: Int) {
        val r = h / 2f
        p.c.drawRoundRect(RectF(x, y, x + w, y + h), r, r, p.fill(Ink.a(color, if (p.floating) 0.24f else 0.15f)))
        val fw = (w * frac.coerceIn(0.06f, 1f)).coerceAtLeast(h)
        p.c.drawRoundRect(RectF(x, y, x + fw, y + h), r, r, p.fill(Ink.a(color, 0.88f)))
    }

    private fun drawMicroSparkline(p: Pane, pts: List<Int>, r: RectF) {
        val n = pts.size
        if (n < 2) return
        val xs = FloatArray(n) { r.left + r.width() * it / (n - 1) }
        val ys = FloatArray(n) { r.bottom - 2f - (pts[it].coerceIn(0, 100) / 100f) * (r.height() - 4f) }
        val line = Path().apply {
            moveTo(xs[0], ys[0])
            for (i in 1 until n) {
                val mx = (xs[i - 1] + xs[i]) / 2f
                cubicTo(mx, ys[i - 1], mx, ys[i], xs[i], ys[i])
            }
        }
        val area = Path(line).apply { lineTo(xs[n - 1], r.bottom); lineTo(xs[0], r.bottom); close() }
        p.c.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, r.top, 0f, r.bottom, Ink.a(Ink.ACCENT, 0.30f), Ink.a(Ink.ACCENT, 0f), Shader.TileMode.CLAMP)
        })
        p.c.drawPath(line, p.stroke(Ink.ACCENT, 1.5f))
        p.c.drawCircle(xs[n - 1], ys[n - 1], 2.2f, p.fill(Ink.CREAM))
    }

    /** Unmistakable capsule toggle switch (track + sliding knob + LIVE label). Returns its left edge. */
    private fun liveSwitch(p: Pane, right: Float, cy: Float, live: Boolean, charging: Boolean, compact: Boolean): Float {
        val accent = if (charging) Ink.CREAM else Ink.ACCENT
        if (compact) {
            val trackW = 24f
            val trackH = 12f
            val trackX = right - trackW
            val trackY = cy - trackH / 2f
            val thumbR = 3.8f
            val thumbCx = if (live) right - 6f else trackX + 6f
            val tint = if (live) accent else p.text2
            val lblP = p.tp(8f, Ink.a(tint, if (live) 0.96f else 0.78f), 700, spacing = 0.08f)
            val lblW = lblP.measureText("LIVE")
            p.c.drawRoundRect(
                RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
                p.fill(Ink.a(tint, if (live) 0.28f else 0.12f)),
            )
            p.c.drawRoundRect(
                RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
                p.stroke(Ink.a(tint, if (live) 0.72f else 0.44f), 0.9f, shadow = false),
            )
            p.c.drawCircle(thumbCx, cy, thumbR, p.fill(if (live) accent else Ink.a(p.text2, 0.78f)))
            p.text("LIVE", trackX - 4f, cy + lblP.textSize * 0.355f, lblP, Paint.Align.RIGHT)
            val left = trackX - 4f - lblW
            p.hit(left - 6f, 0f, right - left + 12f, cy + 16f, Act.PulseToggleLive)
            return left
        }

        val trackH = 20f
        val thumbR = 6.5f
        val thumbPad = 3.5f
        val lblColor = if (live) accent else Ink.a(p.text2, 0.90f)
        val lblP = p.tp(9f, lblColor, 700, spacing = 0.06f)
        val lblW = lblP.measureText("LIVE")
        val trackW = thumbPad + thumbR * 2f + 4.5f + lblW + 6.5f
        val trackX = right - trackW
        val trackY = cy - trackH / 2f
        val tint = if (live) accent else p.text2
        p.c.drawRoundRect(
            RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
            p.fill(Ink.a(tint, if (live) (if (p.floating) 0.32f else 0.22f) else (if (p.floating) 0.15f else 0.10f))),
        )
        p.c.drawRoundRect(
            RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
            p.stroke(Ink.a(tint, if (live) 0.72f else 0.42f), 1.0f, shadow = false),
        )
        val thumbCx = if (live) right - thumbPad - thumbR else trackX + thumbPad + thumbR
        if (live) {
            p.c.drawCircle(thumbCx, cy, thumbR + 1.8f, p.fill(Ink.a(accent, 0.22f)))
            p.c.drawCircle(thumbCx, cy, thumbR, p.fill(accent))
            p.text("LIVE", trackX + 7f, cy + lblP.textSize * 0.355f, lblP, Paint.Align.LEFT)
        } else {
            p.c.drawCircle(thumbCx, cy, thumbR, p.fill(Ink.a(p.text2, 0.74f)))
            p.text("LIVE", right - 6.5f, cy + lblP.textSize * 0.355f, lblP, Paint.Align.RIGHT)
        }
        return trackX
    }

    private fun refreshButton(p: Pane, cx: Float, cy: Float, size: Float) {
        val r = size / 2f
        p.c.drawCircle(cx, cy, r, p.fill(Ink.a(Ink.ACCENT, if (p.floating) 0.20f else 0.12f)))
        p.c.drawCircle(cx, cy, r, p.stroke(Ink.a(Ink.ACCENT, 0.32f), 0.8f, shadow = false))
        val a = 4.5f
        p.c.drawArc(RectF(cx - a, cy - a, cx + a, cy + a), -35f, 285f, false, p.stroke(Ink.ACCENT, 1.5f, shadow = false))
        val end = Math.toRadians(250.0)
        val ex = cx + a * cos(end).toFloat()
        val ey = cy + a * sin(end).toFloat()
        val tx = -sin(end).toFloat()
        val ty = cos(end).toFloat()
        p.c.drawPath(Path().apply {
            moveTo(ex + tx * 3.2f, ey + ty * 3.2f)
            lineTo(ex - ty * 2.6f - tx * 0.7f, ey + tx * 2.6f - ty * 0.7f)
            lineTo(ex + ty * 2.6f - tx * 0.7f, ey - tx * 2.6f - ty * 0.7f)
            close()
        }, p.fill(Ink.ACCENT))
    }
}
