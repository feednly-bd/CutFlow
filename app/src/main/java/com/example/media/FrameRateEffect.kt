package com.example.media

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.model.FrameRateGrid
import java.util.concurrent.Executor

/**
 * Makes the exported file exactly [fps] frames per second, whatever the source frame rate
 * was: frames are duplicated when the selected rate is above the source (30 fps exported
 * at 60 fps shows every frame twice) and dropped when it is below (60 fps at 24 fps).
 * It runs last in the export chain, so overlays and effects are duplicated/dropped with
 * the picture they belong to. This is what makes a manually selected frame rate the frame
 * rate of the finished file, not the uploaded video's.
 *
 * Each frame is copied into this program's own texture first: the copy is what is shown
 * (possibly several times, at the selected rate's grid times), so the input frame can be
 * released immediately and the last frame is still available at the end of the stream to
 * complete its own duration on the grid.
 */
@UnstableApi
class FrameRateEffect(private val fps: Int) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        object : GlShaderProgram {
            private val grid = FrameRateGrid(fps)
            private val program = GlProgram(VERTEX, FRAGMENT)
            private var input: GlShaderProgram.InputListener =
                object : GlShaderProgram.InputListener {}
            private var output: GlShaderProgram.OutputListener =
                object : GlShaderProgram.OutputListener {}

            private var copyTex = 0
            private var copyFbo = 0
            private var copyWidth = 0
            private var copyHeight = 0
            private var heldPtsUs = 0L
            private var lastIntervalUs = 0L
            private var hasFrame = false
            private var pendingOutputs = 0
            private var emitting = false
            private var endSignalled = false
            private var finalOutputsEmitted = false
            private var flushed = false

            override fun setInputListener(inputListener: GlShaderProgram.InputListener) {
                input = inputListener
                inputListener.onReadyToAcceptInputFrame()
            }

            override fun setOutputListener(outputListener: GlShaderProgram.OutputListener) {
                output = outputListener
            }

            override fun setErrorListener(
                executor: Executor, errorListener: GlShaderProgram.ErrorListener
            ) {}

            override fun queueInputFrame(
                glObjectsProvider: GlObjectsProvider,
                inputTexture: GlTextureInfo,
                presentationTimeUs: Long
            ) {
                copyFrame(inputTexture)
                input.onInputFrameProcessed(inputTexture)
                if (hasFrame && presentationTimeUs > heldPtsUs) {
                    lastIntervalUs = presentationTimeUs - heldPtsUs
                }
                hasFrame = true
                heldPtsUs = presentationTimeUs
                val outputs = grid.outputsFor(presentationTimeUs)
                if (outputs.isEmpty()) {
                    // Below the selected grid: dropped as an output; the copy is kept in
                    // case it is the last frame and completes the final grid times.
                    input.onReadyToAcceptInputFrame()
                } else {
                    emitOutputs(outputs)
                }
            }

            /** Copies [inputTexture] into this program's own texture, untouched. */
            private fun copyFrame(inputTexture: GlTextureInfo) {
                val width = inputTexture.width.coerceAtLeast(1)
                val height = inputTexture.height.coerceAtLeast(1)
                if (copyTex == 0 || copyWidth != width || copyHeight != height) {
                    if (copyFbo != 0) GlUtil.deleteFbo(copyFbo)
                    if (copyTex != 0) GlUtil.deleteTexture(copyTex)
                    copyTex = GlUtil.createTexture(width, height, useHdr)
                    copyFbo = GlUtil.createFboForTexture(copyTex)
                    copyWidth = width
                    copyHeight = height
                }
                val prevFbo = IntArray(1)
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFbo, 0)
                GlUtil.focusFramebufferUsingCurrentContext(copyFbo, width, height)
                program.use()
                program.setSamplerTexIdUniform("uTex", inputTexture.texId, 0)
                program.setBufferAttribute(
                    "aPos",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFbo[0])
            }

            private fun emitOutputs(outputs: List<Long>) {
                val texture = GlTextureInfo(copyTex, copyFbo, -1, copyWidth, copyHeight)
                pendingOutputs = outputs.size
                emitting = true
                outputs.forEach { outputUs ->
                    output.onOutputFrameAvailable(texture, outputUs)
                }
                emitting = false
                if (pendingOutputs <= 0) afterOutputsDone()
            }

            override fun releaseOutputFrame(outputTexture: GlTextureInfo) {
                if (flushed) return
                pendingOutputs--
                if (pendingOutputs <= 0 && !emitting) afterOutputsDone()
            }

            private fun afterOutputsDone() {
                when {
                    endSignalled && !finalOutputsEmitted -> {
                        finalOutputsEmitted = true
                        emitFinalOutputs()
                    }
                    endSignalled -> output.onCurrentOutputStreamEnded()
                    else -> input.onReadyToAcceptInputFrame()
                }
            }

            override fun signalEndOfCurrentInputStream() {
                endSignalled = true
                if (pendingOutputs <= 0 && !emitting) {
                    finalOutputsEmitted = true
                    emitFinalOutputs()
                }
            }

            /** Shows the copied last frame for the grid times completing its duration. */
            private fun emitFinalOutputs() {
                val interval = if (lastIntervalUs > 0) lastIntervalUs
                    else 1_000_000L / fps.coerceAtLeast(1)
                val outputs = if (!hasFrame) emptyList()
                    else grid.flushOutputs(heldPtsUs + interval)
                if (outputs.isEmpty()) {
                    output.onCurrentOutputStreamEnded()
                } else {
                    emitOutputs(outputs)
                }
            }

            override fun flush() {
                flushed = true
                grid.reset()
                hasFrame = false
                pendingOutputs = 0
                emitting = false
                endSignalled = false
                finalOutputsEmitted = false
                input.onFlush()
                flushed = false
                input.onReadyToAcceptInputFrame()
            }

            override fun release() {
                if (copyFbo != 0) GlUtil.deleteFbo(copyFbo)
                if (copyTex != 0) GlUtil.deleteTexture(copyTex)
                copyFbo = 0
                copyTex = 0
                program.delete()
            }
        }

    private companion object {
        const val VERTEX = """
attribute vec4 aPos;
varying vec2 vUv;
void main() {
    gl_Position = aPos;
    vUv = aPos.xy * 0.5 + 0.5;
}
"""

        const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTex;
varying vec2 vUv;
void main() {
    gl_FragColor = texture2D(uTex, vUv);
}
"""
    }
}
