package com.example.model

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Manual brush Background Eraser, like a photo editor's eraser: the user rubs
 * a finger / brush over the picture and ONLY the brushed area is erased.
 * There is no colour selection and no colour matching - the alpha under the
 * brush is removed exactly where the brush passes, so the main object is
 * damaged only if the user actually brushes over it. A small brush, zoom and
 * undo are what make the edge precise.
 *
 * Pure Kotlin and offline: it works on the alpha mask (1 = keep, 0 = erased)
 * that the existing apply flow writes into the transparent PNG.
 */
object BackgroundRemoval {

    /** Starting alpha mask from the picture's own alpha channel. */
    fun initialAlpha(pixels: IntArray): FloatArray =
        FloatArray(pixels.size) { ((pixels[it] ushr 24) and 0xFF) / 255f }

    /**
     * One soft-edged brush stamp at ([centerX], [centerY]) in bitmap pixels.
     * Inside [radiusPx] minus the feather the alpha is fully erased; across the
     * feather ring it ramps smoothly back to untouched, so the erased edge is
     * anti-aliased instead of a hard, jagged circle. Mutates [alpha] in place
     * and returns the dirty rectangle (left, top, right, bottom; right/bottom
     * exclusive) the caller must redraw, or null when the stamp misses the
     * picture entirely.
     */
    fun stamp(
        alpha: FloatArray, width: Int, height: Int,
        centerX: Float, centerY: Float, radiusPx: Float,
        featherFraction: Float = 0.18f
    ): IntArray? {
        if (width <= 0 || height <= 0 || alpha.size < width * height) return null
        val r = max(0.5f, radiusPx)
        val feather = (r * featherFraction.coerceIn(0f, 0.9f)).coerceAtLeast(0.75f)
        val inner = max(0f, r - feather)
        val left = max(0, floor(centerX - r).toInt())
        val top = max(0, floor(centerY - r).toInt())
        val right = min(width, ceil(centerX + r).toInt() + 1)
        val bottom = min(height, ceil(centerY + r).toInt() + 1)
        if (left >= right || top >= bottom) return null
        val inner2 = inner * inner
        val r2 = r * r
        for (y in top until bottom) {
            val dy = y + 0.5f - centerY
            val row = y * width
            for (x in left until right) {
                val dx = x + 0.5f - centerX
                val d2 = dx * dx + dy * dy
                if (d2 >= r2) continue
                val i = row + x
                if (d2 <= inner2) {
                    alpha[i] = 0f
                } else {
                    // Smoothstep keep-factor across the feather ring.
                    val t = ((sqrt(d2) - inner) / feather).coerceIn(0f, 1f)
                    val keep = t * t * (3f - 2f * t)
                    if (keep < alpha[i]) alpha[i] = keep
                }
            }
        }
        return intArrayOf(left, top, right, bottom)
    }

    /**
     * Erases along the straight segment from ([x0], [y0]) to ([x1], [y1]) by
     * stamping at most a quarter radius apart, so a fast finger stroke has no
     * gaps or dotted circles. Returns the union dirty rectangle, or null when
     * the whole segment misses the picture.
     */
    fun eraseSegment(
        alpha: FloatArray, width: Int, height: Int,
        x0: Float, y0: Float, x1: Float, y1: Float, radiusPx: Float,
        featherFraction: Float = 0.18f
    ): IntArray? {
        val r = max(0.5f, radiusPx)
        val dist = hypot(x1 - x0, y1 - y0)
        val steps = max(1, ceil(dist / (r * 0.25f)).toInt())
        var dirty: IntArray? = null
        for (s in 0..steps) {
            val t = s.toFloat() / steps
            val d = stamp(
                alpha, width, height,
                x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, r, featherFraction
            ) ?: continue
            dirty = if (dirty == null) d else intArrayOf(
                min(dirty[0], d[0]), min(dirty[1], d[1]),
                max(dirty[2], d[2]), max(dirty[3], d[3])
            )
        }
        return dirty
    }
}
