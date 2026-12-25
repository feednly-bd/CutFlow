package com.example.model

import kotlin.math.abs

/**
 * Playhead position during playback: an even real-time clock, gently kept in step with the preview player.
 * All times are supplied by the caller (monotonic ms), so this is pure and testable.
 */
class PlayheadSync {

    private var anchorMs = 0L
    private var anchorRealMs = 0L
    private var lastDisplayedMs = 0L
    private var seekGraceUntilMs = Long.MIN_VALUE
    private var started = false
    private var lastStepMs = 0L

    /** Starts (or restarts after a seek) at [atMs]. [seek] arms the stale-sample grace window. */
    fun reset(atMs: Long, nowMs: Long, seek: Boolean = false) {
        anchorMs = atMs
        anchorRealMs = nowMs
        lastDisplayedMs = atMs
        lastStepMs = nowMs
        started = true
        seekGraceUntilMs = if (seek) nowMs + SEEK_GRACE_MS else Long.MIN_VALUE
    }

    /** Moves on at exactly real-time pace. */
    fun advance(nowMs: Long): Long {
        if (!started) return lastDisplayedMs
        val predicted = anchorMs + (nowMs - anchorRealMs).coerceAtLeast(0L)
        if (predicted > lastDisplayedMs) lastDisplayedMs = predicted
        lastStepMs = nowMs
        return lastDisplayedMs
    }

    /** The player is buffering: the playhead waits with the picture. */
    fun hold(nowMs: Long): Long {
        anchorMs = lastDisplayedMs
        anchorRealMs = nowMs
        lastStepMs = nowMs
        return lastDisplayedMs
    }

    /**
     * Feeds one player position (timeline ms). The playhead keeps its own even pace (the preview player is
     * sped up / slowed down to follow it); a lasting disagreement is absorbed at a few percent only, so
     * speed ramps and position-report jitter never show as a faster or slower playhead.
     */
    fun onTrueSample(sampleMs: Long, nowMs: Long): Long {
        if (!started) {
            reset(sampleMs, nowMs)
            return lastDisplayedMs
        }
        val step = (nowMs - lastStepMs).coerceIn(0L, 100L)
        val predicted = anchorMs + (nowMs - anchorRealMs).coerceAtLeast(0L)
        val error = sampleMs - predicted
        if (nowMs >= seekGraceUntilMs && abs(error) > TRUTH_JUMP_MS) {
            // A real event, not pacing: far ahead = go there; far behind (stall) = wait for the picture.
            if (error < 0) return hold(nowMs)
            anchorMs = sampleMs
            anchorRealMs = nowMs
        } else if (nowMs >= seekGraceUntilMs && abs(error) > DEAD_ZONE_MS) {
            val limit = (step * MAX_SLEW).toLong().coerceAtLeast(1L)
            anchorMs += error.coerceIn(-limit, limit)
        }
        return advance(nowMs)
    }

    /** Pause: settle exactly on the player's true position when one is known. */
    fun settle(sampleMs: Long?, nowMs: Long): Long {
        val at = sampleMs ?: lastDisplayedMs
        reset(at, nowMs)
        return at
    }

    companion object {
        /** Returned by the media clock while the player is buffering. */
        const val HOLD = -1L
        /** Player samples are ignored for this long after a seek. */
        const val SEEK_GRACE_MS = 500L
        /** Disagreement below this is ordinary report jitter. */
        const val DEAD_ZONE_MS = 40L
        /** A disagreement larger than this is a jump or a stall, not jitter. */
        const val TRUTH_JUMP_MS = 600L
        /** Largest pace change used to close a disagreement (5 %). */
        const val MAX_SLEW = 0.05f
    }
}
