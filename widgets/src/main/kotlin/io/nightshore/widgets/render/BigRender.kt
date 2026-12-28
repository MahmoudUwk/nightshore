package io.nightshore.widgets.render

import android.content.Context
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.PathParser
import io.nightshore.widgets.data.BigGame
import io.nightshore.widgets.data.BigPick
import io.nightshore.widgets.data.MatchState
import io.nightshore.widgets.data.Sport
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TimeFmt
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** A mark for each sport on a 24-unit grid, drawn like the weather glyphs. */
object SportGlyphs {
    fun data(s: Sport): String = when (s) {
        Sport.AMERICAN_FOOTBALL -> "M4 20C2.6 11 11 2.6 20 4C21.4 13 13 21.4 4 20Z M9 15L15 9 M9.9 11.9L12.1 14.1 M11.9 9.9L14.1 12.1"
        Sport.BASKETBALL -> "M12 3a9 9 0 1 0 0.01 0Z M3 12H21 M12 3V21 M5.8 5.6C9.2 9 9.2 15 5.8 18.4 M18.2 5.6C14.8 9 14.8 15 18.2 18.4"
        Sport.HOCKEY -> "M18.5 3L11.6 16.6C11 17.9 10.2 18.5 8.8 18.5H3.5V15H8.6 M15 17H21V20.5H15Z"
        Sport.BASEBALL -> "M12 3a9 9 0 1 0 0.01 0Z M6.2 5.2C9 8.8 9 15.2 6.2 18.8 M17.8 5.2C15 8.8 15 15.2 17.8 18.8"
        Sport.FIGHTS -> "M8.3 3H15.7L21 8.3V15.7L15.7 21H8.3L3 15.7V8.3Z M9 9L15 15 M15 9L9 15"
        Sport.BOXING -> "M9 17V15.6C6.6 14.8 5 12.6 5 10C5 6.4 7.8 4 11.4 4H14C17.2 4 19.5 6.2 19.5 9.2V10.8C19.5 13 18.5 14.8 17 15.6V17 M8 20.5H18V17H8Z M5.4 8.4C8 7.6 10.6 8.8 10.6 11.2H14"
        Sport.MUAY_THAI -> "M7.6 2.8a1.9 1.9 0 1 0 0.01 0Z M8.2 8L10.4 13.4L8 21 M10.4 13.4L15.4 11.6L21 6.6 M8.2 8L13 8.6 M8.2 8L4.4 11.4L6 14.6"
        Sport.RACING -> "M5 21V4H20V14H5 M5 9H20 M10 4V14 M15 4V14"
        Sport.TENNIS -> "M14.6 2.8a6.6 6.6 0 1 0 0.01 0Z M9.9 14.1L3.5 20.5 M11.6 5.2L18.8 12.4 M17.7 5.2L10.4 12.5"
        Sport.GOLF -> "M9 19.5V3L18.5 7L9 11 M4 20.5C6.5 18.9 13.5 18.9 16 20.5"
        Sport.RUGBY -> "M4 20C2.6 11 11 2.6 20 4C21.4 13 13 21.4 4 20Z M7.6 7.4C10.8 8 16 13.2 16.6 16.4"
        Sport.CRICKET -> "M6.5 21V7 M12 21V7 M17.5 21V7 M5.5 4.5H11 M13 4.5H18.5"
    }

    private val paths = HashMap<Sport, Path>()

    fun draw(p: Pane, s: Sport, x: Float, y: Float, size: Float, ink: Int) {
        val k = size / 24f
        val path = synchronized(paths) { paths.getOrPut(s) { PathParser.createPathFromPathData(data(s)) } }
        p.c.save()
        p.c.translate(x, y)
        p.c.scale(k, k)
        p.c.drawPath(path, p.stroke(ink, (size / 15f).coerceIn(1.2f, 2.2f) / k, shadow = false))
        p.c.restore()
    }
}

/**
 * The next event that everyone will be talking about, whatever the sport, with how long there is to wait; below it, those
 * that follow. One row high there is only the first.
 */
object BigRender {
    private const val HEADER = 26f
    private const val COMPACT_H = 118f
    private const val LEAD = 74f
    private const val ROW = 43f

    private fun top(style: Style) = if (style == Style.TRANSPARENT) 5f else 12f
    private fun bottom(style: Style) = if (style == Style.TRANSPARENT) 3f else 9f

    /** How many events fit in a widget [h] dp high. */
    fun capacity(h: Float, style: Style): Int =
        if (h < COMPACT_H) 1 else 1 + ((h - top(style) - HEADER - 7f - bottom(style) - LEAD) / ROW).toInt().coerceIn(0, 12)

    fun render(ctx: Context, w: Float, h: Float, style: Style, all: List<BigGame>, fetchedAt: Long, busy: Boolean, now: Long): Rendered {
        val p = Pane(ctx, w, h, style, maxPixels = 750_000f)
        p.background()
        val fmt = TimeFmt(ctx, TimeFmt.displayZone(ctx))
        val shown = BigPick.pick(all, now, capacity(h, style))
        val fresh = now - fetchedAt < 8 * 60_000L
        if (h < COMPACT_H) {
            if (shown.isEmpty()) empty(p, all, fetchedAt, busy, h / 2) else lead(p, shown[0], RectF(p.pad - 2f, 0f, w - p.pad + 2f, h), now, fmt, fresh, card = false)
            return p.done(describe(shown, now, fmt), shown.firstOrNull()?.let { Act.OpenBig(it.id) } ?: Act.BigGames)
        }
        val headY = top(style) + HEADER / 2f
        val rx = w - p.pad - HEADER / 2f
        NewsRender.refreshButton(p, rx, headY, HEADER)
        p.hit(rx - HEADER / 2f - 10f, 0f, HEADER + 10f + p.pad, top(style) + HEADER + 6f, Act.Refresh)
        val live = shown.count { it.running(now) }
        val dot = if (live > 0) Ink.CREAM else Ink.ACCENT
        p.c.drawCircle(p.pad + 7f, headY, 5.4f, p.fill(Ink.a(dot, 0.22f)))
        p.c.drawCircle(p.pad + 7f, headY, 2.7f, p.fill(dot))
        val titleP = p.tp(14f, Ink.TEXT, 650, spacing = 0.01f)
        p.text("Big games", p.pad + 18f, headY + 4.8f, titleP)
        val meta = if (busy) "Updating\u2026" else if (live > 0) "$live live" else ""
        if (meta.isNotEmpty()) p.text("  \u00B7  $meta", p.pad + 18f + titleP.measureText("Big games"), headY + 4.4f, p.tp(11f, p.text2, 460))

        val y0 = top(style) + HEADER + 7f
        val avail = h - bottom(style) - y0
        if (shown.isEmpty()) empty(p, all, fetchedAt, busy, y0 + avail / 2)
        else {
            val rows = shown.drop(1)
            // Room to spare goes to the first, up to a point, and then to the rows.
            val leadH = if (rows.isEmpty()) avail else min(96f, avail - rows.size * ROW - 4f)
            val rowH = if (rows.isEmpty()) 0f else min(52f, (avail - leadH - 4f) / rows.size)
            lead(p, shown[0], RectF(edge(p), y0, w - edge(p), y0 + leadH), now, fmt, fresh, card = true)
            p.hit(0f, y0, w, leadH, Act.OpenBig(shown[0].id))
            rows.forEachIndexed { i, g ->
                val y = y0 + leadH + 4f + i * rowH
                row(p, g, RectF(edge(p), y, w - edge(p), y + rowH), now, fmt, fresh)
                p.hit(0f, y, w, rowH, Act.OpenBig(g.id))
            }
        }
        return p.done(describe(shown, now, fmt), Act.BigGames)
    }

    private fun edge(p: Pane) = p.pad - (if (p.style == Style.TRANSPARENT) 5f else 6f)

    private fun empty(p: Pane, all: List<BigGame>, fetchedAt: Long, busy: Boolean, y: Float) = when {
        busy || (all.isEmpty() && fetchedAt == 0L) -> p.message("Looking for the big ones\u2026", middle = y)
        else -> p.message("Nothing big in sight", "Finals and title fights appear here as they are set", y)
    }

    fun days(g: BigGame, now: Long, fmt: TimeFmt): Int = ChronoUnit.DAYS.between(fmt.date(now), g.date(fmt.zone)).toInt()

    /** Gold while it is on, green once it is over, and the theme's own colour before, as for football. */
    fun stateInk(g: BigGame, now: Long): Int = if (g.running(now)) Ink.CREAM else if (g.state == MatchState.POST) Ink.DONE else Ink.ACCENT

    /** "Sun 14 Feb, 6:30 PM"; "Tonight 6:30 PM"; without a time when there is none yet. */
    fun whenText(g: BigGame, now: Long, fmt: TimeFmt): String {
        val time = if (g.timeKnown) fmt.time(g.at) else ""
        return when (days(g, now, fmt)) {
            in Int.MIN_VALUE..0 -> if (time.isEmpty()) "Today" else "Today, $time"
            1 -> if (time.isEmpty()) "Tomorrow" else "Tomorrow, $time"
            else -> g.date(fmt.zone).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())) + if (time.isEmpty()) "" else ", $time"
        }
    }

    /** The minute or the round, unless the copy is too old for that: then only that it is on. */
    fun clock(g: BigGame, fresh: Boolean): String = if (g.state == MatchState.LIVE && !fresh) "Live" else g.clock

    fun score(g: BigGame): String = if (g.rivals.size == 2 && g.rivals.all { it.score.isNotEmpty() }) "${g.rivals[0].score} \u2013 ${g.rivals[1].score}" else ""

    /** What there is to say about it besides its name: who is in it, or how it went. */
    fun about(g: BigGame): String = when {
        g.result.isNotEmpty() -> g.result
        g.state == MatchState.POST && g.rivals.size == 2 -> g.rivals.firstOrNull { it.won }?.let { w -> "${w.side.short} beat ${g.rivals.first { it !== w }.side.short}" + score(g).let { s -> if (s.isEmpty() || s.length > 9) "" else " " + s.let { if (g.rivals[0].won) s else s.split(" \u2013 ").reversed().joinToString(" \u2013 ") } } } ?: g.pairing()
        g.pairing().isNotEmpty() && g.pairing() != g.title -> g.pairing()
        else -> ""
    }

    private fun lead(p: Pane, g: BigGame, r: RectF, now: Long, fmt: TimeFmt, fresh: Boolean, card: Boolean) {
        val on = g.running(now)
        if (card) {
            val rad = 15f
            if (p.style == Style.TRANSPARENT) p.c.drawRoundRect(r, rad, rad, p.fill(Ink.a(Ink.NIGHT, 0.34f)))
            p.c.drawRoundRect(r, rad, rad, p.fill(if (on) Ink.a(Ink.CREAM, 0.11f) else Ink.a(Ink.ACCENT, 0.09f)))
            // Light in the sport's colour comes in from the corner where its mark is.
            p.c.save()
            p.c.clipPath(Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) })
            val glow = r.height() * 1.25f
            p.c.drawCircle(r.left + 26f, r.centerY(), glow, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(r.left + 26f, r.centerY(), glow, Ink.a(g.sport.ink, 0.20f), Ink.a(g.sport.ink, 0f), Shader.TileMode.CLAMP) })
            p.c.restore()
            p.c.drawRoundRect(r, rad, rad, p.stroke(if (on) Ink.a(Ink.CREAM, 0.55f) else Ink.a(Ink.ACCENT, 0.26f), 0.9f, shadow = false))
        }
        // With both sides known and the day come, it is a scoreboard; until then what counts is the wait.
        if (g.rivals.size == 2 && (on || g.state == MatchState.POST || days(g, now, fmt) <= 0)) return board(p, g, r, now, fmt, fresh)
        val mark = min(40f, r.height() - 22f)
        val mx = r.left + 13f
        val cy = r.centerY()
        disc(p, g.sport, mx, cy - mark / 2, mark)
        val right = r.right - 14f
        val left = mx + mark + 13f
        val wait = days(g, now, fmt)
        val figureW = if (on || g.state == MatchState.POST) {
            val s = if (g.state == MatchState.POST) "Over" else clock(g, fresh).ifEmpty { "On now" }
            val sp = p.tp(13f, stateInk(g, now), 660)
            p.text(p.fit(s, sp, 90f), right, cy + 4.6f, sp, Paint.Align.RIGHT)
            min(90f, sp.measureText(s))
        } else if (wait <= 0) {
            val tp = p.tp(if (g.timeKnown) 21f else 17f, Ink.TEXT, 380, display = true)
            val s = if (g.timeKnown) fmt.time(g.at) else "Today"
            p.text(s, right, cy + 7.2f, tp, Paint.Align.RIGHT)
            tp.measureText(s)
        } else {
            val np = p.tp(min(44f, r.height() * 0.56f), Ink.TEXT, 330, display = true)
            val lp = p.tp(11f, Ink.ACCENT, 600)
            val label = if (wait == 1) "day" else "days"
            val block = np.textSize * 0.72f + 14f
            val nx = right - max(np.measureText("$wait"), lp.measureText(label)) / 2f
            p.text("$wait", nx, cy - block / 2f + np.textSize * 0.72f, np, Paint.Align.CENTER)
            p.text(label, nx, cy + block / 2f + 1f, lp, Paint.Align.CENTER)
            max(np.measureText("$wait"), lp.measureText(label))
        }
        val room = right - figureW - 12f - left
        val sizes = listOf(16.5f, 15.6f, 14.8f, 14f, 13.2f)
        val size = sizes.firstOrNull { p.tp(it, Ink.TEXT, 640).measureText(g.title) <= room } ?: 13.2f
        val titleP = p.tp(size, Ink.TEXT, 640)
        val subP = p.tp(11.4f, p.text2, 480)
        val dateP = p.tp(11.4f, Ink.ACCENT, 600)
        val sub = listOf(about(g), g.detail.ifEmpty { if (g.pairing().isEmpty()) g.series.takeIf { it !in g.title }.orEmpty() else "" }).filter { it.isNotEmpty() }.joinToString("  \u00B7  ")
        val lines = listOf(p.fit(g.title, titleP, room) to titleP, p.fit(sub, subP, room) to subP, p.fit(if (g.state == MatchState.POST) "" else whenText(g, now, fmt), dateP, room) to dateP).filter { it.first.isNotEmpty() }
        val heights = lines.map { it.second.textSize * 1.32f }
        var y = cy - heights.sum() / 2f
        lines.forEachIndexed { i, (s, tp) -> p.text(s, left, y + heights[i] * 0.77f, tp); y += heights[i] }
    }

    /** The two sides with the score or the hour between them, under the name of the occasion. */
    private fun board(p: Pane, g: BigGame, r: RectF, now: Long, fmt: TimeFmt, fresh: Boolean) {
        val on = g.running(now)
        val cx = r.centerX()
        val capP = p.tp(11.6f, Ink.TEXT, 620)
        val capY = r.top + (if (r.height() > 84f) 18f else 15.5f)
        val icon = 13f
        val name = p.fit(if (g.title == g.pairing()) g.detail.ifEmpty { g.series } else g.title, capP, r.width() - 60f)
        val cw = capP.measureText(name) + icon + 6f
        SportGlyphs.draw(p, g.sport, cx - cw / 2, capY - icon * 0.84f, icon, g.sport.ink)
        p.text(name, cx - cw / 2 + icon + 6f, capY, capP)
        val area = r.bottom - capY
        val badge = min(38f, area - 25f)
        val by = capY + (area - badge - 14f) / 2f - 1f
        val side = r.left + r.width() * 0.19f
        for ((x, rival, home) in listOf(Triple(side, g.rivals[0], true), Triple(r.right - (side - r.left), g.rivals[1], false))) {
            MatchRender.badge(p, rival.side, x - badge / 2, by, badge)
            val lost = g.state == MatchState.POST && !rival.won && g.rivals.any { it.won }
            val np = p.tp(12f, if (lost) p.text2 else Ink.TEXT, if (rival.won && home || rival.won) 660 else 560)
            p.text(p.fit(rival.side.short, np, r.width() * 0.36f), x, by + badge + 13f, np, Paint.Align.CENTER)
        }
        val s = score(g)
        val middle = s.ifEmpty { if (g.state == MatchState.POST) "" else if (on || !g.timeKnown) "v" else fmt.time(g.at) }
        val room = r.width() * 0.62f - badge - 10f
        val size = listOf(27f, 24f, 21f, 18f, 15f, 12.5f).firstOrNull { p.tp(it, Ink.TEXT, 380, display = true).measureText(middle) <= room } ?: 12.5f
        val my = by + badge / 2f + (if (middle.isEmpty()) -4f else size * 0.36f)
        p.text(middle, cx, my, p.tp(size, if (on) Ink.CREAM else Ink.TEXT, 380, display = true), Paint.Align.CENTER)
        val under = when { on -> clock(g, fresh).ifEmpty { "Started" }; g.state == MatchState.POST -> g.clock; else -> "Today" }
        val up = p.tp(11f, stateInk(g, now), 640)
        p.text(p.fit(under, up, room), cx, my + (if (middle.isEmpty()) 8f else 15f), up, Paint.Align.CENTER)
    }

    private fun disc(p: Pane, s: Sport, x: Float, y: Float, size: Float) {
        p.c.drawCircle(x + size / 2, y + size / 2, size / 2, p.fill(Ink.a(s.ink, if (p.floating) 0.24f else 0.17f)))
        val g = size * 0.56f
        SportGlyphs.draw(p, s, x + (size - g) / 2, y + (size - g) / 2, g, s.ink)
    }

    /** The date on a small calendar leaf, then what it is. One that is over has a green word there instead. */
    private fun row(p: Pane, g: BigGame, r: RectF, now: Long, fmt: TimeFmt, fresh: Boolean) {
        val leaf = min(36f, r.height() - 6f)
        val cy = r.centerY()
        val box = RectF(r.left + 3f, cy - leaf / 2, r.left + 3f + leaf * 1.06f, cy + leaf / 2)
        val done = g.state == MatchState.POST
        val on = g.running(now)
        val ink = stateInk(g, now)
        if (p.style == Style.TRANSPARENT) p.c.drawRoundRect(box, 9f, 9f, p.fill(Ink.a(Ink.NIGHT, 0.34f)))
        p.c.drawRoundRect(box, 9f, 9f, p.fill(Ink.a(ink, if (done || on) 0.18f else 0.11f)))
        if (done || on) {
            val sp = p.tp(11.5f, ink, 700)
            p.text(if (done) "End" else "Live", box.centerX(), cy + 4.1f, sp, Paint.Align.CENTER)
        } else {
            val d = g.date(fmt.zone)
            val mp = p.tp(leaf * 0.25f, Ink.ACCENT, 640)
            val np = p.tp(leaf * 0.46f, Ink.TEXT, 640)
            p.text(d.format(DateTimeFormatter.ofPattern("MMM", Locale.getDefault())), box.centerX(), box.top + leaf * 0.33f, mp, Paint.Align.CENTER)
            p.text("${d.dayOfMonth}", box.centerX(), box.top + leaf * 0.80f, np, Paint.Align.CENTER)
        }
        val left = box.right + 11f
        val icon = 17f
        val right = r.right - 6f - icon
        SportGlyphs.draw(p, g.sport, right, cy - icon / 2, icon, g.sport.ink)
        val room = right - 10f - left
        val size = listOf(13.4f, 12.8f, 12.2f, 11.6f).firstOrNull { p.tp(it, Ink.TEXT, 600).measureText(g.title) <= room } ?: 11.6f
        val tp = p.tp(size, Ink.TEXT, 600)
        val sp = p.tp(10.8f, p.text2, 470)
        val time = if (done || on) "" else g.date(fmt.zone).format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) + (if (g.timeKnown) " " + fmt.time(g.at) else "")
        val sub = listOf(about(g), if (on) listOf(score(g), clock(g, fresh)).filter { it.isNotEmpty() }.joinToString(" ") else time, if (about(g).isEmpty()) g.detail.ifEmpty { g.series.takeIf { it !in g.title }.orEmpty() } else "").filter { it.isNotEmpty() }.joinToString("  \u00B7  ")
        p.text(p.fit(g.title, tp, room), left, if (sub.isEmpty()) cy + size * 0.36f else cy - 2.6f, tp)
        if (sub.isNotEmpty()) p.text(p.fit(sub, sp, room), left, cy + 12.2f, sp)
    }

    private fun describe(shown: List<BigGame>, now: Long, fmt: TimeFmt): String =
        if (shown.isEmpty()) "Big games, nothing to show" else "Big games: " + shown.joinToString("; ") { listOf(it.title, about(it), if (it.over(now)) "over" else whenText(it, now, fmt)).filter { s -> s.isNotEmpty() }.joinToString(", ") }
}
