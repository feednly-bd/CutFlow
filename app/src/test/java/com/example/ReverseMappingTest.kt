package com.example

import com.example.model.ClipMediaType
import com.example.model.MediaClip
import com.example.model.asOriginal
import com.example.model.asReversed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReverseMappingTest {
    private fun clip() = MediaClip(
        uri = "file:///src.mp4", type = ClipMediaType.VIDEO,
        sourceDurationMs = 10_000L, trimStartMs = 2_000L, trimEndMs = 8_000L
    )

    @Test
    fun reversingPointsTheClipAtTheReversedFileAndMirrorsTheTrim() {
        val r = clip().asReversed("file:///rev.mp4", 2_000L, 8_000L)
        assertTrue(r.isReversed)
        assertEquals("file:///rev.mp4", r.uri)
        assertEquals(6_000L, r.sourceDurationMs)
        assertEquals(0L, r.trimStartMs)
        assertEquals(6_000L, r.trimEndMs)
    }

    @Test
    fun trimmingInsideTheReversedFileMapsBackToTheRightSourcePart() {
        val r = clip().asReversed("file:///rev.mp4", 2_000L, 8_000L).copy(trimStartMs = 1_000L, trimEndMs = 4_000L)
        val o = r.asOriginal()
        assertFalse(o.isReversed)
        assertEquals("file:///src.mp4", o.uri)
        assertEquals(10_000L, o.sourceDurationMs)
        // reversed 1s..4s  ==  source 8s-4s .. 8s-1s
        assertEquals(4_000L, o.trimStartMs)
        assertEquals(7_000L, o.trimEndMs)
    }

    @Test
    fun reverseThenUndoKeepsTheOriginalTrim() {
        val o = clip().asReversed("file:///rev.mp4", 2_000L, 8_000L).asOriginal()
        assertEquals(2_000L, o.trimStartMs)
        assertEquals(8_000L, o.trimEndMs)
    }
}
