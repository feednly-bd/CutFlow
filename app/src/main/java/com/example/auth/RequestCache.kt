package com.example.auth

import kotlinx.coroutines.CompletableDeferred
import java.security.MessageDigest

/**
 * Session cache for API GET responses.
 *
 * A GET that succeeded once in this app session is never sent again: later
 * callers (recomposition, paging back, leaving and re-entering a screen) get
 * the stored response, and callers that arrive while the first request is
 * still running join that one request instead of starting a second one.
 * The only ways back to the network are an explicit forced refresh (which
 * revalidates with the stored ETag, so an unchanged answer costs a 304 with
 * no body) and invalidation after a real mutation.
 */
class SessionResponseCache<T> {

    class Entry<T>(val value: T, val etag: String?)

    private val lock = Any()
    private val entries = HashMap<String, Entry<T>>()
    private val inflight = HashMap<String, CompletableDeferred<Entry<T>?>>()

    fun peek(key: String): Entry<T>? = synchronized(lock) { entries[key] }

    /**
     * Returns the cached entry for [key], joining the in-flight load if there
     * is one. [load] runs at most once per key until the entry is invalidated
     * or [force] revalidates it; it receives the previous entry (for its ETag)
     * and returns the new entry, or null when the load failed (failures are
     * not cached, so a later retry can succeed).
     */
    suspend fun get(
        key: String,
        force: Boolean = false,
        shouldStore: (T) -> Boolean = { true },
        load: suspend (Entry<T>?) -> Entry<T>?
    ): Entry<T>? {
        val (deferred, leader, previous) = synchronized(lock) {
            val cached = entries[key]
            if (cached != null && !force) return cached
            val running = inflight[key]
            if (running != null) Triple(running, false, cached)
            else {
                val d = CompletableDeferred<Entry<T>?>()
                inflight[key] = d
                Triple(d, true, cached)
            }
        }
        if (!leader) return deferred.await()
        try {
            val fresh = load(previous)
            synchronized(lock) {
                if (fresh != null && shouldStore(fresh.value)) entries[key] = fresh
                inflight.remove(key)
            }
            deferred.complete(fresh ?: previous)
            return fresh ?: previous
        } catch (e: Throwable) {
            synchronized(lock) { inflight.remove(key) }
            deferred.completeExceptionally(e)
            throw e
        }
    }

    /** Drops every entry whose key contains [needle] (e.g. all "/templates" GETs after a mutation). */
    fun invalidateContaining(needle: String) {
        synchronized(lock) { entries.keys.removeAll { it.contains(needle) } }
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    val size: Int get() = synchronized(lock) { entries.size }
}

/** Stable cache key for one API request. The token itself is never stored, only its SHA-256. */
fun apiCacheKey(base: String, method: String, path: String, token: String?): String {
    val who = if (token.isNullOrEmpty()) "guest" else sha256Hex(token)
    return "$base|$method|$path|$who"
}

fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
