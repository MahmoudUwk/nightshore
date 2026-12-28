package io.nightshore.widgets.render

import android.content.Context
import android.graphics.Paint
import android.graphics.Path
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.Task
import kotlin.math.min

/** The to-do list on the home screen. The ring in front of a task ticks it off right there; the rest of it opens the list. */
object TodoRender {
    private const val HEADER = 26f
    private const val COMPACT_H = 100f
    private const val RING = 17f

    fun render(ctx: Context, w: Float, h: Float, style: Style, all: List<Task>): Rendered {
        val p = Pane(ctx, w, h, style)
        p.background()
        val left = all.filter { !it.done }
        val pad = p.pad
        if (h < COMPACT_H) {
            // One row: the first thing to do, and how many wait behind it.
            val plus = 14f
            val cy = h / 2f
            Glyphs.plus(p, w - pad - plus, cy, plus)
            val right = w - pad - plus * 2 - 10f
            val t = left.firstOrNull()
            if (t == null) {
                p.text(p.fit(if (all.isEmpty()) "Nothing to do" else "All done", p.tp(14f, Ink.TEXT, 560), right - pad), pad + 4f, cy + 5f, p.tp(14f, Ink.TEXT, 560))
                p.hit(0f, 0f, w, h, Act.Todo)
            } else {
                val more = if (left.size > 1) "+${left.size - 1}" else ""
                val moreP = p.tp(12f, Ink.ACCENT, 620)
                val room = right - (pad + RING + 13f) - (if (more.isEmpty()) 0f else moreP.measureText(more) + 10f)
                val l = p.wrap(t.text, room, p.tp(14f, Ink.TEXT, 560), if (h >= 56f) 2 else 1)
                ring(p, pad + 2f, cy, false)
                p.c.save(); p.c.translate(pad + RING + 13f, cy - l.height / 2f); l.draw(p.c); p.c.restore()
                if (more.isNotEmpty()) p.text(more, right, cy + 4.3f, moreP, Paint.Align.RIGHT)
                p.hit(0f, 0f, w, h, Act.OpenTask(t.id))
                p.hit(0f, 0f, pad + RING + 9f, h, Act.TickTask(t.id))
            }
            p.hit(right, 0f, w - right, h, Act.AddTask)
            return p.done(describe(left, all), Act.Todo)
        }
        val top = if (style == Style.TRANSPARENT) 5f else 12f
        val bottom = h - if (style == Style.TRANSPARENT) 3f else 9f
        val headY = top + HEADER / 2f
        val dot = if (left.isEmpty()) Ink.DONE else Ink.ACCENT
        p.c.drawCircle(pad + 7f, headY, 5.4f, p.fill(Ink.a(dot, 0.22f)))
        p.c.drawCircle(pad + 7f, headY, 2.7f, p.fill(dot))
        val titleP = p.tp(14f, Ink.TEXT, 650, spacing = 0.01f).apply { fontFeatureSettings = "" } // or the hyphen is as wide as a figure
        p.text("To-do", pad + 18f, headY + 4.8f, titleP)
        if (all.isNotEmpty()) p.text("  \u00B7  " + if (left.isEmpty()) "all done" else "${left.size} left", pad + 18f + titleP.measureText("To-do"), headY + 4.4f, p.tp(11f, p.text2, 460))
        Glyphs.plus(p, w - pad - HEADER / 2f, headY, HEADER / 2f)
        val y0 = top + HEADER + 7f
        if (all.isEmpty()) {
            p.message("Nothing to do", "Tap + to add something", y0 + (bottom - y0) / 2f)
            p.hit(0f, y0, w, h - y0, Act.AddTask)
        } else {
            val x = pad + 2f
            val tx = x + RING + 11f
            val room = w - pad - tx
            var y = y0
            for ((i, t) in all.withIndex()) {
                val tp = p.tp(13.4f, if (t.done) p.text2 else Ink.TEXT, if (t.done) 440 else 520)
                val l = p.wrap(t.text, room, tp, if (t.done) 1 else 2)
                val rowH = maxOf(l.height + 14f, 33f)
                if (i > 0 && y + rowH > bottom + 2f) {
                    // Whoever has more to do than fits should know.
                    val hidden = left.size - i
                    if (hidden > 0 && bottom - y >= 12f) p.text("+$hidden more", tx, min(bottom - 2f, y + 12f), p.tp(11f, Ink.ACCENT, 600))
                    break
                }
                val cy = y + rowH / 2f
                ring(p, x, cy, t.done)
                p.c.save(); p.c.translate(tx, cy - l.height / 2f); l.draw(p.c); p.c.restore()
                if (t.done) p.c.drawLine(tx, cy + 0.5f, tx + l.getLineWidth(0), cy + 0.5f, p.stroke(Ink.a(p.text2, 0.8f), 1f, shadow = false))
                p.hit(0f, y, w, rowH, Act.OpenTask(t.id))
                p.hit(0f, y, tx - 2f, rowH, Act.TickTask(t.id))
                y += rowH
            }
        }
        p.hit(w - pad - HEADER - 10f, 0f, HEADER + 10f + pad, y0 - 2f, Act.AddTask)
        return p.done(describe(left, all), Act.Todo)
    }

    private fun ring(p: Pane, x: Float, cy: Float, done: Boolean) {
        val r = RING / 2f
        if (!done) {
            p.c.drawCircle(x + r, cy, r - 0.8f, p.fill(Ink.a(Ink.ACCENT, 0.10f)))
            p.c.drawCircle(x + r, cy, r - 0.8f, p.stroke(Ink.a(Ink.ACCENT, 0.85f), 1.5f))
            return
        }
        p.c.drawCircle(x + r, cy, r - 0.4f, p.fill(Ink.a(Ink.DONE, 0.26f)))
        p.c.drawPath(Path().apply { moveTo(x + r * 0.56f, cy + r * 0.04f); lineTo(x + r * 0.88f, cy + r * 0.36f); lineTo(x + r * 1.46f, cy - r * 0.34f) }, p.stroke(Ink.DONE, 1.7f, shadow = false))
    }

    private fun describe(left: List<Task>, all: List<Task>): String =
        if (all.isEmpty()) "To-do list, empty" else if (left.isEmpty()) "To-do list, all done" else "To-do, ${left.size} left: " + left.take(8).joinToString("; ") { it.text }
}
