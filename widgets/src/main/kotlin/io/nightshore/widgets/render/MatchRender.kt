package io.nightshore.widgets.render

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import io.nightshore.widgets.data.Badges
import io.nightshore.widgets.data.Match
import io.nightshore.widgets.data.MatchPick
import io.nightshore.widgets.data.MatchState
import io.nightshore.widgets.data.Side
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.Taste
import io.nightshore.widgets.data.TimeFmt
import kotlin.math.min

/**
 * Football. One row high: the single most important match. Two rows: the big games. Taller: the rest of today
 * joins them. A tap anywhere opens the full list.
 */
object MatchRender {
    private const val ROW = 37f
    private const val ROW_MAX = 48f
    private const val HEADER = 26f
    private const val COMPACT_H = 118f

    private fun top(style: Style) = if (style == Style.TRANSPARENT) 5f else 12f
    private fun bottom(style: Style) = if (style == Style.TRANSPARENT) 3f else 9f

    /** How many matches fit in a widget [h] dp high. */
    fun capacity(h: Float, style: Style): Int =
        if (h < COMPACT_H) 1 else ((h - top(style) - HEADER - 7f - bottom(style)) / ROW).toInt().coerceIn(1, 14)

    fun render(ctx: Context, w: Float, h: Float, style: Style, all: List<Match>, taste: Taste, fetchedAt: Long, busy: Boolean, now: Long): Rendered {
        val p = Pane(ctx, w, h, style, maxPixels = 750_000f) // small badges and text turn soft at the usual cap
        p.background()
        val fmt = TimeFmt(ctx, TimeFmt.displayZone(ctx))
        val shown = MatchPick.pick(all, taste, now, fmt.zone, capacity(h, style))
        val fresh = now - fetchedAt < 6 * 60_000L

        if (h < COMPACT_H) {
            val m = shown.firstOrNull()
            if (m == null) p.message(emptyTitle(all, fetchedAt, busy), "Tap for the full list")
            else feature(p, m, now, fmt, fresh, 0f, h)
            return p.done(describe(shown, now, fmt), Act.Matches)
        }

        val pad = p.pad
        val headY = top(style) + HEADER / 2f
        val rx = w - pad - HEADER / 2f
        NewsRender.refreshButton(p, rx, headY, HEADER)
        var left = rx - HEADER / 2f
        if (taste.vipMatters) {
            val hitRight = left - 4f
            left = LabelSwitch.draw(p, "VIP", left - 9f, headY, taste.vip, Ink.CREAM, compact = false, Act.ToggleVip)
            p.hit(left - 8f, 0f, hitRight - left + 8f, top(style) + HEADER + 6f, Act.ToggleVip)
            p.hit(hitRight, 0f, w - hitRight, top(style) + HEADER + 6f, Act.Refresh)
        } else p.hit(left - 10f, 0f, w - left + 10f, top(style) + HEADER + 6f, Act.Refresh)
        val live = shown.count { it.running(now) }
        val dot = if (live > 0) Ink.CREAM else Ink.ACCENT
        p.c.drawCircle(pad + 7f, headY, 5.4f, p.fill(Ink.a(dot, 0.22f)))
        p.c.drawCircle(pad + 7f, headY, 2.7f, p.fill(dot))
        val titleP = p.tp(14f, Ink.TEXT, 650, spacing = 0.01f)
        p.text("Matches", pad + 18f, headY + 4.8f, titleP)
        val metaX = pad + 18f + titleP.measureText("Matches")
        val metaP = p.tp(11f, p.text2, 460)
        val liveNow = if (live > 0) "$live live" else null
        val metas = if (busy) listOf("Updating\u2026") else if (fetchedAt == 0L) emptyList()
        else listOfNotNull(listOfNotNull(liveNow, fmt.time(fetchedAt)).joinToString("  \u00B7  "), liveNow, fmt.time(fetchedAt))
        metas.map { "  \u00B7  $it" }.firstOrNull { metaP.measureText(it) <= left - 6f - metaX }?.let { p.text(it, metaX, headY + 4.4f, metaP) }

        val y0 = top(style) + HEADER + 7f
        val avail = h - bottom(style) - y0
        when (shown.size) {
            0 -> p.message(emptyTitle(all, fetchedAt, busy), if (busy || fetchedAt == 0L) null else "Tap for the full list")
            1 -> feature(p, shown[0], now, fmt, fresh, y0, avail)
            else -> {
                val rowH = min(ROW_MAX, avail / shown.size)
                val y = y0 + (avail - rowH * shown.size) / 2f
                shown.forEachIndexed { i, m -> row(p, m, now, fmt, fresh, y + rowH * i, rowH) }
            }
        }
        return p.done(describe(shown, now, fmt), Act.Matches)
    }

    private fun emptyTitle(all: List<Match>, fetchedAt: Long, busy: Boolean) = when {
        busy || (all.isEmpty() && fetchedAt == 0L) -> "Loading matches\u2026"
        else -> "No big matches this week"
    }

    /** What stands between the two teams: a score, or the kick-off time. */
    fun centre(m: Match, now: Long, fmt: TimeFmt): String = when {
        m.state == MatchState.LIVE || m.state == MatchState.POST -> "${m.homeScore} \u2013 ${m.awayScore}"
        m.state == MatchState.OFF -> "\u2013"
        !m.timeKnown -> "TBD"
        else -> fmt.time(m.at)
    }

    /** "67'", "FT", "Tomorrow"; empty for a match later today. */
    fun status(m: Match, now: Long, fmt: TimeFmt, fresh: Boolean): String = when {
        // A minute that is several minutes old would be wrong, so an old copy only says that it is on.
        m.state == MatchState.LIVE -> if (fresh) m.clock else "Live"
        m.state == MatchState.POST -> (if (m.pens.isNotEmpty()) "Pens ${m.pens}" else m.clock) + dayBefore(m, now, fmt)
        m.state == MatchState.OFF -> m.clock
        m.running(now) -> "Kick-off"
        else -> fmt.dayTag(m.at, now)
    }

    private fun dayBefore(m: Match, now: Long, fmt: TimeFmt) = if (fmt.date(m.at).isBefore(fmt.date(now))) " \u00B7 ${fmt.weekday(m.at)}" else ""

    private fun caption(m: Match) = if (m.round > 0) "${m.comp.name} \u00B7 ${m.stage}" else m.comp.name

    private fun nameInk(p: Pane, m: Match, home: Boolean): Int {
        val lost = m.state == MatchState.POST && m.pens.isEmpty() && (if (home) m.homeScore < m.awayScore else m.awayScore < m.homeScore)
        return if (lost) p.text2 else Ink.TEXT
    }

    private fun row(p: Pane, m: Match, now: Long, fmt: TimeFmt, fresh: Boolean, y: Float, rowH: Float) {
        val cx = p.w / 2f
        val cy = y + rowH / 2f - 6f
        val on = m.running(now)
        val half = 31f
        val badge = 22f
        if (!m.over(now)) {
            val pill = RectF(cx - half, cy - 10.5f, cx + half, cy + 10.5f)
            p.c.drawRoundRect(pill, 10.5f, 10.5f, p.fill(Ink.a(if (on) Ink.CREAM else Ink.ACCENT, if (p.floating) 0.22f else 0.13f)))
        }
        val score = m.state == MatchState.LIVE || m.state == MatchState.POST
        val centreP = p.tp(if (score) 14f else 11.6f, if (on) Ink.CREAM else Ink.TEXT, if (score) 680 else 600)
        p.text(centre(m, now, fmt), cx, cy + centreP.textSize * 0.355f, centreP, Paint.Align.CENTER)

        val bx = half + 5.5f
        badge(p, m.home, cx - bx - badge, cy - badge / 2, badge)
        badge(p, m.away, cx + bx, cy - badge / 2, badge)
        val nx = bx + badge + 5.5f
        val nameW = cx - nx - min(p.pad, 10f)
        name(p, m.home.short, nameInk(p, m, true), cx - nx, cy, nameW, Paint.Align.RIGHT)
        name(p, m.away.short, nameInk(p, m, false), cx + nx, cy, nameW, Paint.Align.LEFT)

        val state = status(m, now, fmt, fresh)
        val stateP = p.tp(10f, if (on) Ink.CREAM else Ink.ACCENT, 620)
        val capP = p.tp(10f, p.text2, 460)
        val gap = if (state.isEmpty()) "" else "  \u00B7  "
        val room = p.w - 2 * p.pad - stateP.measureText(state) - capP.measureText(gap)
        val cap = caption(m).let { if (capP.measureText(it) <= room) it else p.fit(m.comp.name, capP, room) }
        val x = cx - (stateP.measureText(state) + capP.measureText(gap + cap)) / 2f
        val base = cy + 21.5f
        p.text(state, x, base, stateP)
        p.text(gap + cap, x + stateP.measureText(state), base, capP)
    }

    /** Set a long name a little smaller before cutting it. */
    private fun name(p: Pane, s: String, ink: Int, x: Float, cy: Float, maxW: Float, align: Paint.Align) {
        val size = listOf(13f, 12.4f, 11.8f, 11.2f, 10.6f).firstOrNull { p.tp(it, ink, 540).measureText(s) <= maxW } ?: 10.6f
        val np = p.tp(size, ink, 540)
        p.text(p.fit(s, np, maxW), x, cy + size * 0.355f, np, align)
    }

    /** One match with room to breathe: badges at the sides, names under them, the time or score between. */
    private fun feature(p: Pane, m: Match, now: Long, fmt: TimeFmt, fresh: Boolean, y: Float, hgt: Float) {
        val cx = p.w / 2f
        val on = m.running(now)
        val size = min(52f, hgt - 32f)
        val block = size + 17f
        val y0 = y + (hgt - block) / 2f
        val side = p.pad + (p.w / 2f - p.pad) * 0.36f
        for ((s, x, home) in listOf(Triple(m.home, side, true), Triple(m.away, p.w - side, false))) {
            badge(p, s, x - size / 2, y0, size)
            val np = p.tp(12.5f, nameInk(p, m, home), 560)
            p.text(p.fit(s.short, np, (side - 4f) * 2f), x, y0 + size + 14f, np, Paint.Align.CENTER)
        }
        val mid = y0 + block / 2f
        val room = p.w - 2 * (side + size / 2f) - 8f
        val text = centre(m, now, fmt)
        val big = listOf(28f, 25f, 22f, 19f).firstOrNull { p.tp(it, Ink.TEXT, 380, display = true).measureText(text) <= room } ?: 17f
        p.text(text, cx, mid - 1f, p.tp(big, if (on) Ink.CREAM else Ink.TEXT, 380, display = true), Paint.Align.CENTER)
        val state = status(m, now, fmt, fresh).ifEmpty { "Today" }
        p.text(state, cx, mid + 14f, p.tp(11f, if (on) Ink.CREAM else Ink.ACCENT, 620), Paint.Align.CENTER)
        val capP = p.tp(10f, p.text2, 460)
        p.text(p.fit(m.comp.name, capP, room), cx, mid + 27f, capP, Paint.Align.CENTER)
    }

    private fun badge(p: Pane, s: Side, x: Float, y: Float, size: Float) {
        val b = Badges.get(p.ctx, s)
        if (b != null) {
            val k = size / maxOf(b.width, b.height)
            val bw = b.width * k
            val bh = b.height * k
            p.c.drawBitmap(b, null, RectF(x + (size - bw) / 2, y + (size - bh) / 2, x + (size + bw) / 2, y + (size + bh) / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            return
        }
        val r = size / 2f
        p.c.drawCircle(x + r, y + r, r - 0.5f, p.fill(Ink.a(Ink.ACCENT, if (p.floating) 0.24f else 0.16f)))
        val lp = p.tp(size * 0.40f, Ink.ACCENT, 680)
        p.text(initials(s.short), x + r, y + r + lp.textSize * 0.355f, lp, Paint.Align.CENTER)
    }

    fun initials(name: String): String {
        val words = name.split(' ', '-').filter { it.isNotEmpty() && it.first().isLetter() }
        return (if (words.size >= 2) "${words[0].first()}${words[1].first()}" else name.take(2)).uppercase()
    }

    private fun describe(shown: List<Match>, now: Long, fmt: TimeFmt): String =
        if (shown.isEmpty()) "Matches, nothing to show"
        else "Matches: " + shown.joinToString("; ") { "${it.home.short} ${centre(it, now, fmt)} ${it.away.short} ${status(it, now, fmt, true)}".trim() }
}
