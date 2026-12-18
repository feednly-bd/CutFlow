package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Timeline thumbnail frames, keyed by (source, source time, height). Frames keep the media's ORIGINAL aspect
 * ratio. Pure cache + extraction: it knows nothing about timeline zoom, preview zoom or the playhead, so none of
 * those can change what a thumbnail looks like.
 */
object FilmstripCache {
    private const val BUCKET_MS = 250L
    /** One thumbnail decoder at a time: the preview player must keep the other hardware decoders. */
    private val decodeSlots = kotlinx.coroutines.sync.Semaphore(1)

    /** Drops cached thumbnails when the system is short of memory; they are re-extracted on demand. */
    fun clear() = cache.evictAll()
    private val cache = object : LruCache<String, Bitmap>(minOf(24L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 12).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun bucket(timeMs: Long) = (timeMs.coerceAtLeast(0L) + BUCKET_MS / 2) / BUCKET_MS * BUCKET_MS
    private fun key(uri: String, bucketMs: Long, heightPx: Int) = "$uri@$bucketMs@$heightPx"

    fun peek(uri: String, timeMs: Long, heightPx: Int): Bitmap? = cache.get(key(uri, bucket(timeMs), heightPx))

    /**
     * Fills [times] (source times in ms) that are not cached yet, reporting each frame as soon as it is ready.
     * One retriever serves the whole batch. Returns quietly if the source cannot be decoded.
     */
    suspend fun load(
        context: Context,
        uri: String,
        times: List<Long>,
        heightPx: Int,
        onFrame: (index: Int, bitmap: Bitmap) -> Unit
    ) = withContext(Dispatchers.IO) {
        decodeSlots.acquire()
        var retriever: MediaMetadataRetriever? = null
        try {
            times.forEachIndexed { i, t ->
                coroutineContext.ensureActive()
                val b = bucket(t)
                val k = key(uri, b, heightPx)
                val hit = cache.get(k)
                if (hit != null) { onFrame(i, hit); return@forEachIndexed }
                val r = retriever ?: MediaMetadataRetriever().also {
                    val parsed = Uri.parse(uri)
                    if (parsed.scheme == "file" && parsed.path != null) it.setDataSource(parsed.path) else it.setDataSource(context, parsed)
                    retriever = it
                }
                val tUs = b * 1000L
                // API 27+: decode straight to thumbnail size instead of allocating a full 4K bitmap first.
                val small = if (android.os.Build.VERSION.SDK_INT >= 27) {
                    r.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, heightPx * 4, heightPx)
                } else null
                val frame = small
                    ?: r.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: r.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: return@forEachIndexed
                // Scale by height only: width follows the frame's own ratio, so nothing is ever squeezed or stretched.
                val w = (frame.width * heightPx.toFloat() / frame.height.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                val scaled = if (frame.height == heightPx) frame else Bitmap.createScaledBitmap(frame, w, heightPx, true)
                if (scaled !== frame) frame.recycle()
                cache.put(k, scaled)
                onFrame(i, scaled)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever?.release() }
            decodeSlots.release()
        }
    }
}
