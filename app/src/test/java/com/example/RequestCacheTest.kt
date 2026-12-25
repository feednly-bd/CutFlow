package com.example

import com.example.auth.SessionResponseCache
import com.example.auth.apiCacheKey
import com.example.media.stableMediaCacheKey
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * No repeat requests: a GET loaded once in the session is served from the
 * cache afterwards, concurrent callers share one load, and only an explicit
 * forced refresh (with the stored ETag) or a mutation invalidation reloads.
 */
class RequestCacheTest {

    @Test
    fun secondCallIsServedFromCacheWithoutLoadingAgain() = runBlocking {
        val cache = SessionResponseCache<String>()
        val loads = AtomicInteger(0)
        val load: suspend (SessionResponseCache.Entry<String>?) -> SessionResponseCache.Entry<String>? = {
            SessionResponseCache.Entry("feed-${loads.incrementAndGet()}", "\"etag1\"")
        }
        assertEquals("feed-1", cache.get("k", load = load)?.value)
        assertEquals("feed-1", cache.get("k", load = load)?.value)
        assertEquals("feed-1", cache.get("k", load = load)?.value)
        assertEquals(1, loads.get())
    }

    @Test
    fun concurrentCallersJoinTheOneInFlightLoad() = runBlocking {
        val cache = SessionResponseCache<String>()
        val loads = AtomicInteger(0)
        val results = (1..8).map {
            async {
                cache.get("k") {
                    loads.incrementAndGet()
                    delay(50)
                    SessionResponseCache.Entry("once", "\"e\"")
                }?.value
            }
        }.awaitAll()
        assertTrue(results.all { it == "once" })
        assertEquals(1, loads.get())
    }

    @Test
    fun forcedRefreshRevalidatesWithTheStoredEtag() = runBlocking {
        val cache = SessionResponseCache<String>()
        cache.get("k") { SessionResponseCache.Entry("v1", "\"etag-v1\"") }
        var seenEtag: String? = null
        val refreshed = cache.get("k", force = true) { previous ->
            seenEtag = previous?.etag
            SessionResponseCache.Entry("v1", "\"etag-v1\"")   // server answered 304
        }
        assertEquals("\"etag-v1\"", seenEtag)
        assertEquals("v1", refreshed?.value)
    }

    @Test
    fun failuresAreNotCachedSoARetryCanSucceed() = runBlocking {
        val cache = SessionResponseCache<String>()
        val loads = AtomicInteger(0)
        val flaky: suspend (SessionResponseCache.Entry<String>?) -> SessionResponseCache.Entry<String>? = {
            if (loads.incrementAndGet() == 1) SessionResponseCache.Entry("error", null)
            else SessionResponseCache.Entry("ok", "\"e\"")
        }
        val first = cache.get("k", shouldStore = { it == "ok" }, load = flaky)
        assertEquals("error", first?.value)
        assertEquals("ok", cache.get("k", shouldStore = { it == "ok" }, load = flaky)?.value)
        assertEquals("ok", cache.get("k", shouldStore = { it == "ok" }, load = flaky)?.value)
        assertEquals(2, loads.get())
    }

    @Test
    fun mutationInvalidationDropsOnlyTheRelatedGets() = runBlocking {
        val cache = SessionResponseCache<String>()
        val loads = AtomicInteger(0)
        suspend fun load(key: String) = cache.get(key) {
            SessionResponseCache.Entry("v${loads.incrementAndGet()}", null)
        }?.value
        load("https://x|GET|/templates?limit=8|guest")
        load("https://x|GET|/catalog?kind=effect|guest")
        cache.invalidateContaining("|GET|/templates")
        assertEquals(1, cache.size)
        load("https://x|GET|/catalog?kind=effect|guest")   // still cached
        assertEquals(2, loads.get())
        load("https://x|GET|/templates?limit=8|guest")      // reloaded after invalidation
        assertEquals(3, loads.get())
    }

    @Test
    fun cacheKeySeparatesViewersWithoutStoringTheToken() {
        val a = apiCacheKey("https://x", "GET", "/templates", "token-a")
        val b = apiCacheKey("https://x", "GET", "/templates", "token-b")
        val guest = apiCacheKey("https://x", "GET", "/templates", null)
        assertNotEquals(a, b)
        assertNotEquals(a, guest)
        assertTrue("token-a" !in a)
        assertEquals(a, apiCacheKey("https://x", "GET", "/templates", "token-a"))
    }

    @Test
    fun mediaCacheKeyIsStableAcrossSignedAddresses() {
        val plain = "https://x.example/media/templates/tpl1/video"
        assertEquals(plain, stableMediaCacheKey(plain))
        assertEquals(
            plain,
            stableMediaCacheKey("$plain?token=abc&expires=123#frag")
        )
        assertEquals(
            "https://x.example/v.mp4?a=1&b=2",
            stableMediaCacheKey("https://x.example/v.mp4?b=2&X-Amz-Signature=zzz&a=1")
        )
        assertNotEquals(
            stableMediaCacheKey("https://x.example/media/templates/tpl1/video"),
            stableMediaCacheKey("https://x.example/media/templates/tpl2/video")
        )
    }
}
