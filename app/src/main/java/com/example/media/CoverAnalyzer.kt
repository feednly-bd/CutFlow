package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.KeyframeEngine
import com.example.model.MediaClip
import com.example.model.baseTransform
import com.example.model.coverCandidatesInRange
import com.example.model.coverFrameScore
import com.example.model.pickNextBestCover
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Long-press cover analysis on the Export page — the ONLY way analysis runs.
 * Nothing here is automatic: with no cover picked, the first clip's first frame
 * shows for display only. A long-press analyses the timeline, and the clearest,
 * most vivid frame found is stored as the permanent cover. Every further
 * long-press excludes the moments already chosen, so each one sets a NEW
 * best-quality cover (the cycle restarts when every candidate has been used).
 *
 * While analysing, every frame being analysed is reported through
 * [analyse]'s preview callback, so the Export page shows the frames changing
 * like a video — as fast as the analysis runs. The winning cover itself is
 * rendered through the full export composition (CoverFrameRenderer), so it
 * contains everything the preview shows at that moment: text, overlays,
 * effects, stickers — nothing is left out.
 */
object CoverAnalyzer {

    private const val SCORE_SIDE_PX = 192

    data class Result(val coverUri: Uri, val momentKey: String, val restartedCycle: Boolean)

    /**
     * Analyses [project] and stores the next best frame as its cover.
     * Null when no frame could be read (the current cover then stays).
     */
    suspend fun analyse(
        context: Context,
        project: EditorProject,
        /** The Precut-chosen part of the timeline to analyse (at most one minute). */
        rangeStartMs: Long = 0L,
        rangeEndMs: Long = Long.MAX_VALUE,
        /** Each frame as it is analysed (main picture + overlays/text/stickers). */
        onPreviewFrame: (Bitmap) -> Unit = {}
    ): Result? = runCatching {
        analyseInternal(context, project, rangeStartMs, rangeEndMs, onPreviewFrame)
    }.getOrNull()

    private suspend fun analyseInternal(
        context: Context,
        project: EditorProject,
        rangeStartMs: Long,
        rangeEndMs: Long,
        onPreviewFrame: (Bitmap) -> Unit
    ): Result? = withContext(Dispatchers.IO) {
            val clips = project.clips
            if (clips.isEmpty()) return@withContext null
            val clipStarts = clips.runningFold(0L) { acc, clip -> acc + clip.timelineDurationMs }
            val preview = AnalysisPreview(context, project)
            val candidates = coverCandidatesInRange(
                clips.map { it.timelineDurationMs }, rangeStartMs, rangeEndMs
            )
            val scored = mutableListOf<Triple<com.example.model.CoverCandidate, String, Double>>()
            try {
                candidates.groupBy { it.clipIndex }.forEach { (clipIndex, clipCandidates) ->
                    val clip = clips[clipIndex]
                    sampleFrames(context, clip, clipCandidates.map { it.offsetMs })
                        .forEach { (offsetMs, bitmap) ->
                            val score = scoreBitmap(bitmap)
                            // Show the frame being analysed, changing like a video.
                            preview.frame(bitmap, clipStarts[clipIndex] + offsetMs)
                                ?.let(onPreviewFrame)
                            bitmap.recycle()
                            scored += Triple(
                                com.example.model.CoverCandidate(clipIndex, offsetMs), clip.id, score
                            )
                        }
                }
            } finally {
                preview.release()
            }
            val excluded = project.coverMomentKeys.toSet()
            val winner = pickNextBestCover(scored, excluded) ?: return@withContext null
            val (candidate, clipId, _) = winner
            val restarted = candidate.key(clipId) in excluded ||
                scored.all { (c, id, _) ->
                    excluded.any { key ->
                        val sep = key.lastIndexOf(':')
                        sep > 0 && key.substring(0, sep) == id &&
                            kotlin.math.abs(
                                (key.substring(sep + 1).toLongOrNull() ?: Long.MAX_VALUE) - c.offsetMs
                            ) <= 750L
                    }
                }
            val clip = clips[candidate.clipIndex]
            val winnerMs = clipStarts[candidate.clipIndex] + candidate.offsetMs
            // The winning frame rendered with EVERYTHING the preview shows at
            // that moment (text, overlays, effects, stickers, background).
            val rendered = CoverFrameRenderer.renderAt(context, project, winnerMs)
            val stored = if (rendered != null) {
                CoverArt.storeBitmap(context, project.id, rendered).also { rendered.recycle() }
            } else {
                // Last resort only, if composition rendering failed on this device.
                val captured = MediaUtils.captureClipFrame(
                    context, clip, candidate.offsetMs, saveToGallery = false
                )
                captured?.let { CoverArt.store(context, project.id, it) }
            } ?: return@withContext null
            Result(stored, candidate.key(clipId), restarted)
        }

    /**
     * The analysis preview frame: the main picture fitted to the canvas with the
     * overlay/text/sticker frame of that moment drawn over it, so what is shown
     * changing is what is being analysed.
     */
    private class AnalysisPreview(context: Context, private val project: EditorProject) {
        private val size = project.canvasSpec.exportSize(360)
        private val renderer: OverlayFrameRenderer? =
            if (project.pipLayers.isEmpty() && project.textLayers.isEmpty() &&
                project.stickerLayers.isEmpty()
            ) null else runCatching {
                OverlayFrameRenderer(
                    context, project, size.width, size.height, PreviewStageInfo.DEFAULT, 30
                ).also { it.prepare() }
            }.getOrNull()

        fun frame(mainFrame: Bitmap, timelineMs: Long): Bitmap? = runCatching {
            val out = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)
            canvas.drawColor(android.graphics.Color.BLACK)
            val k = if (project.fitModeFill) {
                maxOf(size.width.toFloat() / mainFrame.width, size.height.toFloat() / mainFrame.height)
            } else {
                minOf(size.width.toFloat() / mainFrame.width, size.height.toFloat() / mainFrame.height)
            }
            val w = mainFrame.width * k
            val h = mainFrame.height * k
            canvas.drawBitmap(
                mainFrame, null,
                android.graphics.RectF(
                    (size.width - w) / 2f, (size.height - h) / 2f,
                    (size.width + w) / 2f, (size.height + h) / 2f
                ),
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            )
            renderer?.bitmapAt(timelineMs)?.let { overlay ->
                if (overlay.width > 2 && overlay.height > 2) {
                    canvas.drawBitmap(overlay, 0f, 0f, null)
                }
            }
            out
        }.getOrNull()

        fun release() {
            runCatching { renderer?.release() }
        }
    }

    private fun scoreBitmap(bitmap: Bitmap): Double {
        val scaled = scaleDown(bitmap, SCORE_SIDE_PX)
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        val score = coverFrameScore(pixels, scaled.width, scaled.height)
        if (scaled !== bitmap) scaled.recycle()
        return score
    }

    private fun scaleDown(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val k = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * k).toInt().coerceAtLeast(1),
            (bitmap.height * k).toInt().coerceAtLeast(1),
            true
        )
    }

    /** Small frames of [clip] at each timeline-local offset, for scoring. */
    private fun sampleFrames(
        context: Context,
        clip: MediaClip,
        offsetsMs: List<Long>
    ): List<Pair<Long, Bitmap>> {
        if (clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame) {
            val bitmap = MediaUtils.decodeScaledBitmap(
                context, Uri.parse(clip.activeUri), SCORE_SIDE_PX, SCORE_SIDE_PX
            )?.let { MediaUtils.applyExifOrientation(context, Uri.parse(clip.activeUri), it) }
                ?: return emptyList()
            return listOf((offsetsMs.firstOrNull() ?: 0L) to bitmap)
        }
        val retriever = MediaMetadataRetriever()
        return try {
            val uri = Uri.parse(clip.activeUri)
            if (uri.scheme == "file") retriever.setDataSource(uri.path)
            else retriever.setDataSource(context, uri)
            offsetsMs.mapNotNull { offsetMs ->
                val mediaOffsetMs = KeyframeEngine.mediaOffsetMs(
                    clip.baseTransform(), clip.keyframes, offsetMs
                )
                val targetMs = (clip.trimStartMs + mediaOffsetMs)
                    .coerceIn(clip.trimStartMs, maxOf(clip.trimStartMs, clip.trimEndMs - 1L))
                val frame = runCatching {
                    if (Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(
                            targetMs * 1000L,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            SCORE_SIDE_PX, SCORE_SIDE_PX
                        )
                    } else {
                        retriever.getFrameAtTime(
                            targetMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST
                        )
                    }
                }.getOrNull() ?: return@mapNotNull null
                offsetMs to scaleDown(frame, SCORE_SIDE_PX).also {
                    if (it !== frame) frame.recycle()
                }
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }
}
