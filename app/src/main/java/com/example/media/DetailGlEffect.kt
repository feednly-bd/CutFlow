package com.example.media

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import com.example.model.DetailRegion
import com.example.model.DetailShader

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class DetailGlEffect(private val d: DetailRegion) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = object : BaseGlShaderProgram(useHdr, 1) {
        private val program = GlProgram(DetailShader.VERTEX, DetailShader.FRAGMENT)
        private var w = 1
        private var h = 1

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            w = inputWidth; h = inputHeight
            return Size(w, h)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            program.use()
            program.setSamplerTexIdUniform("uTex", inputTexId, 0)
            val size = floatArrayOf(w.toFloat(), h.toFloat())
            program.setFloatsUniform("uRes", size)
            program.setFloatsUniform("uSize", size)
            program.setFloatsUniform("uCenter", floatArrayOf(d.x * w, d.y * h))
            program.setFloatsUniform("uR", floatArrayOf(d.size * w, d.size * d.aspect * w))
            program.setFloatsUniform("uColor", d.rgba())
            program.setFloatUniform("uB", d.border)
            program.setFloatUniform("uK", d.strength)
            program.setFloatUniform("uA", if (d.visibleAt(presentationTimeUs / 1000)) d.opacityAt(presentationTimeUs / 1000) else 0f)
            program.setFloatUniform("uType", d.type.toFloat())
            program.setFloatUniform("uShape", d.shape.toFloat())
            program.setBufferAttribute("aPos", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun release() {
            super.release()
            program.delete()
        }
    }
}
