package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaCodec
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
import com.example.model.baseTransform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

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

    /** Header-only facts about a picked sound: enough to put it on the timeline at once. */
    data class AudioProbe(val title: String, val durationMs: Long, val hasAudio: Boolean)

    /**
     * Fast header probe for adding audio: display name, whether an audio track exists and
     * its duration, read from the container headers only - no file copy, no decode, no
     * waveform. This is the ONLY work awaited before a picked sound / extracted track
     * lands on the timeline; everything heavy (waveform peaks) runs afterwards in the
     * background. A video uri probes its audio track, so extracted audio can reference
     * the source video directly instead of copying the track out first.
     */
    suspend fun probeAudio(context: Context, uri: Uri): AudioProbe = withContext(Dispatchers.IO) {
        MediaAccess.persist(context, uri)
        val title = queryDisplayName(context, uri) ?: "Audio Track"
        val extractor = MediaExtractor()
        var hasAudio = false
        var durationMs = 0L
        try {
            if (uri.scheme == "file" && uri.path != null) extractor.setDataSource(uri.path!!)
            else extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    hasAudio = true
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                    break
                }
            }
        } catch (_: Throwable) {
            hasAudio = false
        } finally {
            runCatching { extractor.release() }
        }
        if (hasAudio && durationMs <= 0L) {
            // Some containers carry no track duration in the header; the retriever reads
            // the same headers (still no decode) and usually knows it.
            val retriever = MediaMetadataRetriever()
            try {
                setDataSourceCompat(context, retriever, uri)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
            } catch (_: Throwable) {
                durationMs = 0L
            } finally {
                runCatching { retriever.release() }
            }
        }
        AudioProbe(title, durationMs, hasAudio)
    }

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
            } catch (_: Throwable) {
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
            val span = (endMs - startMs).coerceAtLeast(1L)
            for (i in 0 until count) {
                val tUs = ((startMs + (span * i / count.coerceAtLeast(1))) * 1000L)
                // Decode a SMALL frame straight away (a full 4K frame is ~33 MB: many clips at once ran out of memory).
                val frame = try {
                    // Exact frame at the requested time first (OPTION_CLOSEST); the nearest
                    // keyframe (OPTION_CLOSEST_SYNC) can be seconds away and repeat pictures.
                    if (android.os.Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST, 512, 288)
                            ?: retriever.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 512, 288)
                            ?: retriever.getFrameAtTime(-1L)
                    } else {
                        retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST)
                            ?: retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: retriever.getFrameAtTime(-1L)
                    }
                } catch (e: Throwable) { null }   // one bad / too big frame must never take the app down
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
        } catch (_: Throwable) {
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

    /** A photo decoded raw is stored unrotated; turn it the way its EXIF orientation says. */
    internal fun applyExifOrientation(context: Context, uri: Uri, bmp: Bitmap): Bitmap {
        val orientation = runCatching {
            openStreamCompat(context, uri)?.use {
                android.media.ExifInterface(it).getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: return bmp
        val m = Matrix()
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            android.media.ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f); m.postScale(-1f, 1f)
            }
            android.media.ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f); m.postScale(-1f, 1f)
            }
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            .also { if (it !== bmp) bmp.recycle() }
    }

    /**
     * Captures the exact frame at [clipOffsetMs] with active filter, enhance, crop, rotation & flip,
     * saves a crisp PNG for Freeze / Capture / Cover, and optionally adds it to MediaStore.
     */
    suspend fun captureClipFrame(
        context: Context,
        clip: MediaClip,
        clipOffsetMs: Long,
        saveToGallery: Boolean = false,
        bakeTransforms: Boolean = true
    ): Uri? = withContext(Dispatchers.IO) {
        // The frame exactly as the preview shows it at this offset: keyframed / curve speed
        // decides which source frame is under the playhead, not the plain speed alone.
        val mediaOffsetMs = com.example.model.KeyframeEngine.mediaOffsetMs(
            clip.baseTransform(), clip.keyframes, clipOffsetMs
        )
        val rawBitmap = if (clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame) {
            decodeScaledBitmap(context, Uri.parse(clip.activeUri), 1440, 1440)
                ?.let { applyExifOrientation(context, Uri.parse(clip.activeUri), it) }
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                setDataSourceCompat(context, retriever, Uri.parse(clip.activeUri))
                val targetMs = (clip.trimStartMs + mediaOffsetMs)
                    .coerceIn(clip.trimStartMs, maxOf(clip.trimStartMs, clip.trimEndMs - 1L))
                val frame = retriever.getFrameAtTime(
                    targetMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST
                )
                // Some devices return the coded (unrotated) frame: a portrait video then
                // comes out sideways / upside down. Rotate only when the bitmap still has
                // the coded dimensions, so an already-rotated frame is never turned twice.
                if (frame == null) null else {
                    val rot = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
                    )?.toIntOrNull() ?: 0
                    val codedW = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
                    )?.toIntOrNull() ?: 0
                    val codedH = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
                    )?.toIntOrNull() ?: 0
                    // 90 / 270 only: there the coded dimensions prove the frame was not
                    // rotated yet (a rotated frame would have swapped width / height).
                    val stillCoded = (rot == 90 || rot == 270) && codedW > 0 && codedH > 0 &&
                        codedW != codedH && frame.width == codedW && frame.height == codedH
                    if (stillCoded) {
                        val m = Matrix().apply { postRotate(rot.toFloat()) }
                        Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, m, true)
                            .also { if (it !== frame) frame.recycle() }
                    } else frame
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        } ?: return@withContext null

        // Freeze passes bakeTransforms = false: the still clip copies the source clip's
        // crop / rotation / flip / filter / scale itself, so baking them into the PNG as
        // well would apply them twice (the freeze frame came out flipped / turned).
        val transformed = if (bakeTransforms) applyClipVisualTransforms(rawBitmap, clip)
        else rawBitmap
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

    /**
     * First ([atEnd] = false) or last ([atEnd] = true) picture of [clip], with its crop, turn, flip, filter and Adjust,
     * at most [MAX_BOUNDARY_SIDE] px on the long side. The Mix transition lays this over the neighbouring clip.
     * Blocking: call it off the main thread.
     */
    fun boundaryFrame(context: Context, clip: MediaClip, atEnd: Boolean): Bitmap? {
        val raw: Bitmap = (if (clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame) {
            decodeScaledBitmap(context, Uri.parse(clip.activeUri), MAX_BOUNDARY_SIDE, MAX_BOUNDARY_SIDE)
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                setDataSourceCompat(context, retriever, Uri.parse(clip.activeUri))
                val ms = (if (atEnd) clip.trimEndMs - 80L else clip.trimStartMs)
                    .coerceIn(clip.trimStartMs, maxOf(clip.trimStartMs, clip.trimEndMs))
                retriever.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }) ?: return null
        val k = MAX_BOUNDARY_SIDE.toFloat() / maxOf(raw.width, raw.height)
        val small = if (k < 1f) {
            Bitmap.createScaledBitmap(raw, (raw.width * k).toInt().coerceAtLeast(1), (raw.height * k).toInt().coerceAtLeast(1), true)
                .also { if (it !== raw) raw.recycle() }
        } else raw
        val out = applyClipVisualTransforms(small, clip)
        if (out !== small) small.recycle()
        return out
    }

    private const val MAX_BOUNDARY_SIDE = 1280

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
            clip.filterIntensity
        )
        val out = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(android.graphics.ColorMatrix(cm.values))
            alpha = (clip.opacity.coerceIn(0f, 1f) * 255).toInt()
        }
        canvas.drawBitmap(rotated, 0f, 0f, paint)
        rotated.recycle()
        // Adjust: the same shader as preview / video export, run offscreen on this picture.
        if (!clip.adjust.isNeutral) {
            val renderer = LookBitmapRenderer()
            try {
                val adjusted = renderer.renderAdjust(out, clip.adjust)
                if (adjusted != null) {
                    // renderAdjust returns the bottom row first: turn it upright.
                    val upright = Bitmap.createBitmap(
                        adjusted, 0, 0, adjusted.width, adjusted.height,
                        Matrix().apply { preScale(1f, -1f) }, false
                    )
                    if (upright !== adjusted) adjusted.recycle()
                    out.recycle()
                    return upright
                }
            } finally { renderer.release() }
        }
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

    /**
     * Starts decoding [uri] into the waveform cache the timeline draws from, in the
     * background, and returns immediately. Adding audio must never wait for this: the
     * clip is already on the timeline and its waveform fills in progressively.
     */
    fun warmWaveformInBackground(context: Context, uri: Uri) {
        WaveformEngine.ensureBackground(context, uri.toString())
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
