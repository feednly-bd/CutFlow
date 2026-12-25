package com.example

import com.example.model.GalleryMerge
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaPickerLogicTest {

    // (name, dateAdded) pairs, each list newest-first like a MediaStore page.
    private fun merge(a: List<Pair<String, Long>>, b: List<Pair<String, Long>>) =
        GalleryMerge.newestFirst(a, b) { it.second }.map { it.first }

    @Test
    fun mergesTwoNewestFirstPages() {
        val videos = listOf("v1" to 90L, "v2" to 50L, "v3" to 10L)
        val photos = listOf("p1" to 80L, "p2" to 60L, "p3" to 20L)
        assertEquals(listOf("v1", "p1", "p2", "v2", "p3", "v3"), merge(videos, photos))
    }

    @Test
    fun emptyPagesAreHandled() {
        assertEquals(emptyList<String>(), merge(emptyList(), emptyList()))
        assertEquals(listOf("p1"), merge(emptyList(), listOf("p1" to 5L)))
        assertEquals(listOf("v1"), merge(listOf("v1" to 5L), emptyList()))
    }

    @Test
    fun tiesKeepFirstListFirstAndNothingIsDroppedOrDuplicated() {
        val a = listOf("a1" to 10L, "a2" to 10L)
        val b = listOf("b1" to 10L, "b2" to 1L)
        assertEquals(listOf("a1", "a2", "b1", "b2"), merge(a, b))
    }

    @Test
    fun firstPageIsTheHeadOfTheFullListSoItemsDoNotJump() {
        // Full library, each type newest-first; the picker first paints a small page of each.
        val videos = (0 until 50).map { "v$it" to (1000L - it * 10L) }
        val photos = (0 until 50).map { "p$it" to (995L - it * 10L) }
        val full = merge(videos, photos)
        val firstPage = merge(videos.take(5), photos.take(5))
        // Every first-page item sits at the same position in the full list.
        assertEquals(firstPage, full.take(firstPage.size))
    }
}
