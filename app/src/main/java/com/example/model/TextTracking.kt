package com.example.model

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Motion tracking for text (Tracking tool): follow a chosen object through the video
 * so the text moves with it. Pure maths here (template matching on small grayscale
 * frames + canvas mapping), frame extraction in media/TextTracker, so the matching
 * can be unit-tested without Android.
 */

/** One small grayscale frame, values 0..255, row-major. */
class GrayFrame(val width: Int, val height: Int, val pixels: IntArray) {
    fun at(x: Int, y: Int): Int =
        pixels[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
}

/** The patch of picture around the tracked object, taken from the first frame. */
class TrackTemplate(val width: Int, val height: Int, val pixels: IntArray) {
    val mean: Float = if (pixels.isEmpty()) 0f else pixels.average().toFloat()

    companion object {
        /** Patch of [size] x [size] centred on ([cx], [cy]) of [frame] (clamped inside). */
        fun from(frame: GrayFrame, cx: Int, cy: Int, size: Int): TrackTemplate {
            val half = size / 2
            val px = IntArray(size * size)
            for (y in 0 until size) for (x in 0 until size) {
                px[y * size + x] = frame.at(cx - half + x, cy - half + y)
            }
            return TrackTemplate(size, size, px)
        }
    }
}

data class TrackMatch(val x: Int, val y: Int, val score: Float)

object TemplateMatcher {
    /**
     * Where [template] sits in [frame] now, searching around ([aroundX], [aroundY])
     * within [radiusX] / [radiusY] pixels. Mean-centred absolute difference, so a
     * brightness change does not lose the object. Coarse-to-fine: step 3, then refine
     * step 1 around the winner, which keeps a phone fast enough for a sample every
     * 100 ms. Score is the mean per-pixel difference (0 = identical).
     */
    fun find(
        frame: GrayFrame,
        template: TrackTemplate,
        aroundX: Int,
        aroundY: Int,
        radiusX: Int,
        radiusY: Int
    ): TrackMatch {
        var best = TrackMatch(aroundX, aroundY, Float.MAX_VALUE)
        var step = 3
        var cx = aroundX
        var cy = aroundY
        var rx = radiusX
        var ry = radiusY
        while (true) {
            var y = cy - ry
            while (y <= cy + ry) {
                var x = cx - rx
                while (x <= cx + rx) {
                    val score = scoreAt(frame, template, x, y)
                    if (score < best.score) best = TrackMatch(x, y, score)
                    x += step
                }
                y += step
            }
            if (step == 1) break
            step = 1
            cx = best.x
            cy = best.y
            rx = 3
            ry = 3
        }
        return best
    }

    private fun scoreAt(frame: GrayFrame, template: TrackTemplate, cx: Int, cy: Int): Float {
        val halfW = template.width / 2
        val halfH = template.height / 2
        // Candidate mean first (brightness invariance), sampled every other pixel.
        var sum = 0L
        var n = 0
        var ty = 0
        while (ty < template.height) {
            var tx = 0
            while (tx < template.width) {
                sum += frame.at(cx - halfW + tx, cy - halfH + ty)
                n++
                tx += 2
            }
            ty += 2
        }
        val mean = if (n == 0) 0f else sum.toFloat() / n
        var diff = 0f
        var count = 0
        ty = 0
        while (ty < template.height) {
            var tx = 0
            while (tx < template.width) {
                val a = frame.at(cx - halfW + tx, cy - halfH + ty) - mean
                val b = template.pixels[ty * template.width + tx] - template.mean
                diff += abs(a - b)
                count++
                tx += 2
            }
            ty += 2
        }
        return if (count == 0) Float.MAX_VALUE else diff / count
    }
}

/** Where a main clip's picture sits on the canvas, as canvas fractions. */
data class CanvasRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    /** Point inside the clip picture (0..1, 0..1) -> canvas fraction. */
    fun toCanvas(u: Float, v: Float): Pair<Float, Float> =
        (left + u * width) to (top + v * height)

    /** Canvas fraction -> point inside the clip picture (0..1, 0..1). */
    fun fromCanvas(x: Float, y: Float): Pair<Float, Float> =
        ((x - left) / width.coerceAtLeast(0.0001f)) to ((y - top) / height.coerceAtLeast(0.0001f))
}

/**
 * The rectangle a main clip fills on the canvas: Fit keeps the whole picture inside,
 * Fill covers the canvas and crops the overflow; then the clip's own scale / offset.
 * (Rotation is not accounted for — tracking a rotated clip follows its unrotated box.)
 */
fun clipRectInCanvas(
    canvasRatio: Float,
    clipRatio: Float,
    fill: Boolean,
    scale: Float,
    offsetX: Float,
    offsetY: Float
): CanvasRect {
    val rc = canvasRatio.coerceAtLeast(0.01f)
    val ri = clipRatio.coerceAtLeast(0.01f)
    var w: Float
    var h: Float
    if (!fill) {
        if (ri > rc) { w = 1f; h = rc / ri } else { h = 1f; w = ri / rc }
    } else {
        if (ri > rc) { h = 1f; w = ri / rc } else { w = 1f; h = rc / ri }
    }
    w *= scale
    h *= scale
    return CanvasRect(
        left = 0.5f + offsetX - w / 2f,
        top = 0.5f + offsetY - h / 2f,
        width = w,
        height = h
    )
}

/** Light smoothing so the text glides instead of jittering between samples. */
fun smoothTrackPoints(points: List<TextTrackPoint>): List<TextTrackPoint> {
    if (points.size < 3) return points
    return points.mapIndexed { i, p ->
        val prev = points[maxOf(0, i - 1)]
        val next = points[minOf(points.lastIndex, i + 1)]
        p.copy(
            offsetX = (prev.offsetX + 2f * p.offsetX + next.offsetX) / 4f,
            offsetY = (prev.offsetY + 2f * p.offsetY + next.offsetY) / 4f
        )
    }
}

/** Grayscale values of an ARGB pixel array (for the tracker and its tests). */
fun grayOf(argb: IntArray): IntArray = IntArray(argb.size) { i ->
    val c = argb[i]
    val r = (c shr 16) and 0xFF
    val g = (c shr 8) and 0xFF
    val b = c and 0xFF
    (0.299f * r + 0.587f * g + 0.114f * b).roundToInt()
}
