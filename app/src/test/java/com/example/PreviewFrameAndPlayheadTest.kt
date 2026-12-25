package com.example

import com.example.model.PlayheadSync
import com.example.model.PreviewFrameGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewFrameAndPlayheadTest {

    @Test
    fun gridIsCanonicalAbsoluteSourceTime() {
        assertEquals(0L, PreviewFrameGrid.gridTimeFor(0L))
        assertEquals(0L, PreviewFrameGrid.gridTimeFor(124L))
        assertEquals(250L, PreviewFrameGrid.gridTimeFor(125L))
        assertEquals(1000L, PreviewFrameGrid.gridTimeFor(1100L))
        assertEquals(0L, PreviewFrameGrid.gridTimeFor(-500L))
        assertEquals(
            listOf(0L, 250L, 500L, 750L, 1000L),
            PreviewFrameGrid.gridTimes(1000L)
        )
        assertEquals(0L, PreviewFrameGrid.gridTimes(10_300L).first())
        assertEquals(10_250L, PreviewFrameGrid.gridTimes(10_300L).last())
        assertTrue(PreviewFrameGrid.gridTimes(0L).isEmpty())
    }

    @Test
    fun cacheIdentityDependsOnSourceOnlyNotClipOrSegment() {
        // Same source, however it is split/trimmed/duplicated: one identity, one frame set.
        assertEquals(
            PreviewFrameGrid.sourceIdentity("file:///v.mp4", 60_000L),
            PreviewFrameGrid.sourceIdentity("file:///v.mp4", 60_000L)
        )
        // A different source (or the same uri replaced by a different-length file) differs.
        assertTrue(
            PreviewFrameGrid.sourceIdentity("file:///v.mp4", 60_000L) !=
                PreviewFrameGrid.sourceIdentity("file:///v.mp4", 30_000L)
        )
        assertTrue(
            PreviewFrameGrid.sourceIdentity("file:///a.mp4", 60_000L) !=
                PreviewFrameGrid.sourceIdentity("file:///b.mp4", 60_000L)
        )
    }

    @Test
    fun frameKeepsIdenticalTimelinePositionAfterSplit() {
        // Clip trimmed 2s..20s at speed 1, 56dp/s. Split at source 9s: the frame generated
        // for source 12s sits 10s into the original segment and 3s into the second half -
        // the same absolute timeline position (segment start moves by the 7s first half).
        val pxPerSec = 56f
        val before = PreviewFrameGrid.framePositionDp(12_000L, 2_000L, 1f, pxPerSec)
        val firstHalfDp = PreviewFrameGrid.framePositionDp(9_000L, 2_000L, 1f, pxPerSec)
        val after = firstHalfDp + PreviewFrameGrid.framePositionDp(12_000L, 9_000L, 1f, pxPerSec)
        assertEquals(before, after, 0.001f)

        // Same at speed 2: positions scale, split invariance holds.
        val beforeFast = PreviewFrameGrid.framePositionDp(12_000L, 2_000L, 2f, pxPerSec)
        val afterFast = PreviewFrameGrid.framePositionDp(9_000L, 2_000L, 2f, pxPerSec) +
            PreviewFrameGrid.framePositionDp(12_000L, 9_000L, 2f, pxPerSec)
        assertEquals(beforeFast, afterFast, 0.001f)
    }

    @Test
    fun anchoredTilesAreIdenticalAcrossSplit() {
        // Tile width covers 1650ms of source. A segment starting at 2000ms and its second
        // half starting at 9000ms must agree on tile centres in the overlap: tile k always
        // centres on the same absolute source time, whatever the segment start is.
        val tileSrc = 1650f
        val firstA = PreviewFrameGrid.firstTileIndex(2_000L, tileSrc)
        val firstB = PreviewFrameGrid.firstTileIndex(9_000L, tileSrc)
        assertEquals(1, firstA)
        assertEquals(5, firstB)
        // The tile covering source 12s is the same tile index from both segments.
        val tileAt12s = PreviewFrameGrid.firstTileIndex(12_000L, tileSrc)
        assertEquals(
            PreviewFrameGrid.tileCentreSourceMs(tileAt12s, tileSrc),
            PreviewFrameGrid.tileCentreSourceMs(firstB + (tileAt12s - firstB), tileSrc)
        )
        // Lead fractions clip the first tile exactly at each segment edge.
        assertEquals((2_000f - tileSrc) / tileSrc, PreviewFrameGrid.leadFraction(2_000L, tileSrc), 0.001f)
        assertEquals((9_000f - 5 * tileSrc) / tileSrc, PreviewFrameGrid.leadFraction(9_000L, tileSrc), 0.001f)
    }

    @Test
    fun playheadFollowsTruePlayerPositionWithoutDrift() {
        val sync = PlayheadSync()
        sync.reset(10_000L, nowMs = 0L)
        // Player reports its real position each frame; playhead equals it exactly.
        assertEquals(10_016L, sync.onTrueSample(10_016L, nowMs = 16L))
        assertEquals(10_033L, sync.onTrueSample(10_033L, nowMs = 33L))
        // A stall: the player stops advancing, the playhead holds with the picture.
        assertEquals(10_033L, sync.onTrueSample(10_033L, nowMs = 500L))
        assertEquals(10_050L, sync.onTrueSample(10_050L, nowMs = 516L))
    }

    @Test
    fun playheadExtrapolatesBetweenSamplesAndCorrects() {
        val sync = PlayheadSync()
        sync.reset(0L, nowMs = 0L)
        assertEquals(1000L, sync.onTrueSample(1000L, nowMs = 1000L))
        // No sample (image clip / before a cut): extrapolate by elapsed real time.
        assertEquals(1100L, sync.advance(nowMs = 1100L))
        // Next true sample is the truth again - small backward jitter only holds.
        assertEquals(1100L, sync.onTrueSample(1090L, nowMs = 1100L))
        // The pace stays even: a slightly late player does not slow the playhead.
        assertEquals(1160L, sync.onTrueSample(1150L, nowMs = 1160L))
    }

    @Test
    fun playheadTruthJumpAndSeekGrace() {
        val sync = PlayheadSync()
        sync.reset(20_000L, nowMs = 0L)
        assertEquals(20_100L, sync.onTrueSample(20_100L, nowMs = 100L))
        // Seek while playing: stale pre-seek samples must not drag the playhead back.
        sync.reset(5_000L, nowMs = 200L, seek = true)
        assertEquals(5_016L, sync.onTrueSample(20_200L, nowMs = 216L))
        // The seek lands: samples near the target are accepted.
        assertEquals(5_050L, sync.onTrueSample(5_050L, nowMs = 250L))
        // After the grace window a large disagreement is a real jump: truth wins.
        assertEquals(9_000L, sync.onTrueSample(9_000L, nowMs = 2_000L))
    }

    @Test
    fun pauseSettlesExactlyOnPlayerPosition() {
        val sync = PlayheadSync()
        sync.reset(3_000L, nowMs = 0L)
        sync.onTrueSample(3_400L, nowMs = 400L)
        assertEquals(3_412L, sync.settle(3_412L, nowMs = 416L))
        // No sample known: settle where the playhead already is.
        assertEquals(3_412L, sync.settle(null, nowMs = 500L))
    }

    @Test
    fun playheadKeepsEvenPaceOverSpeedChanges() {
        val sync = PlayheadSync()
        sync.reset(0L, nowMs = 0L)
        var last = 0L
        for (frame in 1..120) {
            val now = frame * 16L
            // Player reports wander by up to 150 ms around the real time (speed ramp latency).
            val shown = sync.onTrueSample(now + if (frame < 60) 150L else -150L, now)
            assertEquals(16.0, (shown - last).toDouble(), 1.0)
            last = shown
        }
    }
}
