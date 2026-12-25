package com.example.media

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import com.example.model.AdjustParams
import com.example.model.AdjustShader

private const val ADJUST_VERTEX = """
attribute vec4 aPos;
varying vec2 vUv;
void main() {
    gl_Position = aPos;
    vUv = aPos.xy * 0.5 + 0.5;
}
"""

/** The export side of Adjust: runs [AdjustShader] (the very code the preview runs) on every frame. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AdjustGlEffect(private val params: AdjustParams, private val window: LookWindow? = null) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = object : BaseGlShaderProgram(useHdr, 1) {
        private val program = GlProgram(ADJUST_VERTEX, AdjustShader.glFragment("uTex", "vUv"))
        private val u = AdjustShader.uniforms(params)
        private val neutral = AdjustShader.uniforms(AdjustParams())
        private val clock = window?.clock?.invoke()
        private var w = 1
        private var h = 1

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            w = inputWidth
            h = inputHeight
            return Size(w, h)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            program.use()
            program.setSamplerTexIdUniform("uTex", inputTexId, 0)
            // A timeline Adjust item only works inside its own window (neutral values everywhere else).
            val v = if (window == null || clock == null || window.contains(clock(presentationTimeUs))) u else neutral
            program.setFloatsUniform("uA", v.copyOfRange(0, 4))
            program.setFloatsUniform("uB", v.copyOfRange(4, 8))
            program.setFloatsUniform("uC", v.copyOfRange(8, 12))
            program.setFloatsUniform("uD", v.copyOfRange(12, 16))
            program.setFloatsUniform("uRes", floatArrayOf(w.toFloat(), h.toFloat()))
            program.setBufferAttribute("aPos", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun release() {
            super.release()
            program.delete()
        }
    }

    companion object {
        /** null when the clip has nothing to adjust, so the export adds no shader pass at all. */
        fun of(p: AdjustParams): AdjustGlEffect? = if (p.isNeutral) null else AdjustGlEffect(p)

        /** An Adjust item of the timeline: only runs inside [window]. */
        fun windowed(p: AdjustParams, window: LookWindow): AdjustGlEffect = AdjustGlEffect(p, window)
    }
}
