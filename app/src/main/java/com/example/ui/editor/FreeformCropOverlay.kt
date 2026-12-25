package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.model.CropRatio
import com.example.model.NormalizedRect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private enum class CropHandle { TL, T, TR, R, BR, B, BL, L, MOVE }

private const val MIN_SIZE = 0.1f

/**
 * Freeform crop frame: 8 resize handles (4 corners + 4 edge middles), drag inside to move the frame,
 * everything outside the frame dimmed. With a ratio preset the frame keeps that ratio while resizing.
 */
@Composable
fun FreeformCropOverlay(
    cropRect: NormalizedRect,
    ratio: CropRatio,
    onUpdateCrop: (NormalizedRect) -> Unit
) {
    var box by remember { mutableStateOf(IntSize(1, 1)) }
    val density = LocalDensity.current
    val latestCrop by rememberUpdatedState(cropRect)
    val latestRatio by rememberUpdatedState(ratio)
    val latestUpdate by rememberUpdatedState(onUpdateCrop)
    val hitPx = with(density) { 36.dp.toPx() }
    val strokePx = with(density) { 2.dp.toPx() }
    val handleLen = with(density) { 16.dp.toPx() }
    val handleThick = with(density) { 4.dp.toPx() }

    // Picking a ratio preset re-shapes the frame immediately (around its centre, as large as fits).
    LaunchedEffect(ratio, box) {
        val a = targetAspect(ratio, box) ?: return@LaunchedEffect
        val cur = latestCrop
        val cx = (cur.left + cur.right) / 2f
        val cy = (cur.top + cur.bottom) / 2f
        latestUpdate(fitAspect(cx, cy, a, box, if (ratio == CropRatio.ORIGINAL) 1f else max(cur.width, cur.height)))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(Unit) {
                var handle: CropHandle? = null
                var working = NormalizedRect()
                detectDragGestures(
                    onDragStart = { pos ->
                        working = latestCrop
                        handle = hitTest(working, pos, box, hitPx)
                    },
                    onDragEnd = { handle = null },
                    onDragCancel = { handle = null },
                    onDrag = { change, drag ->
                        val h = handle ?: return@detectDragGestures
                        change.consume()
                        val dx = drag.x / box.width.coerceAtLeast(1)
                        val dy = drag.y / box.height.coerceAtLeast(1)
                        working = applyDrag(working, h, dx, dy, targetAspect(latestRatio, box), box)
                        latestUpdate(working)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val l = cropRect.left * size.width
            val t = cropRect.top * size.height
            val r = cropRect.right * size.width
            val b = cropRect.bottom * size.height
            val dim = Color.Black.copy(alpha = 0.6f)
            drawRect(dim, Offset.Zero, Size(size.width, t))
            drawRect(dim, Offset(0f, b), Size(size.width, size.height - b))
            drawRect(dim, Offset(0f, t), Size(l, b - t))
            drawRect(dim, Offset(r, t), Size(size.width - r, b - t))
            // frame + rule-of-thirds guides
            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(width = strokePx))
            val guide = Color.White.copy(alpha = 0.35f)
            for (i in 1..2) {
                val gx = l + (r - l) * i / 3f
                val gy = t + (b - t) * i / 3f
                drawLine(guide, Offset(gx, t), Offset(gx, b), strokeWidth = 1f)
                drawLine(guide, Offset(l, gy), Offset(r, gy), strokeWidth = 1f)
            }
            val mx = (l + r) / 2f
            val my = (t + b) / 2f
            // corner brackets
            fun corner(x: Float, y: Float, sx: Float, sy: Float) {
                drawLine(Color.White, Offset(x - sx * handleThick / 2f, y), Offset(x + sx * handleLen, y), strokeWidth = handleThick)
                drawLine(Color.White, Offset(x, y - sy * handleThick / 2f), Offset(x, y + sy * handleLen), strokeWidth = handleThick)
            }
            corner(l, t, 1f, 1f); corner(r, t, -1f, 1f); corner(l, b, 1f, -1f); corner(r, b, -1f, -1f)
            // edge-middle bars
            drawLine(Color.White, Offset(mx - handleLen / 2f, t), Offset(mx + handleLen / 2f, t), strokeWidth = handleThick)
            drawLine(Color.White, Offset(mx - handleLen / 2f, b), Offset(mx + handleLen / 2f, b), strokeWidth = handleThick)
            drawLine(Color.White, Offset(l, my - handleLen / 2f), Offset(l, my + handleLen / 2f), strokeWidth = handleThick)
            drawLine(Color.White, Offset(r, my - handleLen / 2f), Offset(r, my + handleLen / 2f), strokeWidth = handleThick)
        }
    }
}

/** Width / height of the frame IN PIXELS for [ratio], or null for Free. */
private fun targetAspect(ratio: CropRatio, box: IntSize): Float? = when (ratio) {
    CropRatio.FREE -> null
    CropRatio.ORIGINAL -> box.width.toFloat() / box.height.coerceAtLeast(1)
    else -> ratio.aspect
}

/** Largest frame of pixel aspect [a] centred on (cx, cy) with its longer side <= [maxSide] of the stage, kept inside 0..1. */
private fun fitAspect(cx: Float, cy: Float, a: Float, box: IntSize, maxSide: Float): NormalizedRect {
    val bw = box.width.coerceAtLeast(1).toFloat()
    val bh = box.height.coerceAtLeast(1).toFloat()
    // size in px
    var wPx = bw * maxSide.coerceIn(MIN_SIZE, 1f)
    var hPx = wPx / a
    if (hPx > bh * maxSide.coerceIn(MIN_SIZE, 1f)) { hPx = bh * maxSide.coerceIn(MIN_SIZE, 1f); wPx = hPx * a }
    if (wPx > bw) { wPx = bw; hPx = wPx / a }
    if (hPx > bh) { hPx = bh; wPx = hPx * a }
    val w = wPx / bw
    val h = hPx / bh
    val l = (cx - w / 2f).coerceIn(0f, 1f - w)
    val t = (cy - h / 2f).coerceIn(0f, 1f - h)
    return NormalizedRect(l, t, l + w, t + h)
}

private fun hitTest(r: NormalizedRect, pos: Offset, box: IntSize, hit: Float): CropHandle? {
    val l = r.left * box.width
    val t = r.top * box.height
    val rr = r.right * box.width
    val b = r.bottom * box.height
    val mx = (l + rr) / 2f
    val my = (t + b) / 2f
    val pts = listOf(
        CropHandle.TL to Offset(l, t), CropHandle.TR to Offset(rr, t),
        CropHandle.BR to Offset(rr, b), CropHandle.BL to Offset(l, b),
        CropHandle.T to Offset(mx, t), CropHandle.B to Offset(mx, b),
        CropHandle.L to Offset(l, my), CropHandle.R to Offset(rr, my)
    )
    // corners first (listed first), then edges; nearest within reach wins
    val best = pts.minByOrNull { (_, p) -> (p - pos).getDistance() }
    if (best != null && (best.second - pos).getDistance() <= hit) return best.first
    val inside = pos.x in l..rr && pos.y in t..b
    if (inside) return CropHandle.MOVE
    // a touch just outside an edge still grabs that edge
    return when {
        abs(pos.x - l) <= hit && pos.y in t..b -> CropHandle.L
        abs(pos.x - rr) <= hit && pos.y in t..b -> CropHandle.R
        abs(pos.y - t) <= hit && pos.x in l..rr -> CropHandle.T
        abs(pos.y - b) <= hit && pos.x in l..rr -> CropHandle.B
        else -> null
    }
}

private fun applyDrag(
    r: NormalizedRect,
    h: CropHandle,
    dx: Float,
    dy: Float,
    aspect: Float?,
    box: IntSize
): NormalizedRect {
    if (h == CropHandle.MOVE) {
        val w = r.width
        val hh = r.height
        val nl = (r.left + dx).coerceIn(0f, 1f - w)
        val nt = (r.top + dy).coerceIn(0f, 1f - hh)
        return NormalizedRect(nl, nt, nl + w, nt + hh)
    }
    var l = r.left
    var t = r.top
    var rt = r.right
    var b = r.bottom
    val movesL = h == CropHandle.TL || h == CropHandle.L || h == CropHandle.BL
    val movesR = h == CropHandle.TR || h == CropHandle.R || h == CropHandle.BR
    val movesT = h == CropHandle.TL || h == CropHandle.T || h == CropHandle.TR
    val movesB = h == CropHandle.BL || h == CropHandle.B || h == CropHandle.BR
    if (movesL) l = (l + dx).coerceIn(0f, rt - MIN_SIZE)
    if (movesR) rt = (rt + dx).coerceIn(l + MIN_SIZE, 1f)
    if (movesT) t = (t + dy).coerceIn(0f, b - MIN_SIZE)
    if (movesB) b = (b + dy).coerceIn(t + MIN_SIZE, 1f)
    if (aspect == null) return NormalizedRect(l, t, rt, b)

    // Locked ratio: the dragged side(s) lead, the other dimension follows around the opposite anchor / centre.
    val bw = box.width.coerceAtLeast(1).toFloat()
    val bh = box.height.coerceAtLeast(1).toFloat()
    val horizontal = movesL || movesR
    val vertical = movesT || movesB
    var w = rt - l
    var hh = b - t
    if (horizontal && !(vertical && abs(dy * bh) > abs(dx * bw))) {
        hh = (w * bw / aspect) / bh
    } else {
        w = (hh * bh * aspect) / bw
    }
    // keep inside the stage by shrinking uniformly
    val k = min(1f, min(1f / w, 1f / hh))
    w *= k; hh *= k
    // anchor: opposite edge for the dragged side, centre for the other axis
    val nl: Float
    val nt: Float
    nl = when {
        movesL -> rt - w
        movesR -> l
        else -> (l + rt) / 2f - w / 2f
    }
    nt = when {
        movesT -> b - hh
        movesB -> t
        else -> (t + b) / 2f - hh / 2f
    }
    val fl = nl.coerceIn(0f, 1f - w)
    val ft = nt.coerceIn(0f, 1f - hh)
    return NormalizedRect(fl, ft, fl + w, ft + hh)
}
