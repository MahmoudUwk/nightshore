package io.nightshore.widgets.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class GalleryItem(
    val id: String, val title: String, val video: String, val preview: String,
    val bytes: Long, val sha256: String, val width: Int, val height: Int, val seconds: Int,
)

/**
 * Free live wallpapers from github.com/MahmoudUwk/nightshore-wallpapers. New ones appear there without an app
 * update. Nothing is asked for until the gallery is opened, and a video is only downloaded when it is tapped.
 */
object WallpaperGallery {
    private const val CATALOG = "https://raw.githubusercontent.com/MahmoudUwk/nightshore-wallpapers/main/catalog.json"
    private const val VIDEOS = "https://github.com/MahmoudUwk/nightshore-wallpapers/releases/download/"
    private const val PREVIEWS = "https://raw.githubusercontent.com/MahmoudUwk/nightshore-wallpapers/"

    private fun <T> get(url: String, body: (HttpURLConnection, InputStream) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 12_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "nightshore-widgets")
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return c.inputStream.use { body(c, it) }
        } finally {
            c.disconnect()
        }
    }

    suspend fun list(): Result<List<GalleryItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val arr = JSONObject(get(CATALOG) { _, s -> s.bufferedReader().readText() }).getJSONArray("wallpapers")
            (0 until arr.length()).mapNotNull { i ->
                runCatching {
                    val o = arr.getJSONObject(i)
                    GalleryItem(
                        o.getString("id"), o.getString("title"), o.getString("video"), o.getString("preview"),
                        o.getLong("bytes"), o.getString("sha256"), o.getInt("width"), o.getInt("height"), o.getInt("seconds"),
                    )
                }.getOrNull()
            }.filter { it.video.startsWith(VIDEOS) && it.preview.startsWith(PREVIEWS) && it.bytes in 1..WallpaperHelper.MAX_VIDEO_BYTES }
        }
    }

    suspend fun preview(item: GalleryItem): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { get(item.preview) { _, s -> s.readBytes() }.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()
    }

    /** Downloads [item], checks it is exactly the published file, and stores it as the custom video. */
    suspend fun download(ctx: Context, item: GalleryItem, onProgress: (Float) -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        val tmp = File(ctx.cacheDir, "gallery.mp4")
        try {
            runCatching {
                val sha = MessageDigest.getInstance("SHA-256")
                get(item.video) { _, input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > item.bytes) error("The download is not the file that was published.")
                            sha.update(buf, 0, n)
                            out.write(buf, 0, n)
                            onProgress(total.toFloat() / item.bytes)
                        }
                    }
                }
                val got = sha.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
                if (!got.equals(item.sha256, ignoreCase = true)) error("The download is not the file that was published.")
                WallpaperHelper.importVideo(ctx, Uri.fromFile(tmp)).getOrThrow()
                Unit
            }
        } finally {
            tmp.delete()
        }
    }
}
