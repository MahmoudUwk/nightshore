package io.nightshore.widgets.render

import android.content.Context
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import io.nightshore.widgets.data.Badges
import io.nightshore.widgets.data.Match
import io.nightshore.widgets.data.MatchPick
import io.nightshore.widgets.data.MatchState
import io.nightshore.widgets.data.NewsRepo
import io.nightshore.widgets.data.Side
import io.nightshore.widgets.data.Story
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.Taste
import io.nightshore.widgets.data.TeamColors
import io.nightshore.widgets.data.TimeFmt
import kotlin.math.max
import kotlin.math.min

/**
 * Football today. One row high: the single most important match. Two rows: the big games. Taller: the rest of today
 * joins them, scorers stand under the scores, and big stories take the room that is left. A tap on a score opens the match,
 * one on a team the team, and one on the header the full list.
 */
object MatchRender {
    /** A match card with the gap under it: as designed, squeezed to get three into a two-row widget, and at most. */
    private const val ROW = 43f
    private const val ROW_TIGHT = 36.5f
    private const val ROW_MAX = 60f
    private const val HEADER = 26f
    private const val COMPACT_H = 118f
    /** The line of scorers that a match being played or just over gets below it. */
    private const val SCORERS = 14f
    /** A headline on two lines, in the room that the matches leave free. */
    private const val STORY = 39f
    private const val STORY_GAP = 5f
    /** With more room than stories, they stand a little further apart, up to this. */
    private const val STORY_MAX = 52f
    /** Half the width of the score between two teams, which opens the match instead of a team. */
    private const val MIDDLE = 37f

    private fun top(style: Style) = if (style == Style.TRANSPARENT) 5f else 12f
    private fun bottom(style: Style) = if (style == Style.TRANSPARENT) 3f else 9f

    /** How many matches fit in a widget [h] dp high. */
    fun capacity(h: Float, style: Style): Int {
        if (h < COMPACT_H) return 1
        val room = h - top(style) - HEADER - 7f - bottom(style)
        return max((room / ROW).toInt(), min(3, (room / ROW_TIGHT).toInt())).coerceIn(1, 14)
    }

    fun render(ctx: Context, w: Float, h: Float, style: Style, all: List<Match>, taste: Taste, news: List<Story>, fetchedAt: Long, busy: Boolean, now: Long): Rendered {
        val p = Pane(ctx, w, h, style, maxPixels = 750_000f) // small badges and text turn soft at the usual cap
        p.background()
        val fmt = TimeFmt(ctx, TimeFmt.displayZone(ctx))
        val shown = MatchPick.pick(all, taste, now, fmt.zone, capacity(h, style))
        val fresh = now - fetchedAt < 6 * 60_000L

        if (h < COMPACT_H) {
            val m = shown.firstOrNull()
            if (m == null) empty(p, all, taste, fetchedAt, busy, now, fmt)
            else feature(p, m, now, fmt, fresh, 0f, h)
            return p.done(describe(shown, emptyList(), now, fmt), if (m == null) Act.Matches else Act.OpenMatch(m.id))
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
        val rows = layout(shown, avail)
        val extra = rows.sumOf { it.second.toDouble() }.toFloat()
        // Matches come first: only what they don't need goes to the news.
        val need = when (rows.size) {
            0 -> 50f
            else -> rows.size * ROW - 4f + extra
        }
        val told = news.take(((avail - need - STORY_GAP) / STORY).toInt().coerceAtLeast(0))
        val room = if (told.isEmpty()) avail else avail - told.size * STORY - STORY_GAP
        // One match has the widget to itself only when there is no news to share it with.
        val alone = rows.size == 1 && told.isEmpty()
        val used = if (rows.isEmpty()) 50f else min(room, rows.size * ROW_MAX - 4f + extra)
        val storyH = if (told.isEmpty()) 0f else min(STORY_MAX, (avail - used - STORY_GAP) / told.size)
        fun storyY(i: Int) = h - bottom(style) - (told.size - i) * storyH
        when (if (alone) 1 else if (rows.isEmpty()) 0 else 2) {
            0 -> empty(p, all, taste, fetchedAt, busy, now, fmt, if (told.isEmpty()) h / 2 else y0 + (storyY(0) - y0) / 2)
            1 -> {
                val card = RectF(edge(p), y0, w - edge(p), y0 + room)
                card(p, shown[0], card, now, taste.favourite(shown[0]))
                p.hit(0f, y0, w, room, Act.OpenMatch(shown[0].id))
                feature(p, shown[0], now, fmt, fresh, y0, room)
            }
            else -> {
                val rowH = min(ROW_MAX, (room + 4f - extra) / rows.size)
                var y = y0
                val teams = ArrayList<() -> Unit>()
                for ((m, more) in rows) {
                    val top = y
                    row(p, m, now, fmt, fresh, RectF(edge(p), y, w - edge(p), y + rowH + more - 4f), more, taste.favourite(m))
                    p.hit(0f, y, w, rowH + more, Act.OpenMatch(m.id))
                    teams += {
                        p.hit(0f, top, w / 2f - MIDDLE, rowH + more, Act.OpenTeam(m.home))
                        p.hit(w / 2f + MIDDLE, top, w / 2f - MIDDLE, rowH + more, Act.OpenTeam(m.away))
                    }
                    y += rowH + more
                }
                told.forEachIndexed { i, s -> p.hit(0f, storyY(i), w, storyH, Act.ReadStory(s.link)) }
                // On top of their rows, and last: a widget has only so many tap targets, and a match matters more than its teams.
                teams.forEach { it() }
            }
        }
        told.forEachIndexed { i, s ->
            story(p, s, storyY(i), storyH, now)
            if (rows.isEmpty()) p.hit(0f, storyY(i), w, storyH, Act.ReadStory(s.link))
        }
        return p.done(describe(shown, told, now, fmt), Act.Matches)
    }

    /** The badge of the team it is about, how old it is and the headline, on two lines at most. */
    private fun story(p: Pane, s: Story, y: Float, height: Float, now: Long) {
        val left = edge(p) + 6f
        val size = 20f
        s.teams.firstOrNull()?.let { badge(p, it, left, y + (height - size) / 2f, size) }
        val x = left + size + 9f
        val room = p.w - edge(p) - 4f - x
        val tp = p.tp(11.8f, Ink.TEXT, 500)
        val agoP = p.tp(11f, Ink.ACCENT, 620)
        val ago = NewsRepo.ago(s.at, now)
        val indent = agoP.measureText(ago) + 6f
        var first = ""
        val words = s.title.split(' ')
        var used = 0
        while (used < words.size && tp.measureText((first + " " + words[used]).trim()) <= room - indent) first = (first + " " + words[used++]).trim()
        val rest = words.drop(used).joinToString(" ")
        val base = y + height / 2f + if (rest.isEmpty()) 4.2f else -3f
        p.text(ago, x, base, agoP)
        p.text(first, x + indent, base, tp)
        if (rest.isNotEmpty()) p.text(p.fit(rest, tp, room), x, base + 14.6f, tp)
    }

    /**
     * The matches to draw, each with the extra height its scorers need. Where there isn't room for all of them, the
     * ones being played come first.
     */
    private fun layout(shown: List<Match>, avail: Float): List<Pair<Match, Float>> {
        var spare = avail + 4f - shown.size * if (shown.size > MatchPick.COMPACT) ROW - 5f else ROW_TIGHT
        val named = shown.filter { it.goals.isNotEmpty() }.sortedBy { it.state != MatchState.LIVE }
            .filter { (spare >= SCORERS).also { fits -> if (fits) spare -= SCORERS } }.map { it.id }.toSet()
        return shown.map { it to if (it.id in named) SCORERS else 0f }
    }

    /** A day without matches, and when the next one is. */
    private fun empty(p: Pane, all: List<Match>, taste: Taste, fetchedAt: Long, busy: Boolean, now: Long, fmt: TimeFmt, middle: Float = p.h / 2) {
        if (busy || (all.isEmpty() && fetchedAt == 0L)) return p.message("Loading matches\u2026", middle = middle)
        val next = MatchPick.next(all, taste, now) ?: return p.message("No matches today", "Tap for the full list", middle)
        val at = listOf(fmt.dayOrDate(next.at, now), if (next.timeKnown) fmt.time(next.at) else "").filter { it.isNotEmpty() }.joinToString(" ")
        p.message("No matches today", p.fit("Next: ${next.home.short} \u2013 ${next.away.short}, $at", p.tp(11f, p.text2), p.w - 2 * p.pad), middle)
    }

    /** Gold while it is being played, green once it is over, and the theme's own colour before. */
    fun stateInk(m: Match, now: Long): Int = when {
        m.running(now) -> Ink.CREAM
        m.state == MatchState.POST -> Ink.DONE
        else -> Ink.ACCENT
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
        else -> fmt.dayOrDate(m.at, now)
    }

    private fun dayBefore(m: Match, now: Long, fmt: TimeFmt) = fmt.date(m.at).let { d ->
        if (d < fmt.date(now).minusDays(6)) " \u00B7 ${fmt.dayOrDate(m.at, now)}" else if (d < fmt.date(now)) " \u00B7 ${fmt.weekday(m.at)}" else ""
    }

    private fun caption(m: Match) = if (m.round > 0) "${m.comp.name} \u00B7 ${m.stage}" else m.comp.name

    private fun nameInk(p: Pane, m: Match, home: Boolean): Int {
        val lost = m.state == MatchState.POST && m.pens.isEmpty() && (if (home) m.homeScore < m.awayScore else m.awayScore < m.homeScore)
        return if (lost) p.text2 else Ink.TEXT
    }

    private fun edge(p: Pane) = p.pad - (if (p.style == Style.TRANSPARENT) 5f else 6f)

    /**
     * One match's card. Its edges carry the two teams' colours, home on the left and away on the right, until it is over:
     * then every card has the same green ones. The outline is gold while it is being played, stronger for a favourite.
     */
    private fun card(p: Pane, m: Match, r: RectF, now: Long, favourite: Boolean) {
        val on = m.running(now)
        val rad = min(13f, r.height() * 0.34f)
        if (p.style == Style.TRANSPARENT) p.c.drawRoundRect(r, rad, rad, p.fill(Ink.a(Ink.NIGHT, 0.34f)))
        p.c.drawRoundRect(r, rad, rad, p.fill(if (on) Ink.a(Ink.CREAM, 0.11f) else Ink.a(Ink.ACCENT, if (favourite) 0.13f else 0.05f)))
        val shape = Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) }
        val done = m.state == MatchState.POST
        val strength = if (done) 0.75f else if (m.over(now)) 0.5f else 0.95f
        p.c.save()
        p.c.clipPath(shape)
        p.c.drawRect(r.left, r.top, r.left + 3.6f, r.bottom, p.fill(Ink.a(if (done) Ink.DONE else TeamColors.of(p.ctx, m.home), strength)))
        p.c.drawRect(r.right - 3.6f, r.top, r.right, r.bottom, p.fill(Ink.a(if (done) Ink.DONE else TeamColors.of(p.ctx, m.away), strength)))
        p.c.restore()
        p.c.drawRoundRect(r, rad, rad, p.stroke(if (on) Ink.a(Ink.CREAM, 0.55f) else Ink.a(Ink.ACCENT, if (favourite) 0.38f else 0.20f), 0.9f, shadow = false))
    }

    private fun row(p: Pane, m: Match, now: Long, fmt: TimeFmt, fresh: Boolean, full: RectF, more: Float, favourite: Boolean) {
        card(p, m, full, now, favourite)
        val r = RectF(full.left, full.top, full.right, full.bottom - more)
        val cx = p.w / 2f
        val on = m.running(now)
        val badge = if (r.height() < 37f) 19f else 22f
        val capSize = if (r.height() < 37f) 9.4f else 10f
        val cy = r.top + (r.height() - badge - capSize - 1.5f) / 2f + badge / 2f
        val score = m.state == MatchState.LIVE || m.state == MatchState.POST
        val centreP = p.tp(if (score) 15f else 12.4f, if (on) Ink.CREAM else Ink.TEXT, if (score) 700 else 620)
        p.text(centre(m, now, fmt), cx, cy + centreP.textSize * 0.355f, centreP, Paint.Align.CENTER)

        val bx = 33f
        badge(p, m.home, cx - bx - badge, cy - badge / 2, badge)
        badge(p, m.away, cx + bx, cy - badge / 2, badge)
        val nx = bx + badge + 5.5f
        val nameW = cx - nx - r.left - 9f
        name(p, m.home.short, nameInk(p, m, true), cx - nx, cy, nameW, Paint.Align.RIGHT)
        name(p, m.away.short, nameInk(p, m, false), cx + nx, cy, nameW, Paint.Align.LEFT)

        val state = status(m, now, fmt, fresh)
        val stateP = p.tp(capSize, stateInk(m, now), 660)
        val capP = p.tp(capSize, p.text2, 460)
        val gap = if (state.isEmpty()) "" else if (m.state == MatchState.POST) "    " else "  \u00B7  "
        val room = r.width() - 24f - stateP.measureText(state) - capP.measureText(gap)
        val cap = caption(m).let { if (capP.measureText(it) <= room) it else p.fit(m.comp.name, capP, room) }
        val x = cx - (stateP.measureText(state) + capP.measureText(gap + cap)) / 2f
        val base = cy + badge / 2f + 1.5f + capSize * 0.86f
        if (m.state == MatchState.POST) {
            val pill = RectF(x - 5f, base - capSize * 0.98f, x + stateP.measureText(state) + 5f, base + capSize * 0.30f)
            p.c.drawRoundRect(pill, pill.height() / 2f, pill.height() / 2f, p.fill(Ink.a(Ink.DONE, 0.24f)))
        }
        p.text(state, x, base, stateP)
        p.text(gap + cap, x + stateP.measureText(state), base, capP)
        if (more > 0f) scorers(p, m, cx, base + 12.5f, full.width() / 2f - 20f, capSize)
    }

    /** Who scored and when, home on the left and away on the right of a small ball. */
    private fun scorers(p: Pane, m: Match, cx: Float, base: Float, room: Float, size: Float) {
        val tp = p.tp(size, Ink.TEXT, 500)
        ball(p, cx, base - size * 0.34f, 3.1f)
        for (home in listOf(true, false)) {
            val names = m.scorers(home)
            // Every scorer counts the same, so if the names don't fit in full they lose their initials before any is cut.
            val text = listOf(names, names.map { it.replaceFirst(Regex("^\\p{L}\\. "), "") }).map { it.joinToString(", ") }.let { v -> v.firstOrNull { tp.measureText(it) <= room } ?: p.fit(v.last(), tp, room) }
            if (home) p.text(text, cx - 9f, base, tp, Paint.Align.RIGHT) else p.text(text, cx + 9f, base, tp, Paint.Align.LEFT)
        }
    }

    private fun ball(p: Pane, x: Float, y: Float, r: Float) {
        p.c.drawCircle(x, y, r, p.fill(Ink.CREAM))
        p.c.drawCircle(x, y, r * 0.42f, p.fill(Ink.NIGHT))
    }

    /** Set a long name a little smaller before cutting it. */
    private fun name(p: Pane, s: String, ink: Int, x: Float, cy: Float, maxW: Float, align: Paint.Align) {
        val size = listOf(13f, 12.4f, 11.8f, 11.2f, 10.6f, 10.1f).firstOrNull { p.tp(it, ink, 540).measureText(s) <= maxW } ?: 10.1f
        val np = p.tp(size, ink, 540)
        p.text(p.fit(s, np, maxW), x, cy + size * 0.355f, np, align)
    }

    /** One match with room to breathe: badges at the sides, names under them, the time or score between. */
    private fun feature(p: Pane, m: Match, now: Long, fmt: TimeFmt, fresh: Boolean, y: Float, hgt: Float) {
        val cx = p.w / 2f
        val on = m.running(now)
        val names = max(m.scorers(true).size, m.scorers(false).size)
        // With height to spare, the scorers are listed under each team, one to a line.
        val lines = min(names, ((hgt - 52f - 17f - 14f) / 13f).toInt()).coerceAtLeast(0)
        val size = min(52f, hgt - 32f)
        val block = size + 17f + if (lines > 0) 8f + lines * 13f else 0f
        val inside = Path().apply { addRoundRect(RectF(1f, 1f, p.w - 1f, p.h - 1f), 24f, 24f, Path.Direction.CW) }
        val y0 = y + (hgt - block) / 2f
        val side = p.pad + (p.w / 2f - p.pad) * 0.36f
        for ((s, x, home) in listOf(Triple(m.home, side, true), Triple(m.away, p.w - side, false))) {
            // A soft light in the team's colour, so the two sides of the card belong to them. Without a card it would hang in the air.
            if (p.style != Style.TRANSPARENT) {
                val glow = size * 1.15f
                val tint = if (m.state == MatchState.POST) Ink.DONE else TeamColors.of(p.ctx, s)
                p.c.save()
                p.c.clipPath(inside)
                p.c.drawCircle(x, y0 + size / 2, glow, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(x, y0 + size / 2, glow, Ink.a(tint, 0.34f), Ink.a(tint, 0f), Shader.TileMode.CLAMP)
                })
                p.c.restore()
            }
            badge(p, s, x - size / 2, y0, size)
            val reach = side + size / 2f + 8f
            p.hit(if (home) 0f else p.w - reach, y, reach, hgt, Act.OpenTeam(s))
            val np = p.tp(12.5f, nameInk(p, m, home), 560)
            p.text(p.fit(s.short, np, (side - 4f) * 2f), x, y0 + size + 14f, np, Paint.Align.CENTER)
            val sp = p.tp(10.4f, p.text2, 480)
            m.scorers(home).take(lines).forEachIndexed { i, t -> p.text(p.fit(t, sp, (side - 4f) * 2f), x, y0 + size + 14f + 8f + 13f * (i + 1) - 2f, sp, Paint.Align.CENTER) }
        }
        val mid = y0 + (size + 17f) / 2f
        val room = p.w - 2 * (side + size / 2f) - 8f
        val text = centre(m, now, fmt)
        val big = listOf(28f, 25f, 22f, 19f).firstOrNull { p.tp(it, Ink.TEXT, 380, display = true).measureText(text) <= room } ?: 17f
        p.text(text, cx, mid - 1f, p.tp(big, if (on) Ink.CREAM else Ink.TEXT, 380, display = true), Paint.Align.CENTER)
        val state = status(m, now, fmt, fresh).ifEmpty { "Today" }
        p.text(state, cx, mid + 14f, p.tp(11f, stateInk(m, now), 620), Paint.Align.CENTER)
        val capP = p.tp(10f, p.text2, 460)
        p.text(p.fit(m.comp.name, capP, room), cx, mid + 27f, capP, Paint.Align.CENTER)
    }

    internal fun badge(p: Pane, s: Side, x: Float, y: Float, size: Float) {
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

    private fun describe(shown: List<Match>, told: List<Story>, now: Long, fmt: TimeFmt): String =
        (if (shown.isEmpty()) "Matches, nothing to show"
        else "Matches: " + shown.joinToString("; ") { "${it.home.short} ${centre(it, now, fmt)} ${it.away.short} ${status(it, now, fmt, true)}".trim() }) + told.joinToString("") { ". ${it.title}" }
}
