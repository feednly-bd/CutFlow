package com.example.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.media.BackgroundRemover
import com.example.model.BackgroundRemoval
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Manual brush Background Eraser workspace, below the canvas like every tool
 * panel. Exactly like a photo editor's eraser: rub one finger over the
 * picture and ONLY the brushed area is erased - no colour is selected and no
 * colour matching happens, so the main object is touched only where the user
 * actually brushes over it.
 *
 * Precision comes from the brush-size slider (a ring at the finger shows the
 * exact erase radius), pinch zoom + two-finger pan (zoom buttons too), a
 * soft anti-aliased brush edge, and multi-step Undo / Redo plus Reset.
 * While the eraser is open the editor canvas is locked (see EditorScreen),
 * so the picture/layer cannot move and nothing behind can be tapped or
 * selected; zoom/pan move only this inspection viewport.
 *
 * Erasing mutates the alpha mask along the stroke (interpolated between move
 * points, historical points included, so fast strokes have no gaps) and only
 * the stroke's dirty rectangle of the preview bitmap is rewritten per move -
 * never the whole bitmap - so scrubbing stays smooth on a low-end phone.
 * Apply writes a transparent PNG at the original resolution from exactly the
 * alpha mask previewed here.
 */
// OptIn for PointerInputChange.historical (fast-stroke points with no gaps).
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BackgroundEraserScreen(
    sourceUri: String,
    onApply: (alpha: FloatArray, width: Int, height: Int, saveToGallery: Boolean) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var pixels by remember { mutableStateOf<IntArray?>(null) }
    var alpha by remember { mutableStateOf<FloatArray?>(null) }
    var imgW by remember { mutableStateOf(0) }
    var imgH by remember { mutableStateOf(0) }
    var version by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    // Inspection viewport only: zoom/pan never touch the layer's project transform.
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    // Brush diameter on screen; zooming in therefore erases a smaller, more
    // precise area of the picture with the same brush.
    var brushDp by remember { mutableStateOf(44f) }
    var brushAt by remember { mutableStateOf<Offset?>(null) }
    // Multi-step history as compact byte snapshots of the alpha mask.
    val undoStack = remember { ArrayDeque<ByteArray>() }
    val redoStack = remember { ArrayDeque<ByteArray>() }
    var historyVersion by remember { mutableStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    fun snapshot(a: FloatArray): ByteArray =
        ByteArray(a.size) { (a[it].coerceIn(0f, 1f) * 255f).toInt().toByte() }

    fun restore(snap: ByteArray, a: FloatArray) {
        for (i in a.indices) a[i] = (snap[i].toInt() and 0xFF) / 255f
    }

    /** Rewrites only [dirty] (left, top, right, bottom) of the preview bitmap. */
    fun refreshPreview(dirty: IntArray? = null) {
        val px = pixels ?: return
        val a = alpha ?: return
        if (imgW <= 0 || imgH <= 0) return
        var bmp = previewBitmap
        if (bmp == null || bmp.width != imgW || bmp.height != imgH) {
            bmp = Bitmap.createBitmap(imgW, imgH, Bitmap.Config.ARGB_8888)
            previewBitmap = bmp
        }
        val left = (dirty?.get(0) ?: 0).coerceIn(0, imgW)
        val top = (dirty?.get(1) ?: 0).coerceIn(0, imgH)
        val right = (dirty?.get(2) ?: imgW).coerceIn(left, imgW)
        val bottom = (dirty?.get(3) ?: imgH).coerceIn(top, imgH)
        val w = right - left
        val h = bottom - top
        if (w <= 0 || h <= 0) return
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val row = (top + y) * imgW
            for (x in 0 until w) {
                val i = row + left + x
                out[y * w + x] =
                    (((a[i].coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)) shl 24) or
                        (px[i] and 0x00FFFFFF)
            }
        }
        bmp.setPixels(out, 0, w, left, top, w, h)
        version++
    }

    fun pushUndo() {
        val a = alpha ?: return
        undoStack.addLast(snapshot(a))
        while (undoStack.size > 15) undoStack.removeFirst()
        redoStack.clear()
        historyVersion++
    }

    fun undo() {
        val a = alpha ?: return
        if (undoStack.isEmpty()) return
        redoStack.addLast(snapshot(a))
        restore(undoStack.removeLast(), a)
        historyVersion++
        refreshPreview()
    }

    fun redo() {
        val a = alpha ?: return
        if (redoStack.isEmpty()) return
        undoStack.addLast(snapshot(a))
        restore(redoStack.removeLast(), a)
        historyVersion++
        refreshPreview()
    }

    fun reset() {
        val px = pixels ?: return
        val a = alpha ?: return
        pushUndo()
        BackgroundRemoval.initialAlpha(px).copyInto(a)
        refreshPreview()
    }

    fun apply(saveToGallery: Boolean) {
        val a = alpha ?: return
        if (busy) return
        busy = true
        onApply(a.copyOf(), imgW, imgH, saveToGallery)
        onClose()
    }

    // Read here so every preview update (version++) redraws the Canvas below.
    val redrawTick = version
    val historyTick = historyVersion

    LaunchedEffect(sourceUri) {
        busy = true
        val loaded = withContext(Dispatchers.IO) {
            val full = BackgroundRemover.decodeBitmap(context, sourceUri)
                ?: return@withContext null
            val maxDim = 1024
            val scale = min(1f, maxDim.toFloat() / max(full.width, full.height))
            val bmp = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    full,
                    max(2, (full.width * scale).toInt()),
                    max(2, (full.height * scale).toInt()),
                    true
                )
            } else full
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            Triple(px, bmp.width, bmp.height)
        }
        if (loaded != null) {
            val (px, w, h) = loaded
            pixels = px
            imgW = w
            imgH = h
            alpha = BackgroundRemoval.initialAlpha(px)
            undoStack.clear()
            redoStack.clear()
            historyVersion++
            zoom = 1f
            pan = Offset.Zero
            refreshPreview()
        }
        busy = false
    }

    Surface(color = StudioBg, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Close, "Close", tint = StudioTextPrimary)
                }
                Text(
                    "Background Eraser",
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioTextPrimary
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    enabled = historyTick >= 0 && undoStack.isNotEmpty(),
                    onClick = { undo() },
                    modifier = Modifier.size(40.dp).testTag("eraser_undo")
                ) { Icon(Icons.Rounded.Undo, "Undo", tint = StudioTextPrimary) }
                IconButton(
                    enabled = redoStack.isNotEmpty(),
                    onClick = { redo() },
                    modifier = Modifier.size(40.dp).testTag("eraser_redo")
                ) { Icon(Icons.Rounded.Redo, "Redo", tint = StudioTextPrimary) }
                IconButton(
                    enabled = alpha != null && !busy,
                    onClick = { reset() },
                    modifier = Modifier.size(40.dp).testTag("eraser_reset")
                ) { Icon(Icons.Rounded.RestartAlt, "Reset", tint = StudioTextPrimary) }
                Button(
                    enabled = alpha != null && !busy,
                    onClick = { apply(false) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPrimary, contentColor = StudioBg
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Apply")
                }
            }

            BoxWithConstraints(
                Modifier.fillMaxWidth().weight(1f).background(Color(0xFF101216))
            ) {
                val boxW = with(density) { maxWidth.toPx() }
                val boxH = with(density) { maxHeight.toPx() }
                val fit = if (imgW > 0 && imgH > 0) min(boxW / imgW, boxH / imgH) else 1f
                val dispW = imgW * fit * zoom
                val dispH = imgH * fit * zoom
                val offX = (boxW - dispW) / 2f + pan.x
                val offY = (boxH - dispH) / 2f + pan.y
                val brushRadiusPx = with(density) { (brushDp / 2f).dp.toPx() }

                // Latest values for the one stable gesture detector below: its
                // pointerInput must never restart mid-stroke (that made the
                // old handles stick), so nothing changing is a key.
                val latestAlpha by rememberUpdatedState(alpha)
                val latestImgW by rememberUpdatedState(imgW)
                val latestImgH by rememberUpdatedState(imgH)
                val latestFit by rememberUpdatedState(fit)
                val latestZoom by rememberUpdatedState(zoom)
                val latestPan by rememberUpdatedState(pan)
                val latestBrushRadiusPx by rememberUpdatedState(brushRadiusPx)
                val latestBoxW by rememberUpdatedState(boxW)
                val latestBoxH by rememberUpdatedState(boxH)

                Canvas(
                    Modifier.fillMaxSize().testTag("eraser_canvas")
                        // One finger = brush only. Two fingers = pinch zoom +
                        // pan of the inspection viewport (the stroke stops, it
                        // never erases while pinching). Every touch is
                        // consumed here: the picture/layer itself cannot move
                        // and nothing behind can be clicked or selected.
                        .pointerInput(Unit) {
                            fun clampPan(p: Offset, z: Float): Offset {
                                val w = latestImgW
                                val h = latestImgH
                                val maxPanX = max(0f, (w * latestFit * z - latestBoxW) / 2f)
                                val maxPanY = max(0f, (h * latestFit * z - latestBoxH) / 2f)
                                return Offset(
                                    p.x.coerceIn(-maxPanX, maxPanX),
                                    p.y.coerceIn(-maxPanY, maxPanY)
                                )
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                val a = latestAlpha
                                val w = latestImgW
                                val h = latestImgH
                                if (a == null || w <= 0 || h <= 0 || latestFit <= 0f) {
                                    // Still consume the whole gesture so nothing
                                    // behind the eraser can be touched.
                                    var pressed = true
                                    while (pressed) {
                                        val event = awaitPointerEvent()
                                        event.changes.forEach { it.consume() }
                                        pressed = event.changes.any { it.pressed }
                                    }
                                    return@awaitEachGesture
                                }
                                val beforeStroke = snapshot(a)
                                pushUndo()
                                var erasedMove = false
                                var pinching = false
                                var prevCentroid = Offset.Zero
                                var prevSpan = 0f

                                fun toBitmap(pos: Offset): Offset {
                                    val scale = latestFit * latestZoom
                                    val dw = w * scale
                                    val dh = h * scale
                                    val ox = (latestBoxW - dw) / 2f + latestPan.x
                                    val oy = (latestBoxH - dh) / 2f + latestPan.y
                                    return Offset((pos.x - ox) / scale, (pos.y - oy) / scale)
                                }

                                fun brushRadiusBitmap(): Float =
                                    latestBrushRadiusPx / (latestFit * latestZoom)

                                var last = toBitmap(down.position)
                                brushAt = down.position
                                refreshPreview(
                                    BackgroundRemoval.stamp(
                                        a, w, h, last.x, last.y, brushRadiusBitmap()
                                    )
                                )
                                var pressed = true
                                while (pressed) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                    val active = event.changes.filter { it.pressed }
                                    when {
                                        active.isEmpty() -> pressed = false
                                        active.size >= 2 -> {
                                            val centroid = Offset(
                                                active.sumOf { it.position.x.toDouble() }
                                                    .toFloat() / active.size,
                                                active.sumOf { it.position.y.toDouble() }
                                                    .toFloat() / active.size
                                            )
                                            val span = hypot(
                                                active[0].position.x - active[1].position.x,
                                                active[0].position.y - active[1].position.y
                                            )
                                            if (!pinching) {
                                                pinching = true
                                                brushAt = null
                                                if (!erasedMove) {
                                                    // The first finger only landed to
                                                    // start a pinch: take back its dot
                                                    // and its undo entry.
                                                    restore(beforeStroke, a)
                                                    if (undoStack.isNotEmpty()) {
                                                        undoStack.removeLast()
                                                    }
                                                    historyVersion++
                                                    refreshPreview()
                                                }
                                            } else if (prevSpan > 0f && span > 0f) {
                                                val oldZoom = latestZoom
                                                val newZoom =
                                                    (oldZoom * span / prevSpan).coerceIn(1f, 8f)
                                                val ratio =
                                                    if (oldZoom > 0f) newZoom / oldZoom else 1f
                                                val center =
                                                    Offset(latestBoxW / 2f, latestBoxH / 2f)
                                                val rel = prevCentroid - (center + latestPan)
                                                zoom = newZoom
                                                pan = clampPan(
                                                    centroid - center - rel * ratio, newZoom
                                                )
                                            }
                                            prevCentroid = centroid
                                            prevSpan = span
                                        }
                                        pinching -> {
                                            // One finger left after a pinch: wait
                                            // for it to lift instead of erasing a
                                            // jump from the pinch position.
                                        }
                                        else -> {
                                            val change = active[0]
                                            // Historical points first, so a fast
                                            // stroke is one continuous erased line.
                                            val points =
                                                change.historical.map { it.position } +
                                                    change.position
                                            var dirty: IntArray? = null
                                            for (pos in points) {
                                                val cur = toBitmap(pos)
                                                val d = BackgroundRemoval.eraseSegment(
                                                    a, w, h, last.x, last.y, cur.x, cur.y,
                                                    brushRadiusBitmap()
                                                )
                                                if (d != null) {
                                                    dirty = if (dirty == null) d else intArrayOf(
                                                        min(dirty[0], d[0]),
                                                        min(dirty[1], d[1]),
                                                        max(dirty[2], d[2]),
                                                        max(dirty[3], d[3])
                                                    )
                                                }
                                                last = cur
                                            }
                                            brushAt = change.position
                                            erasedMove = true
                                            if (dirty != null) refreshPreview(dirty)
                                        }
                                    }
                                }
                                brushAt = null
                            }
                        }
                ) {
                    if (redrawTick < 0) return@Canvas
                    // Transparency checkerboard under the picture, so erased
                    // areas and edge quality are visible at any zoom.
                    val cell = 14.dp.toPx()
                    val left = max(0f, offX)
                    val top = max(0f, offY)
                    val right = min(boxW, offX + dispW)
                    val bottom = min(boxH, offY + dispH)
                    var yy = top
                    while (yy < bottom) {
                        var xx = left
                        while (xx < right) {
                            val col = floor((xx - offX) / cell).toInt()
                            val row = floor((yy - offY) / cell).toInt()
                            drawRect(
                                color = if ((row + col) % 2 == 0) {
                                    Color(0xFFBDBDBD)
                                } else Color(0xFF8A8A8A),
                                topLeft = Offset(xx, yy),
                                size = Size(min(cell, right - xx), min(cell, bottom - yy))
                            )
                            xx += cell
                        }
                        yy += cell
                    }
                    previewBitmap?.let { bmp ->
                        drawImage(
                            image = bmp.asImageBitmap(),
                            dstOffset = IntOffset(offX.toInt(), offY.toInt()),
                            dstSize = IntSize(
                                max(1, dispW.toInt()), max(1, dispH.toInt())
                            ),
                            filterQuality = FilterQuality.Medium
                        )
                    }
                    // Brush ring at the finger: exactly the area being erased.
                    brushAt?.let { at ->
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.65f),
                            radius = brushRadiusPx,
                            center = at,
                            style = Stroke(width = 3.dp.toPx())
                        )
                        drawCircle(
                            color = Color.White,
                            radius = brushRadiusPx,
                            center = at,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                        drawCircle(color = Color.White, radius = 2.dp.toPx(), center = at)
                    }
                }
                if (busy) {
                    CircularProgressIndicator(
                        color = CyanPrimary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            Surface(color = StudioPanel, modifier = Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Brush",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextSecondary,
                            modifier = Modifier.width(44.dp)
                        )
                        Slider(
                            value = brushDp,
                            onValueChange = { brushDp = it },
                            valueRange = 8f..140f,
                            modifier = Modifier.weight(1f).height(38.dp)
                                .testTag("eraser_brush_size"),
                            colors = SliderDefaults.colors(
                                thumbColor = CyanPrimary, activeTrackColor = CyanPrimary
                            )
                        )
                        Text(
                            "${brushDp.toInt()}",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioTextSecondary,
                            modifier = Modifier.width(36.dp)
                        )
                        // Brush-size preview dot, capped so the row never grows.
                        Box(
                            Modifier.size(40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier
                                    .size(min(brushDp, 36f).dp)
                                    .background(
                                        CyanPrimary.copy(alpha = 0.35f),
                                        RoundedCornerShape(50)
                                    )
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                zoom = (zoom / 1.5f).coerceIn(1f, 8f)
                                if (zoom <= 1f) pan = Offset.Zero
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ZoomOut, "Zoom Out",
                                tint = StudioTextPrimary
                            )
                        }
                        Text(
                            "${(zoom * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioTextSecondary,
                            modifier = Modifier.width(44.dp)
                        )
                        IconButton(
                            onClick = { zoom = (zoom * 1.5f).coerceIn(1f, 8f) },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ZoomIn, "Zoom In",
                                tint = StudioTextPrimary
                            )
                        }
                        IconButton(
                            onClick = {
                                zoom = 1f
                                pan = Offset.Zero
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                Icons.Rounded.FitScreen, "Reset zoom",
                                tint = StudioTextPrimary
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        OutlinedButton(
                            enabled = alpha != null && !busy,
                            onClick = { apply(true) },
                            contentPadding = PaddingValues(
                                horizontal = 12.dp, vertical = 4.dp
                            )
                        ) { Text("Apply + Save PNG") }
                    }
                    Text(
                        "Rub over the background to erase only where you brush. " +
                            "Pinch to zoom; picture is locked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
