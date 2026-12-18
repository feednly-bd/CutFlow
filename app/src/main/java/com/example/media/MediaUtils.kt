package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.PresetCatalog
import com.example.model.ClipMediaType
import com.example.model.MediaClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class InspectedMedia(
    val title: String,
    val durationMs: Long,
    /** Display width in px (rotation applied). 0 = could not be read; never replaced by a made-up size. */
    val width: Int,
    /** Display height in px (rotation applied). 0 = could not be read. */
    val height: Int,
    /** Video frame rate (0 = unknown), average bitrate in bits/s (0 = unknown) and container/codec mime. */
    val frameRate: Float = 0f,
    val bitrate: Int = 0,
    val mimeType: String? = null
) {
    val hasValidSize: Boolean get() = width > 0 && height > 0
}

object MediaUtils {

    suspend fun inspectMedia(context: Context, uri: Uri, isVideo: Boolean): InspectedMedia =
        withContext(Dispatchers.IO) {
            MediaAccess.persist(context, uri)
            val title = queryDisplayName(context, uri) ?: if (isVideo) "Video Clip" else "Photo"
            if (!isVideo) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                runCatching {
                    openStreamCompat(context, uri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                }
                var w = opts.outWidth
                var h = opts.outHeight
                // EXIF rotation: a portrait photo is stored landscape + "rotate 90".
                val orientation = runCatching {
                    openStreamCompat(context, uri)?.use {
                        android.media.ExifInterface(it).getAttributeInt(
                            android.media.ExifInterface.TAG_ORIENTATION,
                            android.media.ExifInterface.ORIENTATION_NORMAL
                        )
                    }
                }.getOrNull()
                if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_90 ||
                    orientation == android.media.ExifInterface.ORIENTATION_ROTATE_270 ||
                    orientation == android.media.ExifInterface.ORIENTATION_TRANSPOSE ||
                    orientation == android.media.ExifInterface.ORIENTATION_TRANSVERSE
                ) { val t = w; w = h; h = t }
                if (w <= 0 || h <= 0) { w = 0; h = 0 }
                return@withContext InspectedMedia(title = title, durationMs = 4000L, width = w, height = h)
            }

            val retriever = MediaMetadataRetriever()
            try {
                setDataSourceCompat(context, retriever, uri)
                val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.coerceAtLeast(500L) ?: 5000L
                var w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull()?.takeIf { it > 0 } ?: 0
                var h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull()?.takeIf { it > 0 } ?: 0
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
                if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
                val fps = readVideoFrameRate(context, uri)
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
                    ?: 0f
                val br = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toIntOrNull() ?: 0
                val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                InspectedMedia(title, dur, w, h, fps, br, mime)
            } catch (_: Exception) {
                InspectedMedia(title, 5000L, 0, 0)
            } finally {
                runCatching { retriever.release() }
            }
        }

    /** Real video frame rate from the container's track format (null when it is not reported). */
    private fun readVideoFrameRate(context: Context, uri: Uri): Float? {
        val extractor = android.media.MediaExtractor()
        return try {
            if (uri.scheme == "file" && uri.path != null) extractor.setDataSource(uri.path!!)
            else extractor.setDataSource(context, uri, null)
            var result: Float? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true &&
                    f.containsKey(android.media.MediaFormat.KEY_FRAME_RATE)
                ) {
                    result = runCatching { f.getInteger(android.media.MediaFormat.KEY_FRAME_RATE).toFloat() }
                        .getOrElse { runCatching { f.getFloat(android.media.MediaFormat.KEY_FRAME_RATE) }.getOrNull() }
                    break
                }
            }
            result?.takeIf { it in 1f..480f }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun setDataSourceCompat(context: Context, retriever: MediaMetadataRetriever, uri: Uri) {
        if (uri.scheme == "file" && uri.path != null) {
            retriever.setDataSource(uri.path)
        } else {
            retriever.setDataSource(context, uri)
        }
    }

    suspend fun extractFilmstripThumbnails(
        context: Context,
        clipId: String,
        uriString: String,
        isVideo: Boolean,
        startMs: Long,
        endMs: Long,
        count: Int = 6
    ): List<String> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "thumbs/$clipId").apply { mkdirs() }
        val uri = Uri.parse(uriString)
        val paths = mutableListOf<String>()

        if (!isVideo) {
            val bmp = decodeScaledBitmap(context, uri, 160, 160)
            if (bmp != null) {
                val outFile = File(dir, "thumb_0.jpg")
                FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 78, it) }
                bmp.recycle()
                val p = Uri.fromFile(outFile).toString()
                repeat(count) { paths.add(p) }
            }
            return@withContext paths
        }

        val retriever = MediaMetadataRetriever()
        try {
            setDataSourceCompat(context, retriever, uri)
            val span = (endMs - startMs).coerceAtLeast(200L)
            for (i in 0 until count) {
                val tUs = ((startMs + (span * i / count.coerceAtLeast(1))) * 1000L)
                val frame = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(-1L)
                if (frame != null) {
                    // Keep the real aspect ratio (a 144x144 squash distorted the filmstrip); height 144.
                    val sw = (frame.width * 144f / frame.height.coerceAtLeast(1)).toInt().coerceIn(48, 512)
                    val scaled = Bitmap.createScaledBitmap(frame, sw, 144, true)
                    if (scaled !== frame) frame.recycle()
                    val outFile = File(dir, "thumb_$i.jpg")
                    FileOutputStream(outFile).use { scaled.compress(Bitmap.CompressFormat.JPEG, 75, it) }
                    scaled.recycle()
                    paths.add(Uri.fromFile(outFile).toString())
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }
        paths
    }

    fun decodeScaledBitmap(context: Context, uri: Uri, maxW: Int, maxH: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStreamCompat(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > maxW * 2 || bounds.outHeight / sample > maxH * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            openStreamCompat(context, uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
    }

    private fun openStreamCompat(context: Context, uri: Uri) =
        if (uri.scheme == "file" && uri.path != null) {
            File(uri.path!!).inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
        }

    /**
     * Captures the exact frame at [clipOffsetMs] with active filter, enhance, crop, rotation & flip,
     * saves a crisp PNG for Freeze / Capture / Cover, and optionally adds it to MediaStore.
     */
    suspend fun captureClipFrame(
        context: Context,
        clip: MediaClip,
        clipOffsetMs: Long,
        saveToGallery: Boolean = false
    ): Uri? = withContext(Dispatchers.IO) {
        val rawBitmap = if (clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame) {
            decodeScaledBitmap(context, Uri.parse(clip.activeUri), 1440, 1440)
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                setDataSourceCompat(context, retriever, Uri.parse(clip.activeUri))
                val targetMs = (clip.trimStartMs + (clipOffsetMs * clip.speed).toLong())
                    .coerceIn(clip.trimStartMs, clip.trimEndMs)
                retriever.getFrameAtTime(targetMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        } ?: return@withContext null

        val transformed = applyClipVisualTransforms(rawBitmap, clip)
        if (transformed !== rawBitmap) rawBitmap.recycle()

        val captureDir = File(context.filesDir, "captures").apply { mkdirs() }
        val file = File(captureDir, "capture_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { transformed.compress(Bitmap.CompressFormat.PNG, 95, it) }

        if (saveToGallery) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "CutFlow_${System.currentTimeMillis()}.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CutFlow")
                    }
                }
                val itemUri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (itemUri != null) {
                    context.contentResolver.openOutputStream(itemUri)?.use { out ->
                        transformed.compress(Bitmap.CompressFormat.PNG, 95, out)
                    }
                }
            }
        }
        transformed.recycle()
        Uri.fromFile(file)
    }

    private fun applyClipVisualTransforms(src: Bitmap, clip: MediaClip): Bitmap {
        val crop = clip.cropRect
        val cx = (crop.left * src.width).toInt().coerceIn(0, src.width - 1)
        val cy = (crop.top * src.height).toInt().coerceIn(0, src.height - 1)
        val cw = (crop.width * src.width).toInt().coerceIn(1, src.width - cx)
        val ch = (crop.height * src.height).toInt().coerceIn(1, src.height - cy)
        val cropped = Bitmap.createBitmap(src, cx, cy, cw, ch)

        val matrix = Matrix().apply {
            if (clip.flipH || clip.flipV) {
                postScale(if (clip.flipH) -1f else 1f, if (clip.flipV) -1f else 1f)
            }
            if (clip.rotationDegrees != 0f) {
                postRotate(clip.rotationDegrees)
            }
        }
        val rotated = Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true)
        if (rotated !== cropped) cropped.recycle()

        val cm = PresetCatalog.buildComposeColorMatrix(
            clip.filter,
            clip.filterIntensity,
            clip.enhance
        )
        val out = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(android.graphics.ColorMatrix(cm.values))
            alpha = (clip.opacity.coerceIn(0f, 1f) * 255).toInt()
        }
        canvas.drawBitmap(rotated, 0f, 0f, paint)
        rotated.recycle()
        return out
    }

    /**
     * True Reverse: the whole span [startMs, endMs] of the video plays backwards, picture AND sound, at the source's
     * own resolution / frame rate / quality. See [VideoReverser]. Returns null when the file cannot be reversed.
     */
    suspend fun createReversedVideoClip(
        context: Context,
        sourceUri: String,
        startMs: Long,
        endMs: Long,
        onProgress: (Float) -> Unit = {}
    ): VideoReverser.Result? = VideoReverser.reverse(context, sourceUri, startMs, endMs, onProgress)

    private fun encodeFramesToMp4(
        outFile: File,
        width: Int,
        height: Int,
        fps: Int,
        totalFrames: Int,
        drawFrame: (Int, Canvas) -> Unit
    ): Boolean {
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        var samplesWritten = 0
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pixels = IntArray(width * height)

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, 1_500_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val frameDurationUs = 1_000_000L / fps.coerceAtLeast(1)
            var inputDone = false
            var outputDone = false
            var frameIndex = 0
            var eosWaitRetries = 0

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        if (frameIndex >= totalFrames) {
                            encoder.queueInputBuffer(
                                inIdx, 0, 0, frameIndex * frameDurationUs,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            drawFrame(frameIndex, canvas)
                            val image = encoder.getInputImage(inIdx)
                            val yuvByteSize = width * height * 3 / 2
                            if (image != null) {
                                writeBitmapToYuvImage(bitmap, pixels, image)
                                encoder.queueInputBuffer(inIdx, 0, yuvByteSize, frameIndex * frameDurationUs, 0)
                            } else {
                                val inBuf = encoder.getInputBuffer(inIdx)
                                if (inBuf != null) {
                                    writeBitmapToI420Buffer(bitmap, pixels, inBuf)
                                    encoder.queueInputBuffer(inIdx, 0, yuvByteSize, frameIndex * frameDurationUs, 0)
                                } else {
                                    encoder.queueInputBuffer(inIdx, 0, 0, frameIndex * frameDurationUs, 0)
                                }
                            }
                            frameIndex++
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone) {
                            eosWaitRetries++
                            if (eosWaitRetries > 120) outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                            trackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        eosWaitRetries = 0
                        val encodedData = encoder.getOutputBuffer(outIdx)
                        if (encodedData != null && bufferInfo.size > 0 &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                            muxerStarted && trackIndex >= 0
                        ) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            muxer?.writeSampleData(trackIndex, encodedData, bufferInfo)
                            samplesWritten++
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            return samplesWritten > 0
        } catch (_: Exception) {
            return false
        } finally {
            bitmap.recycle()
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) {
                if (samplesWritten > 0) {
                    runCatching { muxer?.stop() }
                }
                runCatching { muxer?.release() }
            }
            if (samplesWritten == 0 && outFile.exists()) {
                runCatching { outFile.delete() }
            }
        }
    }

    private fun writeBitmapToYuvImage(bitmap: Bitmap, pixels: IntArray, image: android.media.Image) {
        val width = bitmap.width
        val height = bitmap.height
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        for (j in 0 until height) {
            val rowOffset = j * width
            val yRowOffset = j * yRowStride
            val uvRowOffsetU = (j ushr 1) * uRowStride
            val uvRowOffsetV = (j ushr 1) * vRowStride
            val evenRow = (j and 1) == 0

            for (i in 0 until width) {
                val rgb = pixels[rowOffset + i]
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF

                val y = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                yBuf.put(yRowOffset + i * yPixelStride, y.toByte())

                if (evenRow && (i and 1) == 0) {
                    val u = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val v = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val uvCol = i ushr 1
                    uBuf.put(uvRowOffsetU + uvCol * uPixelStride, u.toByte())
                    vBuf.put(uvRowOffsetV + uvCol * vPixelStride, v.toByte())
                }
            }
        }
    }

    private fun writeBitmapToI420Buffer(bitmap: Bitmap, pixels: IntArray, buf: ByteBuffer) {
        val width = bitmap.width
        val height = bitmap.height
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        buf.clear()
        val frameSize = width * height
        var yIndex = 0
        var uIndex = frameSize
        var vIndex = frameSize + (frameSize ushr 2)

        for (j in 0 until height) {
            for (i in 0 until width) {
                val rgb = pixels[j * width + i]
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF

                val y = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                buf.put(yIndex++, y.toByte())
                if ((j and 1) == 0 && (i and 1) == 0) {
                    val u = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val v = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    buf.put(uIndex++, u.toByte())
                    buf.put(vIndex++, v.toByte())
                }
            }
        }
    }

    /**
     * Legacy 48-bar summary, now built from the REAL decoded audio (per-millisecond peaks) instead of raw
     * compressed bytes. Calling it also warms the waveform cache used by the timeline.
     */
    suspend fun extractAudioWaveform(
        context: Context,
        uri: Uri,
        barCount: Int = 48
    ): List<Float> {
        val peaks = WaveformEngine.load(context, uri.toString()) ?: return List(barCount) { 0f }
        return com.example.model.WaveformMath.summary(peaks, barCount)
    }

    /**
     * Copies the audio track of [uri] between [startMs] and [endMs] into an .m4a file (no re-encoding).
     * Returns false when the media has no audio track or the codec cannot be written to MP4.
     */
    suspend fun extractAudioTrackToFile(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        outFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var written = 0
        try {
            if (uri.scheme == "file" && uri.path != null) {
                extractor.setDataSource(uri.path!!)
            } else {
                extractor.setDataSource(context, uri, null)
            }
            var audioTrack = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) { audioTrack = i; break }
            }
            if (audioTrack < 0) return@withContext false
            extractor.selectTrack(audioTrack)
            val format = extractor.getTrackFormat(audioTrack)
            outFile.parentFile?.mkdirs()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(format)
            muxer.start()
            muxerStarted = true

            val startUs = startMs.coerceAtLeast(0L) * 1000L
            val endUs = endMs * 1000L
            if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val maxInput = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else 0
            val buf = ByteBuffer.allocate(maxOf(maxInput, 256 * 1024))
            val info = MediaCodec.BufferInfo()
            while (true) {
                buf.clear()
                val size = extractor.readSampleData(buf, 0)
                if (size < 0) break
                val t = extractor.sampleTime
                if (t > endUs) break
                if (t >= startUs) {
                    info.set(0, size, t - startUs, extractor.sampleFlags)
                    muxer.writeSampleData(outTrack, buf, info)
                    written++
                }
                extractor.advance()
            }
        } catch (_: Exception) {
            written = 0
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
        written > 0
    }
}
