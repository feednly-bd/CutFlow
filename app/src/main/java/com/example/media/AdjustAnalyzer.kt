package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.example.model.AdjustAuto
import com.example.model.AdjustParams
import com.example.model.AdjustStats

/** Looks at a few small frames of a clip / overlay and returns what Auto Adjust would set (null: could not read it). */
object AdjustAnalyzer {
    private const val SIDE = 96

    fun analyze(
        context: Context, uri: String, isVideo: Boolean, startMs: Long, endMs: Long
    ): AdjustParams? {
        val frames = ArrayList<Bitmap>()
        try {
            if (!isVideo) {
                MediaUtils.decodeScaledBitmap(context, Uri.parse(uri), SIDE, SIDE)?.let { frames.add(it) }
            } else {
                val r = MediaMetadataRetriever()
                try {
                    val u = Uri.parse(uri)
                    if (u.scheme == "file" && u.path != null) r.setDataSource(u.path) else r.setDataSource(context, u)
                    val span = (endMs - startMs).coerceAtLeast(1L)
                    // Three frames spread over the used part, so one dark / bright moment does not decide.
                    listOf(0.15f, 0.5f, 0.85f).forEach { f ->
                        val t = (startMs + (span * f).toLong()) * 1000L
                        val bmp = if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, SIDE, SIDE)
                        else r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (bmp != null) frames.add(bmp)
                    }
                } finally { runCatching { r.release() } }
            }
            val all = ArrayList<Int>()
            frames.forEach { src ->
                val small = Bitmap.createScaledBitmap(src, SIDE, (SIDE * src.height.toFloat() / src.width).toInt().coerceAtLeast(1), true)
                val px = IntArray(small.width * small.height)
                small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
                px.forEach { all.add(it) }
                if (small !== src) small.recycle()
            }
            val stats: AdjustStats = AdjustAuto.statsOf(all.toIntArray()) ?: return null
            return AdjustAuto.compute(stats)
        } catch (e: Exception) {
            android.util.Log.w("AdjustAnalyzer", "Auto analysis failed", e)
            return null
        } finally {
            frames.forEach { if (!it.isRecycled) it.recycle() }
        }
    }
}
