package io.nightshore.widgets.wallpaper

import android.opengl.GLES30
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws the moments between two frames by following how the picture moves from one to the other, so that slow
 * motion glides instead of stepping. Needs a current OpenGL ES 3 context, and leaves the target unbound.
 *
 * The motion is estimated for the middle moment, at which every point is halfway along its path. That way each
 * point has exactly one path, with no holes or overlaps to fill. It starts on a tiny copy of the picture, where
 * even large movements span a pixel or two, and is refined on ever larger ones (Horn and Schunck's method).
 */
internal class Tween(width: Int, height: Int) {
    private val shrink = max(1f, min(width, height) / 270f)
    private val step = floatArrayOf(shrink / 4 / width, shrink / 4 / height)
    private val levels: List<Level>
    private val grey: Int
    private val greyTarget: Int
    private val check: Target

    private val toGrey = Program(
        """uniform sampler2D a, b; uniform vec2 px;
        float y(sampler2D s) {
            vec3 c = texture(s, t + px).rgb + texture(s, t - px).rgb + texture(s, t + px * vec2(1, -1)).rgb + texture(s, t + px * vec2(-1, 1)).rgb;
            return dot(c, vec3(0.299, 0.587, 0.114)) / 4.0;
        }
        void main() { o = vec4(y(a), y(b), 0, 1); }""",
    )

    /** How the picture slopes along the current paths, and how far apart the two frames still are there. */
    private val toSlope = Program(
        """uniform sampler2D a, b; uniform vec2 px; uniform float level;
        vec2 f, d;
        float p(vec2 at) { return textureLod(a, t + at * px - d, level).r; }
        float q(vec2 at) { return textureLod(a, t + at * px + d, level).g; }
        float m(float x, float y) { return p(vec2(x, y)) + q(vec2(x, y)); }
        void main() {
            f = texture(b, t).xy;
            d = f * px / 2.0;
            float nw = m(-1.0, -1.0), ne = m(1.0, -1.0), sw = m(-1.0, 1.0), se = m(1.0, 1.0);
            vec2 g = vec2(ne + se - nw - sw + 2.0 * (m(1.0, 0.0) - m(-1.0, 0.0)), sw + se - nw - ne + 2.0 * (m(0.0, 1.0) - m(0.0, -1.0))) / 16.0;
            float gap = q(vec2(0)) - p(vec2(0));
            o = vec4(g, gap - dot(g, f), 1.0 / (0.0157 + dot(g, g) + gap * gap / 4.0));
        }""",
    )

    /** One step toward paths that agree with their neighbours and with the picture. */
    private val toMotion = Program(
        """uniform sampler2D a, b; uniform vec2 px;
        vec2 v(float x, float y) { return texture(b, t + vec2(x, y) * px).xy; }
        void main() {
            vec2 n = (2.0 * (v(1.0, 0.0) + v(-1.0, 0.0) + v(0.0, 1.0) + v(0.0, -1.0)) + v(1.0, 1.0) + v(1.0, -1.0) + v(-1.0, 1.0) + v(-1.0, -1.0)) / 12.0;
            vec4 s = texture(a, t);
            o = vec4(n - s.xy * (dot(s.xy, n) + s.z) * s.w, 0, 1);
        }""",
    )

    private val toLarger = Program("uniform sampler2D a; uniform vec2 px; void main() { o = vec4(texture(a, t).xy * px, 0, 1); }")

    private val toGap = Program(
        """uniform sampler2D a, b; uniform vec2 px; uniform float level;
        void main() {
            vec2 d = texture(b, t).xy * px / 2.0;
            o = vec4(abs(textureLod(a, t - d, level).r - textureLod(a, t + d, level).g));
        }""",
    )

    private val toPicture = Program(
        """uniform sampler2D a, b, c; uniform vec2 px; uniform float level;
        // Catmull-Rom: moving a picture by part of a pixel with plain filtering would blur it.
        vec3 sharp(sampler2D s, vec2 at) {
            vec2 z = vec2(textureSize(s, 0)), p = at * z - 0.5, f = fract(p), i = floor(p) + 0.5;
            vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f)), w1 = 1.0 + f * f * (1.5 * f - 2.5), w2 = f * (0.5 + f * (2.0 - 1.5 * f)), w3 = f * f * (0.5 * f - 0.5);
            vec2 w = w1 + w2, m = (i + w2 / w) / z, l = (i - 1.0) / z, h = (i + 2.0) / z;
            vec4 k = vec4(w.x * w0.y, w0.x * w.y, w3.x * w.y, w.x * w3.y);
            vec3 c = texture(s, m).rgb * w.x * w.y + texture(s, vec2(m.x, l.y)).rgb * k.x + texture(s, vec2(l.x, m.y)).rgb * k.y
                + texture(s, vec2(h.x, m.y)).rgb * k.z + texture(s, vec2(m.x, h.y)).rgb * k.w;
            return clamp(c / (w.x * w.y + k.x + k.y + k.z + k.w), 0.0, 1.0);
        }
        void main() {
            vec2 d = texture(c, t).xy * px;
            o = vec4(mix(sharp(a, t - d * level), sharp(b, t + d * (1.0 - level)), level), 1);
        }""",
    )

    private var cut = false

    init {
        val w = (width / shrink).roundToInt()
        val h = (height / shrink).roundToInt()
        var count = 1
        while (min(w shr count, h shr count) >= 8) count++
        grey = texture(w, h, count, GLES30.GL_RGBA16F)
        greyTarget = target(grey)
        levels = List(count) { Level(w shr it, h shr it) }
        check = Target(levels[min(3, count - 1)].width, levels[min(3, count - 1)].height, GLES30.GL_RGBA8)
        unbind()
    }

    /** Works out the motion from frame [a] to frame [b], both textures. */
    fun follow(a: Int, b: Int) {
        val full = levels[0]
        toGrey.run(greyTarget, full.width, full.height, step, 0f, a, b)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, grey)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        for (i in levels.indices.reversed()) {
            val at = levels[i]
            val above = levels.getOrNull(i + 1)
            if (above == null) at.now.clear()
            else toLarger.run(at.now.id, at.width, at.height, floatArrayOf(at.width / above.width.toFloat(), at.height / above.height.toFloat()), 0f, above.now.texture)
            repeat(3) {
                toSlope.run(at.slope.id, at.width, at.height, at.px, i.toFloat(), grey, at.now.texture)
                repeat(12) {
                    toMotion.run(at.next.id, at.width, at.height, at.px, 0f, at.slope.texture, at.now.texture)
                    at.now = at.next.also { at.next = at.now }
                }
            }
        }
        // Two scenes have no motion between them: what is left over after following it is large.
        val i = min(3, levels.size - 1)
        toGap.run(check.id, check.width, check.height, levels[i].px, i.toFloat(), grey, levels[i].now.texture)
        val px = ByteBuffer.allocateDirect(check.width * check.height * 4)
        GLES30.glReadPixels(0, 0, check.width, check.height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, px)
        cut = (0 until px.capacity() step 4).sumOf { px.get(it).toInt() and 255 } / (px.capacity() / 4) > 25
        unbind()
    }

    /** Draws the moment [at] (0 to 1) of the way from [a] to [b], after [follow] was called for them. */
    fun draw(a: Int, b: Int, at: Float) {
        val part = if (cut) at.roundToInt().toFloat() else at
        toPicture.draw(levels[0].px, part, a, b, levels[0].now.texture)
    }

    private class Level(val width: Int, val height: Int) {
        val px = floatArrayOf(1f / width, 1f / height)
        val slope = Target(width, height, GLES30.GL_RGBA16F)
        var now = Target(width, height, GLES30.GL_RGBA16F)
        var next = Target(width, height, GLES30.GL_RGBA16F)
    }

    private class Target(val width: Int, val height: Int, format: Int) {
        val texture = texture(width, height, 1, format)
        val id = target(texture)
        fun clear() {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, id)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        }
    }

    private class Program(code: String) {
        private val id = VideoPrep.link(
            "#version 300 es\nin vec2 p; out vec2 t; void main() { t = p; gl_Position = vec4(p * 2.0 - 1.0, 0, 1); }",
            "#version 300 es\nprecision highp float; precision highp sampler2D; in vec2 t; out vec4 o; $code",
        )
        private val pos = GLES30.glGetAttribLocation(id, "p")
        private val px = GLES30.glGetUniformLocation(id, "px")
        private val level = GLES30.glGetUniformLocation(id, "level")

        init {
            GLES30.glUseProgram(id)
            listOf("a", "b", "c").forEachIndexed { i, name -> GLES30.glUniform1i(GLES30.glGetUniformLocation(id, name), i) }
        }

        fun run(target: Int, width: Int, height: Int, px: FloatArray, level: Float, vararg from: Int) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target)
            GLES30.glViewport(0, 0, width, height)
            draw(px, level, *from)
        }

        fun draw(px: FloatArray, level: Float, vararg from: Int) {
            GLES30.glUseProgram(id)
            from.forEachIndexed { i, texture ->
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            }
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glUniform2f(this.px, px[0], px[1])
            GLES30.glUniform1f(this.level, level)
            VideoPrep.fill(pos)
        }
    }

    private companion object {
        fun unbind() = GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)

        fun texture(width: Int, height: Int, levels: Int, format: Int): Int {
            val id = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, levels, format, width, height)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, if (levels > 1) GLES30.GL_LINEAR_MIPMAP_NEAREST else GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            return id
        }

        fun target(texture: Int): Int {
            val id = IntArray(1).also { GLES30.glGenFramebuffers(1, it, 0) }[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, id)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0)
            check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "no half-float targets" }
            return id
        }
    }
}
