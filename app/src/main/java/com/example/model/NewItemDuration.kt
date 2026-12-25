package com.example.model

/**
 * Items with no length of their own - photos, text, stickers, doodles, effects, filters, details and freeze frames -
 * are exactly [DEFAULT_MS] long when they are added. The person can trim / stretch them afterwards.
 *
 * Video and audio are NEVER limited to this: they go onto the timeline at their full original length.
 */
object NewItemDuration {
    const val DEFAULT_MS = 3000L

    /** A photo has no real length of its own, so its source length is simply [DEFAULT_MS]. */
    fun stillSourceMs(): Long = DEFAULT_MS

    /**
     * Window (start, end) of a new lane item (effect / filter / adjust / detail) that wants to start at [playheadMs]
     * on a main layer that is [totalMs] long. It is always [DEFAULT_MS] long: near the end of the layer it starts
     * earlier instead of getting shorter. Only a main layer shorter than 3 s gives a shorter item.
     */
    fun laneWindow(playheadMs: Long, totalMs: Long, minMs: Long): Pair<Long, Long> {
        if (totalMs >= DEFAULT_MS) {
            val start = playheadMs.coerceIn(0L, totalMs - DEFAULT_MS)
            return start to (start + DEFAULT_MS)
        }
        val start = playheadMs.coerceIn(0L, (totalMs - minMs).coerceAtLeast(0L))
        return start to totalMs
    }
}
