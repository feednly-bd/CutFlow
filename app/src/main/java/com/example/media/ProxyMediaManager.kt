package com.example.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Editing-performance thresholds and the proxy encoding profile. */
object ProxyConfig {
    /** Sources larger than this on either side count as "too heavy to edit smoothly" (1080p). */
    const val MAX_LONG_SIDE = 1920
    const val MAX_SHORT_SIDE = 1080
    /** High bitrate sources stutter even at 1080p. */
    const val MAX_BITRATE_BPS = 20_000_000
    /** High frame rate (50/60 fps) sources above 720p are twice as heavy to decode and seek. */
    const val MAX_FPS = 31f
    /** Proxy profile: 720p-class short side, H.264, original frame rate and audio kept. */
    const val PROXY_SHORT_SIDE = 720
    /**
     * Long sources (any resolution) get a proxy: camera / screen-recording files have a keyframe only every few
     * seconds, so every scrub or seek inside a long file has to decode seconds of video first.
     */
    const val LONG_VIDEO_MS = 45_000L
    /** Enough for intra-heavy encoding at 720p: the proxy is made for fast seeking, not for size. */
    const val PROXY_BITRATE_BPS = 8_000_000
    /** A keyframe every quarter second: any seek / scrub lands within a handful of frames. */
    const val PROXY_KEYFRAME_INTERVAL_S = 0.25f
}

/**
 * Background proxy generation. The original file is only ever READ. The proxy is written next to the app's private
 * files, linked back to its source by a deterministic file name, and used for preview only.
 */
@OptIn(UnstableApi::class)
object ProxyMediaManager {

    private val encodeLock = Mutex() // one proxy encode at a time (hardware encoder sessions are limited)

    /** True when the source is heavier than the editing threshold. Unknown sizes never trigger a proxy. */
    fun needsProxy(info: InspectedMedia): Boolean {
        if (!info.hasValidSize) return false
        val longSide = max(info.width, info.height)
        val shortSide = min(info.width, info.height)
        return longSide > ProxyConfig.MAX_LONG_SIDE ||
            shortSide > ProxyConfig.MAX_SHORT_SIDE ||
            info.bitrate > ProxyConfig.MAX_BITRATE_BPS ||
            (info.frameRate > ProxyConfig.MAX_FPS && shortSide > ProxyConfig.PROXY_SHORT_SIDE) ||
            info.durationMs > ProxyConfig.LONG_VIDEO_MS
    }

    /** Proxy size: short side = [ProxyConfig.PROXY_SHORT_SIDE] (never upscaled), aspect ratio kept, even numbers. */
    fun proxySize(width: Int, height: Int): Pair<Int, Int> {
        val short = min(width, height)
        val scale = min(1f, ProxyConfig.PROXY_SHORT_SIDE.toFloat() / short.coerceAtLeast(1))
        fun even(v: Float) = (v.roundToInt() and 1.inv()).coerceAtLeast(2)
        return even(width * scale) to even(height * scale)
    }

    /** Deterministic proxy location for a source, so the link survives restarts and undo/redo. */
    fun proxyFileFor(context: Context, sourceUri: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(sourceUri.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(24)
        return File(File(context.filesDir, "proxies"), "$hash.mp4")
    }

    /** Existing, readable proxy for [sourceUri] as a file:// string, or null. */
    fun existingProxy(context: Context, sourceUri: String): String? =
        proxyFileFor(context, sourceUri).takeIf { it.isFile && it.length() > 0L }?.let { Uri.fromFile(it).toString() }

    /**
     * Generates (or reuses) the proxy. Returns its file:// URI, or null when none is needed / generation failed -
     * callers then simply keep using the original. Safe to call from any dispatcher; never throws.
     */
    suspend fun ensureProxy(context: Context, sourceUri: String, info: InspectedMedia): String? {
        if (!needsProxy(info)) return null
        existingProxy(context, sourceUri)?.let { return it }
        return try {
            encodeLock.withLock {
                existingProxy(context, sourceUri)?.let { return@withLock it }
                val out = proxyFileFor(context, sourceUri)
                val part = File(out.parentFile, out.name + ".part").apply { parentFile?.mkdirs(); delete() }
                val ok = transcode(context, sourceUri, part, info)
                if (ok && part.length() > 0L && part.renameTo(out)) Uri.fromFile(out).toString()
                else { part.delete(); null }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun transcode(context: Context, sourceUri: String, target: File, info: InspectedMedia): Boolean {
        val (pw, ph) = proxySize(info.width, info.height)
        val encoderFactory = DefaultEncoderFactory.Builder(context.applicationContext)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(ProxyConfig.PROXY_BITRATE_BPS)
                    .setiFrameIntervalSeconds(ProxyConfig.PROXY_KEYFRAME_INTERVAL_S)
                    .build()
            )
            .build()
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(sourceUri)))
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(Presentation.createForWidthAndHeight(pw, ph, Presentation.LAYOUT_SCALE_TO_FIT))
                )
            )
            .build()

        // Transformer needs a Looper thread; the encode itself runs on its own worker threads, so the UI stays free.
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val transformer = Transformer.Builder(context.applicationContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            if (cont.isActive) cont.resume(false)
                        }
                    })
                    .build()
                // Transformer must be touched on its application (main) thread, cancellation may arrive elsewhere.
                cont.invokeOnCancellation {
                    android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { transformer.cancel() } }
                }
                runCatching { transformer.start(edited, target.absolutePath) }
                    .onFailure { if (cont.isActive) cont.resume(false) }
            }
        }
    }
}
