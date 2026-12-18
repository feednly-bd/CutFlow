package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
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
import com.example.media.MaskGeometry
import com.example.media.MaskHandle
import com.example.media.MaskHandles
import com.example.model.MaskParams
import com.example.model.MaskShape
import kotlin.math.cos
import kotlin.math.sin

private val GizmoYellow = Color(0xFFFFD60A)
private val GizmoGrey = Color(0xFFCFCFCF)

/**
 * The on-screen Mask handles, drawn over the layer the mask belongs to (it fills that layer's box).
 *
 *  - drag anywhere (or the centre ring)  -> moves the mask to any place on the screen
 *  - yellow dot                          -> turn in the screen plane
 *  - double-chevron handle               -> Feather: pull away from the shape for a softer edge
 *  - yellow square (corner)              -> resize
 *
 * [dpPx] = how many pixels of THIS box are one dp on screen (handles keep their size even when the layer is scaled).
 */
@Composable
internal fun MaskGizmo(
    mask: MaskParams,
    dpPx: Float,
    tiltMode: Boolean,
    onChange: (MaskParams) -> Unit,
    modifier: Modifier = Modifier
) {
    if (mask.shape == MaskShape.NONE) return
    val latestMask by rememberUpdatedState(mask)
    val latestChange by rememberUpdatedState(onChange)
    val latestTilt by rememberUpdatedState(tiltMode)
    val gap = 26f * dpPx

    Canvas(
        modifier = modifier.pointerInput(dpPx) {
            var active = MaskHandle.MOVE
            detectDragGestures(
                onDragStart = { p ->
                    // Move (anywhere), Feather (pull up / down), turn and resize. No 3D.
                    active = MaskHandles.hit(
                        latestMask, size.width.toFloat(), size.height.toFloat(), p.x, p.y, gap, radius = 30f * dpPx
                    ).let { if (it == MaskHandle.TILT) MaskHandle.MOVE else it }
                },
                onDragEnd = { active = MaskHandle.MOVE },
                onDragCancel = { active = MaskHandle.MOVE },
                onDrag = { change, drag ->
                    change.consume()
                    latestChange(
                        MaskHandles.drag(
                            latestMask, active, size.width.toFloat(), size.height.toFloat(),
                            change.position.x, change.position.y, drag.x, drag.y, gap
                        )
                    )
                }
            )
        }
    ) {
        val w = size.width
        val h = size.height
        val line = 1.5f * dpPx
        val outline = MaskGeometry.buildPath(mask, w, h).asComposePath()

        drawPath(outline, GizmoYellow, style = Stroke(width = line))

        val c = Offset(w * mask.centerX, h * mask.centerY)
        val pts = MaskHandles.boxPoints(mask, w, h, gap)

        // Feather handle (double chevron): pull it away from the shape for a softer edge, back in for a sharp one.
        pts[MaskHandle.FEATHER]?.let { p ->
            val o = Offset(p[0], p[1])
            drawLine(
                Color.White.copy(alpha = 0.55f), c, o, strokeWidth = 1f * dpPx,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * dpPx, 4f * dpPx))
            )
            drawDisc(o, 12f * dpPx, Color.White, Color.Black.copy(alpha = 0.55f), dpPx)
            drawChevrons(o, 5f * dpPx, mask.rotation + 90f, Color.White, 1.8f * dpPx)
        }
        pts[MaskHandle.ROTATE]?.let { p ->
            drawDisc(Offset(p[0], p[1]), 8f * dpPx, GizmoYellow, Color.Black.copy(alpha = 0.35f), dpPx)
        }
        pts[MaskHandle.SIZE]?.let { p ->
            drawRect(
                GizmoYellow, topLeft = Offset(p[0] - 6f * dpPx, p[1] - 6f * dpPx),
                size = androidx.compose.ui.geometry.Size(12f * dpPx, 12f * dpPx)
            )
        }
        // Centre ring.
        drawCircle(GizmoYellow, 7f * dpPx, c, style = Stroke(width = 2f * dpPx))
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
