package com.example.media

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import com.example.model.PipBlend

/**
 * Export-side blend of ONE PIP overlay with the video underneath it: the overlay is drawn on its own transparent
 * frame by [OverlayFrameRenderer] and mixed into the video frame in a shader with the chosen [PipBlend] formula.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PipBlendGlEffect(
    private val renderer: OverlayFrameRenderer,
    private val pipId: String,
    private val mode: PipBlend
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = object : BaseGlShaderProgram(useHdr, 1) {
        private val program = GlProgram(PipBlend.VERTEX, PipBlend.FRAGMENT)
        private var overTex = 0

        override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(inputWidth, inputHeight)

        private fun ensureTexture() {
            if (overTex != 0) return
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            overTex = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overTex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val bmp = renderer.pipBlendBitmapAt(pipId, presentationTimeUs / 1000L)
            ensureTexture()
            // The overlay frame goes to texture unit 1; unit 0 stays the video.
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overTex)
            if (bmp != null) GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

            program.use()
            program.setSamplerTexIdUniform("uTex", inputTexId, 0)
            program.setSamplerTexIdUniform("uOver", overTex, 1)
            program.setFloatUniform("uMode", mode.ordinal.toFloat())
            // No overlay frame yet (the layer is not on screen at this time): the video passes through untouched.
            program.setFloatUniform("uOn", if (bmp != null) 1f else 0f)
            program.setBufferAttribute("aPos", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun release() {
            super.release()
            program.delete()
            if (overTex != 0) GLES20.glDeleteTextures(1, intArrayOf(overTex), 0)
        }
    }
}
