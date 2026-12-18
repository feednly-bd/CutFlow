package com.example.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Axis-aligned rectangle in stage pixels. Kept independent of Compose so the snapping maths is unit-testable. */
data class GuideRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun shifted(dx: Float, dy: Float) = GuideRect(left + dx, top + dy, right + dx, bottom + dy)

    companion object {
        /** Bounding box of a [width] x [height] box centred on ([cx], [cy]) rotated by [rotationDeg]. */
        fun ofRotated(cx: Float, cy: Float, width: Float, height: Float, rotationDeg: Float): GuideRect {
            val r = Math.toRadians(rotationDeg.toDouble())
            val c = abs(cos(r)).toFloat()
            val s = abs(sin(r)).toFloat()
            val w = width * c + height * s
            val h = width * s + height * c
            return GuideRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        }
    }
}

/**
 * One guide line to draw: a vertical line at x = [pos] / a horizontal one at y = [pos], running across the WHOLE
 * canvas from [from] to [to] (like the photo editor).
 */
data class GuideLine(val vertical: Boolean, val pos: Float, val from: Float, val to: Float)

data class SmartGuideResult(val dx: Float, val dy: Float, val lines: List<GuideLine>) {
    companion object {
        val NONE = SmartGuideResult(0f, 0f, emptyList())
    }
}

/**
 * Alignment & Center guides - the same system as the photo editor (`snapBox`).
 *
 * While a layer is moved with one finger, its left / centre / right (and top / centre / bottom) are matched against
 * the canvas edges + centre lines and against the left / centre / right (top / centre / bottom) of every other
 * layer. The closest match within [threshold] pulls the layer onto it, and every target line the layer then touches
 * is drawn across the whole canvas. Guides are an editing aid only; they are never part of the exported frames.
 */
object SmartGuides {
    private const val EPS = 0.01f

    /** Screen pixels at which a guide grabs a layer (the photo editor's kSnapScreenPx). */
    const val SNAP_SCREEN_PX = 6f

    /**
     * @param moving    where the layer is RIGHT NOW (already includes the finger movement, before any snap)
     * @param others    bounds of the other visible layers
     * @param threshold snap distance in stage px
     * @param snap      false only reports the guides; true also returns the snap shift
     */
    fun compute(
        moving: GuideRect,
        canvasWidth: Float,
        canvasHeight: Float,
        others: List<GuideRect>,
        threshold: Float,
        snap: Boolean = true
    ): SmartGuideResult {
        if (canvasWidth <= 0f || canvasHeight <= 0f) return SmartGuideResult.NONE

        val xs = arrayListOf(0f, canvasWidth / 2f, canvasWidth)
        val ys = arrayListOf(0f, canvasHeight / 2f, canvasHeight)
        for (o in others) {
            xs.addAll(listOf(o.left, o.centerX, o.right))
            ys.addAll(listOf(o.top, o.centerY, o.bottom))
        }
        val mineX = listOf(moving.left, moving.centerX, moving.right)
        val mineY = listOf(moving.top, moving.centerY, moving.bottom)

        var bestX: Float? = null
        var bestY: Float? = null
        var dx = 0f
        var dy = 0f
        var bx = threshold + 1f
        var by = threshold + 1f
        for (m in mineX) for (t in xs) {
            val d = t - m
            if (abs(d) <= threshold && abs(d) < bx) { bx = abs(d); dx = d; bestX = t }
        }
        for (m in mineY) for (t in ys) {
            val d = t - m
            if (abs(d) <= threshold && abs(d) < by) { by = abs(d); dy = d; bestY = t }
        }

        // Every target line the shifted layer now touches is drawn, so several aligned edges show together.
        val shifted = moving.shifted(if (bestX == null) 0f else dx, if (bestY == null) 0f else dy)
        val lines = ArrayList<GuideLine>()
        if (bestX != null) {
            val seen = sortedSetOf<Float>()
            for (m in listOf(shifted.left, shifted.centerX, shifted.right)) for (t in xs) if (abs(t - m) <= EPS) seen.add(t)
            seen.forEach { lines.add(GuideLine(vertical = true, pos = it, from = 0f, to = canvasHeight)) }
        }
        if (bestY != null) {
            val seen = sortedSetOf<Float>()
            for (m in listOf(shifted.top, shifted.centerY, shifted.bottom)) for (t in ys) if (abs(t - m) <= EPS) seen.add(t)
            seen.forEach { lines.add(GuideLine(vertical = false, pos = it, from = 0f, to = canvasWidth)) }
        }
        return SmartGuideResult(if (snap && bestX != null) dx else 0f, if (snap && bestY != null) dy else 0f, lines)
    }
}
