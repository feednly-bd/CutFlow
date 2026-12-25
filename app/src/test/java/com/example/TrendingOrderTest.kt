package com.example

import com.example.catalog.UsageFile
import com.example.catalog.trendingOrder
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Trending tab order: the most used effects first (higher engagement towards the
 * top), saved before unsaved and downloaded before not-yet-downloaded among equals,
 * and unused items keep their usual order after the used ones.
 */
class TrendingOrderTest {

    @Test
    fun `most used first, unused keep their usual order after`() {
        val items = listOf("none", "ripple", "wavy", "glitch", "snow")
        val uses = mapOf("wavy" to 5, "ripple" to 2, "snow" to 5)
        val ordered = trendingOrder(items, { uses[it] ?: 0 }, { false }, { false })
        // wavy and snow tie at 5 uses: their usual relative order stays (wavy first).
        assertEquals(listOf("wavy", "snow", "ripple", "none", "glitch"), ordered)
    }

    @Test
    fun `saved then downloaded break ties`() {
        val items = listOf("a", "b", "c", "d")
        val ordered = trendingOrder(
            items,
            useCount = { 1 },
            saved = { it == "c" },
            downloaded = { it == "b" || it == "c" }
        )
        assertEquals(listOf("c", "b", "a", "d"), ordered)
    }

    @Test
    fun `no engagement yet keeps the usual order`() {
        val items = listOf("a", "b", "c")
        assertEquals(items, trendingOrder(items, { 0 }, { false }, { false }))
    }

    @Test
    fun `usage counts round trip`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val usage = UsageFile(mapOf("builtin:WAVY" to 3, "remote:up-abc" to 1))
        val back = json.decodeFromString(
            UsageFile.serializer(), json.encodeToString(UsageFile.serializer(), usage)
        )
        assertEquals(usage, back)
    }
}
