package io.nightshore.widgets.wallpaper

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Writes the version of a video that the wallpaper plays: forward and then backward, so that looping it never
 * jumps, and with in-between frames at speeds where it would otherwise stutter. HDR becomes SDR on the way.
 *
 * A phone can only decode a video forward, so running it backward live would mean keeping long runs of frames
 * in memory for as long as the wallpaper shows. Doing the work once, when something is chosen, leaves the
 * wallpaper an ordinary looping video that costs no more to play than any other.
 *
 * Everything happens on the calling thread, which owns the OpenGL context until [write] returns.
 */
internal class VideoPrep(private val screen: Size, private val onProgress: (Float) -> Unit) {
    private var done = 0
    private var total = 1

    /** With [shown], the video is written at its final [speed], with exactly that many frames a second. */
    fun write(source: File, target: File, bothWays: Boolean, speed: Float = 1f, shown: Float? = null) {
        val clip = Clip(source)
        if (clip.times.size < 3) fail("This video is too short.")
        val out = if (shown == null) outputFor(clip, clip.fps, 0.25f) else outputFor(clip, shown, 0.16f)
        val frames = if (shown == null) clip.times.size else ((clip.seconds + (if (bothWays) 0f else 1 / clip.fps)) / speed * shown).toInt() + 1
        // How many frames fit in memory at once while they are being turned around.
        val hold = (HOLD_BYTES / (out.width.toLong() * out.height * 4)).toInt().coerceIn(4, 16)
        val drafted = bothWays && (shown != null || clip.longestRun > hold * 4)
        val parts = (if (bothWays) 2 else 1) + (if (drafted) DRAFT_QUALITY else 0)
        if ((target.parentFile?.usableSpace ?: Long.MAX_VALUE) < frames / out.fps * out.bitrate / 8 * parts * 1.2) fail("Not enough free space to prepare this video.")
        total = frames * (if (drafted) 3 else if (bothWays) 2 else 1)

        val draft = File(target.path + ".draft")
        try {
            Gl().use { gl ->
                val first = { enc: Encoder -> if (shown == null) forward(gl, clip, enc) else smooth(gl, clip, enc, out, speed, shown, !bothWays) }
                // Reaching a frame means decoding everything since the last key frame. Where those are far apart,
                // work from a copy that has them close together. Both halves come from that copy, so they look
                // the same even on a phone whose decoder changes the colours a little.
                val from = if (drafted) {
                    encoder(gl, out, draft, hold, DRAFT_QUALITY).use(first)
                    Clip(draft)
                } else clip
                encoder(gl, out, target, (out.fps * 2).roundToInt(), 1).use { enc ->
                    if (bothWays) {
                        forward(gl, from, enc)
                        backward(gl, from, enc, out, hold)
                    } else first(enc)
                }
            }
            val written = Clip(target).times.size
            if (written < (if (bothWays) frames * 2 - 2 else frames) * 0.98f) fail("This video can\u2019t be prepared on this phone.")
        } finally {
            draft.delete()
        }
    }

    private fun step() = onProgress((++done).toFloat().div(total).coerceAtMost(1f))

    private fun forward(gl: Gl, clip: Clip, enc: Encoder) {
        Decoder(clip, gl).use { dec ->
            while (true) {
                val t = dec.next { true } ?: break
                enc.frame(t - clip.times[0]) { gl.draw(gl.video, gl.videoMatrix) }
                step()
            }
        }
    }

    /**
     * Writes the video at its final speed, drawing the moments between its frames. If it will simply start over,
     * the way from the last frame to the first is filled in too.
     */
    private fun smooth(gl: Gl, clip: Clip, enc: Encoder, out: Output, speed: Float, shown: Float, around: Boolean) {
        val times = clip.times
        val (first, one, two) = gl.frames(3, out.width, out.height)
        val tween = Tween(out.width, out.height)
        var a = one
        var b = two
        var n = 0
        fun fill(from: Long, to: Long) {
            var followed = false
            while (true) {
                val at = (n * 1_000_000f / shown * speed - from) / (to - from)
                if (at >= 0.999f) return
                if (!followed && at > 0.001f) {
                    tween.follow(a.texture, b.texture)
                    followed = true
                }
                enc.frame((n * 1_000_000.0 / shown).toLong()) { if (at > 0.001f) tween.draw(a.texture, b.texture, at) else gl.draw(a) }
                n++
                step()
            }
        }
        Decoder(clip, gl).use { dec ->
            var from = dec.next { true } ?: return
            gl.copy(a)
            gl.copy(first)
            while (true) {
                val to = dec.next { true } ?: break
                gl.copy(b)
                fill(from - times[0], to - times[0])
                a = b.also { b = a }
                from = to
            }
            val end = from - times[0]
            if (around) {
                b = first
                fill(end, end + (1_000_000 / clip.fps).toLong())
            } else {
                enc.frame((n * 1_000_000.0 / shown).toLong()) { gl.draw(a) }
                step()
            }
        }
    }

    /** Adds every frame between the last and the first in reverse: those two are already the turning points. */
    private fun backward(gl: Gl, clip: Clip, enc: Encoder, out: Output, hold: Int) {
        val times = clip.times
        val end = times.last() - times[0]
        val kept = gl.frames(hold, out.width, out.height)
        Decoder(clip, gl).use { dec ->
            var hi = times.size - 2
            while (hi >= 1) {
                val key = clip.keys.lastOrNull { it <= times[hi] } ?: clip.keys.first()
                val lo = max(max(1, hi - hold + 1), times.indexOfFirst { it >= key })
                val got = BooleanArray(hold)
                dec.seek(key)
                while (true) {
                    val t = dec.next { it in times[lo]..times[hi] } ?: break
                    val i = times.binarySearch(t)
                    if (i in lo..hi) {
                        gl.copy(kept[i - lo])
                        got[i - lo] = true
                    }
                    if (t >= times[hi]) break
                }
                for (i in hi downTo lo) {
                    if (got[i - lo]) enc.frame(end + (times.last() - times[i])) { gl.draw(kept[i - lo]) }
                    step()
                }
                hi = lo - 1
            }
        }
    }

    // ---- Reading ----

    /** When each frame of a file is shown, and which of them can be decoded without the ones before. */
    private class Clip(val file: File) {
        val format: MediaFormat
        val times: LongArray
        val keys: LongArray
        val rotation: Int

        init {
            val ex = open(file)
            try {
                format = ex.getTrackFormat(ex.sampleTrackIndex)
                val all = ArrayList<Long>()
                val sync = ArrayList<Long>()
                while (ex.sampleTime >= 0) {
                    all += ex.sampleTime
                    if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) sync += ex.sampleTime
                    if (!ex.advance()) break
                }
                times = all.distinct().sorted().toLongArray()
                keys = sync.distinct().sorted().toLongArray()
            } finally {
                ex.release()
            }
            if (times.isEmpty() || keys.isEmpty()) fail("Unsupported or unreadable video file.")
            rotation = format.int(MediaFormat.KEY_ROTATION) ?: 0
        }

        val seconds get() = ((times.last() - times[0]) / 1_000_000f).coerceAtLeast(0.1f)
        val fps get() = ((times.size - 1) / seconds).coerceIn(5f, 120f)

        /** The most frames from one key frame up to the next. */
        val longestRun: Int
            get() {
                val at = keys.map { k -> times.indexOfFirst { it >= k } } + times.size
                return at.zipWithNext { a, b -> b - a }.max()
            }

        companion object {
            fun open(file: File) = MediaExtractor().apply {
                setDataSource(file.absolutePath)
                val track = (0 until trackCount).firstOrNull { getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                    ?: fail("Selected file has no video track.")
                selectTrack(track)
            }
        }
    }

    /** Decodes [clip] into [gl]'s video texture, one frame at a time and in the order they are shown. */
    private class Decoder(clip: Clip, private val gl: Gl) : AutoCloseable {
        private val ex = Clip.open(clip.file)
        private val codec: MediaCodec
        private val info = MediaCodec.BufferInfo()
        private var fed = false
        private var ended = false
        private var fresh = true

        init {
            val format = MediaFormat(clip.format)
            // Turning the picture upright stays the player's job, as it is for the original.
            format.setInteger(MediaFormat.KEY_ROTATION, 0)
            format.setInteger(MediaFormat.KEY_ALLOW_FRAME_DROP, 0)
            format.setInteger(MediaFormat.KEY_PRIORITY, 1)
            val transfer = format.int(MediaFormat.KEY_COLOR_TRANSFER)
            // HDR is turned into SDR while drawing. Only a phone that can't do that leaves it to its decoder.
            val hdr = !gl.expect(transfer)
            if (hdr) format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format, gl.surface, null, 0)
                if (hdr && codec.inputFormat.int(MediaFormat.KEY_COLOR_TRANSFER_REQUEST) != MediaFormat.COLOR_TRANSFER_SDR_VIDEO) {
                    fail("HDR videos can\u2019t be prepared on this phone.")
                }
                codec.start()
            } catch (t: Throwable) {
                close()
                throw t
            }
        }

        /** Continues from the key frame shown at [us]. */
        fun seek(us: Long) {
            if (!fresh) codec.flush()
            ex.seekTo(us, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            fed = false
            ended = false
        }

        /** Moves on by one frame and returns when it is shown, or null at the end. Draws it only if [wanted]. */
        fun next(wanted: (Long) -> Boolean): Long? {
            val giveUp = System.nanoTime() + STALL_NS
            while (!ended) {
                if (!fed) {
                    val i = codec.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 2_000)
                if (o >= 0) {
                    fresh = false
                    ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val t = info.presentationTimeUs
                    val picture = info.size > 0
                    val show = picture && wanted(t)
                    codec.releaseOutputBuffer(o, show)
                    if (show) gl.await()
                    if (picture) return t
                } else if (System.nanoTime() > giveUp) {
                    fail("This video can\u2019t be prepared on this phone.")
                }
            }
            return null
        }

        override fun close() {
            runCatching { codec.stop() }
            codec.release()
            ex.release()
        }
    }

    // ---- Writing ----

    private class Output(val width: Int, val height: Int, val codec: String, val bitrate: Int, val fps: Float, val rotation: Int)

    /**
     * No larger than needed to fill the screen, and a size this phone can encode. In-between frames differ less
     * from their neighbours, so they do with fewer [bits] for each pixel.
     */
    private fun outputFor(clip: Clip, fps: Float, bits: Float): Output {
        val w = clip.format.crop(MediaFormat.KEY_CROP_LEFT, MediaFormat.KEY_CROP_RIGHT) ?: clip.format.getInteger(MediaFormat.KEY_WIDTH)
        val h = clip.format.crop(MediaFormat.KEY_CROP_TOP, MediaFormat.KEY_CROP_BOTTOM) ?: clip.format.getInteger(MediaFormat.KEY_HEIGHT)
        val sideways = clip.rotation % 180 != 0
        val fill = min(1f, max(screen.width / (if (sideways) h else w).toFloat(), screen.height / (if (sideways) w else h).toFloat()))
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (shrink in listOf(1f, 0.8f, 0.6f, 0.4f)) for (align in listOf(2, 16)) {
            fun fit(side: Int) = max(align, (side * fill * shrink / align).roundToInt() * align)
            val name = list.findEncoderForFormat(MediaFormat.createVideoFormat(MIME, fit(w), fit(h))) ?: continue
            val bitrate = (fit(w).toFloat() * fit(h) * fps * bits).toInt().coerceIn(2_000_000, 30_000_000)
            return Output(fit(w), fit(h), name, bitrate, fps, clip.rotation)
        }
        fail("This video can\u2019t be prepared on this phone.")
    }

    private fun encoder(gl: Gl, out: Output, file: File, keyEvery: Int, quality: Int): Encoder {
        val codec = MediaCodec.createByCodecName(out.codec)
        try {
            val rates = codec.codecInfo.getCapabilitiesForType(MIME).videoCapabilities!!.bitrateRange
            val format = MediaFormat.createVideoFormat(MIME, out.width, out.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, rates.clamp(out.bitrate * quality))
                setInteger(MediaFormat.KEY_FRAME_RATE, out.fps.roundToInt())
                setFloat(MediaFormat.KEY_I_FRAME_INTERVAL, keyEvery / out.fps)
                setInteger(MediaFormat.KEY_PRIORITY, 1)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            return Encoder(codec, gl, out, file)
        } catch (t: Throwable) {
            codec.release()
            throw t
        }
    }

    private class Encoder(private val codec: MediaCodec, private val gl: Gl, private val out: Output, file: File) : AutoCloseable {
        private val input = codec.createInputSurface()
        private val window = gl.window(input)
        private val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private val info = MediaCodec.BufferInfo()
        private var track = -1

        init {
            if (out.rotation != 0) muxer.setOrientationHint(out.rotation)
            codec.start()
        }

        fun frame(us: Long, draw: () -> Unit) {
            gl.target(window, out.width, out.height)
            draw()
            gl.show(window, us * 1000)
            drain(false)
        }

        private fun drain(end: Boolean) {
            var giveUp = System.nanoTime() + STALL_NS
            while (true) {
                val o = codec.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                } else if (o >= 0) {
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0) muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    giveUp = System.nanoTime() + STALL_NS
                } else if (!end) return
                else if (System.nanoTime() > giveUp) fail("This video can\u2019t be prepared on this phone.")
            }
        }

        /** Finishes the file. After a failure the file is unusable and this only frees what was held. */
        override fun close() {
            try {
                codec.signalEndOfInputStream()
                drain(true)
                muxer.stop()
            } finally {
                gl.release(window)
                input.release()
                runCatching { codec.stop() }
                codec.release()
                runCatching { muxer.release() }
            }
        }
    }

    // ---- Drawing ----

    /** An OpenGL context with the texture that decoded video lands in. */
    private class Gl : AutoCloseable {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val config: EGLConfig
        private val context: android.opengl.EGLContext
        private val idle: EGLSurface
        private val thread = HandlerThread("boomerang").apply { start() }
        private val arrived = Semaphore(0)
        private val texture: SurfaceTexture
        private val fromVideo: Program
        private var fromHdr: Program? = null
        private val fromFrame: Program
        val video: Int
        val videoMatrix = FloatArray(16)
        val surface: Surface

        private class Program(val id: Int, val kind: Int) {
            val pos = GLES20.glGetAttribLocation(id, "p")
            val matrix = GLES20.glGetUniformLocation(id, "m")
        }

        init {
            val v = IntArray(2)
            EGL14.eglInitialize(display, v, 0, v, 1)
            val configs = arrayOfNulls<EGLConfig>(1)
            val wanted = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
            )
            EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, v, 0)
            config = configs[0] ?: fail("This phone can\u2019t process videos.")
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(display, idle, idle, context)) { "This phone can\u2019t process videos." }
            fromVideo = program("#extension GL_OES_EGL_image_external : require\n", "samplerExternalOES", GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
            fromFrame = program("", "sampler2D", GLES20.GL_TEXTURE_2D)
            video = newTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
            texture = SurfaceTexture(video)
            texture.setOnFrameAvailableListener({ arrived.release() }, Handler(thread.looper))
            surface = Surface(texture)
        }

        /** Prepares for pictures with this transfer function. Returns false if the decoder has to turn them into SDR. */
        fun expect(transfer: Int?): Boolean {
            fromHdr = null
            val light = when (transfer) {
                MediaFormat.COLOR_TRANSFER_HLG -> HLG
                MediaFormat.COLOR_TRANSFER_ST2084 -> PQ
                else -> return true
            }
            if ("GL_EXT_YUV_target" !in GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty()) return false
            fromHdr = runCatching { Program(link(HDR_VERTEX, HDR_START + light + HDR_END), GLES11Ext.GL_TEXTURE_EXTERNAL_OES) }.getOrNull()
            return fromHdr != null
        }

        /** Waits for the frame the decoder just released and makes it the current picture of [video]. */
        fun await() {
            if (!arrived.tryAcquire(3, TimeUnit.SECONDS)) fail("This video can\u2019t be prepared on this phone.")
            texture.updateTexImage()
            texture.getTransformMatrix(videoMatrix)
        }

        class Frame(val texture: Int, val buffer: Int, val width: Int, val height: Int)

        fun frames(count: Int, width: Int, height: Int) = List(count) {
            val tex = newTexture(GLES20.GL_TEXTURE_2D)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            val fbo = IntArray(1).also { GLES20.glGenFramebuffers(1, it, 0) }[0]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0)
            val ok = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            if (!ok) fail("Not enough memory to prepare this video.")
            Frame(tex, fbo, width, height)
        }

        /** Keeps the current video picture in [frame]. */
        fun copy(frame: Frame) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frame.buffer)
            GLES20.glViewport(0, 0, frame.width, frame.height)
            draw(video, videoMatrix)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }

        fun draw(frame: Frame) = draw(fromFrame, frame.texture, AS_IS)
        fun draw(texture: Int, matrix: FloatArray) = draw(fromHdr ?: fromVideo, texture, matrix)

        private fun draw(program: Program, texture: Int, matrix: FloatArray) {
            GLES20.glUseProgram(program.id)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(program.kind, texture)
            GLES20.glUniformMatrix4fv(program.matrix, 1, false, matrix, 0)
            fill(program.pos)
        }

        fun window(surface: Surface): EGLSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)

        fun target(window: EGLSurface, width: Int, height: Int) {
            check(EGL14.eglMakeCurrent(display, window, window, context)) { "This phone can\u2019t process videos." }
            GLES20.glViewport(0, 0, width, height)
        }

        fun show(window: EGLSurface, ns: Long) {
            EGLExt.eglPresentationTimeANDROID(display, window, ns)
            check(EGL14.eglSwapBuffers(display, window)) { "This phone can\u2019t process videos." }
        }

        fun release(window: EGLSurface) {
            EGL14.eglMakeCurrent(display, idle, idle, context)
            EGL14.eglDestroySurface(display, window)
        }

        private fun newTexture(kind: Int): Int {
            val id = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
            GLES20.glBindTexture(kind, id)
            GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            return id
        }

        private fun program(extension: String, sampler: String, kind: Int): Program {
            val id = link(
                "attribute vec2 p; uniform mat4 m; varying vec2 t; void main() { gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0); t = (m * vec4(p, 0.0, 1.0)).xy; }",
                extension + "precision highp float; varying vec2 t; uniform $sampler s; void main() { gl_FragColor = vec4(texture2D(s, t).rgb, 1.0); }",
            )
            return Program(id, kind)
        }

        override fun close() {
            surface.release()
            texture.release()
            thread.quitSafely()
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, idle)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
        }

        private companion object {
            val AS_IS = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }

            const val HDR_VERTEX = "#version 300 es\nin vec2 p; uniform mat4 m; out vec2 t; void main() { gl_Position = vec4(p * 2.0 - 1.0, 0, 1); t = (m * vec4(p, 0, 1)).xy; }"

            // The decoder's 10-bit BT.2020 picture as R'G'B'. light() then says how bright that is, where 1 is the
            // white of ordinary video: 203 cd/m2 (ITU-R BT.2408).
            const val HDR_START = """#version 300 es
                #extension GL_EXT_YUV_target : require
                precision highp float; uniform __samplerExternal2DY2YEXT s; in vec2 t; out vec4 o;
                vec3 signal() {
                    vec3 c = (texture(s, t).xyz * 1023.0 - vec3(64, 512, 512)) / vec3(876, 896, 896);
                    return clamp(vec3(c.x + 1.4746 * c.z, c.x - 0.16455 * c.y - 0.57135 * c.z, c.x + 1.8814 * c.y), 0.0, 1.0);
                }"""
            const val HLG = """
                vec3 light(vec3 e) {
                    vec3 l = mix(e * e / 3.0, (exp((e - 0.55991073) / 0.17883277) + 0.28466892) / 12.0, step(0.5, e));
                    return l * pow(max(dot(l, vec3(0.2627, 0.678, 0.0593)), 1e-6), 0.2) * 1000.0 / 203.0;
                }"""
            const val PQ = """
                vec3 light(vec3 e) {
                    vec3 q = pow(e, vec3(1.0 / 78.84375));
                    return pow(max(q - 0.8359375, 0.0) / (18.8515625 - 18.6875 * q), vec3(1.0 / 0.1593017578125)) * 10000.0 / 203.0;
                }"""

            // Ordinary brightness stays as it is, and only what is brighter than that is eased into the room left.
            const val HDR_END = """
                void main() {
                    vec3 c = max(mat3(1.6605, -0.1246, -0.0182, -0.5876, 1.1329, -0.1006, -0.0728, -0.0083, 1.1187) * light(signal()), 0.0);
                    float top = max(max(c.r, c.g), max(c.b, 1e-6));
                    float eased = top < 0.7 ? top : 1.0 - 0.3 * exp((0.7 - top) / 0.3);
                    c *= eased / top;
                    o = vec4(mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)), 1);
                }"""
        }
    }

    /** Something to tell the user, as opposed to whatever a codec throws. */
    class Unplayable(message: String) : Exception(message)

    companion object {
        fun fail(message: String): Nothing = throw Unplayable(message)

        fun link(vertex: String, fragment: String): Int {
            val id = GLES20.glCreateProgram()
            for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to vertex, GLES20.GL_FRAGMENT_SHADER to fragment)) {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, code)
                GLES20.glCompileShader(shader)
                GLES20.glAttachShader(id, shader)
            }
            GLES20.glLinkProgram(id)
            val ok = IntArray(1).also { GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, it, 0) }[0]
            check(ok != 0) { "shader: ${GLES20.glGetProgramInfoLog(id)}" }
            return id
        }

        private val CORNERS = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

        /** Draws over the whole target, with the corners given to the attribute at [pos]. */
        fun fill(pos: Int) {
            GLES20.glEnableVertexAttribArray(pos)
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, CORNERS)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val HOLD_BYTES = 96L * 1024 * 1024
        private const val DRAFT_QUALITY = 3
        private const val STALL_NS = 8_000_000_000L

        private fun MediaFormat.int(key: String): Int? = if (containsKey(key)) getInteger(key) else null
        private fun MediaFormat.crop(from: String, to: String): Int? = int(from)?.let { a -> int(to)?.let { b -> b - a + 1 } }
    }
}
