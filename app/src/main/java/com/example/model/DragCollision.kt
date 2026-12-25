package com.example.model

/**
 * Drop decision for dragging a timeline item (overlay / audio / text / sticker /
 * effect / detail) in its lane.
 *
 * The rule (Faisal's spec): colliding with another clip NEVER moves the dragged
 * clip to another track. The clip follows the finger over the other clip in its
 * OWN track; on release it settles only if the drop spot has enough empty space
 * in the track it will land on, otherwise it returns to its exact previous
 * position and track. The track changes only when the user deliberately drags
 * the clip up / down into another track (or into a gap, opening a new track).
 */
object DragCollision {

    /** True when [startMs, startMs + durationMs) overlaps any span in [others]. Touching edges do not overlap. */
    fun overlapsAny(startMs: Long, durationMs: Long, others: List<LaneTracks.Span>): Boolean {
        val endMs = startMs + durationMs
        return others.any { startMs < it.endMs && endMs > it.startMs }
    }

    /**
     * True when the dragged item, dropped at [dropStartMs] on the half-step
     * position [targetPos] (odd = join line (pos - 1) / 2, even = a NEW line of
     * its own at that gap, see [LaneTracks.moveToPos]), has enough empty space
     * there. A new line of its own always fits; joining a line fits only when
     * nothing on that line overlaps the drop span. [spans] / [rows] describe
     * every item of the lane BEFORE the drop (the dragged item included; it is
     * excluded by [id]).
     */
    fun fitsAt(
        spans: List<LaneTracks.Span>,
        rows: Map<String, Int>,
        id: String,
        dropStartMs: Long,
        durationMs: Long,
        targetPos: Int
    ): Boolean {
        if (targetPos % 2 == 0) return true // a new line of its own: always empty
        val row = (targetPos - 1) / 2
        val others = spans.filter { it.id != id && rows[it.id] == row }
        return !overlapsAny(dropStartMs, durationMs, others)
    }

    /** What a drop does. */
    enum class DropOutcome { SETTLE, RETURN_TO_ORIGIN }

    /**
     * The whole drop decision in one place:
     * - [intentionalTrackChange] is true only when the finger deliberately
     *   travelled up / down far enough to target another line / gap; a purely
     *   horizontal drag (however far it collides) keeps [originPos].
     * - The clip settles at the drop spot when it fits there, and returns to
     *   its exact origin otherwise. Collision alone never changes the track.
     */
    fun decideDrop(
        spans: List<LaneTracks.Span>,
        rows: Map<String, Int>,
        id: String,
        originStartMs: Long,
        originPos: Int,
        dropStartMs: Long,
        durationMs: Long,
        targetPos: Int,
        intentionalTrackChange: Boolean
    ): DropOutcome {
        val pos = if (intentionalTrackChange) targetPos else originPos
        // Dropped back exactly where it started: nothing to do (and no undo step).
        if (pos == originPos && dropStartMs == originStartMs) return DropOutcome.RETURN_TO_ORIGIN
        return if (fitsAt(spans, rows, id, dropStartMs, durationMs, pos)) {
            DropOutcome.SETTLE
        } else {
            DropOutcome.RETURN_TO_ORIGIN
        }
    }

    /**
     * True when vertical finger travel counts as a deliberate track change:
     * at least half a track step, so horizontal dragging with a slight
     * vertical wobble never changes the track.
     */
    fun isIntentionalVertical(travelPx: Float, rowStepPx: Float): Boolean =
        rowStepPx > 0f && kotlin.math.abs(travelPx) >= rowStepPx / 2f
}
