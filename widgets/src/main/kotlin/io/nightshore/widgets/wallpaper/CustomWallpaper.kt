package io.nightshore.widgets.wallpaper

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.ImageDecoder
import android.hardware.display.DisplayManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.PowerManager
import android.provider.OpenableColumns
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.util.Size
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import io.nightshore.widgets.data.Prefs
import io.nightshore.widgets.data.TAG
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Sets any reasonable image or video as wallpaper using Android's system Photo Picker (zero storage
 * permissions). Videos are losslessly remuxed with MediaExtractor/MediaMuxer to drop every non-video
 * track, guaranteeing zero audio decoder or audio CPU overhead during playback.
 */
object WallpaperHelper {
    const val MAX_IMAGE_BYTES = 25L * 1024 * 1024
    const val MAX_VIDEO_BYTES = 100L * 1024 * 1024
    const val MAX_VIDEO_DURATION_MS = 60_000L
    private const val MAX_IMAGE_DIM = 3072

    data class VideoInfo(
        val durationSec: Int,
        val width: Int,
        val height: Int,
        val sizeMb: Float,
        val fps: Float,
        val audioStripped: Boolean,
    )

    private fun dir(ctx: Context) = File(ctx.filesDir, "wallpaper").apply { mkdirs() }
    fun videoFile(ctx: Context) = File(dir(ctx), "custom.mp4")
    fun hasVideo(ctx: Context): Boolean = videoFile(ctx).let { it.exists() && it.length() > 0L }

    /**
     * What was made of the saved video to suit the settings, if its own frames don't. The name says what it is,
     * because the `:wallpaper` process reads it too and would keep using the preferences it started with.
     */
    private class Made(val file: File, val speed: Float, val fps: Float)

    private val MADE = Regex("(?:both|forward)_([\\d.]+)_([\\d.]+)\\.mp4")
    private fun made(ctx: Context): Made? = dir(ctx).listFiles().orEmpty().firstNotNullOfOrNull { f ->
        MADE.matchEntire(f.name)?.destructured?.let { (speed, fps) -> Made(f, speed.toFloat(), fps.toFloat()) }
    }

    private fun tidy(ctx: Context, keep: File? = null) =
        dir(ctx).listFiles().orEmpty().forEach { if (it != keep && it != videoFile(ctx) && it != speedFile(ctx)) it.delete() }

    class Playback(val file: File, val rate: Float, val fps: Float)

    /** What the wallpaper plays, how fast, and how many frames a second that shows. */
    fun playback(ctx: Context): Playback {
        val made = made(ctx)
        val rate = speed(ctx) / (made?.speed ?: 1f)
        return Playback(made?.file ?: videoFile(ctx), rate, (made?.fps ?: ownFps(ctx)) * rate)
    }

    private fun ownFps(ctx: Context) = Prefs(ctx).sp.getFloat("wp_fps", 24f).coerceIn(15f, 60f)

    fun clearVideo(ctx: Context) {
        videoFile(ctx).delete()
        tidy(ctx)
        val sp = Prefs(ctx).sp
        sp.edit().remove("wp_fps").remove("wp_summary").remove("wp_failed").apply()
    }

    val SPEEDS = listOf(0.5f, 0.8f, 1f, 1.5f, 2f)
    private fun speedFile(ctx: Context) = File(dir(ctx), "speed")
    fun speed(ctx: Context): Float = runCatching { speedFile(ctx).readText().trim().toFloat() }.getOrNull()?.takeIf { it in SPEEDS } ?: 1f
    fun setSpeed(ctx: Context, speed: Float) {
        speedFile(ctx).writeText(speed.toString())
        Prefs(ctx).sp.edit().remove("wp_failed").apply()
    }

    /** Whether the video plays forward and then backward: always for new ones, unless it was switched off. */
    fun bothWays(ctx: Context): Boolean = Prefs(ctx).sp.let { it.getBoolean("wp_both_ways", false) && !it.contains("wp_failed") }
    fun setBothWays(ctx: Context, on: Boolean) = Prefs(ctx).sp.edit().putBoolean("wp_both_ways", on).remove("wp_failed").apply()

    /** Whether every frame can stay up equally long: screens refresh 60 or 120 times a second. */
    fun isEven(fps: Float): Boolean = (120 / fps).let { abs(it - it.roundToInt()) < 0.02f }

    /** How many frames a second to make for [speed], or null if the video's own come often and evenly enough. */
    private fun smoothFps(own: Float, speed: Float): Float? {
        val fps = own * speed
        return if (speed == 1f || (fps in 23.5f..60.5f && isEven(fps))) null else if (fps < 30.5f) 30f else 60f
    }

    /** Outlives the screen that started it: a long video takes a while. */
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Deferred<Result<Unit>>? = null
    private val _preparing = MutableStateFlow<Float?>(null)

    /** How far along [prepare] is, or null when there is nothing to do. */
    val preparing = _preparing.asStateFlow()

    /**
     * Makes the video that the settings ask for, if its own frames don't do. Until it is ready the wallpaper plays
     * what it has at the right speed. A later call takes over from an earlier one. Call it on the main thread.
     */
    suspend fun prepare(context: Context): Result<Unit> {
        val ctx = context.applicationContext
        val before = job
        var mine = worker.async {
            before?.cancelAndJoin()
            make(ctx)
        }
        job = mine
        while (true) try {
            return mine.await()
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            mine = job!!
        }
    }

    private class Plan(val file: File, val bothWays: Boolean, val speed: Float, val fps: Float?)

    /** What the settings ask to be made of the saved video, or null if it will do as it is. */
    private fun plan(ctx: Context): Plan? {
        val bothWays = bothWays(ctx)
        val fps = smoothFps(ownFps(ctx), speed(ctx))
        if (!hasVideo(ctx) || Prefs(ctx).sp.contains("wp_failed") || (!bothWays && fps == null)) return null
        val speed = if (fps == null) 1f else speed(ctx)
        return Plan(File(dir(ctx), "${if (bothWays) "both" else "forward"}_${speed}_${fps ?: ownFps(ctx)}.mp4"), bothWays, speed, fps)
    }

    /** False if [prepare] was cut short, for example because the app was closed. */
    fun isReady(ctx: Context): Boolean = plan(ctx)?.file?.exists() != false

    private suspend fun make(ctx: Context): Result<Unit> {
        val plan = plan(ctx)
        if (plan == null || plan.file.exists()) {
            tidy(ctx, keep = plan?.file)
            return Result.success(Unit)
        }
        val tmp = File(dir(ctx), "making.tmp")
        val running = currentCoroutineContext()
        _preparing.value = 0f
        try {
            val mode = ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).mode
            val screen = Size(min(mode.physicalWidth, mode.physicalHeight), max(mode.physicalWidth, mode.physicalHeight))
            VideoPrep(screen) {
                running.ensureActive()
                _preparing.value = it
            }.write(videoFile(ctx), tmp, plan.bothWays, plan.speed, plan.fps)
            if (!tmp.renameTo(plan.file)) VideoPrep.fail("Couldn\u2019t save the video.")
            tidy(ctx, keep = plan.file)
            return Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "could not prepare the video", t)
            Prefs(ctx).sp.edit().putBoolean("wp_failed", true).apply()
            tidy(ctx)
            val why = (t as? VideoPrep.Unplayable)?.message ?: "This video can\u2019t be prepared on this phone."
            return Result.failure(VideoPrep.Unplayable(why + if (plan.bothWays) " It loops forward only." else " It may look uneven at this speed."))
        } finally {
            tmp.delete()
            _preparing.value = null
        }
    }

    /** Goes by the type Android gives the file, or by what is inside if it gives none. */
    fun isVideo(ctx: Context, uri: Uri): Boolean {
        val type = ctx.contentResolver.getType(uri).orEmpty()
        return if (type.startsWith("video/") || type.startsWith("image/")) type.startsWith("video/")
        else runCatching {
            MediaMetadataRetriever().use {
                it.setDataSource(ctx, uri)
                it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            }
        }.getOrDefault(false)
    }

    /** Decodes and scales a picked image safely, then applies it to Home, Lock, or both. */
    fun setImage(ctx: Context, uri: Uri, flags: Int): Result<Unit> = runCatching {
        val reported = querySize(ctx, uri)
        if (reported != null && reported > MAX_IMAGE_BYTES) {
            error("Image is larger than 25 MB.")
        }
        val source = ImageDecoder.createSource(ctx.contentResolver, uri)
        val dm = ctx.resources.displayMetrics
        val cap = max(max(dm.widthPixels, dm.heightPixels), 1920).coerceAtMost(MAX_IMAGE_DIM)
        val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val longest = max(w, h)
            if (longest > cap) {
                val scale = cap.toFloat() / longest
                decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
            }
        }
        try {
            WallpaperManager.getInstance(ctx).setBitmap(bmp, null, true, flags)
        } finally {
            bmp.recycle()
        }
    }

    /**
     * Copies a picked video into private storage while keeping ONLY its video track (no re-encoding).
     * Rejects clips over 100 MB or 60 s and verifies the output has zero audio tracks.
     */
    fun importVideo(ctx: Context, uri: Uri): Result<VideoInfo> = runCatching {
        val reported = querySize(ctx, uri)
        if (reported != null && reported > MAX_VIDEO_BYTES) {
            error("Video is larger than 100 MB.")
        }
        val folder = dir(ctx)
        val incoming = File(folder, "incoming.tmp")
        val outTmp = File(folder, "custom.tmp.mp4")
        val dest = videoFile(ctx)
        try {
            copyLimited(ctx, uri, incoming, MAX_VIDEO_BYTES)
            val info = inspectAndStripAudio(incoming, outTmp)
            verifyVideoOnly(outTmp)
            if (!outTmp.renameTo(dest)) {
                outTmp.copyTo(dest, overwrite = true)
                outTmp.delete()
            }
            tidy(ctx)
            val sp = Prefs(ctx).sp
            val summary = buildString {
                append("${info.durationSec}s \u00B7 ${info.width}\u00D7${info.height} \u00B7 ${"%.1f".format(info.sizeMb)} MB")
                append(if (info.audioStripped) " (audio removed)" else " (video only)")
            }
            sp.edit().putFloat("wp_fps", info.fps).putString("wp_summary", summary).remove("wp_failed")
                .putBoolean("wp_both_ways", sp.getBoolean("wp_both_ways", true)).apply()
            info
        } finally {
            incoming.delete()
            outTmp.delete()
        }
    }

    private fun querySize(ctx: Context, uri: Uri): Long? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull()

    private fun copyLimited(ctx: Context, uri: Uri, target: File, maxBytes: Long) {
        val input = ctx.contentResolver.openInputStream(uri) ?: error("Couldn\u2019t open the selected file.")
        input.use { src ->
            target.outputStream().use { dst ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = src.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) error("Video is larger than 100 MB.")
                    dst.write(buf, 0, n)
                }
                if (total == 0L) error("Selected file is empty.")
            }
        }
    }

    private fun inspectAndStripAudio(input: File, output: File): VideoInfo {
        val mmr = MediaMetadataRetriever()
        val durationMs: Long
        val width: Int
        val height: Int
        val rotation: Int
        try {
            mmr.setDataSource(input.absolutePath)
            durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } finally {
            mmr.release()
        }
        if (durationMs <= 0L || width <= 0 || height <= 0) error("Unsupported or unreadable video file.")
        if (durationMs > MAX_VIDEO_DURATION_MS) error("Video must be 60 seconds or shorter.")

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(input.absolutePath)
            var videoTrack = -1
            var hadAudio = false
            var videoFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                when {
                    mime.startsWith("video/") && videoTrack == -1 -> {
                        videoTrack = i
                        videoFormat = fmt
                    }
                    mime.startsWith("audio/") -> hadAudio = true
                }
            }
            if (videoTrack == -1 || videoFormat == null) error("Selected file has no video track.")

            val fps = (if (videoFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                runCatching { videoFormat.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                    .getOrElse { runCatching { videoFormat.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(24f) }
            } else 24f).coerceIn(15f, 60f)

            val maxInput = if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
            } else 2 * 1024 * 1024

            extractor.selectTrack(videoTrack)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) muxer.setOrientationHint(rotation)
            val muxTrack = runCatching { muxer.addTrack(videoFormat) }
                .getOrElse { error("Unsupported video codec (use MP4/H.264 or HEVC).") }
            muxer.start()

            var buffer = ByteBuffer.allocateDirect(maxInput)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val sampleSize = extractor.sampleSize
                if (sampleSize < 0) break
                if (sampleSize > buffer.capacity()) buffer = ByteBuffer.allocateDirect(sampleSize.toInt())
                buffer.clear()
                val read = extractor.readSampleData(buffer, 0)
                if (read < 0) break
                val timeUs = extractor.sampleTime
                if (timeUs >= 0L) {
                    var flags = 0
                    val sf = extractor.sampleFlags
                    if (sf and MediaExtractor.SAMPLE_FLAG_SYNC != 0) flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                    if (sf and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                    info.set(0, read, timeUs, flags)
                    muxer.writeSampleData(muxTrack, buffer, info)
                }
                if (!extractor.advance()) break
            }
            muxer.stop()

            val sizeMb = output.length().toFloat() / (1024f * 1024f)
            return VideoInfo(
                durationSec = ((durationMs + 500L) / 1000L).toInt().coerceAtLeast(1),
                width = width,
                height = height,
                sizeMb = sizeMb,
                fps = fps,
                audioStripped = hadAudio,
            )
        } finally {
            runCatching { muxer?.release() }
            extractor.release()
        }
    }

    private fun verifyVideoOnly(file: File) {
        val check = MediaExtractor()
        try {
            check.setDataSource(file.absolutePath)
            var videoCount = 0
            var audioCount = 0
            for (i in 0 until check.trackCount) {
                val mime = check.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) videoCount++
                if (mime.startsWith("audio/")) audioCount++
            }
            if (videoCount != 1 || audioCount != 0) {
                error("Could not produce a silent video-only MP4.")
            }
        } finally {
            check.release()
        }
    }
}

/**
 * Plays the user-selected silent video from private storage in an isolated `:wallpaper` process:
 *  - video-only MP4 (zero audio track, zero audio decoder/output opened);
 *  - hardware video decoder, paused on a frame in Battery Saver (even while visible);
 *  - fully released whenever hidden behind an app or screen-off;
 *  - display frame rate hint matches the rate the video is shown at.
 */
class CustomVideoWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = VideoEngine()

    inner class VideoEngine : Engine() {
        private var player: MediaPlayer? = null
        private var position = 0
        private var playing = ""
        private var saverReceiverRegistered = false

        private val powerSaverReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val mp = player ?: return
                val saver = isPowerSave()
                runCatching {
                    if (saver && mp.isPlaying) mp.pause()
                    else if (!saver && isVisible && !mp.isPlaying) mp.start()
                }
            }
        }

        private fun isPowerSave(): Boolean =
            (getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            if (isVisible) start(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            if (visible) start(surfaceHolder) else stop()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            stop()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            stop()
            super.onDestroy()
        }

        private fun start(holder: SurfaceHolder) {
            if (player != null) return
            val play = WallpaperHelper.playback(this@CustomVideoWallpaper)
            val file = play.file
            val surface = holder.surface
            if (surface == null || !surface.isValid) return
            if (!file.exists() || file.length() == 0L) {
                runCatching {
                    holder.lockCanvas()?.let { c ->
                        c.drawColor(0xFF0B1220.toInt())
                        holder.unlockCanvasAndPost(c)
                    }
                }
                return
            }
            if (!saverReceiverRegistered) {
                registerReceiver(powerSaverReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
                saverReceiverRegistered = true
            }
            // Another video, or the same one made to play differently, starts from its beginning.
            val version = "${file.name} ${file.lastModified()} ${file.length()}"
            if (version != playing) position = 0
            playing = version
            // Android rounds the hint to a rate the screen can divide. If frames come at another one, every few of
            // them stay up twice as long, so ask for a finer rhythm then.
            val hint = if (WallpaperHelper.isEven(play.fps)) play.fps else 60f
            runCatching { surface.setFrameRate(hint, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }
            val saver = isPowerSave()
            runCatching {
                val mp = MediaPlayer()
                mp.setDataSource(file.absolutePath)
                mp.setSurface(surface)
                mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                mp.isLooping = true
                mp.setVolume(0f, 0f)
                mp.setOnPreparedListener {
                    if (saver) it.setOnSeekCompleteListener { p -> p.pause() }
                    it.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
                    if (play.rate != 1f) runCatching { it.playbackParams = PlaybackParams().setSpeed(play.rate) }
                    it.start()
                }
                mp.setOnErrorListener { _, what, extra ->
                    Log.w(TAG, "custom wallpaper error $what/$extra")
                    stop()
                    true
                }
                mp.prepareAsync()
                player = mp
            }.onFailure {
                Log.w(TAG, "custom wallpaper could not start", it)
                stop()
            }
        }

        private fun stop() {
            if (saverReceiverRegistered) {
                runCatching { unregisterReceiver(powerSaverReceiver) }
                saverReceiverRegistered = false
            }
            player?.let { mp ->
                runCatching { position = mp.currentPosition }
                runCatching { mp.release() }
            }
            player = null
        }
    }
}
