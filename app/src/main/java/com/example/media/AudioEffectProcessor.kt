package com.example.media

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.model.VoiceEffectType
import java.nio.ByteBuffer
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Real-time & export PCM AudioProcessor implementing:
 * - Volume gain (0f..2f) & Mute
 * - Voice Enhance (presence boost + soft-knee loudness normalization)
 * - Voice Effect (Echo delay buffer, Robot ring modulation, Radio/Megaphone saturation)
 */
@OptIn(UnstableApi::class)
class CutFlowAudioProcessor : BaseAudioProcessor() {

    @Volatile var volumeGain: Float = 1.0f
    @Volatile var isMuted: Boolean = false
    @Volatile var voiceEnhance: Boolean = false
    @Volatile var voiceEffect: VoiceEffectType = VoiceEffectType.NONE

    /**
     * Fade in / out for export: linear ramps measured from the first sample this processor receives, over a layer
     * [fadeTotalMs] long. (Preview applies the same fade through the player volume instead, because the preview
     * seeks and this counter only follows a straight run.)
     */
    @Volatile var fadeInMs: Long = 0L
    @Volatile var fadeOutMs: Long = 0L
    @Volatile var fadeTotalMs: Long = 0L
    private var framesDone = 0L

    private var delayBuffer = FloatArray(1)
    private var delayWriteIdx = 0
    private var prevSampleL = 0f
    private var prevSampleR = 0f
    private var modPhase = 0.0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioFormat.NOT_SET
        }
        val delaySamples = (inputAudioFormat.sampleRate * 0.16f).toInt().coerceAtLeast(1024) *
            inputAudioFormat.channelCount
        if (delayBuffer.size != delaySamples) {
            delayBuffer = FloatArray(delaySamples)
            delayWriteIdx = 0
        }
        return inputAudioFormat
    }

    override fun isActive(): Boolean {
        return super.isActive() && (
            isMuted ||
                kotlin.math.abs(volumeGain - 1.0f) > 0.01f ||
                voiceEnhance ||
                voiceEffect != VoiceEffectType.NONE ||
                hasFade()
            )
    }

    private fun hasFade() = fadeTotalMs > 0L && (fadeInMs > 0L || fadeOutMs > 0L)

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val out = replaceOutputBuffer(remaining)
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        val gain = if (isMuted) 0f else volumeGain.coerceIn(0f, 2.5f)
        val effect = voiceEffect
        val enhance = voiceEnhance
        val fading = hasFade()
        val fIn = fadeInMs
        val fOut = fadeOutMs
        val fTotal = fadeTotalMs

        var ch = 0
        var fadeGain = 1f
        while (inputBuffer.remaining() >= 2) {
            val raw = inputBuffer.short
            var sample = (raw / 32768f)
            if (fading && ch == 0) {
                val posMs = framesDone * 1000L / sampleRate
                fadeGain = com.example.model.AudioFade.gain(posMs, fTotal, fIn, fOut)
            }

            // Voice Enhance: gentle high-shelf clarity + soft-knee compression
            if (enhance) {
                val prev = if (ch == 0) prevSampleL else prevSampleR
                val high = sample - prev
                if (ch == 0) prevSampleL = sample else prevSampleR = sample
                sample = tanh((sample * 1.45f + high * 0.35f).toDouble()).toFloat()
            }

            // Voice Effect DSP
            when (effect) {
                VoiceEffectType.ROBOT -> {
                    val carrier = sin(modPhase).toFloat()
                    sample *= (0.45f + 0.55f * carrier)
                    if (ch == channels - 1) {
                        modPhase += (2.0 * Math.PI * 55.0) / sampleRate
                        if (modPhase > 2.0 * Math.PI) modPhase -= 2.0 * Math.PI
                    }
                }
                VoiceEffectType.RADIO -> {
                    val prev = if (ch == 0) prevSampleL else prevSampleR
                    val hp = sample - prev * 0.85f
                    if (ch == 0) prevSampleL = sample else prevSampleR = sample
                    sample = tanh((hp * 2.2f).toDouble()).toFloat() * 0.75f
                }
                VoiceEffectType.MEGAPHONE -> {
                    sample = tanh((sample * 3.0f).toDouble()).toFloat() * 0.85f
                }
                else -> Unit
            }

            // Echo mix
            if (effect.echoMix > 0.01f && delayBuffer.isNotEmpty()) {
                val delayed = delayBuffer[delayWriteIdx]
                val wet = sample + delayed * effect.echoMix
                delayBuffer[delayWriteIdx] = (sample + delayed * 0.35f).coerceIn(-1f, 1f)
                delayWriteIdx = (delayWriteIdx + 1) % delayBuffer.size
                sample = wet
            }

            sample *= gain * (if (fading) fadeGain else 1f)
            val clamped = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            out.putShort(clamped)
            ch = (ch + 1) % channels
            if (ch == 0) framesDone++
        }
        out.flip()
    }

    override fun onFlush() {
        framesDone = 0L
        delayBuffer.fill(0f)
        delayWriteIdx = 0
        prevSampleL = 0f
        prevSampleR = 0f
        modPhase = 0.0
    }

    override fun onReset() {
        framesDone = 0L
        delayBuffer = FloatArray(1)
        delayWriteIdx = 0
        prevSampleL = 0f
        prevSampleR = 0f
        modPhase = 0.0
    }
}
