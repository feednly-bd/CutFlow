package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import java.io.ByteArrayOutputStream
import java.io.File

/** The project cover the person picked: stored by the app itself and carried into the exported video. */
object CoverArt {

    private const val MAX_SIDE = 1920

    /**
     * Copies [source] into the app's own storage, so the cover stays even when the original picture is
     * deleted or its access permission ends. Null when the picture cannot be read.
     */
    fun store(context: Context, projectId: String, source: Uri): Uri? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(source)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = context.contentResolver.openInputStream(source)!!
            .use { BitmapFactory.decodeStream(it, null, options) }!!
        // Camera pictures carry their rotation in EXIF.
        val upright = MediaUtils.applyExifOrientation(context, source, decoded)
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val file = File(dir, "${projectId}_${System.currentTimeMillis()}.jpg")
        file.outputStream().use { check(upright.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
        Uri.fromFile(file)
    }.getOrNull()

    /** Stores a rendered cover [bitmap] in the app's own storage. Null on failure. */
    fun storeBitmap(context: Context, projectId: String, bitmap: Bitmap): Uri? = runCatching {
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val file = File(dir, "${projectId}_${System.currentTimeMillis()}.jpg")
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
        Uri.fromFile(file)
    }.getOrNull()

    /** The cover filling a [width] x [height] video frame (centre crop). */
    fun frame(uri: String, width: Int, height: Int): Bitmap? = runCatching {
        val source = BitmapFactory.decodeFile(Uri.parse(uri).path)!!
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val k = maxOf(width.toFloat() / source.width, height.toFloat() / source.height)
        val w = source.width * k
        val h = source.height * k
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(
            source, null, RectF((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        source.recycle()
        out
    }.getOrNull()

    fun jpeg(bitmap: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
}

/** Puts the cover on the very first video frame, which most apps use as the video's picture. */
@UnstableApi
class CoverFrameOverlay(private val cover: Bitmap) : BitmapOverlay() {
    private val nothing = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var firstUs: Long? = null

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val first = firstUs ?: presentationTimeUs.also { firstUs = it }
        return if (presentationTimeUs <= first) cover else nothing
    }
}
