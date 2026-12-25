package com.example.model

/**
 * Neighbour rules of one timeline lane (Overlay / Audio / Text / Sticker /
 * Effect / Filter / Visualizer / Detail - every option whose items are dragged
 * on lines of their own, see [LaneTracks] and [OverlayTracks]).
 *
 * Faisal's spec:
 * 1. Magnetic snap: dragging a clip very close to another clip on the line it
 *    will land on pulls it lightly onto that clip, edge touching edge. The
 *    snap happens only when the clip really fits at the snapped place - a gap
 *    that is too small for it never snaps (and never overlaps).
 * 2. CLIP END / VIDEO END (and, the same way, CLIP START / VIDEO START) from a
 *    handle's menu lengthens the clip towards that target, but stops at the
 *    next clip on the same line. Lengthening never moves the clip to another,
 *    empty line by itself.
 *
 * [spans] / [rows] describe every item of the lane before the drag / trim (the
 * item itself included; it is excluded by id), exactly as in [DragCollision].
 */
object TimelineSnap {

    /**
     * The start time a dragged clip magnetically snaps to, or null when it
     * does not snap. [rawStartMs] is where the finger wants the clip (no
     * magnet), [targetPos] is the half-step position it will land on (odd =
     * join line (pos - 1) / 2, even = a NEW line of its own, see
     * [LaneTracks.moveToPos]) and [thresholdMs] is how close (in timeline ms,
     * converted from a fixed on-screen distance by the caller) the touching
     * place must be.
     *
     * Only the two touching places of a clip on the target line count: right
     * after it (its end) and right before it (its start minus the dragged
     * clip's length). A new line of its own has no neighbour to stick to, so
     * it never snaps. The nearest touching place wins, and only when the
     * dragged clip fits there without overlapping anything on that line.
     */
    fun magneticStartMs(
        spans: List<LaneTracks.Span>,
        rows: Map<String, Int>,
        id: String,
        rawStartMs: Long,
        durationMs: Long,
        targetPos: Int,
        thresholdMs: Long
    ): Long? {
        if (durationMs <= 0L || thresholdMs < 0L || targetPos % 2 == 0) return null
        val row = (targetPos - 1) / 2
        var best: Long? = null
        var bestDistance = Long.MAX_VALUE
        for (other in spans) {
            if (other.id == id || rows[other.id] != row) continue
            // Touching the other clip from behind, or from in front of it.
            for (candidate in longArrayOf(other.endMs, other.startMs - durationMs)) {
                if (candidate < 0L) continue
                val distance = kotlin.math.abs(candidate - rawStartMs)
                if (distance > thresholdMs || distance >= bestDistance) continue
                // Enough empty space at the snapped place, or no snap at all:
                // a too-small gap must not pull the clip into an overlap.
                if (!DragCollision.fitsAt(spans, rows, id, candidate, durationMs, targetPos)) continue
                best = candidate
                bestDistance = distance
            }
        }
        return best
    }

    /**
     * Furthest end a CLIP END / VIDEO END may reach: the start of the next
     * clip on the same line, or null when no clip sits in front of this one
     * on its line (the media / video length is then the only limit, as
     * before). A clip already touching the next one gets its own end back,
     * so the menu lengthens it by nothing instead of moving it to an empty
     * line.
     */
    fun extendEndLimitMs(
        spans: List<LaneTracks.Span>,
        rows: Map<String, Int>,
        id: String,
        currentEndMs: Long
    ): Long? {
        val row = rows[id] ?: return null
        return spans.asSequence()
            .filter { it.id != id && rows[it.id] == row && it.startMs >= currentEndMs }
            .minOfOrNull { it.startMs }
    }

    /**
     * Earliest start a CLIP START / VIDEO START may reach: the end of the
     * previous clip on the same line, or null when no clip sits behind this
     * one on its line. The mirror image of [extendEndLimitMs].
     */
    fun extendStartLimitMs(
        spans: List<LaneTracks.Span>,
        rows: Map<String, Int>,
        id: String,
        currentStartMs: Long
    ): Long? {
        val row = rows[id] ?: return null
        return spans.asSequence()
            .filter { it.id != id && rows[it.id] == row && it.endMs <= currentStartMs }
            .maxOfOrNull { it.endMs }
    }
}
