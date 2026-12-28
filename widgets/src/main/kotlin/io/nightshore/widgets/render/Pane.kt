package io.nightshore.widgets.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.PathParser
import io.nightshore.widgets.R
import io.nightshore.widgets.data.Moon
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.Sky
import io.nightshore.widgets.data.Style
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The palette. Every colour is derived from one seed: the system's accent (the colour picked in Wallpaper
 * & style), or the original ice blue when "match the system" is off. Surfaces take the seed's hue at low
 * lightness, so in the blue theme this reproduces the first design exactly and in any other theme it shifts
 * as a whole.
 */
object Ink {
    private const val ICE = 0xFFA8C7FA.toInt()
    @Volatile var seed = 0; private set
    @JvmField var ACCENT = ICE
    @JvmField var SURFACE = 0xFF1D283A.toInt()
    @JvmField var TEXT = 0xFFF1F5F9.toInt()
    @JvmField var TEXT2 = 0xFFA7B5C9.toInt()
    /** Secondary text where there is no surface behind it. */
    @JvmField var TEXT2_BRIGHT = 0xFFBCC8D9.toInt()
    @JvmField var BORDER = 0x29A8C7FA
    /** App screens: page, sheet and card backgrounds. */
    @JvmField var NIGHT = 0xFF0B1220.toInt()
    @JvmField var SHEET = 0xFF101A2C.toInt()
    @JvmField var CARD = 0xFF131D30.toInt()
    /** Saturn's cream, for the sun, the moon and "now" markers. It does not follow the theme. */
    const val CREAM = 0xFFEAD9B5.toInt()
    const val RAIN = 0xFF7DB0FF.toInt()
    /** A finished match, whoever played it. Like [CREAM], it does not follow the theme. */
    const val DONE = 0xFF7EE0B5.toInt()

    /** Reads the seed and rebuilds the palette. Returns true when it changed. */
    fun load(ctx: Context): Boolean {
        val wanted = if (Prefs(ctx).matchSystem) ctx.applicationContext.getColor(android.R.color.system_accent1_200) else ICE
        if (wanted == seed) return false
        seed = wanted
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(wanted, hsl)
        val hue = hsl[0]
        val chroma = (hsl[1] / 0.6f).coerceIn(0f, 1f)                  // a grey theme stays grey
        fun tone(s: Float, l: Float) = androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hue, s * chroma, l))
        ACCENT = wanted
        SURFACE = tone(0.33f, 0.17f)
        TEXT = tone(0.30f, 0.96f)
        TEXT2 = tone(0.24f, 0.72f)
        TEXT2_BRIGHT = tone(0.26f, 0.80f)
        BORDER = a(wanted, 0.16f)
        NIGHT = tone(0.49f, 0.084f)
        SHEET = tone(0.47f, 0.118f)
        CARD = tone(0.43f, 0.131f)
        return true
    }

    fun a(color: Int, alpha: Float): Int = (color and 0x00FFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).roundToInt() shl 24)

    /** Calendar colours are pulled toward the palette so a loud calendar cannot break the look. */
    fun soften(color: Int): Int {
        val t = 0.45f
        fun mix(c: Int, d: Int) = (c + (d - c) * t).roundToInt()
        return Color.rgb(mix(Color.red(color), Color.red(ACCENT)), mix(Color.green(color), Color.green(ACCENT)), mix(Color.blue(color), Color.blue(ACCENT)))
    }
}

/** What a tap on some region of a widget does. */
sealed interface Act {
    data object Refresh : Act
    data object Hourly : Act
    data object AddEvent : Act
    data object Settings : Act
    data object PickLocation : Act
    data object CalendarPermission : Act
    data object Alarms : Act
    data object Flip : Act
    data object Pulse : Act
    data object PulseToggleLive : Act
    data object Matches : Act
    data object ToggleVip : Act
    data object BigGames : Act
    data object Todo : Act
    data object AddTask : Act
    data class TickTask(val id: Long) : Act
    data class OpenTask(val id: Long) : Act
    data class OpenBig(val id: String) : Act
    data class OpenMatch(val id: String) : Act
    data class OpenTeam(val team: io.nightshore.widgets.data.Side) : Act
    /** A football story, in the browser. */
    data class ReadStory(val link: String) : Act
    /** Open the in-app news reader, on this story (or on the whole list when the link is empty). */
    data class OpenStory(val link: String) : Act
    data class OpenEvent(val id: Long, val begin: Long, val end: Long, val calendarId: Long) : Act
}

/** A tap target in dp, relative to the widget's top-left corner. */
class Hit(val x: Float, val y: Float, val w: Float, val h: Float, val act: Act)

/** Subtle native AnimatedVectorDrawable overlay driven by launcher ProgressBar (zero wake-ups). */
enum class FxKind { BEACON, SHIMMER, WX_SUN, WX_STARS, WX_RAIN, WX_SNOW }
class Fx(val kind: FxKind, val x: Float, val y: Float, val w: Float, val h: Float, val color: Int)

/** Native live TextClock date+time band laid into the top of expanded weather widgets, in dp. */
class ClockBand(val x: Float, val top: Float, val w: Float, val h: Float, val timeSize: Float, val sub: String, val zoneId: String = "")

class Rendered(
    val bitmap: Bitmap, val hits: List<Hit>, val description: String, val base: Act,
    val list: NewsList? = null,
    val clockBand: ClockBand? = null, val fx: List<Fx> = emptyList(),
    /** Scenes to play behind [bitmap], which then comes without its surface. */
    val sky: List<SkyScene> = emptyList(),
) {
    /** The same for two pictures that look and act the same, so that a widget without news is left alone. */
    fun signature(): Long {
        val crc = java.util.zip.CRC32()
        fun add(b: Bitmap) { crc.update(java.nio.ByteBuffer.allocate(b.byteCount).also { b.copyPixelsToBuffer(it); it.rewind() }) }
        fun add(s: String) = crc.update(s.toByteArray())
        add(bitmap)
        add(hits.joinToString { "${it.x} ${it.y} ${it.w} ${it.h} ${it.act}" } + description + base)
        clockBand?.let { add("${it.x} ${it.top} ${it.w} ${it.h} ${it.timeSize} ${it.sub} ${it.zoneId}") }
        add(fx.joinToString { "${it.kind} ${it.x} ${it.y} ${it.w} ${it.h} ${it.color}" })
        for (t in sky) { add("${t.move}"); t.frames.forEach(::add) }
        list?.let { l -> add(l.items.joinToString { it.link + it.title + NewsRender.readMeta(it, l.now) }) }
        return crc.value
    }
}

/**
 * Android refuses a widget update whose pictures add up to more than one and a half screens, and a launcher may ask for
 * three sizes of the same widget at once. This is one size's share in pixels, with some to spare: about 1.1 million on a
 * 1080 x 2424 phone, under half a million on a 720p one.
 */
object PictureBudget {
    fun perSize(ctx: Context): Float = ctx.resources.displayMetrics.let { it.widthPixels.toFloat() * it.heightPixels * 1.5f * 0.92f / 3f }
}

/**
 * One widget's drawing surface. The canvas is pre-scaled so every coordinate and text size below is in dp;
 * the bitmap is rendered at the display's density (capped so RemoteViews never ships more than ~4 MB).
 */
class Pane(val ctx: Context, val w: Float, val h: Float, val style: Style, maxPixels: Float = 360_000f) {
    val bitmap: Bitmap
    val c: Canvas
    val hits = ArrayList<Hit>()
    val fxList = ArrayList<Fx>()

    // A layout written for a whole widget can be drawn into a horizontal band of a larger one.
    private var bandY = 0f
    private var bandH = -1f
    /** Height the current layout should fill: the band's, or the whole widget's. */
    val bh: Float get() = if (bandH > 0f) bandH else h

    fun band(y0: Float, hgt: Float, draw: () -> Unit) {
        bandY = y0
        bandH = hgt
        c.save()
        c.translate(0f, y0)
        try { draw() } finally {
            c.restore()
            bandY = 0f
            bandH = -1f
        }
    }
    private val glassAlpha = Prefs(ctx).glassAlpha / 100f
    val motionOn: Boolean = Prefs(ctx).widgetMotion

    /** Text and glyphs get a soft dark halo whenever there is no solid surface behind them. */
    val floating: Boolean get() = style != Style.GLASS
    /** Secondary text, lifted a little from the palette's #94A3B8 because the wallpaper shows through. */
    val text2: Int get() = if (floating) Ink.TEXT2_BRIGHT else Ink.TEXT2
    val pad: Float get() = if (style == Style.TRANSPARENT) 6f else 14f

    init {
        Ink.load(ctx)
        // Cap density at 2.4x and total pixels (360K, ~1.4 MB, unless a widget asks for more) so RemoteViews stay crisp yet lean.
        var s = min(ctx.resources.displayMetrics.density, 2.4f)
        val cap = min(maxPixels, PictureBudget.perSize(ctx))
        if (w * h * s * s > cap) s = sqrt(cap / (w * h))
        bitmap = Bitmap.createBitmap(ceil(w * s).toInt().coerceAtLeast(1), ceil(h * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        c = Canvas(bitmap)
        c.scale(s, s)
    }

    /** With [surface] false only the sheen and outline are drawn, for a widget whose fill is a layer of its own. */
    fun background(surface: Boolean = true) {
        val r = RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f)
        val rad = min(24f, h * 0.32f)
        when (style) {
            Style.TRANSPARENT -> Unit
            Style.GLASS -> {
                if (surface) c.drawRoundRect(r, rad, rad, fill(Ink.a(Ink.SURFACE, glassAlpha)))
                // A faint top-lit sheen is what makes the flat fill read as glass.
                val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, 0f, 0f, h * 0.7f, 0x16FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
                }
                c.drawRoundRect(r, rad, rad, sheen)
                c.drawRoundRect(r, rad, rad, stroke(Ink.BORDER, 1f, shadow = false))
            }
            Style.OUTLINE -> {
                if (surface) c.drawRoundRect(r, rad, rad, fill(0x1A0B1220))
                c.drawRoundRect(r, rad, rad, stroke(Ink.a(Ink.ACCENT, 0.5f), 1f, shadow = false))
            }
        }
    }

    fun tp(size: Float, color: Int, weight: Int = 450, display: Boolean = false, spacing: Float = 0f): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Fonts.get(ctx, display)
            fontVariationSettings = "'wght' $weight"
            fontFeatureSettings = "'tnum'"
            textSize = size
            letterSpacing = spacing
            this.color = color
            if (floating) setShadowLayer(3.2f, 0f, 0.7f, 0xD0000000.toInt())
        }

    fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    fun stroke(color: Int, width: Float, shadow: Boolean = floating): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        this.color = color
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        if (shadow) setShadowLayer(2.6f, 0f, 0.6f, 0xC0000000.toInt())
    }

    fun dashed(color: Int, width: Float, on: Float, off: Float): Paint =
        stroke(color, width, shadow = false).apply { pathEffect = DashPathEffect(floatArrayOf(on, off), 0f) }

    /** Shortens [s] with an ellipsis only when it cannot fit [maxW]. */
    fun fit(s: String, p: TextPaint, maxW: Float): String =
        if (p.measureText(s) <= maxW) s else TextUtils.ellipsize(s, p, maxW.coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()

    fun text(s: String, x: Float, baseline: Float, p: Paint, align: Paint.Align = Paint.Align.LEFT) {
        p.textAlign = align
        c.drawText(s, x, baseline, p)
    }

    /** Lays [s] out wrapped to at most [maxLines] lines (ellipsis only past the last), without drawing it. */
    fun wrap(s: String, width: Float, p: TextPaint, maxLines: Int): android.text.StaticLayout {
        p.textAlign = Paint.Align.LEFT
        return android.text.StaticLayout.Builder.obtain(s, 0, s.length, p, width.toInt().coerceAtLeast(1))
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(0f, 1.04f).build()
    }

    /** Draws [s] wrapped to at most [maxLines] lines and returns the height used. */
    fun paragraph(s: String, x: Float, top: Float, width: Float, p: TextPaint, maxLines: Int): Float {
        val layout = wrap(s, width, p, maxLines)
        c.save()
        c.translate(x, top)
        layout.draw(c)
        c.restore()
        return layout.height.toFloat()
    }

    /** Rounded pill with centred label; returns its width. */
    fun pill(label: String, x: Float, y: Float, height: Float, p: TextPaint, tint: Int = Ink.ACCENT): Float {
        val width = p.measureText(label) + height * 0.95f
        val r = RectF(x, y, x + width, y + height)
        c.drawRoundRect(r, height / 2, height / 2, fill(Ink.a(tint, if (floating) 0.22f else 0.14f)))
        c.drawRoundRect(r, height / 2, height / 2, stroke(Ink.a(tint, 0.38f), 0.8f, shadow = false))
        text(label, x + width / 2, y + height / 2 + p.textSize * 0.355f, p, Paint.Align.CENTER)
        return width
    }

    fun message(title: String, sub: String? = null, middle: Float = h / 2) {
        val t = tp(13.5f, Ink.TEXT, 550)
        val y = middle + (if (sub == null) 5f else -2f)
        text(title, w / 2, y, t, Paint.Align.CENTER)
        if (sub != null) text(sub, w / 2, y + 17f, tp(11f, text2), Paint.Align.CENTER)
    }

    fun hit(x: Float, y: Float, w: Float, h: Float, act: Act) {
        if (w > 4 && h > 4) hits += Hit(x.coerceAtLeast(0f), (y + bandY).coerceAtLeast(0f), w, h, act)
    }

    fun fx(kind: FxKind, x: Float, y: Float, w: Float, h: Float, color: Int, always: Boolean = false) {
        if ((always || motionOn) && w > 2 && h > 2) fxList += Fx(kind, x.coerceAtLeast(0f), (y + bandY).coerceAtLeast(0f), w, h, color)
    }

    fun done(description: String, base: Act, clockBand: ClockBand? = null, sky: List<SkyScene> = emptyList()) =
        Rendered(bitmap, hits, description, base, clockBand = clockBand, fx = fxList, sky = sky)
}

object Fonts {
    private var inter: Typeface? = null
    private var outfit: Typeface? = null

    /** Inter for text (true tabular figures); Outfit for the big geometric numerals. */
    fun get(ctx: Context, display: Boolean): Typeface = if (display) {
        outfit ?: ctx.resources.getFont(R.font.outfit).also { outfit = it }
    } else {
        inter ?: ctx.resources.getFont(R.font.inter).also { inter = it }
    }
}

/** Hand-drawn line glyphs on a 24-unit grid, stroked at a constant on-screen weight. */
object Glyphs {
    private fun path(d: String): Path = PathParser.createPathFromPathData(d)
    private fun Path.moved(scale: Float, dx: Float, dy: Float): Path = Path(this).also {
        it.transform(Matrix().apply { setScale(scale, scale); postTranslate(dx, dy) })
    }

    private val cloud = path("M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z")
    private val cloudLow = cloud.moved(0.8f, -0.6f, 5.2f)
    private val cloudUp = cloud.moved(0.94f, 0.7f, -2.6f)
    private val moon = path("M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z")
    private val moonSmall = moon.moved(0.55f, 10.9f, -0.2f)
    private val bolt = path("M12.9 16.4l-2.7 3.5h3.7l-2.5 3.3")
    private val camera = path("M4.5 7.5h8.5a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2H4.5a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2ZM15 10.6l5-2.9v8.6l-5-2.9")

    private fun sun(c: Canvas, cx: Float, cy: Float, r: Float, ray0: Float, ray1: Float, p: Paint) {
        c.drawCircle(cx, cy, r, p)
        for (i in 0 until 8) {
            val a = Math.PI / 4 * i
            val ca = cos(a).toFloat()
            val sa = sin(a).toFloat()
            c.drawLine(cx + ca * ray0, cy + sa * ray0, cx + ca * ray1, cy + sa * ray1, p)
        }
    }

    fun weather(p: Pane, sky: Sky, isDay: Boolean, x: Float, y: Float, size: Float) {
        val c = p.c
        val k = size / 24f
        val sw = (size / 17f).coerceIn(1.3f, 2.3f) / k
        val line = p.stroke(Ink.ACCENT, sw)
        val body = p.stroke(Ink.CREAM, sw)
        val wet = p.stroke(Ink.RAIN, sw)
        c.save()
        c.translate(x, y)
        c.scale(k, k)
        when (sky) {
            Sky.CLEAR -> if (isDay) sun(c, 12f, 12f, 4.2f, 7.3f, 9.6f, body) else c.drawPath(moon, body)
            Sky.PARTLY -> {
                c.save()
                c.clipOutPath(Path(cloudLow).also { it.op(strokeHalo(cloudLow, sw * 1.6f), Path.Op.UNION) })
                if (isDay) sun(c, 16.4f, 7.6f, 3.1f, 5.1f, 6.5f, body) else c.drawPath(moonSmall, body)
                c.restore()
                c.drawPath(cloudLow, line)
            }
            Sky.CLOUDY -> c.drawPath(cloud, line)
            Sky.FOG -> {
                c.drawPath(cloudUp, line)
                c.drawLine(5f, 19.6f, 19f, 19.6f, line)
                c.drawLine(8f, 22.6f, 16f, 22.6f, line)
            }
            Sky.DRIZZLE -> {
                c.drawPath(cloudUp, line)
                c.drawLine(8.2f, 19f, 7.8f, 20.2f, wet)
                c.drawLine(12.2f, 20.8f, 11.8f, 22f, wet)
                c.drawLine(16.2f, 19f, 15.8f, 20.2f, wet)
            }
            Sky.RAIN -> {
                c.drawPath(cloudUp, line)
                c.drawLine(8.4f, 18.9f, 7.3f, 22f, wet)
                c.drawLine(12.6f, 18.9f, 11.5f, 22f, wet)
                c.drawLine(16.8f, 18.9f, 15.7f, 22f, wet)
            }
            Sky.SNOW -> {
                c.drawPath(cloudUp, line)
                val dot = p.fill(Ink.TEXT)
                c.drawCircle(7.8f, 19.6f, 1.05f, dot)
                c.drawCircle(12.2f, 21.8f, 1.05f, dot)
                c.drawCircle(16.6f, 19.6f, 1.05f, dot)
            }
            Sky.THUNDER -> {
                c.drawPath(cloudUp, line)
                c.drawPath(bolt, body)
            }
        }
        c.restore()
    }

    /** Slightly fattened copy of a closed path, so whatever is tucked behind it keeps a clean gap. */
    private fun strokeHalo(src: Path, width: Float): Path {
        val out = Path()
        Paint().apply { style = Paint.Style.STROKE; strokeWidth = width }.getFillPath(src, out)
        return out
    }

    fun camera(p: Pane, x: Float, y: Float, size: Float, color: Int) = stamped(p, camera, x, y, size, color)

    private fun stamped(p: Pane, shape: Path, x: Float, y: Float, size: Float, color: Int) {
        val k = size / 24f
        p.c.save()
        p.c.translate(x, y)
        p.c.scale(k, k)
        p.c.drawPath(shape, p.stroke(color, 1.35f / k))
        p.c.restore()
    }

    /** Round "+" button. */
    fun plus(p: Pane, cx: Float, cy: Float, r: Float) {
        p.c.drawCircle(cx, cy, r, p.fill(Ink.a(Ink.ACCENT, if (p.floating) 0.22f else 0.14f)))
        p.c.drawCircle(cx, cy, r, p.stroke(Ink.a(Ink.ACCENT, 0.38f), 0.8f, shadow = false))
        val s = r * 0.42f
        val line = p.stroke(Ink.ACCENT, 1.6f, shadow = false)
        p.c.drawLine(cx - s, cy, cx + s, cy, line)
        p.c.drawLine(cx, cy - s, cx, cy + s, line)
    }

    /** The wallpaper's planet, used for the empty agenda. */
    fun saturn(p: Pane, cx: Float, cy: Float, r: Float) {
        val c = p.c
        val ring = RectF(cx - r * 1.95f, cy - r * 0.55f, cx + r * 1.95f, cy + r * 0.55f)
        val planet = Path().apply { addCircle(cx, cy, r + 1.4f, Path.Direction.CW) }
        c.save()
        c.rotate(-18f, cx, cy)
        c.save()
        c.clipOutPath(planet)
        c.drawOval(ring, p.stroke(Ink.a(Ink.CREAM, 0.9f), 1.4f))
        c.restore()
        c.drawCircle(cx, cy, r, p.stroke(Ink.ACCENT, 1.5f))
        c.drawArc(ring, 12f, 156f, false, p.stroke(Ink.a(Ink.CREAM, 0.9f), 1.4f, shadow = false))
        c.restore()
    }

    /** The moon as it actually looks tonight (northern-hemisphere orientation). */
    fun moonDisc(p: Pane, cx: Float, cy: Float, r: Float, moon: Moon, backdrop: Int = Ink.SURFACE) {
        val c = p.c
        c.drawCircle(cx, cy, r, p.fill(Ink.a(backdrop, 0.92f)))
        val ph = moon.phase
        val waxing = ph < 0.5
        val rx = (r * abs(cos(2 * Math.PI * ph))).toFloat()
        val gibbous = ph in 0.25..0.75
        val lit = Path().apply {
            moveTo(cx, cy - r)
            arcTo(RectF(cx - r, cy - r, cx + r, cy + r), -90f, 180f)
            arcTo(RectF(cx - rx, cy - r, cx + rx, cy + r), 90f, if (gibbous) 180f else -180f)
            close()
        }
        c.save()
        if (!waxing) c.scale(-1f, 1f, cx, cy)
        c.drawPath(lit, p.fill(Ink.CREAM))
        c.restore()
        c.drawCircle(cx, cy, r, p.stroke(Ink.a(Ink.CREAM, 0.75f), 0.9f))
    }
}
