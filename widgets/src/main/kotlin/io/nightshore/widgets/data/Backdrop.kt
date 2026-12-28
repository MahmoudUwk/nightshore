package io.nightshore.widgets.data

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import io.nightshore.widgets.wallpaper.WallpaperHelper
import kotlin.math.pow

/** How bright the wallpaper is, so that Glass can be made dense enough for its text to stay readable. */
object Backdrop {
    /** Glass as it was designed, for a dark wallpaper, and as dense as it gets on a white one. */
    private const val SHEER = 52
    private const val DENSE = 88

    @Volatile private var seen: Pair<Long, Float>? = null

    /** Relative luminance, 0 for black and 1 for white. A wallpaper that doesn't tell its colours counts as dark. */
    fun light(ctx: Context): Float {
        val now = System.currentTimeMillis()
        seen?.let { if (now - it.first in 0 until 60_000L) return it.second }
        return runCatching {
            val wm = WallpaperManager.getInstance(ctx)
            if (wm.wallpaperInfo?.packageName == ctx.packageName) ownVideo(ctx) else wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.let(::of) ?: 0f
        }.onFailure { Log.w(TAG, "wallpaper colours unknown: $it") }.getOrDefault(0f).also { seen = now to it }
    }

    /** After the wallpaper changed. */
    fun forget() { seen = null }

    private fun of(c: WallpaperColors): Float {
        // A widget may lie on the bright part of a dark picture, so each main colour counts by itself, the rarer ones less.
        val light = listOf(c.primaryColor to 1f, c.secondaryColor to 0.8f, c.tertiaryColor to 0.6f)
            .maxOf { (color, share) -> if (color == null) 0f else ColorUtils.calculateLuminance(color.toArgb()).toFloat() * share }
        // The system's own word that dark text would do on it: then it is bright, whatever its main colours are.
        return if (c.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0) maxOf(light, 0.6f) else light
    }

    /** The app's own video wallpaper is measured once, by its first picture. */
    private fun ownVideo(ctx: Context): Float {
        val f = WallpaperHelper.videoFile(ctx)
        val sp = Prefs(ctx).sp
        if (!f.exists()) return 0f
        if (sp.getLong("wp_light_of", 0L) == f.lastModified()) return sp.getFloat("wp_light", 0f)
        val r = MediaMetadataRetriever()
        val light = try {
            r.setDataSource(f.path)
            val small = r.getScaledFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 48, 48)?.scale(24, 24) ?: return 0f
            val px = IntArray(24 * 24)
            small.getPixels(px, 0, 24, 0, 0, 24, 24)
            // As bright as its brightest fifth, again because of where a widget may lie.
            px.map { ColorUtils.calculateLuminance(it or 0xFF000000.toInt()) }.sorted()[px.size * 4 / 5].toFloat()
        } finally {
            r.release()
        }
        sp.edit().putFloat("wp_light", light).putLong("wp_light_of", f.lastModified()).apply()
        return light
    }

    /** The sheerest glass on which even secondary text keeps a contrast of 4 to 1, between [SHEER] and [DENSE] percent. */
    fun density(light: Float): Int {
        val shade = (if (light <= 0.0031308f) light * 12.92f else 1.055f * light.pow(1 / 2.4f) - 0.055f) * 255f
        val surface = 0xFF1D283A.toInt()
        val text = ColorUtils.calculateLuminance(0xFFA7B5C9.toInt())
        return (SHEER..DENSE).firstOrNull { percent ->
            val a = percent / 100f
            fun mix(c: Int) = (c * a + shade * (1 - a)).toInt().coerceIn(0, 255)
            (text + 0.05) / (ColorUtils.calculateLuminance(Color.rgb(mix(Color.red(surface)), mix(Color.green(surface)), mix(Color.blue(surface)))) + 0.05) >= 4.0
        } ?: DENSE
    }
}
