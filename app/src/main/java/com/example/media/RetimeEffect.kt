package com.example.media

import android.content.Context
import androidx.media3.common.GlObjectsProvider
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.util.concurrent.Executor

/** Passes every frame through untouched, with a new time stamp: this is how clip speed reaches the exported file. */
@UnstableApi
class RetimeEffect(private val map: (Long) -> Long) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = object : GlShaderProgram {
        private var input: GlShaderProgram.InputListener = object : GlShaderProgram.InputListener {}
        private var output: GlShaderProgram.OutputListener = object : GlShaderProgram.OutputListener {}

        override fun setInputListener(inputListener: GlShaderProgram.InputListener) {
            input = inputListener
            inputListener.onReadyToAcceptInputFrame()
        }

        override fun setOutputListener(outputListener: GlShaderProgram.OutputListener) {
            output = outputListener
        }

        override fun setErrorListener(executor: Executor, errorListener: GlShaderProgram.ErrorListener) {}

        override fun queueInputFrame(
            glObjectsProvider: GlObjectsProvider, inputTexture: GlTextureInfo, presentationTimeUs: Long
        ) {
            output.onOutputFrameAvailable(inputTexture, map(presentationTimeUs))
        }

        override fun releaseOutputFrame(outputTexture: GlTextureInfo) {
            input.onInputFrameProcessed(outputTexture)
            input.onReadyToAcceptInputFrame()
        }

        override fun signalEndOfCurrentInputStream() {
            output.onCurrentOutputStreamEnded()
        }

        override fun flush() {
            input.onFlush()
            input.onReadyToAcceptInputFrame()
        }

        override fun release() {}
    }
}
