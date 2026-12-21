package io.nightshore.widgets.render

import android.content.Context
import android.graphics.Path
import android.graphics.RectF
import io.nightshore.widgets.data.NewsItem
import io.nightshore.widgets.data.NewsRepo
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TimeFmt

/** Where the launcher-scrolled list of stories sits inside the news widget, in dp, and what it shows. */
class NewsList(val headerH: Float, val top: Float, val side: Float, val bottom: Float, val items: List<NewsItem>, val now: Long)

/** Editorial category label + luminous stripe color for a news story. */
class NewsTag(val label: String, val color: Int)

/**
 * Editorial AI briefing. On the home screen this renders ONLY the slim header band as a bitmap (~250 KB
 * instead of a full-height multi-megabyte card) while Glance draws the rounded glass surface and native
 * scrolling story list with colored vertical stripes and category labels. [static] bakes the full card for previews.
 */
object NewsRender {
    private const val C_CREAM = 0xFFEAD9B5.toInt()    // TOP STORY
    private const val C_MINT = 0xFF7CE3C3.toInt()     // HARDWARE / CHIPS
    private const val C_CORAL = 0xFFF5A488.toInt()    // POLICY / LAW
    private const val C_LAVENDER = 0xFFC7A8FA.toInt() // OPEN SOURCE / DEV
    private const val C_CYAN = 0xFF7DD3FC.toInt()     // RESEARCH
    private const val C_ROSE = 0xFFF2ACC6.toInt()     // INDUSTRY / DEALS
    private const val C_ICE = 0xFFA8C7FA.toInt()      // MODELS / AI

    // Pre-compiled keyword matchers (allocated once for the process lifetime).
    private val RX_RESEARCH = Regex("\\b(conjecture|theorem|proof|paper|arxiv|research|benchmark|alignment|scientist|math|study)")
    private val RX_POLICY = Regex("\\b(state department|senate|congress|blacklist|sanction|smuggl|lawsuit|court|antitrust|eu |tariff|regulat|copyright|government|pentagon|white house)")
    private val RX_OSS = Regex("\\b(open-source|open source|github|repo|offline|archive|weights|apache|mit |self-host|hugging face|local )")
    private val RX_HW = Regex("\\b(nvidia|chip|gpu|tpu|tsmc|amd|intel|blackwell|silicon|datacenter|data center|robot|hardware|wafer)")
    private val RX_INDUSTRY = Regex("\\b(billion|million|stake|loan|funding|valuation|ipo|acquir|deal|revenue|break even|ftx|investor|startup)")
    private val RX_MODELS = Regex("\\b(openai|anthropic|claude|gemini|grok|gpt|llama|mistral|deepseek|qwen|chatgpt|agent|model)")
    private val FALLBACKS = listOf(
        NewsTag("AI BRIEF", C_ICE),
        NewsTag("TECH", C_MINT),
        NewsTag("INSIGHT", C_LAVENDER),
        NewsTag("UPDATE", C_CYAN),
    )

    fun tagOf(item: NewsItem, index: Int): NewsTag {
        if (index == 0) return NewsTag("TOP STORY", C_CREAM)
        val hay = "${item.title} ${item.summary.take(180)}".lowercase()
        return when {
            RX_RESEARCH.containsMatchIn(hay) -> NewsTag("RESEARCH", C_CYAN)
            RX_POLICY.containsMatchIn(hay) -> NewsTag("POLICY", C_CORAL)
            RX_OSS.containsMatchIn(hay) -> NewsTag("OPEN SOURCE", C_LAVENDER)
            RX_HW.containsMatchIn(hay) -> NewsTag("HARDWARE", C_MINT)
            RX_INDUSTRY.containsMatchIn(hay) -> NewsTag("INDUSTRY", C_ROSE)
            RX_MODELS.containsMatchIn(hay) -> NewsTag("MODELS", C_ICE)
            else -> FALLBACKS[index % FALLBACKS.size]
        }
    }

    fun readMeta(item: NewsItem, now: Long): String {
        val age = NewsRepo.ago(item.at, now)
        val s = item.summary
        // Count word transitions without allocating regex/split arrays.
        var words = 0
        var inWord = false
        for (i in 0 until s.length) {
            val ws = s[i] <= ' '
            if (!ws && !inWord) words++
            inWord = !ws
        }
        val read = when {
            words >= 180 -> "2 min"
            words >= 40 -> "1 min"
            else -> "Quick"
        }
        return "$age ago  \u00B7  $read"
    }

    fun render(
        ctx: Context, w: Float, h: Float, style: Style, items: List<NewsItem>,
        fetchedAt: Long, busy: Boolean, now: Long, static: Boolean = false,
    ): Rendered {
        val top = if (style == Style.TRANSPARENT) 5f else 12f
        val bottom = if (style == Style.TRANSPARENT) 4f else 10f
        val btn = 26f
        val sepY = top + btn + 7f
        val headerH = sepY + 4f

        // Live widget with stories: only allocate a tiny header-sized bitmap (Glance draws the card background).
        val bmpH = if (!static && items.isNotEmpty()) headerH else h
        val p = Pane(ctx, w, bmpH, style)
        if (static || items.isEmpty()) p.background()
        val pad = p.pad

        val headY = top + btn / 2f
        val rx = w - pad - btn / 2f
        refreshButton(p, rx, headY, btn)
        p.hit(rx - btn / 2f - 10f, 0f, btn + pad + 10f, top + btn + 6f, Act.Refresh)

        val dotCx = pad + 7f
        if (static || !p.motionOn) {
            p.c.drawCircle(dotCx, headY, 5.4f, p.fill(Ink.a(Ink.ACCENT, 0.22f)))
            p.c.drawCircle(dotCx, headY, 2.7f, p.fill(Ink.ACCENT))
        } else {
            p.fx(FxKind.BEACON, dotCx - 10f, headY - 10f, 20f, 20f, Ink.ACCENT)
        }

        val titleX = pad + 18f
        val titleP = p.tp(14f, Ink.TEXT, 650, spacing = 0.01f)
        p.text("AI briefing", titleX, headY + 4.8f, titleP)
        val meta = when {
            busy -> "Updating\u2026"
            items.isEmpty() -> ""
            else -> TimeFmt(ctx, TimeFmt.displayZone(ctx)).time(fetchedAt)
        }
        if (meta.isNotEmpty()) {
            p.text("  \u00B7  $meta", titleX + titleP.measureText("AI briefing"), headY + 4.4f, p.tp(11f, p.text2, 460))
        }

        if (!p.floating) {
            p.c.drawLine(pad, sepY, w - pad, sepY, p.stroke(Ink.a(Ink.ACCENT, 0.14f), 0.8f, shadow = false))
        }

        if (items.isEmpty()) {
            p.message(if (busy) "Fetching headlines\u2026" else "No headlines yet", if (busy) null else "Tap the arrow to load")
            return p.done("AI briefing, nothing loaded", Act.Refresh)
        }

        val listTop = sepY + 8f
        val side = pad
        if (static) drawRows(p, items, side, listTop, h - bottom, now)
        return Rendered(
            p.bitmap, p.hits, "AI briefing, ${items.size} stories", Act.OpenStory(""),
            list = if (static) null else NewsList(headerH, listTop, side, bottom, items, now),
            fx = p.fxList,
        )
    }

    /** Static preview matching the live Glance briefing: every story gets its own colored stripe & label. */
    private fun drawRows(p: Pane, items: List<NewsItem>, side: Float, top: Float, bottom: Float, now: Long) {
        var y = top
        val fullW = p.w - 2 * side
        for ((i, item) in items.withIndex()) {
            val tag = tagOf(item, i)
            if (i == 0) {
                val innerX = side + 16f
                val innerW = fullW - 26f
                val title = p.wrap(item.title, innerW, p.tp(17f, Ink.TEXT, 680), 3)
                val deck = if (item.summary.isEmpty()) null else p.wrap(item.summary.take(220), innerW, p.tp(12.5f, p.text2, 440), 2)
                val cardH = 12f + 13f + 5f + title.height + (deck?.let { it.height + 6f } ?: 0f) + 12f
                p.c.drawRoundRect(RectF(side, y, side + fullW, y + cardH), 16f, 16f, p.fill(Ink.a(Ink.ACCENT, if (p.floating) 0.18f else 0.12f)))
                p.c.drawRoundRect(RectF(side, y, side + fullW, y + cardH), 16f, 16f, p.stroke(Ink.a(Ink.ACCENT, 0.22f), 0.8f, shadow = false))
                p.c.drawRoundRect(RectF(side + 6f, y + 11f, side + 9.5f, y + cardH - 11f), 2f, 2f, p.fill(tag.color))
                val eyP = p.tp(10f, tag.color, 720, spacing = 0.10f)
                p.text(tag.label, innerX, y + 21f, eyP)
                p.text("  \u00B7  ${readMeta(item, now)}", innerX + eyP.measureText(tag.label) + 2f, y + 21f, p.tp(10.5f, p.text2, 500))
                val ty = y + 30f
                p.c.save(); p.c.translate(innerX, ty); title.draw(p.c); p.c.restore()
                deck?.let {
                    p.c.save(); p.c.translate(innerX, ty + title.height + 6f); it.draw(p.c); p.c.restore()
                }
                y += cardH + 6f
            } else {
                val stripeX = side + 2f
                val textX = side + 14f
                val textW = fullW - 16f
                val title = p.wrap(item.title, textW, p.tp(15.5f, Ink.TEXT, 580), 3)
                val rowH = 11f + 13f + 4f + title.height + 11f
                if (y + rowH > bottom + 2f) break
                if (i > 1) {
                    p.c.drawLine(side + 2f, y, side + fullW - 2f, y, p.stroke(Ink.a(Ink.ACCENT, 0.14f), 0.8f, shadow = false))
                }
                p.c.drawRoundRect(RectF(stripeX, y + 11f, stripeX + 3.5f, y + rowH - 11f), 2f, 2f, p.fill(tag.color))
                val eyP = p.tp(10f, tag.color, 720, spacing = 0.09f)
                p.text(tag.label, textX, y + 20f, eyP)
                p.text("  \u00B7  ${readMeta(item, now)}", textX + eyP.measureText(tag.label) + 2f, y + 20f, p.tp(10.5f, p.text2, 480))
                val ty = y + 27f
                p.c.save(); p.c.translate(textX, ty); title.draw(p.c); p.c.restore()
                y += rowH
            }
        }
    }

    /** An open circle with a solid arrowhead on its leading end. */
    private fun refreshButton(p: Pane, cx: Float, cy: Float, size: Float) {
        val r = size / 2f
        p.c.drawCircle(cx, cy, r, p.fill(Ink.a(Ink.ACCENT, if (p.floating) 0.20f else 0.12f)))
        p.c.drawCircle(cx, cy, r, p.stroke(Ink.a(Ink.ACCENT, 0.32f), 0.8f, shadow = false))
        val a = 5.2f
        p.c.drawArc(RectF(cx - a, cy - a, cx + a, cy + a), -35f, 285f, false, p.stroke(Ink.ACCENT, 1.6f, shadow = false))
        val end = Math.toRadians(250.0)
        val ex = cx + a * kotlin.math.cos(end).toFloat()
        val ey = cy + a * kotlin.math.sin(end).toFloat()
        val tx = -kotlin.math.sin(end).toFloat()
        val ty = kotlin.math.cos(end).toFloat()
        p.c.drawPath(Path().apply {
            moveTo(ex + tx * 3.6f, ey + ty * 3.6f)
            lineTo(ex - ty * 3.0f - tx * 0.8f, ey + tx * 3.0f - ty * 0.8f)
            lineTo(ex + ty * 3.0f - tx * 0.8f, ey - tx * 3.0f - ty * 0.8f)
            close()
        }, p.fill(Ink.ACCENT))
    }
}
