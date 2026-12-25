package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlin.math.max
import kotlin.math.min

/**
 * Overlay-video frames for export. The decoder runs forward once through the file instead of seeking to the previous
 * key frame and decoding again for every exported frame (what MediaMetadataRetriever.OPTION_CLOSEST does).
 * Any failure throws; the caller then falls back to the retriever. Used by one thread at a time.
 */
class SequentialFrameReader(
    context: Context,
    uri: Uri,
    private val rotation: Int,
    private val maxSide: Int
) {
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private var inputDone = false
    private var outputDone = false
    private var decodedUs = -1L
    private var shownUs = -1L
    private var shown: Bitmap? = null
    private var standard = 0
    private var fullRange = false

    private var yData = ByteArray(0)
    private var uData = ByteArray(0)
    private var vData = ByteArray(0)
    private var pixels = IntArray(0)

    init {
        var created: MediaCodec? = null
        try {
            if (uri.scheme == "file" && uri.path != null) extractor.setDataSource(uri.path!!)
            else extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            created = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            created.configure(format, null, null, 0)
            created.start()
            codec = created
        } catch (e: Throwable) {
            runCatching { created?.release() }
            extractor.release()
            throw e
        }
    }

    /** Video time of the frame [frameAt] last returned. */
    val frameTimeUs: Long get() = shownUs

    /** The first frame at or after [timeUs] (the last one decoded when the file has ended). */
    fun frameAt(timeUs: Long): Bitmap? {
        val cached = shown?.takeIf { !it.isRecycled }
        // The source is slower than the export: the frame already shown still covers this time.
        if (cached != null && shownUs >= timeUs - TOLERANCE_US && shownUs - timeUs < 100_000L) return cached
        // Jump only when going back (looped overlay) or far ahead; otherwise just keep decoding.
        if (timeUs < decodedUs - 100_000L || timeUs > max(decodedUs, 0L) + 3_000_000L) seek(timeUs)

        var deadline = System.nanoTime() + STALL_NS
        while (!outputDone) {
            if (!inputDone) feed()
            val index = codec.dequeueOutputBuffer(info, 5_000)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val f = codec.outputFormat
                if (f.containsKey(MediaFormat.KEY_COLOR_STANDARD)) standard = f.getInteger(MediaFormat.KEY_COLOR_STANDARD)
                if (f.containsKey(MediaFormat.KEY_COLOR_RANGE)) {
                    fullRange = f.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
                }
            } else if (index >= 0) {
                deadline = System.nanoTime() + STALL_NS
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                var result: Bitmap? = null
                if (info.size > 0) {
                    decodedUs = info.presentationTimeUs
                    if (decodedUs >= timeUs - TOLERANCE_US) {
                        val image = checkNotNull(codec.getOutputImage(index)) { "no decoder image" }
                        result = image.use { toBitmap(it) }
                        shownUs = decodedUs
                        shown = result
                    }
                }
                codec.releaseOutputBuffer(index, false)
                if (result != null) return result
            }
            check(System.nanoTime() < deadline) { "video decoder stalled" }
        }
        return shown?.takeIf { !it.isRecycled }
    }

    private fun feed() {
        val index = codec.dequeueInputBuffer(0)
        if (index < 0) return
        val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
        if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
        } else {
            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
            extractor.advance()
        }
    }

    private fun seek(timeUs: Long) {
        codec.flush()
        extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        inputDone = false
        outputDone = false
        decodedUs = max(extractor.sampleTime, 0L)
        shownUs = -1L
        shown = null
    }

    private fun toBitmap(image: Image): Bitmap {
        check(image.format == android.graphics.ImageFormat.YUV_420_888) { "unsupported decoder format ${image.format}" }
        val crop = image.cropRect
        val cw = crop.width()
        val ch = crop.height()
        val k = min(1f, maxSide.toFloat() / max(cw, ch))
        val sw = max(2, (cw * k).toInt())
        val sh = max(2, (ch * k).toInt())
        val turned = rotation == 90 || rotation == 270
        val outW = if (turned) sh else sw
        val outH = if (turned) sw else sh
        if (pixels.size != outW * outH) pixels = IntArray(outW * outH)

        fun read(i: Int, old: ByteArray): ByteArray {
            val buffer = image.planes[i].buffer
            val data = if (old.size >= buffer.remaining()) old else ByteArray(buffer.remaining())
            buffer.get(data, 0, buffer.remaining())
            return data
        }
        yData = read(0, yData)
        uData = read(1, uData)
        vData = read(2, vData)
        val yRow = image.planes[0].rowStride
        val yStep = image.planes[0].pixelStride
        val uRow = image.planes[1].rowStride
        val uStep = image.planes[1].pixelStride
        val vRow = image.planes[2].rowStride
        val vStep = image.planes[2].pixelStride

        // Fixed point (x1024) YUV -> RGB; BT.709 for HD, BT.601 otherwise, unless the stream says.
        val bt709 = if (standard != 0) standard == MediaFormat.COLOR_STANDARD_BT709 else ch >= 720
        val yMul = if (fullRange) 1024 else 1192
        val yOff = if (fullRange) 0 else 16
        val rv = if (bt709) (if (fullRange) 1613 else 1836) else (if (fullRange) 1436 else 1634)
        val gu = if (bt709) (if (fullRange) 192 else 218) else (if (fullRange) 352 else 401)
        val gv = if (bt709) (if (fullRange) 479 else 546) else (if (fullRange) 731 else 832)
        val bu = if (bt709) (if (fullRange) 1900 else 2163) else (if (fullRange) 1815 else 2066)

        val xs = IntArray(sw) { crop.left + (it.toLong() * cw / sw).toInt() }
        for (j in 0 until sh) {
            val srcY = crop.top + (j.toLong() * ch / sh).toInt()
            val yBase = srcY * yRow
            val uBase = (srcY / 2) * uRow
            val vBase = (srcY / 2) * vRow
            for (i in 0 until sw) {
                val srcX = xs[i]
                val y = ((yData[yBase + srcX * yStep].toInt() and 255) - yOff) * yMul
                val u = (uData[uBase + (srcX / 2) * uStep].toInt() and 255) - 128
                val v = (vData[vBase + (srcX / 2) * vStep].toInt() and 255) - 128
                val r = ((y + rv * v) shr 10).coerceIn(0, 255)
                val g = ((y - gu * u - gv * v) shr 10).coerceIn(0, 255)
                val b = ((y + bu * u) shr 10).coerceIn(0, 255)
                val at = when (rotation) {
                    90 -> i * outW + (outW - 1 - j)
                    180 -> (outH - 1 - j) * outW + (outW - 1 - i)
                    270 -> (outH - 1 - i) * outW + j
                    else -> j * outW + i
                }
                pixels[at] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        extractor.release()
    }

    private companion object {
        const val TOLERANCE_US = 5_000L
        const val STALL_NS = 3_000_000_000L
    }
}
