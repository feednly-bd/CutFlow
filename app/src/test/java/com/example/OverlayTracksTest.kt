package com.example

import com.example.model.OverlayTracks
import com.example.model.PipLayer
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayTracksTest {
    private fun pip(id: String, start: Long, dur: Long = 4000L, track: Int = -1) =
        PipLayer(id = id, uri = "u", isVideo = false, startTimeMs = start, sourceDurationMs = dur, trimEndMs = dur, trackIndex = track)

    private fun rows(l: List<PipLayer>) = OverlayTracks.resolveRows(l)

    @Test
    fun newestOverlappingOverlayJoinsAtTheBottomLine() {
        val r = rows(listOf(pip("a", 0), pip("b", 1000)))
        assertEquals(0, r["a"]); assertEquals(1, r["b"])
    }

    @Test
    fun moveBottomOverlayUpSwapsLayerOrder() {
        val l = OverlayTracks.normalized(listOf(pip("a", 0), pip("b", 1000))) // a row 0, b row 1 (newest at the bottom)
        val moved = OverlayTracks.moveToSlot(l, "b", 0)
        val order = OverlayTracks.drawOrder(moved).map { it.id }
        assertEquals(listOf("a", "b"), order) // a is now drawn first = at the bottom, b on top
    }

    @Test
    fun moveTopOverlayDownPutsItAtTheBottom() {
        val l = OverlayTracks.normalized(listOf(pip("a", 0), pip("b", 1000)))
        val moved = OverlayTracks.moveToSlot(l, "a", 1)
        assertEquals(listOf("a", "b"), OverlayTracks.drawOrder(moved).map { it.id })
        assertEquals(1, rows(moved)["a"]); assertEquals(0, rows(moved)["b"])
    }

    @Test
    fun noTwoOverlappingOverlaysShareARow() {
        val l = OverlayTracks.normalized(listOf(pip("a", 0), pip("b", 1000), pip("c", 2000)))
        val moved = OverlayTracks.moveToSlot(l, "c", 2)
        val r = rows(moved)
        assertEquals(3, r.values.toSet().size)
    }

    @Test
    fun dropBelowLastLineOpensNewLine() {
        val l = OverlayTracks.normalized(listOf(pip("a", 0), pip("b", 8000)))
        // both fit on one line (row 0)
        assertEquals(1, OverlayTracks.rowCount(rows(l)))
        val moved = OverlayTracks.moveToSlot(l, "a", 1)
        assertEquals(2, OverlayTracks.rowCount(rows(moved)))
        assertEquals(0, rows(moved)["b"]); assertEquals(1, rows(moved)["a"])
    }

    @Test
    fun overlayAfterAGapCanGoToItsOwnLineBelow() {
        val l = OverlayTracks.normalized(listOf(pip("a", 0), pip("b", 8000))) // both on row 0
        val moved = OverlayTracks.moveToPos(l, "b", 2)
        assertEquals(2, OverlayTracks.rowCount(rows(moved)))
        assertEquals(0, rows(moved)["a"]); assertEquals(1, rows(moved)["b"])
    }

    @Test
    fun overlayDroppedOnTheBorderGetsItsOwnMiddleLine() {
        val l = listOf(pip("a", 0, track = 0), pip("b", 8000, track = 0), pip("c", 0, track = 1))
        val moved = OverlayTracks.moveToPos(l, "b", 2)
        val r = rows(moved)
        assertEquals(0, r["a"]); assertEquals(1, r["b"]); assertEquals(2, r["c"])
    }
}
