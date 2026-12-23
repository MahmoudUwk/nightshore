package io.nightshore.widgets.render

import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.max

/** High-contrast ON/OFF toggle switch with a label in front of it, shared by the widgets that have one. */
object LabelSwitch {
    /** Returns its leftmost edge (label included). The compact one also places its own tap target for [act]. */
    fun draw(p: Pane, label: String, right: Float, cy: Float, live: Boolean, accent: Int, compact: Boolean, act: Act): Float {
        if (compact) {
            val trackW = 26f
            val trackH = 13f
            val trackX = right - trackW
            val trackY = cy - trackH / 2f
            val lblP = p.tp(8f, if (live) accent else Ink.a(p.text2, 0.72f), 700, spacing = 0.08f)
            val lblW = lblP.measureText(label)
            if (live) {
                p.c.drawRoundRect(
                    RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
                    p.fill(Ink.a(accent, 0.94f)),
                )
                p.c.drawCircle(right - 6.5f, cy, 4.4f, p.fill(0x28000000))
                p.c.drawCircle(right - 6.5f, cy, 4.0f, p.fill(0xFFFFFFFF.toInt()))
            } else {
                p.c.drawRoundRect(
                    RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
                    p.fill(0x38000000),
                )
                p.c.drawRoundRect(
                    RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
                    p.stroke(Ink.a(p.text2, 0.50f), 1.0f, shadow = false),
                )
                p.c.drawCircle(trackX + 6.5f, cy, 3.6f, p.fill(Ink.a(p.text2, 0.76f)))
            }
            p.text(label, trackX - 4f, cy + lblP.textSize * 0.355f, lblP, Paint.Align.RIGHT)
            val left = trackX - 4f - lblW
            p.hit(left - 6f, 0f, right - left + 12f, cy + 16f, act)
            return left
        }

        val trackH = 22f
        val thumbR = 7.5f
        val thumbPad = 3.5f
        val stateP = p.tp(9f, if (live) 0xFF0E141E.toInt() else Ink.a(p.text2, 0.88f), 780, spacing = 0.05f)
        val trackW = max(50f, thumbPad + thumbR * 2f + 4f + stateP.measureText("OFF") + 7f)
        val trackX = right - trackW
        val trackY = cy - trackH / 2f
        if (live) {
            p.c.drawRoundRect(
                RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
                p.fill(Ink.a(accent, 0.94f)),
            )
            val thumbCx = right - thumbPad - thumbR
            p.c.drawCircle(thumbCx, cy, thumbR + 0.8f, p.fill(0x28000000))
            p.c.drawCircle(thumbCx, cy, thumbR, p.fill(0xFFFFFFFF.toInt()))
            stateP.textAlign = Paint.Align.LEFT
            p.c.drawText("ON", trackX + 8.5f, cy + stateP.textSize * 0.355f, stateP)
        } else {
            p.c.drawRoundRect(
                RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
                p.fill(0x38000000),
            )
            p.c.drawRoundRect(
                RectF(trackX, trackY, right, trackY + trackH), trackH / 2f, trackH / 2f,
                p.stroke(Ink.a(p.text2, 0.50f), 1.1f, shadow = false),
            )
            val thumbCx = trackX + thumbPad + thumbR
            p.c.drawCircle(thumbCx, cy, thumbR - 0.8f, p.fill(Ink.a(p.text2, 0.78f)))
            p.text("OFF", right - 7f, cy + stateP.textSize * 0.355f, stateP, Paint.Align.RIGHT)
        }

        val liveLblP = p.tp(9.5f, if (live) accent else Ink.a(p.text2, 0.74f), 680, spacing = 0.08f)
        val liveRight = trackX - 6f
        p.text(label, liveRight, cy + liveLblP.textSize * 0.355f, liveLblP, Paint.Align.RIGHT)
        return liveRight - liveLblP.measureText(label)
    }
}
