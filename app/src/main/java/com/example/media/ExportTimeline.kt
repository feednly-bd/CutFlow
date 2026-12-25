package com.example.media

import com.example.model.ClipMediaType
import com.example.model.KeyframeEngine
import com.example.model.MediaClip
import com.example.model.baseTransform

/**
 * The two clocks of an export.
 *
 * SOURCE time: Transformer plays the main clips one after another at their raw length.
 * TIMELINE time: what the editor shows (speed and speed keyframes applied).
 */
class ExportTimeline(private val clips: List<MediaClip>) {

    private fun isStill(c: MediaClip) = c.type == ClipMediaType.IMAGE || c.isFreezeFrame
    private val sourceMs = clips.map { if (isStill(it)) it.timelineDurationMs else it.rawSpanMs }
    private val timelineMs = clips.map { it.timelineDurationMs }
    private val sourceStart = sourceMs.runningFold(0L) { a, b -> a + b }
    private val timelineStart = timelineMs.runningFold(0L) { a, b -> a + b }

    val needsRetime: Boolean = sourceMs != timelineMs

    fun sourceStartUs(index: Int): Long = sourceStart[index] * 1000L

    /** Timeline time inside clip [index] for [localSourceUs] of its source. */
    fun localTimelineUs(index: Int, localSourceUs: Long): Long {
        val clip = clips[index]
        val src = sourceMs[index]
        val dur = timelineMs[index]
        if (src == dur) return localSourceUs
        if (clip.keyframes.isEmpty()) return (localSourceUs.toDouble() * dur / src.coerceAtLeast(1L)).toLong()
        // Speed ramp: invert "source offset after t ms of timeline" (it only ever grows).
        val want = localSourceUs / 1000L
        var lo = 0L
        var hi = dur
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (KeyframeEngine.mediaOffsetMs(clip.baseTransform(), clip.keyframes, mid) < want) lo = mid + 1 else hi = mid
        }
        return lo * 1000L + localSourceUs % 1000L
    }

    /** Whole-video source time -> timeline time. */
    fun toTimelineUs(sourceUs: Long): Long {
        var i = 0
        while (i < clips.lastIndex && sourceUs >= sourceStart[i + 1] * 1000L) i++
        return timelineStart[i] * 1000L + localTimelineUs(i, sourceUs - sourceStart[i] * 1000L)
    }

    /**
     * Clock for an effect on ONE clip. Media3 may hand it times that already include the earlier clips, so the first
     * frame decides which it is. Returns timeline time since the clip started. Use a new one per shader program.
     */
    fun clipClock(index: Int): (Long) -> Long {
        val start = sourceStartUs(index)
        var base = -1L
        return { us ->
            if (base < 0L) base = if (start > 0L && us >= start - 100_000L) start else 0L
            localTimelineUs(index, (us - base).coerceAtLeast(0L))
        }
    }
}
