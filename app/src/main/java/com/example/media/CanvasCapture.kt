package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.Window
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * "Capture": a picture of exactly what the preview canvas shows right now (video frame + text, stickers, overlays,
 * effects ...), and saving it into the device gallery.
 */
object CanvasCapture {

    /**
     * Copies the on-screen pixels of the canvas rectangle (window coordinates). PixelCopy reads the composited
     * window, so the video surface (TextureView) is included. Returns null when it is not possible (API < 26, no
     * window, empty rectangle or the copy failed): the caller then falls back to the clip frame.
     */
    suspend fun grab(window: Window?, left: Int, top: Int, right: Int, bottom: Int): Bitmap? {
        if (window == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val w = right - left
        val h = bottom - top
        if (w < 2 || h < 2) return null
        return suspendCancellableCoroutine { cont ->
            val bitmap = try {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            } catch (_: Throwable) {
                cont.resume(null); return@suspendCancellableCoroutine
            }
            try {
                PixelCopy.request(
                    window,
                    android.graphics.Rect(left, top, right, bottom),
                    bitmap,
                    { result ->
                        if (!cont.isActive) return@request
                        if (result == PixelCopy.SUCCESS) cont.resume(bitmap)
                        else { bitmap.recycle(); cont.resume(null) }
                    },
                    Handler(Looper.getMainLooper())
                )
            } catch (_: Throwable) {
                bitmap.recycle()
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    /** Writes [bitmap] as a PNG into Pictures/CutFlow (visible in the gallery at once). Null when it failed. */
    suspend fun saveToGallery(context: Context, bitmap: Bitmap): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "CutFlow_${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CutFlow")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
            val ok = resolver.openOutputStream(uri)?.use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } ?: false
            if (!ok) {
                runCatching { resolver.delete(uri, null, null) }
                return@runCatching null
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }
            uri
        }.getOrNull()
    }
}
