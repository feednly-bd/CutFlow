package com.example.model

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The selection handles and their maths - a port of the photo editor's transform_geometry.dart, so a layer is
 * selected, resized and rotated exactly like there. Pure Kotlin (no Compose) so it is unit-testable.
 *
 * Handles: the four sides (Top / Left / Right / Bottom), ONE resize corner (Bottom-Right) and the Rotation handle
 * below the box. The other three corners carry no handle.
 */
enum class TransformHandle(val hx: Int, val hy: Int) {
    TOP(0, -1), LEFT(-1, 0), RIGHT(1, 0), BOTTOM(0, 1), BOTTOM_RIGHT(1, 1), ROTATE(0, 0);

    val isRotate: Boolean get() = this == ROTATE

    companion object {
        val sides = listOf(TOP, BOTTOM, LEFT, RIGHT)
    }
}

/** A point in stage pixels. */
data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    fun distanceTo(o: Pt): Float = sqrt((x - o.x) * (x - o.x) + (y - o.y) * (y - o.y))
}

object TransformMetrics {
    /** Distance (screen px) between the bottom edge and the rotation handle. */
    const val ROTATE_OFFSET_PX = 30f
    /** Largest radius (screen px) around a handle that still counts as a touch on it. */
    const val TOUCH_PX = 24f
    /** Visual sizes (radius, screen px). */
    const val SIDE_HANDLE_RADIUS = 4f
    const val CORNER_HANDLE_RADIUS = 5f
    const val ROTATE_KNOB_RADIUS = 8.5f
}

/** A rotated rectangle on the stage: [cx] / [cy] centre, [w] / [h] size (px), [rotation] radians, clockwise. */
data class TransformBox(val cx: Float, val cy: Float, val w: Float, val h: Float, val rotation: Float) {
    private fun rot(x: Float, y: Float, a: Float): Pt {
        val c = cos(a); val s = sin(a)
        return Pt(x * c - y * s, x * s + y * c)
    }

    fun toWorld(lx: Float, ly: Float): Pt = rot(lx, ly, rotation).let { Pt(cx + it.x, cy + it.y) }
    fun toLocal(p: Pt): Pt = rot(p.x - cx, p.y - cy, -rotation)

    /** Point on the box at fractions [fx] / [fy] (-1..1) of its half size. */
    fun pointAt(fx: Float, fy: Float): Pt = toWorld(fx * w / 2f, fy * h / 2f)
    fun pointOf(h: TransformHandle): Pt = pointAt(h.hx.toFloat(), h.hy.toFloat())

    /** Position of the rotation handle, [dist] px below the bottom edge. */
    fun rotateHandlePoint(dist: Float): Pt = toWorld(0f, h / 2f + dist)

    /**
     * Touch radius of a handle in px for a screen with [density] px per dp: the photo editor's
     * clamp(shortSide * 0.45, 12, 24) logical px - smaller on tiny boxes so they can still be dragged.
     */
    fun touchRadiusPx(density: Float): Float =
        (min(w, h) / density * 0.45f).coerceIn(12f, TransformMetrics.TOUCH_PX) * density

    /** The rotation handle gets at least 20 px of touch area. */
    fun rotateTouchRadiusPx(density: Float): Float = max(touchRadiusPx(density), 20f * density)
}

/**
 * The box after dragging [h] to the stage point [p], keeping the width / height ratio (a layer has ONE scale).
 * The opposite side / corner never moves; a side handle grows the box from the opposite side and keeps it centred
 * on the other axis. [minFactor] / [maxFactor] limit the size change (1 = unchanged).
 */
fun resizeBox(
    box: TransformBox,
    h: TransformHandle,
    p: Pt,
    minSide: Float = 6f,
    minFactor: Float = 0f,
    maxFactor: Float = Float.POSITIVE_INFINITY
): TransformBox {
    val q = box.toLocal(p)
    val hx = h.hx
    val hy = h.hy
    val w0 = max(box.w, 1e-6f)
    val h0 = max(box.h, 1e-6f)
    val left0 = -w0 / 2f
    val right0 = w0 / 2f
    val top0 = -h0 / 2f
    val bottom0 = h0 / 2f
    val fixedX = if (hx < 0) right0 else left0
    val fixedY = if (hy < 0) bottom0 else top0
    val wantW = if (hx != 0) (q.x - fixedX) * hx / w0 else 0f
    val wantH = if (hy != 0) (q.y - fixedY) * hy / h0 else 0f
    var s = max(wantW, wantH)
    val sMin = max(minSide / min(w0, h0), minFactor)
    val sMax = max(sMin, maxFactor)
    s = s.coerceIn(sMin, sMax)
    val nw = w0 * s
    val nh = h0 * s
    val left = if (hx < 0) right0 - nw else if (hx > 0) left0 else -nw / 2f
    val top = if (hy < 0) bottom0 - nh else if (hy > 0) top0 else -nh / 2f
    val c = box.toWorld(left + nw / 2f, top + nh / 2f)
    return TransformBox(c.x, c.y, nw, nh, box.rotation)
}

/**
 * Dragging a TEXT box's left / right handle: only the box WIDTH changes (the text reflows into
 * fewer / more lines at the same font size), never the layer scale. The opposite edge stays put,
 * so the centre shifts by [centerShift] stage px. Returns null for any other handle.
 */
data class TextBoxDrag(val widthPx: Float, val centerShift: Pt)

fun textBoxDrag(
    box: TransformBox,
    h: TransformHandle,
    p: Pt,
    minWidthPx: Float,
    maxWidthPx: Float
): TextBoxDrag? {
    if (h != TransformHandle.LEFT && h != TransformHandle.RIGHT) return null
    val q = box.toLocal(p)
    val fixedX = if (h.hx < 0) box.w / 2f else -box.w / 2f
    val width = ((q.x - fixedX) * h.hx).coerceIn(minWidthPx, maxOf(minWidthPx, maxWidthPx))
    val centerLocalX = fixedX + h.hx * width / 2f
    val c = box.toWorld(centerLocalX, 0f)
    return TextBoxDrag(width, Pt(c.x - box.cx, c.y - box.cy))
}

/** Wraps an angle into (-pi, pi]. */
fun wrapAngle(a: Float): Float = atan2(sin(a), cos(a))

/**
 * Rotation (radians) the box needs so its rotation handle (below the box) points at [p]. Snaps to 45 degree steps
 * when within [snapDeg].
 */
fun rotationFor(box: TransformBox, p: Pt, snap: Boolean = true, snapDeg: Float = 3f): Float {
    val dx = p.x - box.cx
    val dy = p.y - box.cy
    if (sqrt(dx * dx + dy * dy) < 1e-6f) return box.rotation
    var a = wrapAngle(atan2(dy, dx) - (PI / 2).toFloat())
    if (snap) {
        val step = (PI / 4).toFloat()
        val n = round(a / step) * step
        if (kotlin.math.abs(a - n) < snapDeg * PI.toFloat() / 180f) a = wrapAngle(n)
    }
    return a
}
