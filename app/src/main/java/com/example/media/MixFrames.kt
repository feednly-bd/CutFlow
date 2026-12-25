package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import com.example.model.MediaClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The two pictures the Mix transition dissolves between at a cut: the first frame of the clip that is coming and the
 * last frame of the clip that just left. The preview and the exporter read the SAME bitmaps, so they look the same.
 */
object MixFrames {
    private val cache = LruCache<String, Bitmap>(6)

    fun keyOf(clip: MediaClip, atEnd: Boolean): String =
        "${clip.activeUri}|${clip.type}|${clip.isFreezeFrame}|${clip.trimStartMs}|${clip.trimEndMs}|${clip.cropRect}|" +
            "${clip.flipH}|${clip.flipV}|${clip.rotationDegrees}|${clip.filter}|${clip.filterIntensity}|${clip.adjust}|$atEnd"

    /** Blocking (the exporter calls it on its GL thread, once per clip). Never recycle the result. */
    fun load(context: Context, clip: MediaClip, atEnd: Boolean): Bitmap? {
        val key = keyOf(clip, atEnd)
        synchronized(cache) { cache.get(key) }?.let { if (!it.isRecycled) return it }
        val bmp = runCatching { MediaUtils.boundaryFrame(context, clip, atEnd) }.getOrNull() ?: return null
        synchronized(cache) { cache.put(key, bmp) }
        return bmp
    }

    suspend fun get(context: Context, clip: MediaClip, atEnd: Boolean): Bitmap? =
        withContext(Dispatchers.IO) { load(context, clip, atEnd) }
}
