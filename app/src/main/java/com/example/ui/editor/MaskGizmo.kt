package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import com.example.media.MaskGeometry
import com.example.media.MaskHandle
import com.example.media.MaskHandles
import com.example.model.MaskParams
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val GizmoYellow = Color(0xFFFFD60A)

/**
 * Where a layer's box sits on the stage: its size in stage px, where its centre is and how it is scaled / flipped /
 * turned. The mask handles are drawn and hit-tested with this, in the WORKSPACE on top of everything, so they can
 * always be touched: not clipped by the layer, not covered by other layers, not lost outside the canvas.
 */
internal data class MaskEditFrame(
    val mask: MaskParams,
    val boxW: Float,
    val boxH: Float,
    val centerX: Float,
    val centerY: Float,
    /** Signed (a flip makes it negative), like the layer's graphicsLayer. */
    val scaleX: Float,
    val scaleY: Float,
    val rotationDeg: Float
) {
    /** Box pixels (0,0 = top-left of the layer box) -> stage pixels. */
    fun toStage(x: Float, y: Float): Offset {
        val a = Math.toRadians(rotationDeg.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val dx = (x - boxW / 2f) * scaleX
        val dy = (y - boxH / 2f) * scaleY
        return Offset(dx * c - dy * s + centerX, dx * s + dy * c + centerY)
    }

    /** Stage pixels -> box pixels (null when the layer is scaled to nothing). */
    fun toBox(x: Float, y: Float): Offset? {
        if (scaleX == 0f || scaleY == 0f) return null
        val a = Math.toRadians(rotationDeg.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val dx = x - centerX
        val dy = y - centerY
        val rx = dx * c + dy * s
        val ry = -dx * s + dy * c
        return Offset(rx / scaleX + boxW / 2f, ry / scaleY + boxH / 2f)
    }

    /** How many box pixels one stage pixel is (handles keep their on-screen size however the layer is scaled). */
    val boxPxPerStagePx: Float get() = 1f / ((abs(scaleX) + abs(scaleY)) / 2f).coerceAtLeast(0.05f)

    fun androidMatrix(): android.graphics.Matrix = android.graphics.Matrix().apply {
        postTranslate(-boxW / 2f, -boxH / 2f)
        postScale(scaleX, scaleY)
        postRotate(rotationDeg)
        postTranslate(centerX, centerY)
    }
}

/** Reports the frame of the layer being masked up to the workspace, where the gizmo is drawn. Draws nothing itself. */
@Composable
internal fun MaskFrameReporter(frame: MaskEditFrame, onFrame: (MaskEditFrame?) -> Unit) {
    val latest by rememberUpdatedState(onFrame)
    SideEffect { latest(frame) }
    DisposableEffect(Unit) { onDispose { latest(null) } }
}

private const val GAP_DP = 26f
private const val GRAB_DP = 34f

/**
 * The on-screen Mask handles. It fills the whole workspace and sits on top of every layer while the Mask tool is open:
 *
 *  - touch anywhere (or the centre ring) and drag -> moves the mask to any place
 *  - yellow dot                                   -> turn in the screen plane
 *  - double-chevron handle                        -> Feather: pull away from the shape for a softer edge
 *  - yellow square (corner)                       -> resize
 *
 * The touch is taken the moment the finger lands (no waiting for a "drag" threshold), the nearest handle within a
 * generous grab radius wins, and every touch inside the workspace belongs to the mask: no other layer can steal it.
 * [originX] / [originY] = where the stage starts inside this box; [density] = pixels of the screen per dp.
 */
@Composable
internal fun MaskWorkspaceGizmo(
    frame: MaskEditFrame,
    originX: Float,
    originY: Float,
    density: Float,
    onChange: (MaskParams) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestFrame by rememberUpdatedState(frame)
    val latestOrigin by rememberUpdatedState(Offset(originX, originY))
    val latestChange by rememberUpdatedState(onChange)

    Canvas(
        modifier = modifier.pointerInput(density) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val f0 = latestFrame
                val o0 = latestOrigin
                val start = f0.toBox(down.position.x - o0.x, down.position.y - o0.y) ?: return@awaitEachGesture
                val dpPx0 = density * f0.boxPxPerStagePx
                // Move (anywhere), Feather, turn and resize. No 3D.
                var active = MaskHandles.hit(
                    f0.mask, f0.boxW, f0.boxH, start.x, start.y, GAP_DP * dpPx0, radius = GRAB_DP * dpPx0
                ).let { if (it == MaskHandle.TILT) MaskHandle.MOVE else it }
                down.consume()
                var prev = start
                while (true) {
                    val event = awaitPointerEvent()
                    val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) { ch.consume(); break }
                    val f = latestFrame
                    val o = latestOrigin
                    val p = f.toBox(ch.position.x - o.x, ch.position.y - o.y)
                    if (p != null && ch.positionChanged()) {
                        val dpPx = density * f.boxPxPerStagePx
                        latestChange(
                            MaskHandles.drag(
                                f.mask, active, f.boxW, f.boxH, p.x, p.y, p.x - prev.x, p.y - prev.y, GAP_DP * dpPx
                            )
                        )
                        prev = p
                    }
                    ch.consume()
                }
            }
        }
    ) {
        val f = frame
        val mask = f.mask
        val dpPx = density * f.boxPxPerStagePx
        val gap = GAP_DP * dpPx
        val origin = Offset(originX, originY)
        val line = 1.5f * density

        val m = f.androidMatrix().apply { postTranslate(originX, originY) }
        val outline = MaskGeometry.buildPath(mask, f.boxW, f.boxH).also { it.transform(m) }.asComposePath()
        drawPath(outline, GizmoYellow, style = Stroke(width = line))

        val c = f.toStage(f.boxW * mask.centerX, f.boxH * mask.centerY) + origin
        val pts = MaskHandles.boxPoints(mask, f.boxW, f.boxH, gap)
            .mapValues { (_, p) -> f.toStage(p[0], p[1]) + origin }

        // Feather handle (double chevron): pull it away from the shape for a softer edge, back in for a sharp one.
        pts[MaskHandle.FEATHER]?.let { o ->
            drawLine(
                Color.White.copy(alpha = 0.55f), c, o, strokeWidth = 1f * density,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * density, 4f * density))
            )
            drawDisc(o, 12f * density, Color.White, Color.Black.copy(alpha = 0.55f), density)
            val ang = Math.toDegrees(kotlin.math.atan2((o.y - c.y).toDouble(), (o.x - c.x).toDouble())).toFloat()
            drawChevrons(o, 5f * density, ang, Color.White, 1.8f * density)
        }
        pts[MaskHandle.ROTATE]?.let { o ->
            drawDisc(o, 8f * density, GizmoYellow, Color.Black.copy(alpha = 0.35f), density)
        }
        pts[MaskHandle.SIZE]?.let { o ->
            drawRect(
                GizmoYellow, topLeft = Offset(o.x - 6f * density, o.y - 6f * density),
                size = androidx.compose.ui.geometry.Size(12f * density, 12f * density)
            )
        }
        // Centre ring.
        drawCircle(GizmoYellow, 7f * density, c, style = Stroke(width = 2f * density))
    }
}

private fun DrawScope.drawDisc(c: Offset, r: Float, fill: Color, back: Color, dpPx: Float) {
    drawCircle(back, r, c)
    drawCircle(fill, r, c, style = Stroke(width = 1.5f * dpPx))
}

/** Two stacked ">" marks pointing along [angleDeg] (0 = right). */
private fun DrawScope.drawChevrons(c: Offset, s: Float, angleDeg: Float, color: Color, stroke: Float) {
    val a = Math.toRadians(angleDeg.toDouble())
    val ux = cos(a).toFloat(); val uy = sin(a).toFloat()      // direction of travel
    val vx = -uy; val vy = ux                                  // across
    for (k in intArrayOf(-1, 1)) {
        val base = Offset(c.x + ux * k * s * 0.55f, c.y + uy * k * s * 0.55f)
        val tip = Offset(base.x + ux * s * 0.6f, base.y + uy * s * 0.6f)
        drawLine(color, Offset(base.x + vx * s, base.y + vy * s), tip, stroke, StrokeCap.Round)
        drawLine(color, Offset(base.x - vx * s, base.y - vy * s), tip, stroke, StrokeCap.Round)
    }
}
