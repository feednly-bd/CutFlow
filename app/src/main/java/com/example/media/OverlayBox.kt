package com.example.media

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.media.ExifInterface

/** Overlay box = the source's own aspect ratio (never cropped), longest side [MAX_DP]. Shared by preview and export. */
object OverlayBox {
    const val MAX_DP = 220f

    fun sizeDp(ratio: Float): Pair<Float, Float> {
        val r = if (ratio > 0f && ratio.isFinite()) ratio else 1f
        return if (r >= 1f) MAX_DP to MAX_DP / r else MAX_DP * r to MAX_DP
    }

    /** Width / height as displayed (rotation / EXIF applied); 0 when unreadable. */
    fun sourceRatio(context: Context, uriString: String, isVideo: Boolean): Float = runCatching {
        val uri = Uri.parse(uriString)
        fun stream() = if (uri.scheme == null || uri.scheme == "file") java.io.File(uri.path ?: uriString).inputStream()
        else context.contentResolver.openInputStream(uri)
        var w: Int
        var h: Int
        val swap: Boolean
        if (isVideo) {
            val r = MediaMetadataRetriever()
            try {
                if (uri.scheme == "file") r.setDataSource(uri.path) else r.setDataSource(context, uri)
                w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
                h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
                val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
                swap = rot == 90 || rot == 270
            } finally { r.release() }
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            stream()?.use { BitmapFactory.decodeStream(it, null, o) }
            w = o.outWidth
            h = o.outHeight
            val exif = stream()?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } ?: 1
            swap = exif in 5..8
        }
        if (swap) w = h.also { h = w }
        if (w > 0 && h > 0) w.toFloat() / h else 0f
    }.getOrDefault(0f)
}
