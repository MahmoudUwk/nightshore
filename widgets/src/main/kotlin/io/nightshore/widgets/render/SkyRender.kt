package io.nightshore.widgets.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.PowerManager
import android.provider.Settings
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.Sky
import io.nightshore.widgets.data.Weather
import io.nightshore.widgets.data.skyOf
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** How a scene moves; each has a layout of its own, because a widget can only animate what its XML says. */
enum class SkyMove { BLEND, RAIN, SNOW, CLOUD }

/** One turn of the sky: some stills and the way they move, or [still] for a turn with nothing in it. */
class SkyScene(val move: SkyMove, val frames: List<Bitmap>) {
    val still: Boolean get() = frames.isEmpty()
}

/**
 * The weather outside, moving slowly behind the figures: rain, snow, twinkling stars, sun rays, drifting cloud, and on
 * dry nights an aurora now and then. Most turns are still, so the launcher is idle most of the time. The pictures are
 * small and soft, because they are only ever seen stretched and faint.
 */
object SkyRender {
    private val STILL = SkyScene(SkyMove.BLEND, emptyList())

    /** Nothing when the user, the battery saver or the system's "remove animations" says no. */
    fun allowed(ctx: Context): Boolean =
        Prefs(ctx).skyScenes && !ctx.getSystemService(PowerManager::class.java).isPowerSaveMode &&
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

    /**
     * The turns for this weather, in order. [sunX], [sunY] is where the weather glyph stands, in dp. The launcher starts
     * over at the first one each time the widget is redrawn, and most looks at a home screen are over before the second,
     * so on dry nights one redraw in three opens with the aurora.
     */
    fun turns(wx: Weather, w: Float, h: Float, room: Float, sunX: Float, sunY: Float, now: Long): List<SkyScene> {
        val sky = skyOf(wx.code)
        // [room] is what the widget may still carry. The aurora is all softness and stretches well, so it takes least.
        val glow = (room * 0.09f).coerceIn(12_000f, 44_000f)
        val spare = (room - 3 * glow).coerceAtLeast(30_000f)
        val one = min(260_000f, spare)
        val three = min(170_000f, spare / 3f)
        fun night(usual: SkyScene) = if (now / (15 * 60_000L) % 3 == 0L) listOf(aurora(w, h, glow), STILL, usual, STILL) else listOf(usual, STILL, aurora(w, h, glow), STILL)
        return when (sky) {
            Sky.RAIN, Sky.THUNDER -> listOf(rain(w, h, one, 46), STILL)
            Sky.DRIZZLE -> listOf(rain(w, h, one, 24), STILL)
            Sky.SNOW -> listOf(snow(w, h, one), STILL)
            Sky.CLEAR, Sky.PARTLY ->
                if (wx.isDay) listOf(sun(w, h, three, sunX, sunY), STILL) else night(stars(w, h, three))
            Sky.CLOUDY, Sky.FOG -> if (wx.isDay) listOf(clouds(w, h, one), STILL) else night(clouds(w, h, one))
        }
    }

    private fun bitmap(w: Float, h: Float, scale: Float) = Bitmap.createBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)

    /** Draws in dp at [scale], or less when that would pass [budget] pixels: a widget may only carry so much picture. */
    private inline fun draw(w: Float, h: Float, scale: Float, budget: Float, body: Canvas.() -> Unit): Bitmap {
        val s = min(scale, sqrt(budget / (w * h)))
        return bitmap(w, h, s).also { Canvas(it).apply { scale(s, s); body() } }
    }

    /** Thin slanted streaks. Whatever leaves the bottom edge re-enters at the top, so the tile has no seam. */
    private fun rain(w: Float, h: Float, budget: Float, count: Int): SkyScene {
        val r = Random(7)
        val b = draw(w, h, 1.5f, budget) {
            repeat((count * h / 200f).toInt()) {
                val x = r.nextFloat() * (w + 20f)
                val y = r.nextFloat() * h
                val near = r.nextFloat()
                val len = 7f + near * 13f
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.7f + near * 0.7f; strokeCap = Paint.Cap.ROUND }
                for (dy in floatArrayOf(-h, 0f, h)) {
                    p.shader = LinearGradient(x, y + dy, x - len * 0.16f, y + dy + len, Ink.a(Ink.RAIN, 0f), Ink.a(0xFFBBD6FF.toInt(), 0.22f + near * 0.38f), Shader.TileMode.CLAMP)
                    drawLine(x, y + dy, x - len * 0.16f, y + dy + len, p)
                }
            }
        }
        return SkyScene(SkyMove.RAIN, listOf(b, b))
    }

    private fun snow(w: Float, h: Float, budget: Float): SkyScene {
        val r = Random(11)
        val b = draw(w, h, 1.5f, budget) {
            repeat((44 * h / 200f).toInt()) {
                val x = r.nextFloat() * w
                val y = r.nextFloat() * h
                val near = r.nextFloat()
                val rad = 0.8f + near * 1.7f
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                for (dy in floatArrayOf(-h, 0f, h)) {
                    p.shader = RadialGradient(x, y + dy, rad * 1.5f, intArrayOf(Ink.a(0xFFFFFFFF.toInt(), 0.35f + near * 0.45f), Ink.a(0xFFFFFFFF.toInt(), 0.2f + near * 0.3f), 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                    drawCircle(x, y + dy, rad * 1.5f, p)
                }
            }
        }
        return SkyScene(SkyMove.SNOW, listOf(b, b))
    }

    /** The same stars in three moods; melting from one to the next makes each twinkle in its own time. */
    private fun stars(w: Float, h: Float, budget: Float): SkyScene = SkyScene(SkyMove.BLEND, List(3) { frame ->
        val r = Random(23)
        draw(w, h, 1.8f, budget) {
            repeat((58 * h / 200f).toInt()) { i ->
                val x = r.nextFloat() * w
                val y = r.nextFloat().pow(1.5f) * h
                val low = y / h > 0.55f // among the rows of small figures a bright star would pass for a dot or a degree sign
                val size = r.nextFloat()
                val phase = r.nextFloat()
                val glow = 0.25f + 0.75f * (0.5f + 0.5f * sin(2 * PI * (phase + frame / 3.0))).toFloat()
                val tint = if (i % 6 == 0) Ink.CREAM else 0xFFF2F6FF.toInt()
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ink.a(tint, glow * (0.35f + size * 0.5f) * (if (low) 0.5f else 1f)) }
                drawCircle(x, y, 0.45f + size * 0.75f, p)
                if (size > 0.90f && !low) {
                    val arm = 3.2f + 2.6f * glow
                    p.strokeWidth = 0.6f
                    p.color = Ink.a(tint, glow * 0.55f)
                    drawLine(x - arm, y, x + arm, y, p)
                    drawLine(x, y - arm, x, y + arm, p)
                }
            }
        }
    })

    /** Soft light and broad rays from where the weather glyph stands. */
    private fun sun(w: Float, h: Float, budget: Float, sx: Float, sy: Float): SkyScene = SkyScene(SkyMove.BLEND, List(3) { frame ->
        draw(w, h, 0.6f, budget) {
            val reach = w * 0.82f
            drawPaint(Paint().apply {
                shader = RadialGradient(sx, sy, reach * 0.62f, intArrayOf(Ink.a(0xFFFFE2A6.toInt(), 0.34f), Ink.a(0xFFFFD98F.toInt(), 0.10f), 0x00FFD98F), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            })
            val ray = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(sx, sy, reach, intArrayOf(Ink.a(0xFFFFE7B8.toInt(), 0.20f), Ink.a(0xFFFFE7B8.toInt(), 0.07f), 0x00FFE7B8), floatArrayOf(0.05f, 0.5f, 1f), Shader.TileMode.CLAMP)
                maskFilter = BlurMaskFilter(6f, BlurMaskFilter.Blur.NORMAL)
            }
            for (i in 0 until 9) {
                val a = 2 * PI * (i / 9.0) + frame * 0.21 + 0.1
                val half = 0.055 + 0.03 * sin(i * 2.1 + frame * 2.0)
                drawPath(Path().apply {
                    moveTo(sx, sy)
                    lineTo(sx + (reach * cos(a - half)).toFloat(), sy + (reach * sin(a - half)).toFloat())
                    lineTo(sx + (reach * cos(a + half)).toFloat(), sy + (reach * sin(a + half)).toFloat())
                    close()
                }, ray)
            }
        }
    })

    private fun clouds(w: Float, h: Float, budget: Float): SkyScene {
        val r = Random(5)
        val b = draw(w, h, 0.4f, budget) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL) }
            repeat(5) { i ->
                val cx = w * (i + r.nextFloat() * 0.7f) / 5f
                val cy = h * (0.08f + r.nextFloat() * 0.62f)
                val size = 26f + r.nextFloat() * 24f
                p.color = Ink.a(0xFFDCE8FF.toInt(), 0.07f + r.nextFloat() * 0.05f)
                for (dx in floatArrayOf(-w, 0f, w)) for (k in -2..2) {
                    val s = size * (1f - 0.17f * k * k)
                    drawOval(cx + dx + k * size * 0.62f - s, cy - s * 0.42f, cx + dx + k * size * 0.62f + s, cy + s * 0.42f, p)
                }
            }
        }
        return SkyScene(SkyMove.CLOUD, listOf(b, b))
    }

    /**
     * Curtains of light: a wavering lower edge, bright just above it and fading upwards from green through teal to
     * violet, with fine vertical folds. Three moments of the same curtain, which melt into one another.
     */
    private fun aurora(w: Float, h: Float, budget: Float): SkyScene = SkyScene(SkyMove.BLEND, List(3) { frame ->
        val nx = min(220, sqrt(budget * w / h).toInt())
        val ny = (nx * h / w).toInt().coerceIn(40, 330)
        val px = IntArray(nx * ny)
        val t = frame * 0.9
        for (x in 0 until nx) {
            val u = x / (nx - 1.0)
            for (band in 0..1) {
                val edge = if (band == 0) 0.62 + 0.10 * sin(u * 5.2 + t) + 0.045 * sin(u * 12.0 - t * 1.6)
                else 0.40 + 0.08 * sin(u * 6.4 + 2.1 - t * 0.8) + 0.035 * sin(u * 15.0 + t)
                val folds = 0.62 + 0.24 * sin(u * 31.0 + 2.6 * sin(u * 4.0 + t) + t * 2) + 0.14 * sin(u * 73.0 - t * 3)
                val sweep = 0.45 + 0.55 * sin(PI * (u * 0.9 + 0.05 + 0.10 * sin(t + band)))
                val power = folds * sweep * (if (band == 0) 0.62 else 0.36)
                for (y in 0 until ny) {
                    val v = y / (ny - 1.0)
                    val up = edge - v
                    // The lower edge comes in over a few rows, or its waver would show as steps once stretched.
                    val glow = exp(-maxOf(up, 0.0) * 4.6) / (1 + exp(-up / 0.016))
                    val a = power * glow
                    if (a < 0.004) continue
                    val k = (up / 0.45).coerceIn(0.0, 1.0)
                    val c = if (k < 0.5) mix(0xFF63F5B1.toInt(), 0xFF45CBE6.toInt(), k * 2) else mix(0xFF45CBE6.toInt(), 0xFFA67BFF.toInt(), k * 2 - 1)
                    val i = y * nx + x
                    px[i] = over(px[i], c, a.coerceAtMost(0.75))
                }
            }
        }
        Bitmap.createBitmap(px, nx, ny, Bitmap.Config.ARGB_8888)
    })

    private fun mix(a: Int, b: Int, t: Double) = androidx.core.graphics.ColorUtils.blendARGB(a, b, t.toFloat())

    /** Adds light of colour [c] to a pixel that may already hold some. */
    private fun over(old: Int, c: Int, a: Double): Int {
        val oa = (old ushr 24) / 255.0
        val na = 1 - (1 - oa) * (1 - a)
        fun ch(s: Int) = (((old shr s and 255) * oa + (c shr s and 255) * a) / (oa + a)).toInt().coerceIn(0, 255)
        return ((na * 255).toInt() shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
