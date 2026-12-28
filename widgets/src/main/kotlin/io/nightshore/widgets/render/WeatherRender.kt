package io.nightshore.widgets.render

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import io.nightshore.widgets.data.Detail
import io.nightshore.widgets.data.Moon
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.Sky
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.data.Weather
import io.nightshore.widgets.data.WeatherRepo
import io.nightshore.widgets.data.deg
import io.nightshore.widgets.data.skyLabel
import io.nightshore.widgets.data.skyOf
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object WeatherRender {
    private const val HEAT = 0xFFF5A488.toInt()

    fun render(
        ctx: Context, w: Float, h: Float, style: Style, wx: Weather?, busy: Boolean, detail: Detail, now: Long,
        stripPreferred: Boolean = false, static: Boolean = false,
    ): Rendered {
        val p = Pane(ctx, w, h, style)
        val scenes = wx != null && !static && SkyRender.allowed(ctx)
        p.background(surface = !scenes)
        if (wx == null) {
            val missingLoc = WeatherRepo.target(ctx) == null
            when {
                missingLoc -> {
                    p.message("Set your location", "Tap to choose a city")
                    return p.done("Weather location not set", Act.PickLocation)
                }
                busy -> {
                    p.message("Fetching weather\u2026")
                    return p.done("Fetching weather", Act.Refresh)
                }
                else -> {
                    p.message("Weather unavailable", "Tap to try again")
                    return p.done("Weather unavailable", Act.Refresh)
                }
            }
        }
        val zone = TimeFmt.displayZone(ctx, wx.zone)
        val zoneOverride = TimeFmt.overrideZoneId(ctx, wx.zone)
        val showClock = if (stripPreferred) h >= 118f else h >= 205f
        val clockBand: ClockBand? = if (showClock) {
            val compact = h < 205f
            val topPad = if (style == Style.TRANSPARENT) 3f else 10f
            val bandH = if (compact) 48f else 54f
            val fmt = TimeFmt(ctx, zone)
            val sub = wx.sunSpan(now)?.let { (_, end, daylight) ->
                if (daylight) "Sunset ${fmt.time(end)}" else "Sunrise ${fmt.time(end)}"
            } ?: wx.place
            val band = ClockBand(p.pad, topPad, w - 2 * p.pad, bandH, if (compact) 34f else 40f, sub, zoneOverride)
            if (static) drawClockStatic(p, band, now, zone)
            val lineY = topPad + bandH + 5f
            drawDayLine(p, wx, now, p.pad, w - p.pad, lineY, zone)
            p.hit(0f, 0f, w, lineY + 4f, Act.Alarms)
            val bodyTop = lineY + 5f
            val bodyH = (h - bodyTop).coerceAtLeast(60f)
            if (compact || bodyH < 138f) {
                strip(p, wx, now, y0 = bodyTop, hgt = bodyH)
            } else {
                val hoursH = if (bodyH >= 245f) (bodyH * 0.25f).coerceIn(68f, 92f) else 0f
                p.band(bodyTop, bodyH) { full(p, wx, busy, detail, now, hoursH = hoursH, inBand = true) }
            }
            if (static) null else band
        } else {
            if (h < 118f) strip(p, wx, now) else full(p, wx, busy, detail, now)
            null
        }
        val sky = if (scenes) SkyRender.turns(wx, w, h, PictureBudget.perSize(ctx) - p.bitmap.width * p.bitmap.height, p.pad + 18f, if (h < 118f) h * 0.36f else if (showClock) 92f else 32f, now) else emptyList()
        return p.done("${wx.place}, ${deg(wx.temp)}, ${skyLabel(wx.code)}, feels like ${deg(wx.feels)}", Act.Hourly, clockBand, sky)
    }

    /** Static fallback of the expanded live TextClock header for previews & screenshots. */
    private fun drawClockStatic(p: Pane, band: ClockBand, now: Long, zone: ZoneId) {
        val zdt = Instant.ofEpochMilli(now).atZone(zone)
        val is24 = android.text.format.DateFormat.is24HourFormat(p.ctx)
        val timeStr = zdt.format(DateTimeFormatter.ofPattern(if (is24) "H:mm" else "h:mm", Locale.getDefault()))
        val ampm = if (is24) "" else zdt.format(DateTimeFormatter.ofPattern("a", Locale.getDefault())).uppercase(Locale.getDefault())
        val dateStr = zdt.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())).uppercase(Locale.getDefault())
        val cy = band.top + band.h / 2f
        val timeP = p.tp(band.timeSize, Ink.TEXT, 300, display = true)
        val timeBase = cy + band.timeSize * 0.35f
        p.text(timeStr, band.x, timeBase, timeP)
        if (ampm.isNotEmpty()) {
            val tw = timeP.measureText(timeStr)
            p.text(ampm, band.x + tw + 4.5f, timeBase - 2f, p.tp(10.5f, Ink.ACCENT, 650, spacing = 0.08f))
        }
        val rightX = band.x + band.w
        p.text(dateStr, rightX, cy - 1.5f, p.tp(12.5f, Ink.ACCENT, 650, spacing = 0.06f), Paint.Align.RIGHT)
        if (band.sub.isNotEmpty()) {
            p.text(band.sub, rightX, cy + 14f, p.tp(11f, p.text2, 480), Paint.Align.RIGHT)
        }
    }

    /** Subtle day-progress hairline with sunrise/sunset ticks and a pulsing Saturn-cream "now" dot. */
    private fun drawDayLine(p: Pane, wx: Weather, now: Long, x0: Float, x1: Float, y: Float, zone: ZoneId) {
        val start = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        fun fx(ms: Long) = ((ms - start) / 86_400_000f).coerceIn(0f, 1f)
        fun px(f: Float) = x0 + (x1 - x0) * f
        p.c.drawLine(x0, y, x1, y, p.stroke(Ink.a(Ink.ACCENT, 0.24f), 1.1f, shadow = false))
        wx.days.firstOrNull { it.sunset > start && it.sunrise < start + 86_400_000L }?.let { d ->
            p.c.drawLine(px(fx(d.sunrise)), y, px(fx(d.sunset)), y, p.stroke(Ink.a(Ink.CREAM, 0.45f), 1.1f, shadow = false))
            val tick = p.stroke(Ink.a(Ink.CREAM, 0.72f), 0.9f, shadow = false)
            p.c.drawLine(px(fx(d.sunrise)), y - 2.5f, px(fx(d.sunrise)), y + 2.5f, tick)
            p.c.drawLine(px(fx(d.sunset)), y - 2.5f, px(fx(d.sunset)), y + 2.5f, tick)
        }
        val f = fx(now)
        val nx = px(f)
        p.c.drawLine(x0, y, nx, y, p.stroke(Ink.ACCENT, 1.7f, shadow = false))
        if (!p.motionOn) p.c.drawCircle(nx, y, 5.2f, p.fill(Ink.a(Ink.CREAM, 0.24f)))
        p.c.drawCircle(nx, y, 2.6f, p.fill(Ink.CREAM))
        p.fx(FxKind.BEACON, nx - 10f, y - 10f, 20f, 20f, Ink.CREAM)
    }

    /** Subtle condition-aware animated vector overlay on the current-weather glyph. */
    private fun addWeatherFx(p: Pane, sky: Sky, isDay: Boolean, x: Float, y: Float, size: Float) {
        when {
            sky == Sky.CLEAR && isDay -> p.fx(FxKind.WX_SUN, x - 5f, y - 5f, size + 10f, size + 10f, Ink.CREAM)
            (sky == Sky.CLEAR || sky == Sky.PARTLY) && !isDay -> p.fx(FxKind.WX_STARS, x - 5f, y - 5f, size + 10f, size + 10f, Ink.CREAM)
            sky == Sky.RAIN || sky == Sky.DRIZZLE || sky == Sky.THUNDER -> p.fx(FxKind.WX_RAIN, x, y + 2f, size, size, Ink.RAIN)
            sky == Sky.SNOW -> p.fx(FxKind.WX_SNOW, x, y + 2f, size, size, Ink.TEXT)
        }
    }

    /**
     * One-row layout drawn into the band [y0, y0 + hgt]: glyph, temperature and status pill on the left
     * (tap = hourly sheet), forecast columns on the right (tap = flip between days and hours).
     */
    fun strip(p: Pane, wx: Weather, now: Long, y0: Float = 0f, hgt: Float = p.h, hourly: Boolean = Prefs(p.ctx).hourlyRow, flip: Boolean = true) {
        val pad = p.pad
        val fmt = TimeFmt(p.ctx, TimeFmt.displayZone(p.ctx, wx.zone))
        val g = 32f
        val tempP = p.tp(35f, Ink.TEXT, 300, display = true)
        val temp = deg(wx.temp)
        val stackH = 34f + 7f + 19f
        val top = y0 + ((hgt - stackH) / 2).coerceAtLeast(1f)
        val sky = skyOf(wx.code)
        Glyphs.weather(p, sky, wx.isDay, pad, top + 1f, g)
        addWeatherFx(p, sky, wx.isDay, pad, top + 1f, g)
        p.text(temp, pad + g + 7f, top + 29.5f, tempP)
        val pillW = statusPill(p, wx, now, fmt, pad, top + 41f)
        val leftW = max(g + 7f + tempP.measureText(temp), pillW)
        p.hit(0f, y0, pad + leftW + 6f, hgt, Act.Hourly)
        val vPad = if (p.style == Style.TRANSPARENT || hgt < 70f) 4f else 9f
        val fx0 = pad + leftW + 10f
        if (hourly) hours(p, wx, now, fmt, fx0, p.w - pad + 5f, y0 + vPad, y0 + hgt - vPad)
        else forecast(p, wx, now, fx0, p.w - pad + 5f, y0 + vPad, y0 + hgt - vPad)
        if (flip) p.hit(fx0 - 4f, y0, p.w - fx0 + 4f, hgt, Act.Flip)
    }

    /** "Snow at 4 PM" / "Rain until 6 PM" when precipitation starts or stops within six hours; otherwise null. */
    fun precipNote(wx: Weather, now: Long, fmt: TimeFmt): String? {
        fun wet(code: Int, pop: Int): Boolean {
            val falling = skyOf(code) in setOf(Sky.DRIZZLE, Sky.RAIN, Sky.SNOW, Sky.THUNDER)
            return (falling && pop >= 30) || pop >= 60
        }
        fun word(code: Int) = when (skyOf(code)) { Sky.SNOW -> "Snow"; Sky.THUNDER -> "Storm"; else -> "Rain" }
        val ahead = wx.hoursFrom(now).filter { it.at > now }.take(6)
        val wetNow = skyOf(wx.code) in setOf(Sky.DRIZZLE, Sky.RAIN, Sky.SNOW, Sky.THUNDER)
        return if (wetNow) ahead.firstOrNull { !wet(it.code, it.pop) }?.let { "${word(wx.code)} until ${fmt.hourLabel(it.at)}" }
        else ahead.firstOrNull { wet(it.code, it.pop) }?.let { "${word(it.code)} at ${fmt.hourLabel(it.at)}" }
    }

    /** Feels-like pill, replaced by a precipitation heads-up while one is relevant. Returns its width. */
    fun statusPill(p: Pane, wx: Weather, now: Long, fmt: TimeFmt, x: Float, y: Float): Float {
        // How old it is matters more than how it feels.
        if (wx.old) return p.pill("From ${fmt.dayTag(wx.fetchedAt, now).let { if (it.isEmpty()) "" else "$it " }}${fmt.time(wx.fetchedAt)}", x, y, 19f, p.tp(10.5f, Ink.CREAM, 600), Ink.CREAM)
        val note = precipNote(wx, now, fmt)
        return if (note != null) p.pill(note, x, y, 19f, p.tp(10.5f, 0xFFB5D2FF.toInt(), 600), Ink.RAIN)
        else p.pill("Feels like ${deg(wx.feels)}", x, y, 19f, p.tp(10.5f, Ink.ACCENT, 560))
    }

    /** Compact hourly row: every second hour for the next half day, with the rain chance under the temperature. */
    private fun hours(p: Pane, wx: Weather, now: Long, fmt: TimeFmt, x0: Float, x1: Float, y0: Float, y1: Float) {
        val all = wx.hoursFrom(now)
        val n = ((x1 - x0) / 29f).toInt().coerceIn(3, 7)
        val picks = (0 until n).mapNotNull { all.getOrNull(it * 2) }
        if (picks.isEmpty()) return
        val labelP = p.tp(9.5f, p.text2, 650, spacing = 0.06f)
        val tempP = p.tp(12f, Ink.TEXT, 560)
        val popP = p.tp(10f, Ink.RAIN, 560)
        val availH = y1 - y0
        val showPop = availH >= 54f && picks.any { it.pop >= 20 }
        val g = if (showPop) 17f else 19f
        val contentH = 8f + 5f + g + 5f + 9.5f + (if (showPop) 12.5f else 0f)
        val oy = y0 + ((availH - contentH) / 2).coerceAtLeast(0f)
        val colW = (x1 - x0) / picks.size
        for ((i, h) in picks.withIndex()) {
            val cx = x0 + colW * (i + 0.5f)
            labelP.color = if (i == 0) Ink.ACCENT else p.text2
            if (i == 0) {
                p.text("NOW", cx + 0.3f, oy + 8f, labelP, Paint.Align.CENTER)
            } else {
                // Hour in the label size, AM/PM set small beside it.
                val (num, suffix) = fmt.hourParts(h.at)
                val numP = p.tp(10.5f, p.text2, 650)
                val sufP = p.tp(6.8f, p.text2, 680, spacing = 0.03f)
                val numW = numP.measureText(num)
                val total = numW + (if (suffix.isEmpty()) 0f else 1.6f + sufP.measureText(suffix))
                p.text(num, cx - total / 2, oy + 8f, numP)
                if (suffix.isNotEmpty()) p.text(suffix, cx - total / 2 + numW + 1.6f, oy + 8f, sufP)
            }
            Glyphs.weather(p, skyOf(h.code), h.isDay, cx - g / 2, oy + 13f, g)
            val ty = oy + 13f + g + 5f + 9.5f
            p.text(deg(h.temp), cx, ty, tempP, Paint.Align.CENTER)
            if (showPop && h.pop >= 20) p.text("${h.pop}%", cx, ty + 12.5f, popP, Paint.Align.CENTER)
        }
    }

    /** Two-row layout: current conditions + sparkline/arc on top, the week underneath. */
    /** [hoursH] > 0 inserts a compact hourly row of that height between the caption and the week. */
    fun full(p: Pane, wx: Weather, busy: Boolean, detail: Detail, now: Long, hoursH: Float = 0f, inBand: Boolean = false) {
        val pad = p.pad
        val top = if (inBand) 4f else if (p.style == Style.TRANSPARENT) 6f else 13f
        val extra = (p.bh - 166f - hoursH).coerceAtLeast(0f)
        val fmt = TimeFmt(p.ctx, TimeFmt.displayZone(p.ctx, wx.zone))

        val g = 38f
        val sky = skyOf(wx.code)
        Glyphs.weather(p, sky, wx.isDay, pad, top, g)
        addWeatherFx(p, sky, wx.isDay, pad, top, g)
        val tempP = p.tp(45f, Ink.TEXT, 300, display = true)
        val temp = deg(wx.temp)
        p.text(temp, pad + g + 8f, top + 35.5f, tempP)
        val rowW = g + 8f + tempP.measureText(temp)
        val pillW = statusPill(p, wx, now, fmt, pad, top + 44f)
        val leftW = max(rowW, pillW)
        p.hit(0f, 0f, pad + leftW + 10f, top + 68f, Act.Hourly)

        // Right-hand panel
        // Grows with the widget, but only so far: a very tall chart would exaggerate small temperature changes.
        // The days below take the first of it, for their rain chance and range bars.
        val panelH = 64f + ((extra - 22f).coerceAtLeast(0f) * 0.7f).coerceAtMost(40f)
        val x0 = max(pad + leftW + 16f, p.w * 0.5f)
        val panel = RectF(x0, top, p.w - pad, top + panelH)
        if (panel.width() >= 84f) {
            if (detail == Detail.ARC) arc(p, wx, panel, now, fmt) else sparkline(p, wx, panel, now, fmt, labels = true)
        }

        // Caption line: place · condition on the left, wind or tonight's moon on the right
        val lineY = top + panelH + 15.5f
        val placeP = p.tp(12.5f, Ink.TEXT, 620)
        val condP = p.tp(12.5f, p.text2, 450)
        val cond = if (busy) "  \u00B7  Updating\u2026" else "  \u00B7  ${skyLabel(wx.code)}"
        p.text(wx.place, pad, lineY, placeP)
        val placeW = placeP.measureText(wx.place)
        p.text(p.fit(cond, condP, p.w - 2 * pad - placeW), pad + placeW, lineY, condP)
        val usedW = placeW + condP.measureText(cond)
        val rightP = p.tp(11f, p.text2, 450)
        val moon = Moon.at(now)
        val options = if (!wx.isDay) listOf("${moon.name}  \u00B7  ${(moon.lit * 100).roundToInt()}%", moon.name)
        else listOf("Wind ${wx.wind.roundToInt()} ${wx.windUnit}  \u00B7  ${wx.humidity}%", "Wind ${wx.wind.roundToInt()} ${wx.windUnit}")
        val room = p.w - 2 * pad - usedW - 14f - (if (!wx.isDay) 15f else 0f)
        options.firstOrNull { rightP.measureText(it) <= room }?.let { s ->
            p.text(s, p.w - pad, lineY - 0.5f, rightP, Paint.Align.RIGHT)
            if (!wx.isDay) Glyphs.moonDisc(p, p.w - pad - rightP.measureText(s) - 10f, lineY - 4.5f, 4.6f, moon)
        }

        val divY = lineY + 9f
        if (!p.floating) p.c.drawLine(pad, divY, p.w - pad, divY, p.stroke(Ink.a(Ink.ACCENT, 0.13f), 0.8f, shadow = false))
        var fy = divY + 4f
        if (hoursH > 0f) {
            hours(p, wx, now, fmt, pad - 4f, p.w - pad + 4f, fy, fy + hoursH - 6f)
            fy += hoursH
            if (!p.floating) p.c.drawLine(pad, fy - 2f, p.w - pad, fy - 2f, p.stroke(Ink.a(Ink.ACCENT, 0.13f), 0.8f, shadow = false))
            fy += 2f
        }
        forecast(p, wx, now, pad - 4f, p.w - pad + 4f, fy, p.bh - (if (p.style == Style.TRANSPARENT) 4f else 10f))
    }

    /** Evenly spaced day columns; drops to stacked hi/lo, then to fewer days, before any label could clip. */
    fun forecast(p: Pane, wx: Weather, now: Long, x0: Float, x1: Float, y0: Float, y1: Float) {
        val today = Instant.ofEpochMilli(now).atZone(TimeFmt.displayZone(p.ctx, wx.zone)).toLocalDate()
        var days = wx.days.filter { !it.date.isBefore(today) }.take(5)
        if (days.isEmpty()) return
        val labelP = p.tp(9.5f, p.text2, 650, spacing = 0.1f)
        val hiP = p.tp(12f, Ink.TEXT, 560)
        val loP = p.tp(12f, p.text2, 450)
        val gap = 4f
        fun inlineW() = days.maxOf { hiP.measureText(deg(it.hi)) + gap + loP.measureText(deg(it.lo)) }
        fun stackedW() = days.maxOf { max(hiP.measureText(deg(it.hi)), max(loP.measureText(deg(it.lo)), 23f)) }
        val fahrenheit = Prefs(p.ctx).fahrenheit
        val availH = y1 - y0
        // Two double-digit figures side by side need a slightly smaller size; that beats stacking them.
        var inline = listOf(12f, 11.4f, 10.7f).any { size ->
            hiP.textSize = size
            loP.textSize = size
            inlineW() + 5f <= (x1 - x0) / days.size
        }
        if (!inline) {
            hiP.textSize = 12f
            loP.textSize = 12f
            val fitDays = ((x1 - x0) / (stackedW() + 4f)).toInt().coerceIn(1, 5)
            days = days.take(fitDays)
            inline = availH < 54f && inlineW() + 5f <= (x1 - x0) / days.size
        }
        val textH = if (inline) 12f else 25f
        // What is left over goes to the rain chance first, then to a bar placing each day's range within the week's.
        val wet = days.any { it.pop >= 30 }
        val rainH = if (wet && inline && availH >= 8f + 5f + 18f + 5f + textH + 11.5f) 11.5f else 0f
        val barH = if (inline && availH >= 8f + 5f + 20f + 5f + textH + rainH + 9f + 6f) 9f else 0f
        val g = (availH - (8f + 5f + 5f + textH + rainH + barH)).coerceIn(17f, if (barH > 0f) 24f else 21f).let { if (!inline) min(it, 19f) else it }
        val contentH = 8f + 5f + g + 5f + textH + rainH + barH
        val oy = y0 + ((availH - contentH) / 2).coerceAtLeast(0f)
        val colW = (x1 - x0) / days.size
        val weekLo = days.minOf { it.lo }
        val weekHi = max(days.maxOf { it.hi }, weekLo + 1.0)
        for ((i, d) in days.withIndex()) {
            val cx = x0 + colW * (i + 0.5f)
            val label = d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase(Locale.getDefault()).take(3)
            if (d.date == today && availH >= contentH + 5f) {
                val cell = RectF(cx - colW / 2 + 1.5f, max(y0, oy - 6f), cx + colW / 2 - 1.5f, min(y1 + 3f, oy + contentH + 5f))
                p.c.drawRoundRect(cell, 11f, 11f, p.fill(Ink.a(Ink.ACCENT, if (p.floating) 0.16f else 0.09f)))
                p.c.drawRoundRect(cell, 11f, 11f, p.stroke(Ink.a(Ink.ACCENT, 0.26f), 0.8f, shadow = false))
            }
            labelP.color = if (d.date == today) Ink.ACCENT else p.text2
            // Letter-spacing adds trailing space; nudge so the caps sit optically centred.
            p.text(label, cx + labelP.textSize * 0.05f, oy + 8f, labelP, Paint.Align.CENTER)
            Glyphs.weather(p, skyOf(d.code), true, cx - g / 2, oy + 13f, g)
            val ty = oy + 13f + g + 5f + 9.5f
            if (inline) {
                val hi = deg(d.hi)
                val lo = deg(d.lo)
                val total = hiP.measureText(hi) + gap + loP.measureText(lo)
                p.text(hi, cx - total / 2, ty, hiP)
                p.text(lo, cx + total / 2, ty, loP, Paint.Align.RIGHT)
                if (barH > 0f) {
                    val bw = min(colW - 18f, 38f)
                    val bx = cx - bw / 2
                    val by = ty + 7.5f
                    fun at(t: Double) = bx + ((t - weekLo) / (weekHi - weekLo) * bw).toFloat()
                    p.c.drawLine(bx, by, bx + bw, by, p.stroke(Ink.a(Ink.ACCENT, 0.16f), 3f, shadow = false))
                    val a = at(d.lo)
                    val b = max(at(d.hi), a + 1f)
                    p.c.drawLine(a, by, b, by, p.stroke(Ink.TEXT, 3f, shadow = false).apply {
                        shader = LinearGradient(a, 0f, b, 0f, warmth(d.lo, fahrenheit), warmth(d.hi, fahrenheit), Shader.TileMode.CLAMP)
                    })
                }
                if (rainH > 0f && d.pop >= 30) p.text("${d.pop}%", cx, ty + barH + 11.5f, p.tp(9.8f, Ink.RAIN, 580), Paint.Align.CENTER)
            } else {
                p.text(deg(d.hi), cx, ty, hiP, Paint.Align.CENTER)
                p.text(deg(d.lo), cx, ty + 13f, loP, Paint.Align.CENTER)
            }
        }
    }

    /** Blue at freezing through the sun's cream at 20 degrees to coral in real heat: the same colour always means the same warmth. */
    private fun warmth(t: Double, fahrenheit: Boolean): Int {
        val c = (if (fahrenheit) (t - 32) / 1.8 else t).toFloat()
        return if (c <= 20f) androidx.core.graphics.ColorUtils.blendARGB(Ink.RAIN, Ink.CREAM, (c / 20f).coerceIn(0f, 1f))
        else androidx.core.graphics.ColorUtils.blendARGB(Ink.CREAM, HEAT, ((c - 20f) / 14f).coerceIn(0f, 1f))
    }

    /** Next 12 hours: smoothed temperature line over a fading fill, with rain-chance bars on the baseline. */
    fun sparkline(p: Pane, wx: Weather, r: RectF, now: Long, fmt: TimeFmt, labels: Boolean) {
        val hrs = wx.hoursFrom(now).take(13)
        if (hrs.size < 4) return
        val n = hrs.size
        val base = if (labels) r.bottom - 13f else r.bottom - 2f
        val plotTop = r.top + (if (labels) 13f else 5f)
        val plotBottom = base - 5f
        val lo = hrs.minOf { it.temp }
        val hi = hrs.maxOf { it.temp }
        val span = max(hi - lo, 2.5)
        val xs = FloatArray(n) { r.left + 4f + (r.width() - 8f) * it / (n - 1) }
        val ys = FloatArray(n) { (plotBottom - (hrs[it].temp - lo) / span * (plotBottom - plotTop)).toFloat() }

        val line = Path().apply {
            moveTo(xs[0], ys[0])
            for (i in 1 until n) {
                val mx = (xs[i - 1] + xs[i]) / 2
                cubicTo(mx, ys[i - 1], mx, ys[i], xs[i], ys[i])
            }
        }
        val area = Path(line).apply { lineTo(xs[n - 1], base); lineTo(xs[0], base); close() }
        p.c.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, plotTop, 0f, base, Ink.a(Ink.ACCENT, if (p.floating) 0.42f else 0.30f), Ink.a(Ink.ACCENT, 0f), Shader.TileMode.CLAMP)
        })
        // Rain chance: one bar per hour, height and strength both follow the probability.
        for (i in 0 until n) {
            val pop = hrs[i].pop
            if (pop < 10) continue
            val bh = 2f + pop / 100f * (if (labels) 13f else 9f)
            p.c.drawLine(xs[i], base - 0.8f, xs[i], base - bh, p.stroke(Ink.a(Ink.RAIN, 0.35f + pop / 100f * 0.55f), 2.2f, shadow = false))
        }
        p.c.drawLine(r.left + 2f, base, r.right - 2f, base, p.stroke(Ink.a(Ink.ACCENT, 0.22f), 0.8f, shadow = false))
        p.c.drawPath(line, p.stroke(Ink.ACCENT, 1.8f))
        if (!p.motionOn) p.c.drawCircle(xs[0], ys[0], 5.2f, p.fill(Ink.a(Ink.CREAM, 0.25f)))
        p.c.drawCircle(xs[0], ys[0], 2.6f, p.fill(Ink.CREAM))
        if (labels) p.fx(FxKind.BEACON, xs[0] - 10.5f, ys[0] - 10.5f, 21f, 21f, Ink.CREAM)
        if (!labels) return

        val tickP = p.tp(8.5f, p.text2, 500)
        p.text("Now", xs[0] - 2f, r.bottom - 2.5f, tickP)
        p.text(fmt.hourLabel(hrs[n / 2].at), xs[n / 2], r.bottom - 2.5f, tickP, Paint.Align.CENTER)
        p.text(fmt.hourLabel(hrs[n - 1].at), xs[n - 1] + 2f, r.bottom - 2.5f, tickP, Paint.Align.RIGHT)

        // Label the extremes, but never the "now" point (the big number already says it).
        val valP = p.tp(9f, Ink.TEXT, 560)
        val iHi = (1 until n).maxByOrNull { hrs[it].temp } ?: return
        val iLo = (1 until n).minByOrNull { hrs[it].temp } ?: return
        fun clampX(x: Float, s: String) = x.coerceIn(r.left + valP.measureText(s) / 2 + 1f, r.right - valP.measureText(s) / 2 - 1f)
        // A rim in the card's own colour keeps the figures clear of the line they sit on.
        fun value(s: String, x: Float, y: Float) {
            if (!p.floating) p.text(s, x, y, p.tp(9f, Ink.a(Ink.SURFACE, 0.72f), 560).apply { this.style = Paint.Style.STROKE; strokeWidth = 3.4f; strokeJoin = Paint.Join.ROUND }, Paint.Align.CENTER)
            p.text(s, x, y, valP, Paint.Align.CENTER)
        }
        val hiS = deg(hrs[iHi].temp)
        value(hiS, clampX(xs[iHi], hiS), ys[iHi] - 5f)
        val loS = deg(hrs[iLo].temp)
        if (iLo != iHi && hiS != loS && kotlin.math.abs(xs[iLo] - xs[iHi]) > 22f && ys[iLo] - 5f - 9f > r.top) {
            valP.color = p.text2
            value(loS, clampX(xs[iLo], loS), ys[iLo] - 6f)
        }
    }

    /** Sunrise-to-sunset arc by day; after dark it becomes the night arc, with tonight's moon riding it. */
    private fun arc(p: Pane, wx: Weather, r: RectF, now: Long, fmt: TimeFmt) {
        val (a, b, daylight) = wx.sunSpan(now) ?: return
        val f = ((now - a).toFloat() / (b - a).toFloat()).coerceIn(0f, 1f)
        val cx = r.centerX()
        val baseY = r.bottom - 13f
        val rad = min(r.width() / 2 - 10f, baseY - r.top - 7f)
        val oval = RectF(cx - rad, baseY - rad, cx + rad, baseY + rad)
        p.c.drawLine(r.left, baseY, r.right, baseY, p.stroke(Ink.a(Ink.ACCENT, 0.22f), 0.8f, shadow = false))
        p.c.drawArc(oval, 180f, 180f, false, p.dashed(Ink.a(Ink.ACCENT, 0.45f), 1.3f, 1.5f, 4f))
        val tint = if (daylight) Ink.CREAM else Ink.ACCENT
        if (f > 0.01f) p.c.drawArc(oval, 180f, 180f * f, false, p.stroke(tint, 2f))
        val mx = cx - rad * cos(Math.PI * f).toFloat()
        val my = baseY - rad * sin(Math.PI * f).toFloat()
        if (daylight) {
            p.c.drawCircle(mx, my, 8f, p.fill(Ink.a(Ink.CREAM, 0.22f)))
            p.c.drawCircle(mx, my, 4f, p.fill(Ink.CREAM))
            p.fx(FxKind.BEACON, mx - 8.5f, my - 8.5f, 17f, 17f, Ink.CREAM)
        } else {
            p.c.drawCircle(mx, my, 9.5f, p.fill(Ink.a(Ink.CREAM, 0.14f)))
            Glyphs.moonDisc(p, mx, my, 6f, Moon.at(now))
            p.fx(FxKind.BEACON, mx - 9f, my - 9f, 18f, 18f, Ink.CREAM)
        }
        val tickP = p.tp(8.5f, p.text2, 500)
        p.text(fmt.time(a), r.left, r.bottom - 2.5f, tickP)
        p.text(fmt.time(b), r.right, r.bottom - 2.5f, tickP, Paint.Align.RIGHT)
        val mins = ((b - now) / 60_000).toInt().coerceAtLeast(0)
        val left = if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
        p.text(left, cx, baseY - rad * 0.36f, p.tp(12.5f, Ink.TEXT, 600), Paint.Align.CENTER)
        p.text(if (daylight) "of daylight left" else "until sunrise", cx, baseY - rad * 0.36f + 11.5f, p.tp(8.5f, p.text2, 500), Paint.Align.CENTER)
    }
}
