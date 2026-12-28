package io.nightshore.widgets.render

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import io.nightshore.widgets.data.AgendaData
import io.nightshore.widgets.data.Event
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.data.Weather
import io.nightshore.widgets.data.WeatherRepo
import io.nightshore.widgets.data.countdown
import io.nightshore.widgets.data.deg
import io.nightshore.widgets.data.skyLabel
import io.nightshore.widgets.data.skyOf
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

object AgendaRender {

    fun render(ctx: Context, w: Float, h: Float, style: Style, data: AgendaData, now: Long): Rendered {
        val p = Pane(ctx, w, h, style)
        p.background()
        if (!data.granted) {
            p.message("Calendar access needed", "Tap to allow")
            return p.done("Calendar access needed", Act.CalendarPermission)
        }
        val fmt = TimeFmt(ctx, TimeFmt.displayZone(ctx))
        val pad = p.pad
        val top = if (style == Style.TRANSPARENT) 5f else 12f
        val next = data.nextUp(now)
        val all = data.events + data.upcoming
        val clearUntil = data.upcoming.firstOrNull()?.let { fmt.weekday(it.begin) }

        // Header: countdown pill, which opens its event, and the quick-add button.
        val pillH = 26f
        val plusR = 13f
        val pillMax = w - 2 * pad - plusR * 2 - 10f
        nextPill(p, next, now, fmt, pad, top, pillH, pillMax, withTitle = true, clearUntil = clearUntil)
        Glyphs.plus(p, w - pad - plusR, top + pillH / 2, plusR)
        p.hit(0f, 0f, w - pad - plusR * 2 - 6f, top + pillH + 4f, next?.let { Act.OpenEvent(it.id, it.begin, it.end, it.calendarId) } ?: Act.Refresh)
        p.hit(w - pad - plusR * 2 - 6f, 0f, plusR * 2 + 6f + pad, top + pillH + 4f, Act.AddEvent)

        val y0 = top + pillH + 7f
        val bottom = h - (if (style == Style.TRANSPARENT) 3f else 9f)
        if (all.isEmpty()) {
            empty(p, null, now, fmt, 0f, w, y0, bottom)
            return p.done("Clear schedule", Act.Refresh)
        }
        val desc = next?.let { "${countdown(it, now, fmt)}, ${it.title}" } ?: "${all.size} events this week"
        val avail = bottom - y0
        if (avail / data.events.size.coerceAtLeast(1) >= 46f) {
            // Room to spare: every title gets up to two full lines, and the rest of the week fills what is left.
            var y = y0 + 4f
            var count = 0
            for (e in all) {
                val live = e.ongoing(now)
                val tx = pad + 12f
                val right = w - pad - (if (e.video) 22f else 0f)
                // The next event may run to three lines; it is the one whose name matters most.
                val layout = p.wrap(e.title, right - tx, p.tp(13.5f, Ink.TEXT, 540), if (count == 0) 3 else 2)
                val th = layout.height.toFloat()
                val rowH = th + 19f
                if (count >= 6 || (count > 0 && y + rowH > bottom + 1f)) break
                p.c.save(); p.c.translate(tx, y); layout.draw(p.c); p.c.restore()
                val tag = fmt.dayTag(e.begin, now).let { if (it.isNotEmpty() && e.begin > now) "$it  \u00B7  " else "" }
                p.text(tag + timeLabel(e, now, fmt), tx, y + th + 14f, p.tp(11f, if (live) Ink.CREAM else p.text2, 480))
                p.c.drawRoundRect(RectF(pad, y + 1f, pad + 3f, y + rowH - 1f), 1.5f, 1.5f, p.fill(if (live) Ink.CREAM else Ink.soften(e.color)))
                if (e.video) Glyphs.camera(p, w - pad - 15f, y + 1f, 15f, Ink.ACCENT)
                p.hit(0f, y - 4f, w, rowH + 8f, Act.OpenEvent(e.id, e.begin, e.end, e.calendarId))
                y += rowH + 11f
                count++
            }
            return p.done(desc, Act.Refresh)
        }
        val rows = min(min(all.size, 6), (avail / 26f).toInt()).coerceAtLeast(1)
        val rowH = min(33f, avail / rows)
        val shown = all.take(rows)
        val timeP = p.tp(11f, p.text2, 480)
        val timeW = shown.maxOf { timeP.measureText(timeLabel(it, now, fmt)) }
        for ((i, e) in shown.withIndex()) {
            val ry = y0 + rowH * i
            val cy = ry + rowH / 2
            val live = e.ongoing(now)
            val barH = min(rowH - 9f, 20f)
            p.c.drawRoundRect(RectF(pad, cy - barH / 2, pad + 3f, cy + barH / 2), 1.5f, 1.5f, p.fill(if (live) Ink.CREAM else Ink.soften(e.color)))
            timeP.color = if (live) Ink.CREAM else p.text2
            p.text(timeLabel(e, now, fmt), pad + 11f, cy + 4f, timeP)
            var tx = pad + 11f + timeW + 11f
            var right = w - pad
            if (e.video) {
                Glyphs.camera(p, right - 15f, cy - 7.5f, 15f, Ink.ACCENT)
                right -= 21f
            }
            val tag = fmt.dayTag(e.begin, now)
            if (tag.isNotEmpty() && e.begin > now) {
                val tagP = p.tp(10f, Ink.ACCENT, 620, spacing = 0.04f)
                val short = if (tag == "Tomorrow") "Tmrw" else tag
                p.text(short, tx, cy + 3.8f, tagP)
                tx += tagP.measureText(short) + 6f
            }
            val titleP = p.tp(13f, Ink.TEXT, 540)
            p.text(p.fit(e.title, titleP, right - tx), tx, cy + 4.6f, titleP)
            p.hit(0f, ry, w, rowH, Act.OpenEvent(e.id, e.begin, e.end, e.calendarId))
        }
        return p.done(desc, Act.Refresh)
    }

    private fun timeLabel(e: Event, now: Long, fmt: TimeFmt): String = when {
        e.allDay -> "All day"
        else -> fmt.range(e.begin, e.end)
    }

    /**
     * `In 25m · Design Review`. A title too long for the pill is swapped for the start time rather than cut,
     * since the row underneath already shows it in full. Returns the pill's width.
     */
    fun nextPill(
        p: Pane, next: Event?, now: Long, fmt: TimeFmt, x: Float, y: Float, hgt: Float, maxW: Float,
        withTitle: Boolean, clearUntil: String? = null,
    ): Float {
        val leadP = p.tp(12f, if (next?.ongoing(now) == true) Ink.CREAM else Ink.ACCENT, 650)
        val restP = p.tp(12f, Ink.TEXT, 500)
        val inner = maxW - hgt * 0.95f - 9f
        // Shorter spellings before any clipping: "Tomorrow 1:00 PM" → "Tmrw 1:00 PM" → "Tmrw 1 PM".
        val leads = if (next == null) listOfNotNull(clearUntil?.let { "Clear until $it" }, "Clear schedule", "Clear")
        else countdown(next, now, fmt).let { listOf(it, it.replace("Tomorrow", "Tmrw"), it.replace("Tomorrow", "Tmrw").replace(":00", "")) }
        val lead = leads.firstOrNull { leadP.measureText(it) <= inner } ?: p.fit(leads.last(), leadP, inner)
        val leadW = leadP.measureText(lead)
        var rest = ""
        if (next != null && withTitle) {
            val relative = lead == "Now" || lead.startsWith("In ")
            val options = listOfNotNull(
                "  \u00B7  ${next.title}",
                if (relative) "  \u00B7  ${if (next.begin <= now) "until ${fmt.time(next.end)}" else fmt.time(next.begin)}" else null,
            )
            rest = options.firstOrNull { restP.measureText(it) <= inner - leadW } ?: ""
        }
        val width = min(maxW, hgt * 0.95f + 9f + leadW + restP.measureText(rest))
        val r = RectF(x, y, x + width, y + hgt)
        val tint = if (next?.ongoing(now) == true) Ink.CREAM else Ink.ACCENT
        p.c.drawRoundRect(r, hgt / 2, hgt / 2, p.fill(Ink.a(tint, if (p.floating) 0.22f else 0.14f)))
        p.c.drawRoundRect(r, hgt / 2, hgt / 2, p.stroke(Ink.a(tint, 0.38f), 0.8f, shadow = false))
        val cy = y + hgt / 2
        p.c.drawCircle(x + hgt * 0.48f, cy, 5.5f, p.fill(Ink.a(tint, 0.25f)))
        p.c.drawCircle(x + hgt * 0.48f, cy, 2.6f, p.fill(tint))
        if (next?.ongoing(now) == true) p.fx(FxKind.BEACON, x + hgt * 0.48f - 7.5f, cy - 7.5f, 15f, 15f, Ink.CREAM)
        val tx = x + hgt * 0.48f + 9f
        p.text(lead, tx, cy + 4.3f, leadP)
        if (rest.isNotEmpty()) p.text(rest, tx + leadW, cy + 4.3f, restP)
        return width
    }

    fun empty(p: Pane, later: Event?, now: Long, fmt: TimeFmt, x0: Float, x1: Float, y0: Float, y1: Float) {
        val cx = (x0 + x1) / 2
        val cy = (y0 + y1) / 2
        val tall = y1 - y0 > 76f
        val line1 = "Nothing today or tomorrow"
        val r = if (tall) 9f else 7f
        val gy = cy - (if (tall) 18f else 12f) - (if (later != null) 5f else 0f)
        Glyphs.saturn(p, cx, gy, r)
        p.text(line1, cx, gy + r + (if (tall) 22f else 18f), p.tp(12.5f, Ink.TEXT, 520), Paint.Align.CENTER)
        if (later != null) {
            val lp = p.tp(10.5f, p.text2, 450)
            val s = "Next: ${fmt.weekday(later.begin)} ${if (later.allDay) "" else fmt.time(later.begin) + " "}\u00B7 ${later.title}"
            p.text(p.fit(s, lp, x1 - x0 - 16f), cx, gy + r + (if (tall) 38f else 33f), lp, Paint.Align.CENTER)
        }
    }
}

/** Weather on the left, the next events on the right, one hairline between them. */
object HeroRender {
    fun render(ctx: Context, w: Float, h: Float, style: Style, wx: Weather?, data: AgendaData, busy: Boolean, now: Long): Rendered {
        val p = Pane(ctx, w, h, style)
        p.background()
        val pad = p.pad
        val top = if (style == Style.TRANSPARENT) 6f else 13f
        val bottom = h - (if (style == Style.TRANSPARENT) 4f else 11f)
        val leftW = (w * 0.40f).coerceIn(108f, 150f)
        val zone = TimeFmt.displayZone(ctx, wx?.zone)
        val fmt = TimeFmt(ctx, zone)

        // ── Weather column
        if (wx == null) {
            val missingLoc = WeatherRepo.target(ctx) == null
            p.text(if (missingLoc) "Set location" else if (busy) "Fetching\u2026" else "No weather yet", pad, top + 24f, p.tp(12.5f, Ink.TEXT, 520))
            p.text(if (missingLoc) "Tap to pick a city" else "Tap to refresh", pad, top + 41f, p.tp(11f, p.text2))
        } else {
            val g = 30f
            Glyphs.weather(p, skyOf(wx.code), wx.isDay, pad, top + 1f, g)
            val tempP = p.tp(37f, Ink.TEXT, 300, display = true)
            p.text(deg(wx.temp), pad + g + 7f, top + 30f, tempP)
            WeatherRender.statusPill(p, wx, now, fmt, pad, top + 39f)
            val placeP = p.tp(12.5f, Ink.TEXT, 620)
            p.text(p.fit(wx.place, placeP, leftW), pad, top + 76f, placeP)
            val condP = p.tp(11f, p.text2, 450)
            p.text(p.fit(if (busy) "Updating\u2026" else skyLabel(wx.code), condP, leftW), pad, top + 91f, condP)
            val sparkTop = top + 99f
            if (bottom - sparkTop >= 26f) {
                WeatherRender.sparkline(p, wx, RectF(pad - 2f, sparkTop, pad + leftW - 4f, bottom), now, fmt, labels = false)
            }
        }
        val divX = pad + leftW + 6f
        p.hit(0f, 0f, divX, top + 62f, if (wx != null) Act.Hourly else if (WeatherRepo.target(ctx) == null) Act.PickLocation else Act.Refresh)
        if (!p.floating) p.c.drawLine(divX, top + 2f, divX, bottom - 2f, p.stroke(Ink.a(Ink.ACCENT, 0.13f), 0.8f, shadow = false))

        // ── Agenda column
        val x0 = divX + 12f
        val x1 = w - pad
        if (!data.granted) {
            p.text("Calendar access", x0, top + 24f, p.tp(12.5f, Ink.TEXT, 520))
            p.text("Tap to allow", x0, top + 41f, p.tp(11f, p.text2))
            p.hit(divX, 0f, w - divX, h, Act.CalendarPermission)
            return p.done("Dashboard", if (wx == null) Act.Refresh else Act.Hourly)
        }
        val next = data.nextUp(now)
        val pillH = 24f
        val plusR = 12f
        AgendaRender.nextPill(p, next, now, fmt, x0, top, pillH, x1 - x0 - plusR * 2 - 8f, withTitle = false,
            clearUntil = data.upcoming.firstOrNull()?.let { fmt.weekday(it.begin) })
        val all = data.events + data.upcoming
        Glyphs.plus(p, x1 - plusR, top + pillH / 2, plusR)
        p.hit(x1 - plusR * 2 - 8f, 0f, plusR * 2 + 8f + pad, top + pillH + 4f, Act.AddEvent)
        next?.let { p.hit(divX, 0f, x1 - plusR * 2 - 8f - divX, top + pillH + 4f, Act.OpenEvent(it.id, it.begin, it.end, it.calendarId)) }

        val y0 = top + pillH + 7f
        if (all.isEmpty()) {
            AgendaRender.empty(p, null, now, fmt, x0, x1, y0, bottom)
        } else {
            val rows = min(min(all.size, 4), ((bottom - y0) / 32f).toInt()).coerceAtLeast(1)
            val lines = if (rows <= 2 && (bottom - y0) / rows >= 52f) 2 else 1
            val gap = if (rows >= 3) ((bottom - y0) / rows - 30f).coerceIn(2f, 8f) else 10f
            var y = y0 + 2f
            for (e in all.take(rows)) {
                val live = e.ongoing(now)
                val tx = x0 + 10f
                val right = x1 - (if (e.video) 19f else 0f)
                val th = p.paragraph(e.title, tx, y, right - tx, p.tp(12.5f, Ink.TEXT, 550), lines)
                val subP = p.tp(10.5f, if (live) Ink.CREAM else p.text2, 450)
                val tag = fmt.dayTag(e.begin, now).let { if (it.isNotEmpty() && e.begin > now) "$it \u00B7 " else "" }
                val time = if (e.allDay) "All day" else fmt.range(e.begin, e.end)
                val sub = listOf(tag + time, tag.replace("Tomorrow", "Tmrw") + time, time).first { subP.measureText(it) <= x1 - tx || it == time }
                p.text(sub, tx, y + th + 12f, subP)
                val rowH = th + 16f
                p.c.drawRoundRect(RectF(x0, y + 1f, x0 + 3f, y + rowH - 1f), 1.5f, 1.5f, p.fill(if (live) Ink.CREAM else Ink.soften(e.color)))
                if (e.video) Glyphs.camera(p, x1 - 14f, y + 0.5f, 14f, Ink.ACCENT)
                p.hit(divX, y - gap / 2, w - divX, rowH + gap, Act.OpenEvent(e.id, e.begin, e.end, e.calendarId))
                y += rowH + gap
            }
        }
        val desc = (wx?.let { "${it.place} ${deg(it.temp)}. " } ?: "") + (next?.let { "${countdown(it, now, fmt)}, ${it.title}" } ?: "Clear schedule")
        return p.done(desc, when {
            wx == null && WeatherRepo.target(ctx) == null -> Act.PickLocation
            wx == null -> Act.Refresh
            else -> Act.Hourly
        })
    }
}

/** Surface and day-progress hairline behind the native TextClock. */
object ClockRender {
    fun render(
        ctx: Context, w: Float, h: Float, style: Style, wx: Weather?, now: Long,
        static: Boolean = false, previewSecondZone: String = io.nightshore.widgets.data.Prefs(ctx).secondZone,
    ): Rendered {
        val p = Pane(ctx, w, h, style)
        p.background()
        val zone = TimeFmt.displayZone(ctx, wx?.zone)
        val start = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        fun fx(ms: Long) = ((ms - start) / 86_400_000f).coerceIn(0f, 1f)
        val x0 = 16f
        val x1 = w - 16f
        val y = h - (if (style == Style.TRANSPARENT) 9f else 13f)
        fun px(f: Float) = x0 + (x1 - x0) * f
        // Track: night dim, daylight hours tinted with Saturn's cream.
        p.c.drawLine(x0, y, x1, y, p.stroke(Ink.a(Ink.ACCENT, 0.30f), 1.2f))
        wx?.days?.firstOrNull { it.sunset > start && it.sunrise < start + 86_400_000L }?.let { d ->
            p.c.drawLine(px(fx(d.sunrise)), y, px(fx(d.sunset)), y, p.stroke(Ink.a(Ink.CREAM, 0.55f), 1.2f, shadow = false))
            val tick = p.stroke(Ink.a(Ink.CREAM, 0.8f), 1f, shadow = false)
            p.c.drawLine(px(fx(d.sunrise)), y - 3f, px(fx(d.sunrise)), y + 3f, tick)
            p.c.drawLine(px(fx(d.sunset)), y - 3f, px(fx(d.sunset)), y + 3f, tick)
        }
        val f = fx(now)
        p.c.drawLine(x0, y, px(f), y, p.stroke(Ink.ACCENT, 2f, shadow = false))
        if (!p.motionOn) p.c.drawCircle(px(f), y, 6.5f, p.fill(Ink.a(Ink.CREAM, 0.25f)))
        p.c.drawCircle(px(f), y, 3.2f, p.fill(Ink.CREAM))
        p.fx(FxKind.BEACON, px(f) - 10.5f, y - 10.5f, 21f, 21f, Ink.CREAM)
        if (static) {
            val zdt = Instant.ofEpochMilli(now).atZone(zone)
            val is24 = android.text.format.DateFormat.is24HourFormat(ctx)
            val timeStr = zdt.format(java.time.format.DateTimeFormatter.ofPattern(if (is24) "H:mm" else "h:mm", java.util.Locale.getDefault()))
            val ampm = if (is24) "" else zdt.format(java.time.format.DateTimeFormatter.ofPattern("a", java.util.Locale.getDefault())).uppercase(java.util.Locale.getDefault())
            val dateStr = zdt.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.getDefault())).uppercase(java.util.Locale.getDefault())
            val cy = (h - 12f) / 2f
            val timeP = p.tp(40f, Ink.TEXT, 300, display = true)
            val base = cy + 14f
            p.text(timeStr, x0, base, timeP)
            if (ampm.isNotEmpty()) {
                p.text(ampm, x0 + timeP.measureText(timeStr) + 5f, base - 2f, p.tp(11f, Ink.ACCENT, 600, spacing = 0.08f))
            }
            if (previewSecondZone.isNotEmpty()) {
                val sz = runCatching { ZoneId.of(previewSecondZone) }.getOrNull()
                if (sz != null) {
                    p.text(dateStr, x1, cy - 2f, p.tp(12.5f, Ink.ACCENT, 600, spacing = 0.12f), Paint.Align.RIGHT)
                    val sTime = Instant.ofEpochMilli(now).atZone(sz)
                        .format(java.time.format.DateTimeFormatter.ofPattern(if (is24) "H:mm" else "h:mm a", java.util.Locale.getDefault()))
                    val label = previewSecondZone.substringAfterLast('/').replace('_', ' ').uppercase(java.util.Locale.getDefault())
                    val tp2 = p.tp(11f, Ink.TEXT, 500)
                    val t2w = tp2.measureText(sTime)
                    p.text(sTime, x1, cy + 14f, tp2, Paint.Align.RIGHT)
                    p.text(label, x1 - t2w - 6f, cy + 14f, p.tp(11f, Ink.TEXT2_BRIGHT, 500, spacing = 0.06f), Paint.Align.RIGHT)
                } else {
                    p.text(dateStr, x1, cy + 4f, p.tp(13f, Ink.ACCENT, 600, spacing = 0.14f), Paint.Align.RIGHT)
                }
            } else {
                p.text(dateStr, x1, cy + 4f, p.tp(13f, Ink.ACCENT, 600, spacing = 0.14f), Paint.Align.RIGHT)
            }
        }
        return p.done("Clock, ${(f * 100).toInt()} percent of the day gone", Act.Alarms)
    }
}
