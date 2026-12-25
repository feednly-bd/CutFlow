package com.example.model

import kotlin.math.floor

/**
 * Canonical preview-frame grid.
 *
 * Preview frames belong to the SOURCE media, never to a clip instance. Every frame is generated
 * once, at an absolute source timestamp that is a multiple of [INTERVAL_MS] counted from the
 * start of the source (0, 250, 500, ...). The grid does not depend on the clip id, the timeline
 * position, the trim/split segment, the zoom, or the scroll position, so Split / Trim / scroll /
 * zoom can only ever re-slice the already generated frames - they can never regenerate one, and
 * the frame for a given source time always lands at the identical timeline position.
 */
object PreviewFrameGrid {

    /** Fixed spacing of generated preview frames in source time. Matches the old 250 ms bucket. */
    const val INTERVAL_MS = 250L

    /** Nearest canonical grid time for a source time (the frame that represents that moment). */
    fun gridTimeFor(sourceMs: Long): Long =
        ((sourceMs.coerceAtLeast(0L) + INTERVAL_MS / 2) / INTERVAL_MS) * INTERVAL_MS

    /** Every grid time of a source, start to end, in generation order. */
    fun gridTimes(durationMs: Long): List<Long> {
        if (durationMs <= 0L) return emptyList()
        val last = gridTimeFor(durationMs)
        return generateSequence(0L) { it + INTERVAL_MS }.takeWhile { it <= last }.toList()
    }

    /** Stable identity of a source's frame set: the media itself, never a clip/segment. */
    fun sourceIdentity(uri: String, durationMs: Long): String = "$uri|$durationMs"

    /**
     * Index of the first source-anchored tile of a segment starting at [trimStartMs], where one
     * tile covers [tileSourceMs] of source time. Anchoring tiles to the source (not to the
     * segment start) is what keeps both halves of a split showing exactly the tiles they had
     * before the split.
     */
    fun firstTileIndex(trimStartMs: Long, tileSourceMs: Float): Int =
        floor(trimStartMs / tileSourceMs.coerceAtLeast(1f)).toInt().coerceAtLeast(0)

    /** Fraction of the first tile that lies before [trimStartMs] and is clipped at the edge. */
    fun leadFraction(trimStartMs: Long, tileSourceMs: Float): Float {
        val tile = tileSourceMs.coerceAtLeast(1f)
        return ((trimStartMs - firstTileIndex(trimStartMs, tile) * tile) / tile).coerceIn(0f, 0.999f)
    }

    /** Source time at the centre of source-anchored tile [tileIndex] (absolute, not segment-relative). */
    fun tileCentreSourceMs(tileIndex: Int, tileSourceMs: Float): Long =
        ((tileIndex + 0.5f) * tileSourceMs.coerceAtLeast(1f)).toLong().coerceAtLeast(0L)

    /**
     * Timeline position (dp from the segment's left edge) of the frame generated for [gridMs]
     * inside a segment trimmed to [trimStartMs] and played at [speed]. Identical before and
     * after a split at the same zoom: the second half's trim start moves by exactly the split
     * offset, so the frame keeps its absolute timeline position.
     */
    fun framePositionDp(gridMs: Long, trimStartMs: Long, speed: Float, pxPerSec: Float): Float =
        ((gridMs - trimStartMs).toFloat() / speed.coerceIn(0.25f, 4f) / 1000f) * pxPerSec
}
