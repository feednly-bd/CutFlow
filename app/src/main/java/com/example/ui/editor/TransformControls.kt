package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import com.example.model.Pt
import com.example.model.TransformBox
import com.example.model.TransformHandle
import com.example.model.TransformMetrics
import com.example.model.resizeBox
import com.example.model.textBoxDrag
import com.example.model.rotationFor
import kotlin.math.PI
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.EditorTool
import com.example.model.LayerTransform
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioTextPrimary
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the bottom-right handle does while it is being dragged. */
enum class HandleMode { RESIZE, TILT_3D }

/**
 * Geometry of the selected overlay, in STAGE pixels (origin = top-left of the preview stage).
 * [width]/[height] are the un-scaled layout size of the layer's content.
 */
data class OverlayFrame(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    val scale: Float,
    val rotationZ: Float,
    /** Preview stage size (px): a dragged handle moves the layer in stage fractions. */
    val stageWidth: Float = 1f,
    val stageHeight: Float = 1f
)

private const val HANDLE_DP = 30
private const val MIN_HALF_PX = 34f
private const val TILT_DEGREES_PER_PX = 0.35f
private const val MIN_LAYER_SCALE = 0.01f

private fun cornerOf(frame: OverlayFrame, sx: Float, sy: Float): Offset {
    val hw = (frame.width * frame.scale / 2f).coerceAtLeast(MIN_HALF_PX)
    val hh = (frame.height * frame.scale / 2f).coerceAtLeast(MIN_HALF_PX)
    val rad = Math.toRadians(frame.rotationZ.toDouble())
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    val lx = sx * hw
    val ly = sy * hh
    return Offset(frame.centerX + lx * c - ly * s, frame.centerY + lx * s + ly * c)
}

/**
 * Uniform transform controls shared by EVERY overlay type (image, video, text, sticker). The selection frame and
 * the resize / rotate handles are the photo editor's, exactly: a solid blue outline with a white halo, a small
 * circle on each side (Top, Left, Right, Bottom), ONE larger circle on the Bottom-Right corner and the rotation
 * knob (with its circular arrow) on a stem 30 px below the box.
 *
 * - side / Bottom-Right handle: proportional resize from the opposite side / corner
 * - TEXT box left / right handle: changes only the box width, so the text reflows into fewer /
 *   more lines at the same font size (the layer is NOT scaled)
 * - rotation handle: the layer turns so the knob follows the finger (snaps to 45 degrees)
 * - while a handle is dragged a small label shows the size ("W x H") or the angle
 *
 * Kept from before (not part of the photo editor's handle set): the Delete / Edit / Flip buttons on the other
 * three corners, and a tap on the Bottom-Right handle to switch to the 3D tilt drag.
 */
@Composable
fun TransformControlsOverlay(
    frame: OverlayFrame,
    transform: LayerTransform,
    mode: HandleMode,
    editMenuTools: List<EditorTool>,
    directEditTool: EditorTool?,
    onToggleMode: () -> Unit,
    onDelete: () -> Unit,
    onEdit: (EditorTool) -> Unit,
    onFlip: () -> Unit,
    onTransformChange: (LayerTransform) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    modifier: Modifier = Modifier,
    canvasUnitsPerPx: Float = 1f,
    /** True for a text layer: its left / right handles set the box width (line wrap), not the scale. */
    textBox: Boolean = false,
    /** Layout units (text box width units) per stage pixel at scale 1. */
    layoutUnitsPerPx: Float = 0f,
    /** New text box width in layout units + the transform with the centre shifted (opposite edge fixed). */
    onTextBoxWidth: ((Float, LayerTransform) -> Unit)? = null,
    /** Width at which the text is already on one line: the side handles stop there (0 = no cap). */
    textMaxBoxWidthDp: Float = 0f
) {
    val density = LocalDensity.current
    val d = density.density
    val halfHandlePx = with(density) { (HANDLE_DP.dp.toPx()) / 2f }

    val latestFrame by rememberUpdatedState(frame)
    val latestTransform by rememberUpdatedState(transform)
    val latestMode by rememberUpdatedState(mode)
    val latestChange by rememberUpdatedState(onTransformChange)
    val latestStart by rememberUpdatedState(onGestureStart)
    val latestEnd by rememberUpdatedState(onGestureEnd)
    val latestToggle by rememberUpdatedState(onToggleMode)
    val latestUnit by rememberUpdatedState(canvasUnitsPerPx)
    val latestTextBox by rememberUpdatedState(textBox)
    val latestLayoutUnit by rememberUpdatedState(layoutUnitsPerPx)
    val latestTextWidth by rememberUpdatedState(onTextBoxWidth)
    val latestTextMaxWidth by rememberUpdatedState(textMaxBoxWidthDp)
    var hint by remember { mutableStateOf<String?>(null) }

    val box = boxOf(frame)

    Box(modifier = modifier.fillMaxSize()) {
        // Selection frame + handles (visual only: touches go to the handle boxes below).
        Canvas(modifier = Modifier.fillMaxSize()) { drawSelection(box, d, textBox) }

        // ---- Resize / rotate handles (photo-editor set) -------------------------------------------------
        val r = box.touchRadiusPx(d)
        for (h in TransformHandle.sides) {
            // Text left / right handles get a bigger touch area: they are the line-wrap handles.
            val hr = if (textBox && (h == TransformHandle.LEFT || h == TransformHandle.RIGHT)) r * 1.5f else r
            HandleTouch(
                at = box.pointOf(h), radiusPx = hr,
                onDragStart = { startDrag(h, latestFrame, latestTransform, d, it, latestStart) },
                content = null, onEnd = { hint = null; latestEnd() }
            ) { drag ->
                val textWidth = latestTextWidth
                if (latestTextBox && textWidth != null &&
                    (h == TransformHandle.LEFT || h == TransformHandle.RIGHT)
                ) {
                    dragTextSide(drag, h, latestLayoutUnit, latestTextMaxWidth, textWidth) { hint = it }
                } else {
                    dragHandle(drag, h, latestMode, latestUnit, d, latestChange) { hint = it }
                }
            }
        }
        HandleTouch(
            at = box.rotateHandlePoint(TransformMetrics.ROTATE_OFFSET_PX * d),
            radiusPx = box.rotateTouchRadiusPx(d),
            onDragStart = { startDrag(TransformHandle.ROTATE, latestFrame, latestTransform, d, it, latestStart) },
            content = null, onEnd = { hint = null; latestEnd() }
        ) { drag -> dragHandle(drag, TransformHandle.ROTATE, latestMode, latestUnit, d, latestChange) { hint = it } }
        HandleTouch(
            at = box.pointOf(TransformHandle.BOTTOM_RIGHT), radiusPx = r,
            onDragStart = { startDrag(TransformHandle.BOTTOM_RIGHT, latestFrame, latestTransform, d, it, latestStart) },
            onTap = { latestToggle() },
            content = if (mode == HandleMode.TILT_3D) "3D" else null,
            onEnd = { hint = null; latestEnd() }
        ) { drag -> dragHandle(drag, TransformHandle.BOTTOM_RIGHT, latestMode, latestUnit, d, latestChange) { hint = it } }

        // 1) DELETE - top-left
        val tl = cornerOf(frame, -1f, -1f)
        HandleCircle(
            at = tl, halfPx = halfHandlePx, background = CoralDanger, icon = Icons.Rounded.Close,
            contentDescription = "Delete layer", onClick = onDelete
        )

        // 2) EDIT - top-right
        val tr = cornerOf(frame, 1f, -1f)
        var menuOpen by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier.offset { IntOffset((tr.x - halfHandlePx).roundToInt(), (tr.y - halfHandlePx).roundToInt()) }
        ) {
            HandleCircle(
                at = null, halfPx = halfHandlePx, background = StudioPanel, icon = Icons.Rounded.Edit,
                contentDescription = "Edit layer",
                onClick = {
                    if (editMenuTools.isNotEmpty()) menuOpen = true
                    else directEditTool?.let(onEdit)
                }
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                editMenuTools.forEach { tool ->
                    DropdownMenuItem(
                        text = { Text(tool.label) },
                        leadingIcon = { Icon(iconForTool(tool), contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onEdit(tool)
                        }
                    )
                }
            }
        }

        // 3) FLIP - bottom-left
        val bl = cornerOf(frame, -1f, 1f)
        HandleCircle(
            at = bl, halfPx = halfHandlePx, background = StudioPanel, icon = Icons.Rounded.Flip,
            contentDescription = "Flip layer", onClick = onFlip
        )

        hint?.let { HintLabel(it, box, d) }
    }
}

// ---- photo editor look ---------------------------------------------------------------------------------------

private val SelectionBlue = Color(0xFF4F8CFF) // AppColors.selectionBlue
private val Halo = Color(0xCCFFFFFF)          // AppColors.white80
private val HandleShadow = Color(0x33000000)  // AppColors.black20

private fun boxOf(f: OverlayFrame) =
    TransformBox(f.centerX, f.centerY, f.width * f.scale, f.height * f.scale, Math.toRadians(f.rotationZ.toDouble()).toFloat())

/** Outline, side handles, corner handle and rotation knob - a port of the photo editor's paintTransformBox. */
private fun DrawScope.drawSelection(box: TransformBox, d: Float, textBox: Boolean = false) {
    val px = d // one screen pixel of the photo editor = one dp here
    val deg = Math.toDegrees(box.rotation.toDouble()).toFloat()
    rotate(degrees = deg, pivot = Offset(box.cx, box.cy)) {
        val left = box.cx - box.w / 2f
        val top = box.cy - box.h / 2f
        val topLeft = Offset(left, top)
        val size = Size(box.w, box.h)
        // No border/divider around the overlay picture: it blocked proper adjusting.
        // Only the handles remain, so the image/video itself stays fully visible.

        val hLine = Stroke(1.4f * px)
        fun dot(c: Offset, radius: Float) {
            drawCircle(HandleShadow, (radius + 1f) * px, c)
            drawCircle(Color.White, radius * px, c)
            drawCircle(SelectionBlue, radius * px, c, style = hLine)
        }

        // rotation handle: thin stem + round knob with a tiny circular arrow
        val bottom = Offset(box.cx, box.cy + box.h / 2f)
        val rc = Offset(bottom.x, bottom.y + TransformMetrics.ROTATE_OFFSET_PX * px)
        val stemEnd = Offset(rc.x, rc.y - TransformMetrics.ROTATE_KNOB_RADIUS * px)
        drawLine(Halo, bottom, stemEnd, strokeWidth = 3.6f * px)
        drawLine(SelectionBlue, bottom, stemEnd, strokeWidth = 1.4f * px)
        dot(rc, TransformMetrics.ROTATE_KNOB_RADIUS)
        drawRotateIcon(rc, px)

        // side handles; a text box's left / right handles are vertical pills (line-wrap handles)
        for (h in TransformHandle.sides) {
            val c = Offset(box.cx + h.hx * box.w / 2f, box.cy + h.hy * box.h / 2f)
            if (textBox && (h == TransformHandle.LEFT || h == TransformHandle.RIGHT)) {
                val pw = 7f * px
                val ph = 26f * px
                drawRoundRect(
                    HandleShadow, Offset(c.x - pw / 2f, c.y - ph / 2f), Size(pw + 2f * px, ph + 2f * px),
                    CornerRadius(pw / 2f)
                )
                drawRoundRect(
                    Color.White, Offset(c.x - pw / 2f, c.y - ph / 2f), Size(pw, ph), CornerRadius(pw / 2f)
                )
                drawRoundRect(
                    SelectionBlue, Offset(c.x - pw / 2f, c.y - ph / 2f), Size(pw, ph),
                    CornerRadius(pw / 2f), style = hLine
                )
            } else {
                dot(c, TransformMetrics.SIDE_HANDLE_RADIUS)
            }
        }
        // the single corner resize handle (bottom-right): a slightly larger circle
        dot(Offset(box.cx + box.w / 2f, box.cy + box.h / 2f), TransformMetrics.CORNER_HANDLE_RADIUS)
    }
}

private fun DrawScope.drawRotateIcon(center: Offset, px: Float) {
    val rad = 3.6f * px
    val a0 = (-PI * 0.15).toFloat()
    val sweep = (PI * 1.5).toFloat()
    drawArc(
        color = SelectionBlue, startAngle = Math.toDegrees(a0.toDouble()).toFloat(),
        sweepAngle = Math.toDegrees(sweep.toDouble()).toFloat(), useCenter = false,
        topLeft = Offset(center.x - rad, center.y - rad), size = Size(rad * 2f, rad * 2f),
        style = Stroke(width = 1.3f * px, cap = StrokeCap.Round)
    )
    // arrow head at the end of the arc (clockwise direction)
    val a1 = a0 + sweep
    val end = Offset(center.x + cos(a1) * rad, center.y + sin(a1) * rad)
    val tan = Offset(-sin(a1), cos(a1))
    val nor = Offset(cos(a1), sin(a1))
    val head = Path().apply {
        moveTo(end.x + tan.x * 2.8f * px, end.y + tan.y * 2.8f * px)
        lineTo(end.x + nor.x * 2.4f * px, end.y + nor.y * 2.4f * px)
        lineTo(end.x - nor.x * 2.4f * px, end.y - nor.y * 2.4f * px)
        close()
    }
    drawPath(head, SelectionBlue)
}

/** Small black label ("320 x 180" or "45 deg") above the selection, not rotated with the layer. */
@Composable
private fun HintLabel(text: String, box: TransformBox, d: Float) {
    var top = Float.POSITIVE_INFINITY
    var cx = 0f
    for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
        val p = box.pointAt(sx, sy)
        cx += p.x / 4f
        if (p.y < top) top = p.y
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier = Modifier
            .offset { IntOffset((cx - size.width / 2f).roundToInt(), (top - 30f * d - size.height / 2f).roundToInt()) }
            .onSizeChanged { size = it }
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.87f))
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---- dragging -------------------------------------------------------------------------------------------------

private class DragState(
    val box: TransformBox,
    val transform: LayerTransform,
    val animRotationDeg: Float,
    val stageW: Float,
    val stageH: Float,
    /** Displayed scale (transform x animation) the box was drawn at when the drag began. */
    val frameScale: Float,
    var finger: Pt
)

private var activeDrag: DragState? = null

private fun startDrag(
    h: TransformHandle, f: OverlayFrame, t: LayerTransform, d: Float, grab: Pt, onStart: () -> Unit
) {
    val box = boxOf(f)
    val handlePt = if (h.isRotate) box.rotateHandlePoint(TransformMetrics.ROTATE_OFFSET_PX * d) else box.pointOf(h)
    activeDrag = DragState(box, t, f.rotationZ - t.rotationZ, f.stageWidth, f.stageHeight, f.scale, handlePt + grab)
    onStart()
}

/** Applies one finger move ([total] = distance since the drag began) to the layer. */
private fun dragHandle(
    total: Offset,
    h: TransformHandle,
    mode: HandleMode,
    unit: Float,
    d: Float,
    change: (LayerTransform) -> Unit,
    setHint: (String?) -> Unit
) {
    val s = activeDrag ?: return
    val p = s.finger + Pt(total.x, total.y)
    val t = s.transform
    when {
        h.isRotate -> {
            val a = Math.toDegrees(rotationFor(s.box, p).toDouble()).toFloat()
            change(t.copy(rotationZ = a - s.animRotationDeg))
            setHint("${a.roundToInt()}\u00B0")
        }
        h == TransformHandle.BOTTOM_RIGHT && mode == HandleMode.TILT_3D -> {
            change(
                t.copy(
                    rotationY = t.rotationY + total.x * TILT_DEGREES_PER_PX,
                    rotationX = t.rotationX - total.y * TILT_DEGREES_PER_PX
                )
            )
        }
        else -> {
            val s0 = t.scale.coerceAtLeast(MIN_LAYER_SCALE)
            val nb = resizeBox(
                s.box, h, p,
                minFactor = MIN_LAYER_SCALE / s0,
                maxFactor = com.example.model.ZoomRange.MAX / s0
            )
            val k = nb.w / s.box.w.coerceAtLeast(1e-6f)
            change(
                t.copy(
                    scale = (s0 * k).coerceIn(MIN_LAYER_SCALE, com.example.model.ZoomRange.MAX),
                    offsetX = t.offsetX + (nb.cx - s.box.cx) / s.stageW.coerceAtLeast(1f),
                    offsetY = t.offsetY + (nb.cy - s.box.cy) / s.stageH.coerceAtLeast(1f)
                )
            )
            setHint("${(nb.w * unit).roundToInt()} \u00D7 ${(nb.h * unit).roundToInt()}")
        }
    }
}

/** Narrowest / widest text box the side handles can set, in layout units. */
private const val MIN_TEXT_BOX_DP = 36f
private const val MAX_TEXT_BOX_DP = 720f

/**
 * Text box left / right handle: sets the box width only. The font size and the layer scale stay
 * exactly as they are; the text reflows into fewer lines when the box widens and more lines when
 * it narrows. The opposite edge stays put (the centre shifts with the width change).
 */
private fun dragTextSide(
    total: Offset,
    h: TransformHandle,
    layoutUnitsPerPx: Float,
    singleLineWidthDp: Float,
    change: (Float, LayerTransform) -> Unit,
    setHint: (String?) -> Unit
) {
    val s = activeDrag ?: return
    if (layoutUnitsPerPx <= 0f) return
    val p = s.finger + Pt(total.x, total.y)
    val scale = s.frameScale.coerceAtLeast(0.01f)
    val pxPerUnit = scale / layoutUnitsPerPx
    // Once the text fits on one line the handle stops: widening further only pushed the
    // text outside its box. A box already wider than one line may shrink
    // back, but never grow past where it started.
    val startWidthDp = s.box.w / pxPerUnit
    val maxWidthDp = when {
        singleLineWidthDp <= 0f -> MAX_TEXT_BOX_DP
        startWidthDp > singleLineWidthDp -> startWidthDp
        else -> singleLineWidthDp
    }.coerceAtMost(MAX_TEXT_BOX_DP)
    val drag = textBoxDrag(
        s.box, h, p,
        minWidthPx = MIN_TEXT_BOX_DP * pxPerUnit,
        maxWidthPx = maxWidthDp * pxPerUnit
    ) ?: return
    val widthDp = drag.widthPx / pxPerUnit
    val t = s.transform
    change(
        widthDp,
        t.copy(
            offsetX = t.offsetX + drag.centerShift.x / s.stageW.coerceAtLeast(1f),
            offsetY = t.offsetY + drag.centerShift.y / s.stageH.coerceAtLeast(1f)
        )
    )
    setHint("${widthDp.roundToInt()}")
}

/** A touch area on a handle. Only the small area itself takes touches; everything else falls through to the layers. */
@Composable
private fun HandleTouch(
    at: Pt,
    radiusPx: Float,
    onDragStart: (grab: Pt) -> Unit,
    onTap: (() -> Unit)? = null,
    content: String?,
    onEnd: () -> Unit,
    onDrag: (total: Offset) -> Unit
) {
    val latestStart by rememberUpdatedState(onDragStart)
    val latestDrag by rememberUpdatedState(onDrag)
    val latestTap by rememberUpdatedState(onTap)
    val latestEnd by rememberUpdatedState(onEnd)
    val sizeDp = with(LocalDensity.current) { (radiusPx * 2f).toDp() }
    Box(
        modifier = Modifier
            .offset { IntOffset((at.x - radiusPx).roundToInt(), (at.y - radiusPx).roundToInt()) }
            .size(sizeDp)
            .pointerInput(onTap != null) {
                if (onTap != null) detectTapGestures(onTap = { latestTap?.invoke() })
            }
            .pointerInput(Unit) {
                var total = Offset.Zero
                detectDragGestures(
                    onDragStart = { off ->
                        total = Offset.Zero
                        latestStart(Pt(off.x - size.width / 2f, off.y - size.height / 2f))
                    },
                    onDragEnd = { activeDrag = null; latestEnd() },
                    onDragCancel = { activeDrag = null; latestEnd() },
                    onDrag = { change, amount ->
                        change.consume()
                        total += amount
                        latestDrag(total)
                    }
                )
            },
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        if (content != null) {
            Text(content, color = SelectionBlue, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun HandleCircle(
    at: Offset?,
    halfPx: Float,
    background: Color,
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    val positioned = if (at != null) {
        Modifier.offset { IntOffset((at.x - halfPx).roundToInt(), (at.y - halfPx).roundToInt()) }
    } else Modifier
    Box(
        modifier = positioned
            .size(HANDLE_DP.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (background == StudioPanel) StudioTextPrimary else Color.White,
            modifier = Modifier.size(17.dp)
        )
    }
}

/**
 * Reports the start and end of a pointer gesture without consuming anything, so a whole drag
 * can be recorded as a single undo step.
 */
@Composable
fun Modifier.gestureBoundary(key: Any?, onStart: () -> Unit, onEnd: () -> Unit): Modifier {
    val latestStart by rememberUpdatedState(onStart)
    val latestEnd by rememberUpdatedState(onEnd)
    return this.pointerInput(key) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            latestStart()
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
            latestEnd()
        }
    }
}
