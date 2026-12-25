package com.example.media

import com.example.model.baseTransform
import com.example.model.LayerTransform
import com.example.model.KeyframeEngine
import com.example.model.Keyframe
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.model.*
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val RATE = 44100

/** Timeline length of one piece of a speed ramp. */
private const val PIECE_MS = 250L
private const val FRAME_BYTES = 8 // stereo float in the mix file

/**
 * Export sound, independent of Transformer: decodes every audible source (main clips, video overlays, audio layers),
 * mixes them at their timeline positions, encodes AAC and joins it with the silent video.
 */
@OptIn(UnstableApi::class)
class AudioMixExporter(private val context: Context, private val isCancelled: () -> Boolean) {

    private class Source(
        val uri: String, val startMs: Long, val lengthMs: Long, val trimStartMs: Long, val trimEndMs: Long,
        val speed: Float, val pitch: Float, val enhance: Boolean, val effect: VoiceEffectType,
        val gainAt: (Long) -> Float,
        /** Source ms (after the in-point) reached at a local timeline ms; set only when the speed changes along the item. */
        val offsetAt: ((Long) -> Long)? = null,
        val pitchFollows: Boolean = false
    )

    private fun sources(project: EditorProject): List<Source> {
        val list = mutableListOf<Source>()
        var cursor = 0L
        project.clips.forEach { c ->
            val still = c.type == ClipMediaType.IMAGE || c.isFreezeFrame
            // Same length as this clip's picture in the exported video.
            val videoMs = c.timelineDurationMs
            if (!still && !c.isMuted) {
                val speed = c.rawSpanMs.toFloat() / c.timelineDurationMs.coerceAtLeast(1L)
                list += Source(
                    c.activeUri, cursor, videoMs, c.trimStartMs, c.trimEndMs, speed * c.voiceEffect.speedMul,
                    if (c.pitchPreserved) c.voiceEffect.pitch else speed * c.voiceEffect.pitch,
                    c.voiceEnhance, c.voiceEffect, { t -> c.resolvedTransform(t).volume },
                    ramp(c.baseTransform(), c.keyframes), !c.pitchPreserved
                )
            }
            cursor += videoMs
        }
        project.pipLayers.filter { it.isVideo && !it.isMuted }.forEach { p ->
            val span = (p.trimEndMs - p.trimStartMs).coerceAtLeast(1L)
            list += Source(
                p.uri, p.startTimeMs, p.timelineDurationMs, p.trimStartMs, p.trimEndMs,
                span.toFloat() / p.timelineDurationMs.coerceAtLeast(1L), 1f, false, VoiceEffectType.NONE,
                { t -> p.resolvedTransform(t).volume }, ramp(p.baseTransform(), p.keyframes)
            )
        }
        project.audioLayers.filter { !it.isMuted }.forEach { a ->
            val span = (a.trimEndMs - a.trimStartMs).coerceAtLeast(1L)
            list += Source(
                a.uri, a.startTimeMs, a.timelineDurationMs, a.trimStartMs, a.trimEndMs,
                span.toFloat() / a.timelineDurationMs.coerceAtLeast(1L) * a.voiceEffect.speedMul,
                a.voiceEffect.pitch, a.voiceEnhance, a.voiceEffect,
                { t -> a.resolvedTransform(t).volume * a.fadeGainAt(t) }, ramp(a.baseTransform(), a.keyframes)
            )
        }
        return list
    }

    private fun ramp(base: LayerTransform, keyframes: List<Keyframe>): ((Long) -> Long)? =
        if (!KeyframeEngine.variesSpeed(base, keyframes)) null
        else { t -> KeyframeEngine.mediaOffsetMs(base, keyframes, t) }

    /** Mixes all sound into [aac]; false when nothing in the project is audible. */
    fun mixToFile(project: EditorProject, aac: File): Boolean {
        val totalMs = project.mainTrackDurationMs
        val totalFrames = totalMs * RATE / 1000L
        val pcm = File(context.cacheDir, "mix_${System.nanoTime()}.pcm")
        try {
            var mixed = false
            RandomAccessFile(pcm, "rw").use { raf ->
                raf.setLength(totalFrames * FRAME_BYTES)
                sources(project).forEach { if (mixSource(it, raf, totalFrames)) mixed = true }
            }
            if (mixed) encode(pcm, aac)
            return mixed
        } finally {
            pcm.delete()
        }
    }

    private fun checkCancel() { if (isCancelled()) throw InterruptedException("cancelled") }

    /** Returns false when the source has no audio track. A track that cannot be decoded is an error. */
    private fun mixSource(s: Source, mix: RandomAccessFile, totalFrames: Long): Boolean {
        val startFrame = s.startMs * RATE / 1000L
        val endFrame = minOf(totalFrames, (s.startMs + s.lengthMs) * RATE / 1000L)
        if (endFrame <= startFrame) return false
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, Uri.parse(s.uri), null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return false
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            extractor.selectTrack(track)
            extractor.seekTo(s.trimStartMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            var frame = startFrame
            var sonic: SonicAudioProcessor? = null
            var dsp: CutFlowAudioProcessor? = null
            var inRate = 0

            var writeLimit = endFrame

            fun write(data: ByteBuffer) {
                var buf = data
                dsp?.let { if (buf.hasRemaining()) { it.queueInput(buf); buf = it.output.order(ByteOrder.nativeOrder()) } }
                val n = minOf((buf.remaining() / 4).toLong(), writeLimit - frame).toInt()
                if (n <= 0) return
                val bytes = ByteArray(n * FRAME_BYTES)
                mix.seek(frame * FRAME_BYTES)
                mix.readFully(bytes)
                val acc = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder()).asFloatBuffer()
                var gain = 1f
                for (i in 0 until n) {
                    if (i % 441 == 0) gain = s.gainAt((frame + i - startFrame) * 1000L / RATE).coerceIn(0f, 2f)
                    for (ch in 0..1) {
                        val k = i * 2 + ch
                        acc.put(k, acc.get(k) + buf.short / 32768f * gain)
                    }
                }
                mix.seek(frame * FRAME_BYTES)
                mix.write(bytes)
                frame += n
            }

            fun drainSonic() {
                val p = sonic ?: return
                while (true) {
                    val out = p.output
                    if (!out.hasRemaining()) break
                    write(out.order(ByteOrder.nativeOrder()))
                }
            }

            fun setup(rate: Int) {
                inRate = rate
                val input = AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT)
                val p = SonicAudioProcessor()
                p.setSpeed(s.speed.coerceIn(0.1f, 10f))
                p.setPitch(s.pitch.coerceIn(0.4f, 2f))
                p.setOutputSampleRateHz(RATE)
                p.configure(input)
                p.flush()
                sonic = if (p.isActive && s.offsetAt == null) p else null
                if (s.enhance || s.effect != VoiceEffectType.NONE) {
                    dsp = CutFlowAudioProcessor().apply {
                        voiceEnhance = s.enhance
                        voiceEffect = s.effect
                        configure(AudioProcessor.AudioFormat(RATE, 2, C.ENCODING_PCM_16BIT))
                        flush()
                    }
                }
            }

            // Speed ramp: short pieces, each stretched to exactly its own place on the timeline.
            var pending = java.io.ByteArrayOutputStream()
            var pieceStartMs = 0L

            fun pieceBytes(): Int {
                val map = s.offsetAt!!
                val src = map(minOf(pieceStartMs + PIECE_MS, s.lengthMs)) - map(pieceStartMs)
                return (src * inRate / 1000L).toInt().coerceAtLeast(1) * 4
            }

            fun emitPiece(bytes: ByteArray) {
                val endMs = minOf(pieceStartMs + PIECE_MS, s.lengthMs)
                val map = s.offsetAt!!
                val speed = ((map(endMs) - map(pieceStartMs)).toFloat() / (endMs - pieceStartMs).coerceAtLeast(1L) *
                    s.effect.speedMul).coerceIn(0.1f, 10f)
                frame = startFrame + pieceStartMs * RATE / 1000L
                writeLimit = minOf(endFrame, startFrame + endMs * RATE / 1000L)
                val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
                buf.put(bytes).flip()
                val p = SonicAudioProcessor()
                p.setSpeed(speed)
                // Pitch follows the speed when the clip asked for that (its average was stored in s.pitch).
                p.setPitch((if (s.pitchFollows) speed / s.effect.speedMul * s.effect.pitch else s.pitch).coerceIn(0.4f, 2f))
                p.setOutputSampleRateHz(RATE)
                p.configure(AudioProcessor.AudioFormat(inRate, 2, C.ENCODING_PCM_16BIT))
                p.flush()
                if (p.isActive) {
                    sonic = p
                    while (buf.hasRemaining() && frame < writeLimit) { p.queueInput(buf); drainSonic() }
                    p.queueEndOfStream()
                    drainSonic()
                    sonic = null
                } else write(buf)
                pieceStartMs = endMs
            }

            fun feedRamp(stereo: ByteBuffer) {
                val chunk = ByteArray(stereo.remaining())
                stereo.get(chunk)
                pending.write(chunk)
                while (pieceStartMs < s.lengthMs && pending.size() >= pieceBytes()) {
                    val all = pending.toByteArray()
                    val need = pieceBytes()
                    emitPiece(all.copyOf(need))
                    pending = java.io.ByteArrayOutputStream().apply { write(all, need, all.size - need) }
                }
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            while (if (s.offsetAt != null) pieceStartMs < s.lengthMs else frame < endFrame) {
                checkCancel()
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                        if (size < 0 || extractor.sampleTime > s.trimEndMs * 1000L) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, 10_000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == C.ENCODING_PCM_FLOAT
                } else if (index >= 0) {
                    if (info.size > 0) {
                        val raw = codec.getOutputBuffer(index)!!
                        raw.position(info.offset)
                        raw.limit(info.offset + info.size)
                        val src = raw.slice().order(ByteOrder.nativeOrder())
                        val width = if (isFloat) 4 else 2
                        val frames = src.remaining() / (width * channels)
                        // Skip decoded audio that lies before the trim start.
                        val skip = ((s.trimStartMs * 1000L - info.presentationTimeUs) * rate / 1_000_000L)
                            .coerceIn(0L, frames.toLong()).toInt()
                        if (frames > skip) {
                            if (inRate == 0) setup(rate)
                            val stereo = ByteBuffer.allocateDirect((frames - skip) * 4).order(ByteOrder.nativeOrder())
                            for (i in skip until frames) {
                                for (ch in 0..1) {
                                    val at = (i * channels + minOf(ch, channels - 1)) * width
                                    val v = if (isFloat) (src.getFloat(at).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                    else src.getShort(at)
                                    stereo.putShort(v)
                                }
                            }
                            stereo.flip()
                            val p = sonic
                            if (s.offsetAt != null) {
                                feedRamp(stereo)
                            } else if (p != null) {
                                while (stereo.hasRemaining() && frame < endFrame) { p.queueInput(stereo); drainSonic() }
                            } else {
                                write(stereo)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            if (s.offsetAt != null) {
                if (pending.size() > 0 && pieceStartMs < s.lengthMs) emitPiece(pending.toByteArray())
            } else sonic?.let { it.queueEndOfStream(); drainSonic() }
            return true
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    private fun encode(pcm: File, out: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var track = -1
            val info = MediaCodec.BufferInfo()
            pcm.inputStream().buffered().use { stream ->
                val chunk = ByteArray(1024 * FRAME_BYTES)
                var frames = 0L
                var inputDone = false
                while (true) {
                    checkCancel()
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            var read = 0
                            while (read < chunk.size) {
                                val r = stream.read(chunk, read, chunk.size - read)
                                if (r < 0) break
                                read += r
                            }
                            val floats = ByteBuffer.wrap(chunk, 0, read).order(ByteOrder.nativeOrder()).asFloatBuffer()
                            val input = codec.getInputBuffer(index)!!.order(ByteOrder.nativeOrder())
                            input.clear()
                            while (floats.hasRemaining()) {
                                input.putShort((floats.get().coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                            }
                            inputDone = read == 0
                            codec.queueInputBuffer(
                                index, 0, input.position(), frames * 1_000_000L / RATE,
                                if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                            )
                            frames += read / FRAME_BYTES
                        }
                    }
                    val index = codec.dequeueOutputBuffer(info, if (inputDone) 10_000L else 1_000L)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                    } else if (index >= 0) {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            muxer.writeSampleData(track, codec.getOutputBuffer(index)!!, info)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            muxer.stop()
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { muxer?.release() }
        }
    }

    /** Writes [video]'s picture plus the [audio] track into [out]. */
    fun join(video: File, audio: File, out: File) {
        val rotation = MediaMetadataRetriever().let { r ->
            try {
                r.setDataSource(video.absolutePath)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            } finally {
                r.release()
            }
        }
        val inputs = listOf(video to "video/", audio to "audio/").map { (file, prefix) ->
            MediaExtractor().apply {
                setDataSource(file.absolutePath)
                selectTrack((0 until trackCount).first {
                    getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith(prefix)
                })
            }
        }
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            muxer.setOrientationHint(rotation)
            val formats = inputs.map { it.getTrackFormat(it.sampleTrackIndex) }
            val tracks = formats.map { muxer.addTrack(it) }
            muxer.start()
            val size = formats.maxOf {
                if (it.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) it.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
            }.coerceAtLeast(8 * 1024 * 1024)
            val buffer = ByteBuffer.allocate(size)
            val info = MediaCodec.BufferInfo()
            while (true) {
                checkCancel()
                // Interleave: always take the track that is furthest behind.
                val i = inputs.indices.filter { inputs[it].sampleTrackIndex >= 0 }
                    .minByOrNull { inputs[it].sampleTime } ?: break
                val input = inputs[i]
                val n = input.readSampleData(buffer, 0)
                if (n < 0) break
                val key = input.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, n, input.sampleTime, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(tracks[i], buffer, info)
                input.advance()
            }
            muxer.stop()
        } finally {
            runCatching { muxer.release() }
            inputs.forEach { it.release() }
        }
    }
}
