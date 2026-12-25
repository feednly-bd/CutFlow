package com.example

import com.example.model.LaneTracks
import com.example.model.LaneTracks.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LaneTracksTest {
    private fun span(id: String, start: Long, dur: Long = 4000L) = Span(id, start, dur)

    @Test
    fun itemsThatDoNotOverlapShareLineZero() {
        val r = LaneTracks.resolve(listOf(span("a", 0), span("b", 8000)), emptyMap())
        assertEquals(mapOf("a" to 0, "b" to 0), r)
    }

    @Test
    fun overlappingItemsGetSeparateLines() {
        val r = LaneTracks.resolve(listOf(span("a", 0), span("b", 1000)), emptyMap())
        assertEquals(0, r["a"]); assertEquals(1, r["b"])
    }

    @Test
    fun newItemJoinsAtTheVeryBottomLine() {
        // a on line 0, c stored on line 1; new item b overlaps both around 1000..5000,
        // so it must open a new line under everything, never join on top.
        val spans = listOf(span("a", 0), span("c", 0), span("b", 1000))
        val r = LaneTracks.resolve(spans, mapOf("a" to 0, "c" to 1))
        assertEquals(0, r["a"]); assertEquals(1, r["c"]); assertEquals(2, r["b"])
        // A new item that fits on the bottom line joins that line.
        val fits = LaneTracks.resolve(
            listOf(span("a", 0), span("c", 0), span("b", 8000)),
            mapOf("a" to 0, "c" to 1)
        )
        assertEquals(1, fits["b"])
    }

    @Test
    fun dragToNewLineBelowAndAbove() {
        val spans = listOf(span("a", 0), span("b", 8000))
        val down = LaneTracks.moveToSlot(spans, emptyMap(), "a", 1)
        assertEquals(mapOf("a" to 1, "b" to 0), LaneTracks.resolve(spans, down))
        val up = LaneTracks.moveToSlot(spans, down, "a", -1)
        assertEquals(mapOf("a" to 0, "b" to 1), LaneTracks.resolve(spans, up))
    }

    @Test
    fun droppingOnTheSameLineChangesNothing() {
        val spans = listOf(span("a", 0), span("b", 8000))
        val stored = emptyMap<String, Int>()
        assertSame(stored, LaneTracks.moveToSlot(spans, stored, "a", 0))
    }

    @Test
    fun dropOnClashingLineOpensANewLineNextToIt() {
        val spans = listOf(span("a", 0), span("c", 1000)) // c is on line 1
        val moved = LaneTracks.moveToSlot(spans, emptyMap(), "c", 0)
        val r = LaneTracks.resolve(spans, moved)
        assertEquals(0, r["c"]); assertEquals(1, r["a"])
    }

    @Test
    fun noTwoOverlappingItemsEverShareALine() {
        val spans = listOf(span("a", 0), span("b", 1000), span("c", 2000))
        val moved = LaneTracks.moveToSlot(spans, emptyMap(), "c", 0)
        assertEquals(3, LaneTracks.resolve(spans, moved).values.toSet().size)
    }

    @Test
    fun storedLinesAreKeptAndEmptyLinesCompacted() {
        val spans = listOf(span("a", 0), span("b", 8000))
        val r = LaneTracks.resolve(spans, mapOf("a" to 5, "b" to 9))
        assertEquals(mapOf("a" to 0, "b" to 1), r)
        assertEquals(2, LaneTracks.rowCount(r))
        assertEquals(1, LaneTracks.rowCount(emptyMap()))
    }

    @Test
    fun itemAfterAGapCanGoToItsOwnLineBelow() {
        // a, free gap, b: both share line 0. b must be able to leave the gap for a line of its own below.
        val spans = listOf(span("a", 0), span("b", 8000))
        val moved = LaneTracks.moveToPos(spans, emptyMap(), "b", 2) // 2 x lineCount = new line at the bottom
        assertEquals(mapOf("a" to 0, "b" to 1), LaneTracks.resolve(spans, moved))
    }

    @Test
    fun gapBetweenTwoLinesOpensANewLineEvenWhenItFitsAnExistingLine() {
        // line 0: a, line 1: c (both free around 8000..12000). Dropping b on the border (pos 2) gives b its own middle line.
        val spans = listOf(span("a", 0), span("b", 8000), span("c", 0))
        val start = mapOf("a" to 0, "b" to 0, "c" to 1)
        val moved = LaneTracks.moveToPos(spans, start, "b", 2)
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 2), LaneTracks.resolve(spans, moved))
    }

    @Test
    fun droppingOnALineStillJoinsItWhenThereIsRoom() {
        val spans = listOf(span("a", 0), span("b", 8000), span("c", 0))
        val start = mapOf("a" to 0, "b" to 0, "c" to 1)
        val moved = LaneTracks.moveToPos(spans, start, "b", 3) // pos 3 = line 1
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 1), LaneTracks.resolve(spans, moved))
    }

    @Test
    fun newLineOnTopAndTheSameLineAreStable() {
        val spans = listOf(span("a", 0), span("b", 8000))
        val top = LaneTracks.moveToPos(spans, emptyMap(), "b", 0)
        assertEquals(mapOf("a" to 1, "b" to 0), LaneTracks.resolve(spans, top))
        // an item that already sits alone on the bottom line: "new line at the bottom" changes nothing
        val bottom = LaneTracks.moveToPos(spans, emptyMap(), "b", 2)
        assertSame(bottom, LaneTracks.moveToPos(spans, bottom, "b", 4))
    }
}
