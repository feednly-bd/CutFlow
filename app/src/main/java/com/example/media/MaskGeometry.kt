package com.example.media

import android.graphics.BlurMaskFilter
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.example.model.MaskParams
import com.example.model.MaskShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The ONE place that decides what a Mask looks like. The live preview and the export both call it, so what the user
 * sees while dragging the mask is exactly what is burned into the exported video.
 *
 * Order: shape -> 3D tilt (X, Y) -> turn in the screen plane -> move to (centerX, centerY) -> feather -> invert.
 */
object MaskGeometry {

    /** Mask "radius" in px: the base size every shape is built from. */
    fun radius(mask: MaskParams, w: Float, h: Float): Float = min(w, h) * 0.46f * mask.scale

    /**
     * How far (px) the Feather handle sits from the shape's edge = how far the fade reaches on each side of it.
     * At full feather this is the longer side of the box, so the fade can run from one end of the picture to the other.
     */
    fun featherReach(mask: MaskParams, w: Float, h: Float): Float =
        mask.featherAmount.coerceIn(0f, 1f) * max(w, h)

    /**
     * Blur radius (px) of the soft edge. 0 = hard edge. A Gaussian edge is ~98% faded after about 1.15 x radius, so the
     * radius is the reach divided by that: the handle then marks where the fade ends.
     */
    fun featherPx(mask: MaskParams, w: Float, h: Float): Float = featherReach(mask, w, h) / 1.15f

    /** Corner radius in px of a picture [visW] x [visH] px big. [radius] 0..1 = share of half the shorter side. */
    fun cornerRadiusPx(radius: Float, visW: Float, visH: Float): Float =
        radius.coerceIn(0f, 1f) * min(visW, visH) / 2f

    /**
     * Rounds the corners of the picture drawn into [canvas] (inside a saveLayer): everything outside the rounded
     * rectangle [rect] is erased. Used by the export; the preview clips with the same rectangle.
     */
    fun roundCorners(canvas: Canvas, radius: Float, rect: RectF) {
        val r = cornerRadiusPx(radius, rect.width(), rect.height())
        if (r <= 0.5f) return
        val keep = Path().apply {
            addRoundRect(rect, r, r, Path.Direction.CW)
            fillType = Path.FillType.INVERSE_WINDING
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }
        canvas.drawPath(keep, paint)
    }

    /** The shape's outline in box pixels (0,0 = top-left of the w x h box), with tilt / turn / position applied. */
    fun buildPath(mask: MaskParams, w: Float, h: Float, cornerPx: Float = 24f): Path {
        val path = Path()
        if (mask.shape == MaskShape.NONE) {
            path.addRect(RectF(0f, 0f, w, h), Path.Direction.CW)
            return path
        }
        val r = radius(mask, w, h)
        val big = 3f * max(w, h) // "infinite" for Linear / Mirror: always reaches past the box, even when turned
        when (mask.shape) {
            MaskShape.CIRCLE -> path.addOval(RectF(-r, -r, r, r), Path.Direction.CW)
            MaskShape.RECTANGLE -> path.addRoundRect(
                RectF(-r * 1.1f, -r * 0.75f, r * 1.1f, r * 0.75f), cornerPx, cornerPx, Path.Direction.CW
            )
            // Everything above the line through the centre (what the old Linear mask kept).
            MaskShape.LINEAR -> path.addRect(RectF(-big, -big, big, 0f), Path.Direction.CW)
            MaskShape.MIRROR -> path.addRect(RectF(-big, -r * 0.6f, big, r * 0.6f), Path.Direction.CW)
            MaskShape.HEART -> {
                path.moveTo(0f, r * 0.85f)
                path.cubicTo(-r * 1.3f, r * 0.1f, -r * 0.8f, -r * 0.9f, 0f, -r * 0.3f)
                path.cubicTo(r * 0.8f, -r * 0.9f, r * 1.3f, r * 0.1f, 0f, r * 0.85f)
                path.close()
            }
            MaskShape.STAR -> {
                for (i in 0 until 10) {
                    val a = -PI / 2.0 + i * PI / 5.0
                    val rad = if (i % 2 == 0) r else r * 0.44f
                    val px = (rad * cos(a)).toFloat()
                    val py = (rad * sin(a)).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
            }
            MaskShape.NONE -> Unit
        }
        path.transform(placement(mask, w, h))
        return path
    }

    /** Local (shape-centred) coordinates -> box pixels. Public so the on-screen handles sit exactly on the shape. */
    fun placement(mask: MaskParams, w: Float, h: Float): Matrix {
        val m = Matrix()
        val tx = mask.tiltX.coerceIn(-MaskParams.MAX_TILT, MaskParams.MAX_TILT)
        val ty = mask.tiltY.coerceIn(-MaskParams.MAX_TILT, MaskParams.MAX_TILT)
        if (tx != 0f || ty != 0f) {
            val cam = Camera()
            // Camera.setLocation z is in "inches" (72 px each): a distance that scales with the box keeps the
            // perspective identical in the small preview and the full-size export.
            cam.setLocation(0f, 0f, -(4f * max(w, h)) / 72f)
            cam.rotateX(-tx)
            cam.rotateY(ty)
            cam.getMatrix(m)
        }
        m.postRotate(mask.rotation)
        m.postTranslate(w * mask.centerX, h * mask.centerY)
        return m
    }

    /**
     * The area the mask REMOVES from the layer, as a path in box pixels.
     *  - Hide inside  (inverted)    -> the shape itself.
     *  - Hide outside (not inverted) -> everything except the shape.
     *
     * Both cases are then erased with DST_OUT. That blend only changes pixels the drawn geometry (plus its blur) touches
     * and leaves the rest alone, so "everything except the shape" has to be a real, box-covering path: with the old
     * DST_IN on the shape itself, pixels beyond the blur stayed fully visible and the soft edge never ramped properly.
     */
    fun removedPath(mask: MaskParams, w: Float, h: Float, cornerPx: Float = 24f): Path {
        val shape = buildPath(mask, w, h, cornerPx)
        if (mask.inverted) return shape
        val m = max(w, h)
        val outside = Path()
        outside.addRect(RectF(-4f * m, -4f * m, 5f * m, 5f * m), Path.Direction.CW)
        val ok = runCatching { outside.op(shape, Path.Op.DIFFERENCE) }.getOrDefault(false)
        if (ok) return outside
        // Boolean op failed (degenerate path): the shape's inverse fill covers the same area.
        return Path(shape).apply { fillType = Path.FillType.INVERSE_WINDING }
    }

    /** A paint that erases ([removedPath]) with a soft edge of [featherPx]. 0 = hard edge. */
    fun newPaint(mask: MaskParams, w: Float, h: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        val f = featherPx(mask, w, h)
        if (f >= 0.5f) maskFilter = BlurMaskFilter(f, BlurMaskFilter.Blur.NORMAL)
    }

    /**
     * Cuts the layer that was just drawn into [canvas] (it must be inside a saveLayer / offscreen layer, or be an
     * opaque-black mask picture). Does nothing for [MaskShape.NONE].
     */
    fun apply(canvas: Canvas, mask: MaskParams, w: Float, h: Float, cornerPx: Float = 24f) {
        if (mask.shape == MaskShape.NONE) return
        canvas.drawPath(removedPath(mask, w, h, cornerPx), newPaint(mask, w, h))
    }
}

/** The on-screen handles of a mask (what the user drags). */
enum class MaskHandle { MOVE, FEATHER, ROTATE, SIZE, TILT }

/** Handle placement and drag maths. All positions are box pixels; the gizmo uses the very same [MaskGeometry.placement]. */
object MaskHandles {
    /** Half width / half height of each shape, in units of the mask radius. */
    fun extent(shape: MaskShape): Pair<Float, Float> = when (shape) {
        MaskShape.CIRCLE -> 1f to 1f
        MaskShape.RECTANGLE -> 1.1f to 0.75f
        MaskShape.LINEAR -> 0.8f to 0f      // the edge itself: no height, so no Size handle
        MaskShape.MIRROR -> 0.8f to 0.6f
        MaskShape.HEART -> 1f to 0.85f
        MaskShape.STAR -> 1f to 1f
        MaskShape.NONE -> 0f to 0f
    }

    fun hasSizeHandle(shape: MaskShape) = shape != MaskShape.NONE && shape != MaskShape.LINEAR

    /** Handle positions in shape-local pixels (0,0 = centre, before tilt / turn / move). */
    fun localPoints(mask: MaskParams, w: Float, h: Float, gap: Float): Map<MaskHandle, FloatArray> {
        val r = MaskGeometry.radius(mask, w, h)
        val (xm, em) = extent(mask.shape)
        val f = MaskGeometry.featherReach(mask, w, h)
        val pts = mutableMapOf(
            MaskHandle.FEATHER to floatArrayOf(0f, em * r + gap + f),
            MaskHandle.ROTATE to floatArrayOf(xm * r + gap, 0f)
        )
        if (hasSizeHandle(mask.shape)) pts[MaskHandle.SIZE] = floatArrayOf(xm * r, em * r)
        return pts
    }

    /** Handle positions in box pixels, tilt and turn included. */
    fun boxPoints(mask: MaskParams, w: Float, h: Float, gap: Float): Map<MaskHandle, FloatArray> {
        val m = MaskGeometry.placement(mask, w, h)
        return localPoints(mask, w, h, gap).mapValues { (_, p) -> p.copyOf().also { m.mapPoints(it) } }
    }

    /** The handle under the touch at ([x], [y]), or [MaskHandle.MOVE] when none is (so a drag anywhere moves the mask). */
    fun hit(mask: MaskParams, w: Float, h: Float, x: Float, y: Float, gap: Float, radius: Float): MaskHandle {
        if (mask.shape == MaskShape.NONE) return MaskHandle.MOVE
        var best = MaskHandle.MOVE
        var bestD = radius
        for ((handle, p) in boxPoints(mask, w, h, gap)) {
            val d = kotlin.math.hypot(p[0] - x, p[1] - y)
            if (d <= bestD) { bestD = d; best = handle }
        }
        return best
    }

    /**
     * The mask after dragging [handle]: finger now at ([x], [y]), moved by ([dx], [dy]) since the last event.
     * Feather and Size are solved in the shape's own (un-tilted) plane, so they stay exact while it is turned in 3D.
     */
    fun drag(mask: MaskParams, handle: MaskHandle, w: Float, h: Float, x: Float, y: Float, dx: Float, dy: Float, gap: Float): MaskParams {
        val p = MaskGeometry.placement(mask, w, h)
        val inv = Matrix()
        val local = floatArrayOf(x, y)
        if (p.invert(inv)) inv.mapPoints(local)
        val r0 = min(w, h)
        val (xm, em) = extent(mask.shape)
        return when (handle) {
            MaskHandle.MOVE -> mask.copy(
                centerX = (mask.centerX + dx / w).coerceIn(-0.25f, 1.25f),
                centerY = (mask.centerY + dy / h).coerceIn(-0.25f, 1.25f)
            )
            MaskHandle.FEATHER -> {
                val fPx = (local[1] - em * MaskGeometry.radius(mask, w, h) - gap).coerceAtLeast(0f)
                mask.copy(featherAmount = (fPx / max(w, h)).coerceIn(0f, 1f))
            }
            MaskHandle.SIZE -> {
                val d = kotlin.math.hypot(local[0], local[1])
                val d1 = kotlin.math.hypot(xm, em) * 0.46f * r0
                if (d1 <= 0f) mask else mask.copy(scale = (d / d1).coerceIn(MaskParams.MIN_SCALE, MaskParams.MAX_SCALE))
            }
            MaskHandle.ROTATE -> {
                val cx = w * mask.centerX
                val cy = h * mask.centerY
                val deg = Math.toDegrees(kotlin.math.atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat()
                // Continuous: never jumps across +-180, so a keyframed turn always takes the short way round.
                var delta = (deg - mask.rotation) % 360f
                if (delta > 180f) delta -= 360f else if (delta < -180f) delta += 360f
                mask.copy(rotation = mask.rotation + delta)
            }
            MaskHandle.TILT -> mask.copy(
                tiltY = (mask.tiltY + dx * 0.3f).coerceIn(-MaskParams.MAX_TILT, MaskParams.MAX_TILT),
                tiltX = (mask.tiltX - dy * 0.3f).coerceIn(-MaskParams.MAX_TILT, MaskParams.MAX_TILT)
            )
        }
    }
}
