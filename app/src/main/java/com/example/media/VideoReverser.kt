package com.example.media

import android.content.Context
import android.graphics.ImageFormat
import android.media.AudioFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * True Reverse: the WHOLE selected span is played backwards - picture AND sound.
 *
 * It never makes a pile of separate pictures. The source is decoded with MediaCodec at its own resolution, one
 * GOP (key-frame group) at a time starting from the END of the span, every group is written to a small temp file
 * and fed to an H.264 encoder newest-frame-first. The audio track is decoded to PCM, the PCM is read back to
 * front (sample frame by sample frame, so channels stay in place) and encoded to AAC. Both streams start at 0 and
 * are muxed into one MP4, so picture and sound stay locked together.
 *
 *  - Quality : source resolution, source frame rate (real frame times are mirrored, so VFR keeps its rhythm),
 *              source bitrate (a little more when the source is HEVC), source colour tags and rotation.
 *  - Memory  : only one GOP is ever in flight, and it lives on disk, so long / 4K clips do not run out of RAM.
 *  - Result  : a normal file; preview, trimming, splitting and export treat it like any other clip.
 */
object VideoReverser {
    private const val TAG = "VideoReverser"

    data class Result(val uri: String, val durationMs: Long, val hasAudio: Boolean)

    /** Why the last [reverse] call returned null: "storage", "unsupported" or "failed" (null = no failure). */
    @Volatile
    var lastFailure: String? = null

    suspend fun reverse(
        context: Context,
        sourceUri: String,
        startMs: Long,
        endMs: Long,
        onProgress: (Float) -> Unit = {}
    ): Result? = withContext(Dispatchers.IO) {
        val scope = this
        lastFailure = null
        val stamp = System.currentTimeMillis()
        val workDir = File(context.cacheDir, "reverse_work").apply { mkdirs() }
        val outFile = File(File(context.filesDir, "reversed").apply { mkdirs() }, "rev_$stamp.mp4")
        val job = ReverseJob(
            context = context.applicationContext,
            uri = Uri.parse(sourceUri),
            startUs = startMs.coerceAtLeast(0L) * 1000L,
            endUs = max(endMs, startMs + 200L) * 1000L,
            pcmFile = File(workDir, "a_$stamp.pcm"),
            gopFile = File(workDir, "g_$stamp.yuv"),
            outFile = outFile,
            onProgress = onProgress,
            alive = { scope.ensureActive() }
        )
        try {
            val r = job.run()
            if (r == null) outFile.delete()
            r
        } catch (e: CancellationException) {
            outFile.delete()
            throw e
        } catch (t: Throwable) {
            Log.e(TAG, "reverse failed", t)
            lastFailure = when (t) {
                is ReverseStorageException -> "storage"
                is ReverseUnsupportedException -> "unsupported"
                else -> "failed"
            }
            outFile.delete()
            null
        } finally {
            job.cleanup()
        }
    }
}

private class ReverseStorageException : Exception("not enough free storage")
private class ReverseUnsupportedException(msg: String) : Exception(msg)

private class EncSample(val data: ByteArray, val ptsUs: Long)
private class AudioOut(val format: MediaFormat, val samples: List<EncSample>)

private class ReverseJob(
    private val context: Context,
    private val uri: Uri,
    private val startUs: Long,
    private val endUs: Long,
    private val pcmFile: File,
    private val gopFile: File,
    private val outFile: File,
    private val onProgress: (Float) -> Unit,
    private val alive: () -> Unit
) {
    private companion object {
        const val TIMEOUT_US = 10_000L
        const val AVC = MediaFormat.MIMETYPE_VIDEO_AVC
        const val AAC = MediaFormat.MIMETYPE_AUDIO_AAC
    }

    // ---- source facts (filled by scan()) ----
    private var vTrack = -1
    private lateinit var vFormat: MediaFormat
    private var vMime = ""
    private var rotation = 0
    private var fps = 30f
    private var segments: List<LongArray> = emptyList()   // [segStartUs, segEndUs)
    private var frameCount = 0
    private var maxPts = 0L
    private var maxGopFrames = 1

    // Encoder size (the source size unless the device's H.264 encoder cannot take it; then frames are scaled down).
    private var encW = 0
    private var encH = 0
    private var encBytes = 0
    private var scaledBuf = ByteArray(0)

    // ---- frame geometry (known after the first decoded frame) ----
    private var fw = 0
    private var fh = 0
    private var frameBytes = 0
    private var frameBuf = ByteArray(0)
    private var rowTmp = ByteArray(0)

    // ---- encoder side ----
    private var encoder: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var muxerStarted = false
    private var vIdx = -1
    private var aIdx = -1
    private var audioOut: AudioOut? = null
    private var framesWritten = 0
    private var lastOutPts = -1L

    fun cleanup() {
        runCatching { pcmFile.delete() }
        runCatching { gopFile.delete() }
    }

    private fun openExtractor(): MediaExtractor {
        val ex = MediaExtractor()
        try {
            val p = uri.path
            if (uri.scheme == "file" && p != null) ex.setDataSource(p) else ex.setDataSource(context, uri, null)
        } catch (t: Throwable) {
            runCatching { ex.release() }
            throw t
        }
        return ex
    }

    fun run(): VideoReverser.Result? {
        onProgress(0.01f)
        scan()
        onProgress(0.03f)
        audioOut = try {
            reverseAudio()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w("VideoReverser", "audio reverse failed, continuing without sound", t)
            null
        }
        onProgress(0.14f)
        encodeVideo()
        onProgress(1f)
        val durMs = (lastOutPts + (1_000_000f / fps).toLong()) / 1000L
        return VideoReverser.Result(outFile.toURI().toString(), durMs, audioOut != null)
    }

    // ------------------------------------------------------------------------------------------------------
    // 1. Scan: probe the video track and find every key frame (GOP start) around the span. No decoding.
    // ------------------------------------------------------------------------------------------------------
    private fun scan() {
        val ex = openExtractor()
        try {
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("video/")) { vTrack = i; vFormat = f; vMime = m; break }
            }
            check(vTrack >= 0) { "no video track" }
            rotation = if (vFormat.containsKey("rotation-degrees")) vFormat.getInteger("rotation-degrees") else probeRotation()
            rotation = ((rotation % 360) + 360) % 360

            ex.selectTrack(vTrack)
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val syncs = ArrayList<Long>()
            var n = 0
            var minP = Long.MAX_VALUE
            var maxP = Long.MIN_VALUE
            var gopCount = 0
            var gopMax = 1
            while (true) {
                alive()
                val t = ex.sampleTime
                if (t < 0) break
                if ((ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    syncs.add(t)
                    gopCount = 0
                }
                gopCount++
                if (gopCount > gopMax) gopMax = gopCount
                if (t in startUs until endUs) {
                    n++
                    if (t < minP) minP = t
                    if (t > maxP) maxP = t
                }
                if (t > endUs + 3_000_000L) break
                if (!ex.advance()) break
            }
            check(n > 0) { "no frames in range" }
            if (syncs.isEmpty()) syncs.add(startUs)
            syncs.sort()
            val segs = ArrayList<LongArray>()
            for (i in syncs.indices) {
                val s = syncs[i]
                val e = if (i + 1 < syncs.size) syncs[i + 1] else Long.MAX_VALUE
                if (e > startUs && s < endUs) segs.add(longArrayOf(s, e))
            }
            segments = segs
            frameCount = n
            maxPts = maxP
            maxGopFrames = gopMax + 4

            val headerFps = runCatching { vFormat.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                .getOrElse { runCatching { vFormat.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
            val measured = if (n >= 3 && maxP > minP) (n - 1) * 1_000_000f / (maxP - minP) else 0f
            fps = when {
                measured in 1f..240f -> measured
                headerFps in 1f..240f -> headerFps
                else -> 30f
            }
        } finally {
            runCatching { ex.release() }
        }
    }

    private fun probeRotation(): Int {
        val r = MediaMetadataRetriever()
        return try {
            if (uri.scheme == "file" && uri.path != null) r.setDataSource(uri.path) else r.setDataSource(context, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } catch (_: Throwable) {
            0
        } finally {
            runCatching { r.release() }
        }
    }

    // ------------------------------------------------------------------------------------------------------
    // 2. Audio: decode to PCM on disk, read it back to front, encode to AAC (kept in memory, it is small).
    // ------------------------------------------------------------------------------------------------------
    private fun reverseAudio(): AudioOut? {
        val ex = openExtractor()
        var decoder: MediaCodec? = null
        var enc: MediaCodec? = null
        try {
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { track = i; fmt = f; break }
            }
            if (track < 0 || fmt == null) return null
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val srcBitrate = if (fmt.containsKey(MediaFormat.KEY_BIT_RATE)) fmt.getInteger(MediaFormat.KEY_BIT_RATE) else 0
            var floatPcm = false
            var pcmFrames = 0L

            ex.selectTrack(track)
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val dec = MediaCodec.createDecoderByType(mime)
            decoder = dec
            dec.configure(fmt, null, null, 0)
            dec.start()

            FileOutputStream(pcmFile).buffered(1 shl 16).use { out ->
                val info = MediaCodec.BufferInfo()
                var inDone = false
                var outDone = false
                var idle = 0
                while (!outDone) {
                    alive()
                    if (!inDone) {
                        val i = dec.dequeueInputBuffer(TIMEOUT_US)
                        if (i >= 0) {
                            val t = ex.sampleTime
                            val ib = dec.getInputBuffer(i)!!
                            val size = if (t < 0 || t > endUs + 200_000L) -1 else ex.readSampleData(ib, 0)
                            if (size < 0) {
                                dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inDone = true
                            } else {
                                dec.queueInputBuffer(i, 0, size, t, 0)
                                ex.advance()
                            }
                        }
                    }
                    val o = dec.dequeueOutputBuffer(info, TIMEOUT_US)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = dec.outputFormat
                            if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        o >= 0 -> {
                            idle = 0
                            if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                val ob = dec.getOutputBuffer(o)!!
                                ob.limit(info.offset + info.size)
                                val bps = if (floatPcm) 4 else 2
                                val frames = info.size / (bps * ch)
                                val pts = info.presentationTimeUs
                                val skip = if (pts < startUs) (startUs - pts) * rate / 1_000_000L else 0L
                                val limit = min(frames.toLong(), ((endUs - pts) * rate / 1_000_000L).coerceAtLeast(0L))
                                if (limit > skip) {
                                    val n = (limit - skip).toInt()
                                    val bytes = ByteArray(n * ch * 2)
                                    if (!floatPcm) {
                                        ob.position(info.offset + (skip * ch * 2).toInt())
                                        ob.get(bytes, 0, bytes.size)
                                    } else {
                                        val fb = ob.duplicate().order(ByteOrder.nativeOrder())
                                        fb.position(info.offset + (skip * ch * 4).toInt())
                                        val fl = fb.asFloatBuffer()
                                        for (k in 0 until n * ch) {
                                            val v = (fl.get() * 32767f).coerceIn(-32768f, 32767f).toInt()
                                            bytes[k * 2] = (v and 0xFF).toByte()
                                            bytes[k * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                                        }
                                    }
                                    out.write(if (ch > 2) downmixToStereo(bytes, n, ch) else bytes)
                                    pcmFrames += n
                                }
                            }
                            dec.releaseOutputBuffer(o, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                        }
                        o == MediaCodec.INFO_TRY_AGAIN_LATER && inDone -> {
                            if (++idle > 300) outDone = true
                        }
                    }
                }
            }
            runCatching { dec.stop() }
            runCatching { dec.release() }
            decoder = null
            if (pcmFrames <= 0L) return null

            // ---- encode the PCM back to front ----
            val outCh = if (ch > 2) 2 else ch
            val bpf = outCh * 2
            val bitrate = when {
                srcBitrate > 0 -> srcBitrate.coerceIn(96_000, 320_000)
                outCh >= 2 -> 160_000
                else -> 96_000
            }
            val ef = MediaFormat.createAudioFormat(AAC, rate, outCh).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            }
            val aenc = MediaCodec.createEncoderByType(AAC)
            enc = aenc
            aenc.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aenc.start()

            val samples = ArrayList<EncSample>()
            var outFmt: MediaFormat? = null
            val info = MediaCodec.BufferInfo()
            var remaining = pcmFrames
            var fed = 0L
            var inDone = false
            var outDone = false
            var idle = 0
            RandomAccessFile(pcmFile, "r").use { raf ->
                while (!outDone) {
                    alive()
                    if (!inDone) {
                        val i = aenc.dequeueInputBuffer(TIMEOUT_US)
                        if (i >= 0) {
                            val ib = aenc.getInputBuffer(i)!!
                            ib.clear()
                            val ptsUs = fed * 1_000_000L / rate
                            if (remaining <= 0L) {
                                aenc.queueInputBuffer(i, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inDone = true
                            } else {
                                val n = min(remaining, (ib.capacity() / bpf).toLong()).toInt()
                                val buf = ByteArray(n * bpf)
                                raf.seek((remaining - n) * bpf)
                                raf.readFully(buf)
                                reverseFrames(buf, n, bpf)
                                ib.put(buf)
                                aenc.queueInputBuffer(i, 0, buf.size, ptsUs, 0)
                                fed += n
                                remaining -= n
                            }
                        }
                    }
                    val o = aenc.dequeueOutputBuffer(info, TIMEOUT_US)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outFmt = aenc.outputFormat
                        o >= 0 -> {
                            idle = 0
                            val ob = aenc.getOutputBuffer(o)
                            if (info.size > 0 && ob != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                ob.position(info.offset)
                                ob.limit(info.offset + info.size)
                                val data = ByteArray(info.size)
                                ob.get(data)
                                samples.add(EncSample(data, info.presentationTimeUs))
                            }
                            aenc.releaseOutputBuffer(o, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                        }
                        o == MediaCodec.INFO_TRY_AGAIN_LATER && inDone -> {
                            if (++idle > 1000) outDone = true
                        }
                    }
                }
            }
            val finalFmt = outFmt ?: return null
            if (samples.isEmpty()) return null
            return AudioOut(finalFmt, samples)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { enc?.stop() }
            runCatching { enc?.release() }
            runCatching { ex.release() }
        }
    }

    /** 5.1 / 7.1 / other multichannel -> stereo, so any AAC encoder can take it (centre and surrounds fold in). */
    private fun downmixToStereo(src: ByteArray, n: Int, ch: Int): ByteArray {
        val out = ByteArray(n * 4)
        fun sample(f: Int, c: Int): Float {
            val i = (f * ch + c) * 2
            return ((src[i].toInt() and 0xFF) or (src[i + 1].toInt() shl 8)).toShort().toFloat()
        }
        for (f in 0 until n) {
            var l: Float
            var r: Float
            if (ch >= 6) {
                val c = sample(f, 2) * 0.707f
                l = sample(f, 0) + c + sample(f, 4) * 0.707f
                r = sample(f, 1) + c + sample(f, 5) * 0.707f
                if (ch >= 8) { l += sample(f, 6) * 0.707f; r += sample(f, 7) * 0.707f }
                l /= 2.414f
                r /= 2.414f
            } else {
                var ls = 0f; var rs = 0f; var lc = 0; var rc = 0
                for (c in 0 until ch) if (c % 2 == 0) { ls += sample(f, c); lc++ } else { rs += sample(f, c); rc++ }
                l = ls / lc.coerceAtLeast(1)
                r = rs / rc.coerceAtLeast(1)
            }
            val lv = l.toInt().coerceIn(-32768, 32767)
            val rv = r.toInt().coerceIn(-32768, 32767)
            out[f * 4] = (lv and 0xFF).toByte(); out[f * 4 + 1] = ((lv shr 8) and 0xFF).toByte()
            out[f * 4 + 2] = (rv and 0xFF).toByte(); out[f * 4 + 3] = ((rv shr 8) and 0xFF).toByte()
        }
        return out
    }

    /** Reverses the order of [n] sample frames of [bpf] bytes each, in place (channels inside a frame stay put). */
    private fun reverseFrames(buf: ByteArray, n: Int, bpf: Int) {
        var a = 0
        var b = n - 1
        while (a < b) {
            val ao = a * bpf
            val bo = b * bpf
            for (k in 0 until bpf) {
                val tmp = buf[ao + k]
                buf[ao + k] = buf[bo + k]
                buf[bo + k] = tmp
            }
            a++
            b--
        }
    }

    // ------------------------------------------------------------------------------------------------------
    // 3. Video: decode GOP by GOP from the end, feed the encoder newest frame first.
    // ------------------------------------------------------------------------------------------------------
    private fun encodeVideo() {
        val ex = openExtractor()
        var dec: MediaCodec? = null
        val gop = RandomAccessFile(gopFile, "rw")
        try {
            ex.selectTrack(vTrack)
            runCatching {
                vFormat.setInteger(MediaFormat.KEY_PRIORITY, 1)                       // offline: not real-time
                vFormat.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt()) // as fast as it can
            }
            dec = MediaCodec.createDecoderByType(vMime)
            dec.configure(vFormat, null, null, 0)
            dec.start()

            var done = 0
            for (seg in segments.asReversed()) {
                alive()
                val lo = max(seg[0], startUs)
                val hi = min(seg[1], endUs)
                val pts = decodeSegment(ex, dec, seg[0], seg[1], lo, hi, gop)
                val order = pts.indices.sortedByDescending { pts[it] }
                for (idx in order) {
                    alive()
                    gop.seek(idx.toLong() * frameBytes)
                    gop.readFully(frameBuf, 0, frameBytes)
                    val newPts = max(maxPts - pts[idx], lastOutPts + 1L).coerceAtLeast(0L)
                    queueFrame(frameBuf, newPts)
                    lastOutPts = newPts
                    done++
                    onProgress(0.14f + 0.84f * (done.toFloat() / frameCount).coerceAtMost(1f))
                }
            }
            check(framesWritten >= 0 && lastOutPts >= 0L) { "no frames were reversed" }
            finishEncoder()
        } finally {
            runCatching { dec?.stop() }
            runCatching { dec?.release() }
            runCatching { ex.release() }
            runCatching { gop.close() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    /** Decodes one GOP into [gop] (raw I420, one frame after another) and returns the frame times in file order. */
    private fun decodeSegment(
        ex: MediaExtractor, dec: MediaCodec,
        segStart: Long, segEnd: Long, lo: Long, hi: Long, gop: RandomAccessFile
    ): ArrayList<Long> {
        val times = ArrayList<Long>()
        dec.flush()
        ex.seekTo(segStart, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var outDone = false
        var sawNext = false
        var idle = 0
        while (!outDone) {
            alive()
            if (!inDone) {
                val i = dec.dequeueInputBuffer(TIMEOUT_US)
                if (i >= 0) {
                    val t = ex.sampleTime
                    var feed = t >= 0
                    if (feed) {
                        val sync = (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        if (sawNext) {
                            if (t >= segEnd) feed = false          // leading pictures of the next GOP are done
                        } else if (sync && t >= segEnd && segEnd != Long.MAX_VALUE) {
                            sawNext = true                          // feed this key frame once: it closes open GOPs
                        }
                        if (t >= hi + 500_000L) feed = false
                    }
                    val ib = dec.getInputBuffer(i)!!
                    val size = if (feed) ex.readSampleData(ib, 0) else -1
                    if (size < 0) {
                        dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        dec.queueInputBuffer(i, 0, size, t, 0)
                        ex.advance()
                    }
                }
            }
            val o = dec.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                o >= 0 -> {
                    idle = 0
                    val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    if (info.size > 0 && info.presentationTimeUs >= lo && info.presentationTimeUs < hi) {
                        val img = dec.getOutputImage(o)
                        if (img != null) {
                            try {
                                storeFrame(img, null, null, gop, times.size)
                            } finally {
                                img.close()
                            }
                        } else {
                            // Decoders that only expose a raw buffer (NV12 / I420 with stride + slice height).
                            storeFrame(null, dec.getOutputBuffer(o), dec.outputFormat, gop, times.size)
                        }
                        times.add(info.presentationTimeUs)
                    }
                    dec.releaseOutputBuffer(o, false)
                    if (eos) outDone = true
                }
                o == MediaCodec.INFO_TRY_AGAIN_LATER && inDone -> {
                    if (++idle > 300) outDone = true
                }
            }
        }
        return times
    }

    private fun storeFrame(img: Image?, raw: ByteBuffer?, rawFmt: MediaFormat?, gop: RandomAccessFile, index: Int) {
        if (frameBytes == 0) {
            if (img != null) {
                val cr = img.cropRect
                fw = cr.width() and 1.inv()
                fh = cr.height() and 1.inv()
            } else {
                val f = rawFmt ?: throw ReverseUnsupportedException("no decoder output")
                val l = if (f.containsKey("crop-left")) f.getInteger("crop-left") else 0
                val r = if (f.containsKey("crop-right")) f.getInteger("crop-right") else f.getInteger(MediaFormat.KEY_WIDTH) - 1
                val t = if (f.containsKey("crop-top")) f.getInteger("crop-top") else 0
                val b = if (f.containsKey("crop-bottom")) f.getInteger("crop-bottom") else f.getInteger(MediaFormat.KEY_HEIGHT) - 1
                fw = (r - l + 1) and 1.inv()
                fh = (b - t + 1) and 1.inv()
            }
            frameBytes = fw * fh * 3 / 2
            frameBuf = ByteArray(frameBytes)
            rowTmp = ByteArray(max(fw * 4 + 8, 16))
            // Need room for one whole GOP of raw frames next to the result file.
            val need = maxGopFrames.toLong() * frameBytes
            val free = gopFile.parentFile?.usableSpace ?: Long.MAX_VALUE
            if (free < need + 64L * 1024 * 1024) throw ReverseStorageException()
        }
        if (img != null) copyImageToI420(img, frameBuf) else copyRawToI420(raw!!, rawFmt!!, frameBuf)
        gop.seek(index.toLong() * frameBytes)
        gop.write(frameBuf, 0, frameBytes)
    }

    private fun copyImageToI420(img: Image, dst: ByteArray) {
        // 0x36 = ImageFormat.YCBCR_P010 (API 33): 10-bit video. The top 8 bits of every 16-bit sample are kept,
        // so 10-bit / HDR clips reverse too (written as 8-bit H.264 with the source's colour tags).
        val p010 = img.format == 0x36
        if (!p010 && img.format != ImageFormat.YUV_420_888) throw ReverseUnsupportedException("pixel format ${img.format}")
        val hiOff = if (p010) 1 else 0
        val crop = img.cropRect
        val planes = img.planes
        var off = 0
        for (p in 0 until 3) {
            val pl = planes[p]
            val buf = pl.buffer
            val rs = pl.rowStride
            val ps = pl.pixelStride
            val pw = if (p == 0) fw else fw / 2
            val ph = if (p == 0) fh else fh / 2
            val cl = if (p == 0) crop.left else crop.left / 2
            val ct = if (p == 0) crop.top else crop.top / 2
            for (row in 0 until ph) {
                val base = (ct + row) * rs + cl * ps
                if (ps == 1 && !p010) {
                    buf.position(base)
                    buf.get(dst, off, pw)
                    off += pw
                } else {
                    val len = (pw - 1) * ps + 1 + hiOff
                    buf.position(base)
                    buf.get(rowTmp, 0, len)
                    for (col in 0 until pw) dst[off++] = rowTmp[col * ps + hiOff]
                }
            }
        }
    }

    /** Raw decoder buffer (COLOR_FormatYUV420Planar or SemiPlanar) -> packed I420. */
    private fun copyRawToI420(buf: ByteBuffer, f: MediaFormat, dst: ByteArray) {
        val color = f.getInteger(MediaFormat.KEY_COLOR_FORMAT)
        val width = f.getInteger(MediaFormat.KEY_WIDTH)
        val height = f.getInteger(MediaFormat.KEY_HEIGHT)
        val stride = if (f.containsKey("stride")) f.getInteger("stride") else width
        val slice = if (f.containsKey("slice-height")) f.getInteger("slice-height") else height
        val cl = if (f.containsKey("crop-left")) f.getInteger("crop-left") else 0
        val ct = if (f.containsKey("crop-top")) f.getInteger("crop-top") else 0
        val semi = color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
        val planar = color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
        if (!semi && !planar) throw ReverseUnsupportedException("decoder colour format $color")
        val base0 = buf.position()
        var off = 0
        for (row in 0 until fh) {
            buf.position(base0 + (ct + row) * stride + cl)
            buf.get(dst, off, fw)
            off += fw
        }
        val cw = fw / 2
        val ch = fh / 2
        val uvBase = base0 + stride * slice
        if (semi) {
            val uOff = fw * fh
            val vOff = uOff + cw * ch
            for (row in 0 until ch) {
                buf.position(uvBase + (ct / 2 + row) * stride + (cl / 2) * 2)
                buf.get(rowTmp, 0, cw * 2)
                for (col in 0 until cw) {
                    dst[uOff + row * cw + col] = rowTmp[col * 2]
                    dst[vOff + row * cw + col] = rowTmp[col * 2 + 1]
                }
            }
        } else {
            val cs = stride / 2
            var o = fw * fh
            for (plane in 0 until 2) {
                val pb = uvBase + plane * cs * (slice / 2)
                for (row in 0 until ch) {
                    buf.position(pb + (ct / 2 + row) * cs + cl / 2)
                    buf.get(dst, o, cw)
                    o += cw
                }
            }
        }
    }

    // ---- encoder ----------------------------------------------------------------------------------------

    /** Largest size (same aspect, even numbers) the device's H.264 encoder can take; the source size if it fits. */
    private fun pickEncoderSize() {
        var w = fw
        var h = fh
        val fpsI = fps.roundToInt().coerceIn(1, 240)
        val caps = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(AVC, true) } }
                .mapNotNull { it.getCapabilitiesForType(AVC)?.videoCapabilities }
        }.getOrDefault(emptyList())
        fun ok(a: Int, b: Int) = caps.isEmpty() || caps.any { it.isSizeSupported(a, b) && it.areSizeAndRateSupported(a, b, fpsI.toDouble()) }
        var guard = 0
        while (!ok(w, h) && guard++ < 12) {
            w = ((w * 0.75f).toInt()) and 1.inv()
            h = ((h * 0.75f).toInt()) and 1.inv()
            if (w < 64 || h < 64) throw ReverseUnsupportedException("no usable H.264 encoder size")
        }
        encW = w
        encH = h
        encBytes = w * h * 3 / 2
        if (w != fw || h != fh) scaledBuf = ByteArray(encBytes)
    }

    private fun scaleI420(src: ByteArray, dst: ByteArray) {
        fun plane(sOff: Int, sw: Int, sh: Int, dOff: Int, dw: Int, dh: Int) {
            val xMap = IntArray(dw) { (it * sw / dw).coerceAtMost(sw - 1) }
            for (y in 0 until dh) {
                val sy = (y * sh / dh).coerceAtMost(sh - 1)
                val sRow = sOff + sy * sw
                val dRow = dOff + y * dw
                for (x in 0 until dw) dst[dRow + x] = src[sRow + xMap[x]]
            }
        }
        plane(0, fw, fh, 0, encW, encH)
        plane(fw * fh, fw / 2, fh / 2, encW * encH, encW / 2, encH / 2)
        plane(fw * fh * 5 / 4, fw / 2, fh / 2, encW * encH * 5 / 4, encW / 2, encH / 2)
    }

    private fun startEncoder() {
        pickEncoderSize()
        val srcBr = if (vFormat.containsKey(MediaFormat.KEY_BIT_RATE)) vFormat.getInteger(MediaFormat.KEY_BIT_RATE) else probeBitrate()
        var br = if (srcBr > 0) srcBr.toDouble() else encW.toDouble() * encH * fps * 0.12
        if (encW != fw || encH != fh) br *= (encW.toDouble() * encH) / (fw.toDouble() * fh).coerceAtLeast(1.0) * 1.3
        if (vMime.contains("hevc", true) || vMime.contains("av01", true) || vMime.contains("vp9", true)) br *= 1.5
        val bitrate = br.toLong().coerceIn(1_500_000L, 80_000_000L).toInt()

        fun format(high: Boolean) = MediaFormat.createVideoFormat(AVC, encW, encH).apply {
            runCatching {
                setInteger(MediaFormat.KEY_PRIORITY, 1)
                setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
            }
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps.roundToInt().coerceIn(1, 240))
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            if (high) setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
            // keep the colours exactly as the source tags them
            for (k in listOf(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.KEY_COLOR_RANGE, MediaFormat.KEY_COLOR_TRANSFER)) {
                if (vFormat.containsKey(k)) runCatching { setInteger(k, vFormat.getInteger(k)) }
            }
        }

        var e = MediaCodec.createEncoderByType(AVC)
        try {
            e.configure(format(true), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (_: Exception) {
            runCatching { e.release() }
            e = MediaCodec.createEncoderByType(AVC)
            e.configure(format(false), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        e.start()
        encoder = e

        val m = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        m.setOrientationHint(rotation)
        muxer = m
    }

    private fun probeBitrate(): Int {
        val r = MediaMetadataRetriever()
        return try {
            if (uri.scheme == "file" && uri.path != null) r.setDataSource(uri.path) else r.setDataSource(context, uri)
            val total = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            if (total > 192_000) total - 128_000 else total
        } catch (_: Throwable) {
            0
        } finally {
            runCatching { r.release() }
        }
    }

    private fun queueFrame(frame: ByteArray, ptsUs: Long) {
        if (encoder == null) startEncoder()
        val enc = encoder!!
        val data = if (scaledBuf.isNotEmpty()) { scaleI420(frame, scaledBuf); scaledBuf } else frame
        while (true) {
            alive()
            val i = enc.dequeueInputBuffer(TIMEOUT_US)
            if (i >= 0) {
                fillEncoderInput(enc, i, data)
                enc.queueInputBuffer(i, 0, encBytes, ptsUs, 0)
                break
            }
            drain(false)
        }
        drain(false)
    }

    private fun fillEncoderInput(enc: MediaCodec, idx: Int, src: ByteArray) {
        val img = enc.getInputImage(idx)
        if (img != null) {
            val planes = img.planes
            var off = 0
            for (p in 0 until 3) {
                val pl = planes[p]
                val buf = pl.buffer
                val rs = pl.rowStride
                val ps = pl.pixelStride
                val pw = if (p == 0) encW else encW / 2
                val ph = if (p == 0) encH else encH / 2
                for (row in 0 until ph) {
                    val base = row * rs
                    if (ps == 1) {
                        buf.position(base)
                        buf.put(src, off, pw)
                        off += pw
                    } else {
                        for (col in 0 until pw) buf.put(base + col * ps, src[off++])
                    }
                }
            }
            return
        }
        // Encoders that only expose raw buffers.
        val ib = enc.getInputBuffer(idx)!!
        ib.clear()
        val semi = runCatching {
            enc.inputFormat.getInteger(MediaFormat.KEY_COLOR_FORMAT) == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
        }.getOrDefault(false)
        val ySize = encW * encH
        if (!semi) {
            ib.put(src, 0, encBytes)
        } else {
            ib.put(src, 0, ySize)
            val q = ySize / 4
            val uv = ByteArray(q * 2)
            for (k in 0 until q) {
                uv[k * 2] = src[ySize + k]
                uv[k * 2 + 1] = src[ySize + q + k]
            }
            ib.put(uv)
        }
    }

    private fun startMuxer(fmt: MediaFormat) {
        val m = muxer ?: return
        if (muxerStarted) return
        vIdx = m.addTrack(fmt)
        audioOut?.let { aIdx = m.addTrack(it.format) }
        m.start()
        muxerStarted = true
    }

    private fun drain(untilEos: Boolean) {
        val enc = encoder ?: return
        val info = MediaCodec.BufferInfo()
        var idle = 0
        while (true) {
            alive()
            val o = enc.dequeueOutputBuffer(info, if (untilEos) TIMEOUT_US else 0L)
            if (o == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!untilEos) return
                if (++idle > 1500) throw IllegalStateException("video encoder stalled")
                continue
            }
            idle = 0
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                startMuxer(enc.outputFormat)
                continue
            }
            if (o < 0) continue
            val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
            val ob = enc.getOutputBuffer(o)
            if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0
            if (info.size > 0 && ob != null && muxerStarted) {
                ob.position(info.offset)
                ob.limit(info.offset + info.size)
                info.flags = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                muxer!!.writeSampleData(vIdx, ob, info)
                framesWritten++
            }
            enc.releaseOutputBuffer(o, false)
            if (eos) return
        }
    }

    private fun finishEncoder() {
        val enc = encoder ?: throw IllegalStateException("nothing was encoded")
        while (true) {
            alive()
            val i = enc.dequeueInputBuffer(TIMEOUT_US)
            if (i >= 0) {
                enc.queueInputBuffer(i, 0, 0, lastOutPts + 1L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                break
            }
            drain(false)
        }
        drain(true)
        check(muxerStarted && framesWritten > 0) { "encoder produced no frames" }

        // The reversed sound goes in the same file; it starts at 0 exactly like the picture.
        val a = audioOut
        if (a != null && aIdx >= 0) {
            val bi = MediaCodec.BufferInfo()
            var last = -1L
            for (s in a.samples) {
                val t = max(s.ptsUs, last + 1L)
                last = t
                bi.set(0, s.data.size, t, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                muxer!!.writeSampleData(aIdx, ByteBuffer.wrap(s.data), bi)
            }
        }
    }
}
