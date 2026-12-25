package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.GrayFrame
import com.example.model.MediaClip
import com.example.model.TemplateMatcher
import com.example.model.TextLayer
import com.example.model.TextTrackPoint
import com.example.model.TrackTemplate
import com.example.model.clipRectInCanvas
import com.example.model.grayOf
import com.example.model.mainClipStartMs
import com.example.model.resolvedTransform
import com.example.model.smoothTrackPoints
import kotlin.math.roundToInt

/**
 * Motion tracking for a text layer: the text starts over the object to follow; this
 * reads the main-track video under the text, template-matches that patch of picture
 * every 100 ms, and returns where the text centre must sit at each moment so it moves
 * with the object. The points are stored on the layer (TextLayer.trackPoints), so the
 * preview and the export follow them through the same resolvedTransform.
 */
object TextTracker {

    private const val SAMPLE_MS = 100L
    private const val FRAME_SIDE = 320
    private const val MAX_SAMPLES = 900 // 90 seconds of text

    /**
     * Track points for [layer] in [project], or null when there is no video under the
     * text to track in. Runs on the caller's (background) thread; [onProgress] 0..1.
     */
    fun track(
        context: Context,
        project: EditorProject,
        layer: TextLayer,
        onProgress: (Float) -> Unit
    ): List<TextTrackPoint>? {
        val startMs = layer.startTimeMs
        val endMs = layer.endTimeMs
        if (endMs <= startMs) return null
        // Where the text centre is when it starts: that spot of the picture is the object.
        val startTransform = layer.resolvedTransform(0L)
        var canvasX = 0.5f + startTransform.offsetX
        var canvasY = 0.5f + startTransform.offsetY

        val sampleCount = ((endMs - startMs) / SAMPLE_MS + 1)
            .coerceAtMost(MAX_SAMPLES.toLong()).toInt()
        val points = ArrayList<TextTrackPoint>(sampleCount)
        var sawVideo = false

        // Main clips overlapping the text, in timeline order.
        val clips = project.clips.map { clip ->
            val clipStart = project.mainClipStartMs(clip.id)
            clip to clipStart
        }.filter { (clip, clipStart) ->
            clipStart < endMs && clipStart + clip.timelineDurationMs > startMs
        }

        for ((clip, clipStart) in clips) {
            val segStart = maxOf(startMs, clipStart)
            val segEnd = minOf(endMs, clipStart + clip.timelineDurationMs)
            if (segEnd <= segStart) continue
            val isVideo = clip.type == ClipMediaType.VIDEO && !clip.isFreezeFrame
            if (!isVideo) {
                // A still picture: the object does not move.
                points += TextTrackPoint(segStart - startMs, canvasX - 0.5f, canvasY - 0.5f)
                points += TextTrackPoint(segEnd - startMs, canvasX - 0.5f, canvasY - 0.5f)
                continue
            }
            sawVideo = true
            val rect = clipRectInCanvas(
                canvasRatio = project.canvasRatio,
                clipRatio = croppedRatio(clip),
                fill = project.fitModeFill,
                scale = clip.scale,
                offsetX = clip.offsetX,
                offsetY = clip.offsetY
            )
            val reader = runCatching {
                SequentialFrameReader(
                    context, Uri.parse(clip.playbackUri), rotationOf(context, clip), FRAME_SIDE
                )
            }.getOrNull() ?: continue
            try {
                var template: TrackTemplate? = null
                var px = 0
                var py = 0
                var lost = 0
                var t = segStart
                while (t < segEnd) {
                    val sourceMs = sourceMsAt(clip, t - clipStart)
                    val bitmap = runCatching { reader.frameAt(sourceMs * 1000L) }.getOrNull()
                    if (bitmap != null && !bitmap.isRecycled) {
                        val frame = grayFrame(bitmap)
                        if (template == null) {
                            // First frame of this clip: the object is where the text is now.
                            val (u, v) = rect.fromCanvas(canvasX, canvasY)
                            val fullU = clip.cropRect.left + u.coerceIn(0f, 1f) * clip.cropRect.width
                            val fullV = clip.cropRect.top + v.coerceIn(0f, 1f) * clip.cropRect.height
                            px = (fullU * frame.width).roundToInt().coerceIn(0, frame.width - 1)
                            py = (fullV * frame.height).roundToInt().coerceIn(0, frame.height - 1)
                            val size = (frame.width * 0.16f).roundToInt().coerceIn(21, 81) or 1
                            template = TrackTemplate.from(frame, px, py, size)
                        } else {
                            val radiusX = (frame.width * if (lost > 0) 0.30f else 0.14f)
                                .roundToInt().coerceAtLeast(8)
                            val radiusY = (frame.height * if (lost > 0) 0.30f else 0.14f)
                                .roundToInt().coerceAtLeast(8)
                            val match = TemplateMatcher.find(
                                frame, template, px, py, radiusX, radiusY
                            )
                            if (match.score < 42f) {
                                px = match.x
                                py = match.y
                                lost = 0
                                // Slowly adapt the template to the object's new look.
                                if (points.size % 5 == 0) {
                                    template = TrackTemplate.from(frame, px, py, template.width)
                                }
                            } else {
                                lost++
                            }
                        }
                        val fullU = px.toFloat() / frame.width
                        val fullV = py.toFloat() / frame.height
                        val u = (fullU - clip.cropRect.left) / clip.cropRect.width
                        val v = (fullV - clip.cropRect.top) / clip.cropRect.height
                        val (cx, cy) = rect.toCanvas(u, v)
                        canvasX = cx
                        canvasY = cy
                    }
                    points += TextTrackPoint(t - startMs, canvasX - 0.5f, canvasY - 0.5f)
                    onProgress(((t - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f))
                    t += SAMPLE_MS
                }
                points += TextTrackPoint(segEnd - startMs, canvasX - 0.5f, canvasY - 0.5f)
            } finally {
                reader.close()
            }
        }
        if (!sawVideo || points.size < 2) return null
        val deduped = points.sortedBy { it.timeMs }
            .fold(mutableListOf<TextTrackPoint>()) { acc, p ->
                if (acc.lastOrNull()?.timeMs == p.timeMs) acc[acc.lastIndex] = p else acc += p
                acc
            }
        onProgress(1f)
        return smoothTrackPoints(deduped)
    }

    /** Width/height of the cropped part of the clip's picture. */
    private fun croppedRatio(clip: MediaClip): Float {
        val source = clip.sourceRatio.takeIf { it > 0f } ?: (16f / 9f)
        return source * clip.cropRect.width / clip.cropRect.height
    }

    /** Source time for a moment [localMs] into the clip on the timeline. */
    private fun sourceMsAt(clip: MediaClip, localMs: Long): Long {
        val timeline = clip.timelineDurationMs.coerceAtLeast(1L)
        val fraction = (localMs.toFloat() / timeline).coerceIn(0f, 1f)
        return clip.trimStartMs + (fraction * clip.rawSpanMs).toLong()
    }

    private fun rotationOf(context: Context, clip: MediaClip): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            val uri = Uri.parse(clip.playbackUri)
            if (uri.scheme == "file" && uri.path != null) retriever.setDataSource(uri.path)
            else retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun grayFrame(bitmap: Bitmap): GrayFrame {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return GrayFrame(bitmap.width, bitmap.height, grayOf(pixels))
    }
}
