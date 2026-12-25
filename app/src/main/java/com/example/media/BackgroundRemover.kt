package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * Android side of the Background Eraser: EXIF-aware decode and saving the erased
 * picture as a transparent PNG in app storage. Fully offline.
 */
object BackgroundRemover {

    /** EXIF-aware decode at full resolution (null when unreadable). */
    fun decodeBitmap(context: Context, sourceUri: String): Bitmap? = decode(context, sourceUri)

    /**
     * Applies the erased alpha mask (from the Background Eraser workspace, at [alphaW]x[alphaH])
     * to the full-resolution original and saves a transparent PNG. [decontaminate] removes
     * the background colour cast from semi-transparent edge pixels.
     */
    fun applyAlphaToPng(
        context: Context,
        sourceUri: String,
        alpha: FloatArray,
        alphaW: Int,
        alphaH: Int,
        decontaminate: Boolean = true
    ): File? {
        val bitmap = decode(context, sourceUri) ?: return null
        try {
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            // Mean border colour = the cast to decontaminate against.
            var br = 0L
            var bg = 0L
            var bb = 0L
            var cnt = 0L
            for (x in 0 until w) {
                for (i in intArrayOf(x, (h - 1) * w + x)) {
                    br += (pixels[i] shr 16) and 0xFF
                    bg += (pixels[i] shr 8) and 0xFF
                    bb += pixels[i] and 0xFF
                    cnt++
                }
            }
            if (cnt > 0) {
                br /= cnt; bg /= cnt; bb /= cnt
            }
            val out = IntArray(w * h)
            for (y in 0 until h) {
                val ay = if (h == 1) 0 else y * (alphaH - 1) / (h - 1).coerceAtLeast(1)
                for (x in 0 until w) {
                    val ax = if (w == 1) 0 else x * (alphaW - 1) / (w - 1).coerceAtLeast(1)
                    val a = alpha[ay * alphaW + ax].coerceIn(0f, 1f)
                    val i = y * w + x
                    if (a <= 0.003f) {
                        out[i] = 0
                        continue
                    }
                    val src = pixels[i]
                    var r = (src shr 16) and 0xFF
                    var g = (src shr 8) and 0xFF
                    var b = src and 0xFF
                    if (decontaminate && a < 0.97f) {
                        val inv = 1f - a
                        r = ((r - inv * br) / a).toInt().coerceIn(0, 255)
                        g = ((g - inv * bg) / a).toInt().coerceIn(0, 255)
                        b = ((b - inv * bb) / a).toInt().coerceIn(0, 255)
                    }
                    out[i] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or
                        (r shl 16) or (g shl 8) or b
                }
            }
            val result = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
            try {
                val dir = File(context.filesDir, "cutouts").apply { mkdirs() }
                val file = File(dir, "cutout_${System.currentTimeMillis()}.png")
                FileOutputStream(file).use { stream ->
                    if (!result.compress(Bitmap.CompressFormat.PNG, 100, stream)) return null
                }
                return file
            } finally {
                result.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun decode(context: Context, sourceUri: String): Bitmap? {
        val uri = Uri.parse(sourceUri)
        fun open() = if (uri.scheme == "file") {
            runCatching { File(uri.path ?: return null).inputStream() }.getOrNull()
        } else {
            runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
        }
        val orientation = open()?.use { stream ->
            runCatching {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        var sample = 1
        var bitmap: Bitmap? = null
        while (bitmap == null && sample <= 4) {
            bitmap = try {
                open()?.use { stream ->
                    BitmapFactory.decodeStream(
                        stream, null,
                        BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                    )
                }
            } catch (_: OutOfMemoryError) {
                sample *= 2
                null
            }
            if (bitmap == null && sample == 1) {
                // Decode failed for a non-memory reason; one sampled retry, then give up.
                sample = 2
            }
        }
        val bmp = bitmap ?: return null
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bmp
        }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        if (rotated !== bmp) bmp.recycle()
        return rotated
    }
}
