package com.example.media

import android.content.Context
import android.graphics.Bitmap
import com.example.model.EditorProject
import com.example.model.sliceForCoverAt
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Renders the cover frame at [timeMs] with EVERYTHING the preview shows there —
 * main clip, overlays, text, stickers, effects, filters, details, background —
 * through the same composition as video export. Nothing is left out.
 */
object CoverFrameRenderer {

    suspend fun renderAt(context: Context, project: EditorProject, timeMs: Long): Bitmap? {
        val sliced = project.sliceForCoverAt(timeMs) ?: return null
        // 1080p-class cover, at the canvas ratio.
        val size = project.canvasSpec.exportSize(1080)
        val engine = VideoExportEngine(context)
        return withTimeoutOrNull(60_000L) {
            suspendCancellableCoroutine { cont ->
                engine.renderStillFrame(sliced, size.width, size.height) { bitmap ->
                    if (cont.isActive) cont.resume(bitmap)
                }
            }
        }
    }
}
