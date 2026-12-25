package com.example.media

import android.graphics.Bitmap
import android.graphics.Matrix
import android.opengl.*
import com.example.model.AdjustParams
import com.example.model.AdjustShader
import com.example.model.EffectShader
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs the export shader over an overlay bitmap in its own EGL context. The caller's context (Media3's GL
 * thread) is restored after every call.
 */
class LookBitmapRenderer {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private val programs = HashMap<String, Int>()

    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0)
    }

    /** Returns [src] with the effect applied, stored bottom row first (draw it flipped vertically). */
    fun render(
        src: Bitmap, mode: Int, power: Float, timeMs: Long, resW: Float, resH: Float,
        speed: Float = 1f, size: Float = 1f, blend: Float = 1f, ref: String = ""
    ): Bitmap? {
        val oldDisplay = EGL14.eglGetCurrentDisplay()
        val oldContext = EGL14.eglGetCurrentContext()
        val oldDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val oldRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        return try {
            if (context == EGL14.EGL_NO_CONTEXT) create()
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
            val own = if (ref.isEmpty()) null else com.example.model.CustomEffects.glFragment(ref)
            val program = programs.getOrPut(if (own != null) ref else "") { link(own) }
            draw(program, src, if (ref.isNotEmpty() && own == null) 0 else mode, power, timeMs, resW, resH, speed, size, blend)
        } catch (e: Exception) {
            android.util.Log.w("LookBitmapRenderer", "Overlay effect failed", e)
            null
        } finally {
            if (oldContext != EGL14.EGL_NO_CONTEXT) EGL14.eglMakeCurrent(oldDisplay, oldDraw, oldRead, oldContext)
            else if (display != EGL14.EGL_NO_DISPLAY) EGL14.eglMakeCurrent(
                display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
            )
        }
    }

    /** Same as [render], but runs Adjust (the export shader of the Adjust tool). Result is bottom row first, too. */
    fun renderAdjust(src: Bitmap, params: AdjustParams): Bitmap? {
        val oldDisplay = EGL14.eglGetCurrentDisplay()
        val oldContext = EGL14.eglGetCurrentContext()
        val oldDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val oldRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        return try {
            if (context == EGL14.EGL_NO_CONTEXT) create()
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
            val program = programs.getOrPut("adjust") {
                build(EffectShader.GL_VERTEX, AdjustShader.glFragment("uTexSampler", "vUv")).also { check(it != 0) }
            }
            val u = AdjustShader.uniforms(params)
            drawWith(program, src) { prog ->
                fun at(name: String) = GLES20.glGetUniformLocation(prog, name)
                GLES20.glUniform1i(at("uTexSampler"), 0)
                GLES20.glUniform4f(at("uA"), u[0], u[1], u[2], u[3])
                GLES20.glUniform4f(at("uB"), u[4], u[5], u[6], u[7])
                GLES20.glUniform4f(at("uC"), u[8], u[9], u[10], u[11])
                GLES20.glUniform4f(at("uD"), u[12], u[13], u[14], u[15])
                GLES20.glUniform2f(at("uRes"), src.width.toFloat(), src.height.toFloat())
            }
        } catch (e: Exception) {
            android.util.Log.w("LookBitmapRenderer", "Overlay adjust failed", e)
            null
        } finally {
            if (oldContext != EGL14.EGL_NO_CONTEXT) EGL14.eglMakeCurrent(oldDisplay, oldDraw, oldRead, oldContext)
            else if (display != EGL14.EGL_NO_DISPLAY) EGL14.eglMakeCurrent(
                display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
            )
        }
    }

    private fun create() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1))
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        check(EGL14.eglChooseConfig(display, intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE), 0, configs, 0, 1, n, 0) && n[0] > 0)
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        surface = EGL14.eglCreatePbufferSurface(display, configs[0],
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
    }

    /** Links the shared program, or [custom] (a downloaded effect's own shader). A custom shader that does not compile falls back to a pass-through program. */
    private fun link(custom: String?): Int {
        if (custom != null) {
            val p = build(custom)
            if (p != 0) return p
            android.util.Log.w("LookBitmapRenderer", "Custom effect shader did not compile")
        }
        return build(EffectShader.GL_FRAGMENT).also { check(it != 0) { "Effect program did not link" } }
    }

    private fun build(fragment: String): Int = build(EffectShader.GL_VERTEX, fragment)

    private fun build(vertex: String, fragment: String): Int {
        val p = GLES20.glCreateProgram()
        listOf(GLES20.GL_VERTEX_SHADER to vertex, GLES20.GL_FRAGMENT_SHADER to fragment)
            .forEach { (type, code) ->
                val s = GLES20.glCreateShader(type)
                GLES20.glShaderSource(s, code)
                GLES20.glCompileShader(s)
                GLES20.glAttachShader(p, s)
                GLES20.glDeleteShader(s)
            }
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) { android.util.Log.w("LookBitmapRenderer", GLES20.glGetProgramInfoLog(p)); GLES20.glDeleteProgram(p); return 0 }
        return p
    }

    private fun draw(
        program: Int, src: Bitmap, mode: Int, power: Float, timeMs: Long, resW: Float, resH: Float,
        speed: Float, size: Float, blend: Float
    ): Bitmap = drawWith(program, src) { _ ->
        fun at(name: String) = GLES20.glGetUniformLocation(program, name)
        GLES20.glUniform1i(at("uTexSampler"), 0)
        GLES20.glUniform2f(at("uRes"), resW, resH)
        GLES20.glUniform1f(at("uTime"), timeMs / 1000f)
        GLES20.glUniform1f(at("uPower"), power.coerceIn(0.1f, 1f))
        GLES20.glUniform1f(at("uMode"), mode.toFloat())
        GLES20.glUniform1f(at("uSpeed"), speed.coerceIn(0.25f, 3f))
        GLES20.glUniform1f(at("uSize"), size.coerceIn(0.5f, 2f))
        GLES20.glUniform1f(at("uBlend"), blend.coerceIn(0f, 1f))
    }

    /** One full-bitmap pass of [program]; [setUniforms] fills its uniforms. Returns the result, bottom row first. */
    private fun drawWith(program: Int, src: Bitmap, setUniforms: (Int) -> Unit): Bitmap {
        val w = src.width
        val h = src.height
        val tex = IntArray(2)
        val fbo = IntArray(1)
        GLES20.glGenTextures(2, tex, 0)
        GLES20.glGenFramebuffers(1, fbo, 0)
        try {
            tex.forEach {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, it)
                listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
                    GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE
                ).forEach { (k, value) -> GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, value) }
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[1])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[1], 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
            val flipped = Bitmap.createBitmap(src, 0, 0, w, h, Matrix().apply { preScale(1f, -1f) }, false)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, flipped, 0)
            if (flipped !== src) flipped.recycle()

            GLES20.glViewport(0, 0, w, h)
            GLES20.glUseProgram(program)
            setUniforms(program)
            val pos = GLES20.glGetAttribLocation(program, "aFramePosition")
            GLES20.glEnableVertexAttribArray(pos)
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            val pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
            check(GLES20.glGetError() == GLES20.GL_NO_ERROR)
            return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(pixels) }
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glDeleteFramebuffers(1, fbo, 0)
            GLES20.glDeleteTextures(2, tex, 0)
        }
    }

    fun release() {
        if (context == EGL14.EGL_NO_CONTEXT) return
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
        context = EGL14.EGL_NO_CONTEXT
        programs.clear()
    }
}
