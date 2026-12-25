package com.example

import com.example.model.LaneTracks.Span
import com.example.model.MainWorkspaceDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainWorkspaceDisplayTest {

    private fun span(id: String, start: Long, dur: Long) = Span(id, start, dur)

    @Test fun newerTimelineCoversItsSpanAndOlderFillsTheRest() {
        // 3-minute timeline, then a newer one starting 5s in and ending at 60s:
        // old shows 0..5s, new shows 5..60s, the longer old one shows again to the end.
        val spans = listOf(span("old", 0, 180_000), span("new", 5_000, 55_000))
        val pieces = MainWorkspaceDisplay.visiblePieces(spans)
        assertEquals(
            listOf(
                MainWorkspaceDisplay.Piece(0, 0, 5_000),
                MainWorkspaceDisplay.Piece(1, 5_000, 60_000),
                MainWorkspaceDisplay.Piece(0, 60_000, 180_000)
            ),
            pieces
        )
        // No empty space: the pieces cover the whole union without a gap.
        assertEquals(0L, pieces.first().startMs)
        assertEquals(180_000L, pieces.last().endMs)
        pieces.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
    }

    @Test fun longerNewerTimelineShowsAtTheEnd() {
        val spans = listOf(span("old", 0, 60_000), span("new", 10_000, 170_000))
        assertEquals(
            listOf(
                MainWorkspaceDisplay.Piece(0, 0, 10_000),
                MainWorkspaceDisplay.Piece(1, 10_000, 180_000)
            ),
            MainWorkspaceDisplay.visiblePieces(spans)
        )
    }

    @Test fun manyTimelinesFollowTheSameRule() {
        val spans = listOf(
            span("a", 0, 100_000),
            span("b", 10_000, 20_000),
            span("c", 20_000, 20_000)
        )
        assertEquals(
            listOf(
                MainWorkspaceDisplay.Piece(0, 0, 10_000),
                MainWorkspaceDisplay.Piece(1, 10_000, 20_000),
                MainWorkspaceDisplay.Piece(2, 20_000, 40_000),
                MainWorkspaceDisplay.Piece(0, 40_000, 100_000)
            ),
            MainWorkspaceDisplay.visiblePieces(spans)
        )
        // Display only: the option's own list is untouched, nothing deleted or merged.
        assertEquals(3, spans.size)
    }

    @Test fun sameStartOlderTimelineBecomesThreadLine() {
        val spans = listOf(span("old", 0, 180_000), span("new", 0, 60_000))
        assertEquals(listOf(0L to 60_000L), MainWorkspaceDisplay.threadPieces(spans))
        // The older one still shows after the newer ends.
        assertEquals(
            listOf(
                MainWorkspaceDisplay.Piece(1, 0, 60_000),
                MainWorkspaceDisplay.Piece(0, 60_000, 180_000)
            ),
            MainWorkspaceDisplay.visiblePieces(spans)
        )
    }

    @Test fun noThreadWhenStartsDiffer() {
        val spans = listOf(span("old", 0, 180_000), span("new", 5_000, 55_000))
        assertTrue(MainWorkspaceDisplay.threadPieces(spans).isEmpty())
        assertTrue(MainWorkspaceDisplay.threadPieces(listOf(span("only", 0, 10_000))).isEmpty())
    }
}
