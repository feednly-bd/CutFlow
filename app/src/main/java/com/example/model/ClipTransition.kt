package com.example.model

import kotlin.math.min

/**
 * Transition math shared by the live preview (PreviewCanvas) and the exporter (VideoExportEngine),
 * so both play the exact same motion. The transition on clip N is centred on the cut:
 * the last half of clip N animates OUT, the first half of clip N+1 animates IN.
 */
object ClipTransition {
    const val MIN_MS = 200L
    const val MAX_MS = 2000L

    /** Half-duration actually used for the cut between [outClipMs] and [inClipMs]. */
    fun halfMs(params: TransitionParams, outClipMs: Long, inClipMs: Long): Long {
        val want = params.durationMs.coerceIn(MIN_MS, MAX_MS) / 2
        val cap = (min(outClipMs, inClipMs) * 0.45f).toLong()
        return min(want, cap).coerceAtLeast(0L)
    }

    /** Absolute timeline time where the transition begins: [half] before the cut at the end of the outgoing clip. */
    fun windowStartMs(outClipStartMs: Long, outClipMs: Long, half: Long): Long =
        (outClipStartMs + outClipMs - half).coerceAtLeast(0L)

    /**
     * 0..1 progress of the playhead inside the transition window (start .. start + 2*half).
     * Outside the window it returns 0 so the indicator shows nothing filled.
     */
    fun windowProgress(windowStartMs: Long, half: Long, playheadMs: Long): Float {
        val total = half * 2
        if (total <= 0L || playheadMs < windowStartMs || playheadMs > windowStartMs + total) return 0f
        return ((playheadMs - windowStartMs).toFloat() / total).coerceIn(0f, 1f)
    }

    /** Transform for the OUTGOING clip, [localMs] = time since that clip started. */
    fun outgoing(type: TransitionType, half: Long, localMs: Long, clipMs: Long): AnimTransform {
        if (type == TransitionType.NONE || half <= 0L) return AnimTransform()
        val remaining = clipMs - localMs
        if (remaining >= half) return AnimTransform()
        val p = (remaining.toFloat() / half).coerceIn(0f, 1f)
        return motion(type, p, isOut = true)
    }

    /** Transform for the INCOMING clip, [localMs] = time since that clip started. */
    fun incoming(type: TransitionType, half: Long, localMs: Long): AnimTransform {
        if (type == TransitionType.NONE || half <= 0L || localMs >= half) return AnimTransform()
        val p = (localMs.toFloat() / half).coerceIn(0f, 1f)
        return motion(type, p, isOut = false)
    }

    private fun motion(type: TransitionType, p: Float, isOut: Boolean): AnimTransform =
        if (TransitionFx.handles(type)) TransitionFx.apply(type, p, isOut)
        else applyAnimType(type.animation, p, isOut)

    /** The entrance side of [type] at progress [p] (0 = at the cut .. 1 = settled), for the preview tiles. */
    fun demoIn(type: TransitionType, p: Float): AnimTransform = motion(type, p, isOut = false)

    /** Combined transform of clip [index] at [localMs], given its neighbours' transitions. */
    fun forClip(clips: List<MediaClip>, index: Int, localMs: Long, durationsMs: List<Long>): AnimTransform {
        val clip = clips.getOrNull(index) ?: return AnimTransform()
        var res = AnimTransform()
        val next = clips.getOrNull(index + 1)
        if (next != null && clip.transition.type != TransitionType.NONE) {
            val half = halfMs(clip.transition, durationsMs[index], durationsMs[index + 1])
            res = res.combineWith(outgoing(clip.transition.type, half, localMs, durationsMs[index]))
        }
        val prev = clips.getOrNull(index - 1)
        if (prev != null && prev.transition.type != TransitionType.NONE) {
            val half = halfMs(prev.transition, durationsMs[index - 1], durationsMs[index])
            res = res.combineWith(incoming(prev.transition.type, half, localMs))
        }
        return res
    }
}
