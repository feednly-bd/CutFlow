package com.example

import com.example.model.LaneTracks.Span
import com.example.model.TimelineSnap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Magnetic snap while dragging a clip, and the CLIP END / VIDEO END limit:
 * a clip sticks to its neighbour only when it fits there, and lengthening
 * from the handle menu stops at the next clip on the same line instead of
 * moving the clip to an empty line.
 */
class TimelineSnapTest {

    private fun span(id: String, start: Long, dur: Long = 4000L) = Span(id, start, dur)

    // Line 0: a 0..4000, b 10000..14000, d (the dragged clip) 20000..23000.
    // Line 1: c 30000..34000.
    private val spans = listOf(
        span("a", 0),
        span("b", 10_000),
        span("c", 30_000),
        span("d", 20_000, 3000)
    )
    private val rows = mapOf("a" to 0, "b" to 0, "c" to 1, "d" to 0)

    private fun snap(rawStartMs: Long, targetPos: Int = 1, thresholdMs: Long = 200L) =
        TimelineSnap.magneticStartMs(spans, rows, "d", rawStartMs, 3000L, targetPos, thresholdMs)

    @Test
    fun draggedCloseBehindAClipSticksToItsEnd() {
        assertEquals(14_000L, snap(14_100L))
        assertEquals(14_000L, snap(13_900L)) // even pulled out of a slight overlap
        assertEquals(14_000L, snap(14_200L)) // exactly at the magnet's reach
    }

    @Test
    fun draggedCloseInFrontOfAClipSticksToItsStart() {
        // d is 3000 long, so touching b's start (10000) means starting at 7000.
        assertEquals(7_000L, snap(6_900L))
        assertEquals(7_000L, snap(7_150L))
    }

    @Test
    fun tooFarAwayDoesNotSnap() {
        assertNull(snap(14_201L))
        assertNull(snap(6_700L))
        assertNull(snap(17_000L))
    }

    @Test
    fun gapTooSmallForTheClipNeverSnaps() {
        // Gap 4000..6000 is only 2000 wide; the 3000 clip cannot sit in it,
        // so neither touching place may pull it into an overlap.
        val tight = listOf(span("a", 0), span("b", 6000), span("d", 20_000, 3000))
        val tightRows = mapOf("a" to 0, "b" to 0, "d" to 0)
        assertNull(TimelineSnap.magneticStartMs(tight, tightRows, "d", 4100L, 3000L, 1, 200L))
        assertNull(TimelineSnap.magneticStartMs(tight, tightRows, "d", 2900L, 3000L, 1, 200L))
    }

    @Test
    fun gapThatExactlyFitsSnapsTouchingBothNeighbours() {
        val exact = listOf(span("a", 0), span("b", 7000), span("d", 20_000, 3000))
        val exactRows = mapOf("a" to 0, "b" to 0, "d" to 0)
        assertEquals(
            4000L,
            TimelineSnap.magneticStartMs(exact, exactRows, "d", 4100L, 3000L, 1, 200L)
        )
    }

    @Test
    fun onlyClipsOnTheLineItLandsOnAttract() {
        // c sits on line 1 at 30000..34000: no pull while d stays on line 0...
        assertNull(snap(34_100L, targetPos = 1))
        // ...but dragging d down onto line 1 (pos 3) sticks it to c's end.
        assertEquals(34_000L, snap(34_100L, targetPos = 3))
    }

    @Test
    fun aNewLineOfItsOwnHasNoNeighbourToStickTo() {
        // Even positions open a new line: empty, so nothing to snap onto.
        assertNull(snap(14_100L, targetPos = 0))
        assertNull(snap(14_100L, targetPos = 2))
        assertNull(snap(14_100L, targetPos = 4))
    }

    @Test
    fun nearestTouchingPlaceWins() {
        val wide = listOf(span("a", 0), span("b", 9000), span("d", 20_000, 3000))
        val wideRows = mapOf("a" to 0, "b" to 0, "d" to 0)
        // Touching places 4000 (after a) and 6000 (before b); 5800 is nearer 6000.
        assertEquals(
            6000L,
            TimelineSnap.magneticStartMs(wide, wideRows, "d", 5800L, 3000L, 1, 2000L)
        )
    }

    @Test
    fun snapNeverPullsBeforeTheStartOfTheTimeline() {
        val early = listOf(span("a", 1000), span("d", 20_000, 3000))
        val earlyRows = mapOf("a" to 0, "d" to 0)
        // Before a would start at -2000: not a place a clip can sit.
        assertNull(TimelineSnap.magneticStartMs(early, earlyRows, "d", 0L, 3000L, 1, 2500L))
    }

    // --- CLIP END / VIDEO END limit ---

    @Test
    fun extendEndStopsAtTheNextClipOnTheSameLine() {
        assertEquals(10_000L, TimelineSnap.extendEndLimitMs(spans, rows, "a", 4000L))
        assertEquals(20_000L, TimelineSnap.extendEndLimitMs(spans, rows, "b", 14_000L))
    }

    @Test
    fun extendEndWithNoClipInFrontOnItsLineIsUnlimited() {
        assertNull(TimelineSnap.extendEndLimitMs(spans, rows, "d", 23_000L))
        // c is alone in front on line 1; a and b on line 0 do not limit it.
        assertNull(TimelineSnap.extendEndLimitMs(spans, rows, "c", 34_000L))
    }

    @Test
    fun extendEndOfAClipAlreadyTouchingTheNextOneLengthensByNothing() {
        val touching = listOf(span("a", 0), span("b", 4000))
        val touchingRows = mapOf("a" to 0, "b" to 0)
        assertEquals(4000L, TimelineSnap.extendEndLimitMs(touching, touchingRows, "a", 4000L))
    }

    @Test
    fun extendStartStopsAtThePreviousClipOnTheSameLine() {
        assertEquals(4000L, TimelineSnap.extendStartLimitMs(spans, rows, "b", 10_000L))
        assertEquals(14_000L, TimelineSnap.extendStartLimitMs(spans, rows, "d", 20_000L))
        assertNull(TimelineSnap.extendStartLimitMs(spans, rows, "a", 0L))
        assertNull(TimelineSnap.extendStartLimitMs(spans, rows, "c", 30_000L))
    }

    @Test
    fun extendLimitsIgnoreUnknownClips() {
        assertNull(TimelineSnap.extendEndLimitMs(spans, rows, "missing", 4000L))
        assertNull(TimelineSnap.extendStartLimitMs(spans, rows, "missing", 4000L))
    }
}
