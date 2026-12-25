@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.media

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.io.File

/**
 * The one shared on-disk cache for streamed video bytes.
 *
 * Every remote video in the app plays through this cache, so a byte range
 * that loaded once is served from disk on replay, on paging back to the
 * video, on seeking back into a loaded part, and after an app restart —
 * no second request is ever sent for a portion that is already here.
 * The cache is capped (least-recently-used eviction), so the oldest videos
 * make room for new ones instead of growing without bound.
 */
object MediaCache {

    /** 512 MB of streamed video kept on the device. */
    const val MAX_BYTES: Long = 512L * 1024 * 1024

    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache =
        cache ?: synchronized(this) {
            cache ?: SimpleCache(
                File(context.applicationContext.cacheDir, "media_cache"),
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                StandaloneDatabaseProvider(context.applicationContext)
            ).also { cache = it }
        }

    /**
     * Data source that reads through [get]: cached ranges never touch the
     * network, missing ranges stream once and are stored for next time.
     * A cache error falls back to the network instead of failing playback.
     */
    fun dataSourceFactory(context: Context): DataSource.Factory {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("CutFlow")
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
            .setAllowCrossProtocolRedirects(true)
        return CacheDataSource.Factory()
            .setCache(get(context))
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(context.applicationContext, http))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .setCacheKeyFactory { spec -> spec.key ?: stableMediaCacheKey(spec.uri.toString()) }
    }

    /** A player whose remote media goes through the shared cache. */
    fun playerBuilder(context: Context): ExoPlayer.Builder =
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory(context)))

    /** A media item keyed by its stable URL, so the same video always hits the same cache entry. */
    fun mediaItem(url: String): MediaItem =
        MediaItem.Builder()
            .setUri(url)
            .setCustomCacheKey(stableMediaCacheKey(url))
            .build()
}

/** Query parameters that change between requests for the same bytes (signatures, tokens, expiry). */
private val VOLATILE_PARAMS = setOf(
    "token", "signature", "sig", "expires", "expiry", "auth", "key-pair-id", "policy"
)

/**
 * Cache key for a media URL: the URL itself, minus the fragment and minus
 * volatile signing parameters, with the remaining parameters sorted — so
 * re-requesting the same video through a freshly signed address still hits
 * the bytes that are already cached. Plain URLs (CutFlow's own media
 * addresses) are their own key, unchanged.
 */
fun stableMediaCacheKey(url: String): String {
    val noFragment = url.substringBefore('#')
    val q = noFragment.indexOf('?')
    if (q < 0) return noFragment
    val base = noFragment.substring(0, q)
    val kept = noFragment.substring(q + 1)
        .split('&')
        .filter { it.isNotEmpty() }
        .filter { param ->
            val name = param.substringBefore('=').lowercase()
            name !in VOLATILE_PARAMS && !name.startsWith("x-amz-") && !name.startsWith("x-goog-")
        }
        .sorted()
    return if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
}
