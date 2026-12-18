package com.example.model

import kotlin.math.max
import kotlin.math.min

/**
 * Fade in / fade out maths for audio layers. Fades are linear ramps measured on the TIMELINE length of the layer
 * (what the person hears), at most [MAX_FADE_MS] each, and together never longer than the layer.
 */
object AudioFade {
    const val MAX_FADE_MS = 4000L
    const val MIN_TRIM_MS = 300L

    /** Largest fade a single slider may reach on a layer that is [durationMs] long. */
    fun maxFadeMs(durationMs: Long): Long = min(MAX_FADE_MS, max(0L, durationMs))

    /** Fade gain 0..1 at [localMs] after the layer started. */
    fun gain(localMs: Long, durationMs: Long, fadeInMs: Long, fadeOutMs: Long): Float {
        if (durationMs <= 0L) return 1f
        var g = 1f
        if (fadeInMs > 0L && localMs < fadeInMs) g = min(g, (localMs.coerceAtLeast(0L).toFloat() / fadeInMs))
        val toEnd = durationMs - localMs
        if (fadeOutMs > 0L && toEnd < fadeOutMs) g = min(g, (toEnd.coerceAtLeast(0L).toFloat() / fadeOutMs))
        return g.coerceIn(0f, 1f)
    }

    /** Fades after the person changed one of them: each stays within 0..4 s and the pair within [durationMs]. */
    fun clamp(fadeInMs: Long, fadeOutMs: Long, durationMs: Long, changedIn: Boolean = true): Pair<Long, Long> {
        val cap = maxFadeMs(durationMs)
        var fi = fadeInMs.coerceIn(0L, cap)
        var fo = fadeOutMs.coerceIn(0L, cap)
        if (fi + fo > durationMs) {
            if (changedIn) fo = (durationMs - fi).coerceAtLeast(0L) else fi = (durationMs - fo).coerceAtLeast(0L)
        }
        return fi to fo
    }

    /** "m:ss.t", for example 0:01.3. */
    fun clock(ms: Long): String {
        val tenths = (ms.coerceAtLeast(0L) / 100L)
        val m = tenths / 600L
        val s = (tenths / 10L) % 60L
        return "$m:${s.toString().padStart(2, '0')}.${tenths % 10L}"
    }
}

fun AudioLayer.fadeGainAt(localMs: Long): Float =
    AudioFade.gain(localMs, timelineDurationMs, fadeInMs, fadeOutMs)

/** New trim range (source ms), kept inside the file and at least [AudioFade.MIN_TRIM_MS] long; fades follow the new length. */
fun AudioLayer.withTrim(startMs: Long, endMs: Long): AudioLayer {
    val src = sourceDurationMs.coerceAtLeast(AudioFade.MIN_TRIM_MS)
    val s = startMs.coerceIn(0L, src - AudioFade.MIN_TRIM_MS)
    val e = endMs.coerceIn(s + AudioFade.MIN_TRIM_MS, src)
    val next = copy(trimStartMs = s, trimEndMs = e)
    val (fi, fo) = AudioFade.clamp(fadeInMs, fadeOutMs, next.timelineDurationMs)
    return next.copy(fadeInMs = fi, fadeOutMs = fo)
}

fun AudioLayer.withFades(inMs: Long, outMs: Long, changedIn: Boolean): AudioLayer {
    val (fi, fo) = AudioFade.clamp(inMs, outMs, timelineDurationMs, changedIn)
    return copy(fadeInMs = fi, fadeOutMs = fo)
}
