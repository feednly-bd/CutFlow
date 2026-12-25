package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.*
import com.example.ui.theme.*
import kotlin.math.abs

private val CurveYellow = Color(0xFFFFC21A)
private val CellBg = Color(0xFF2A2C33)
private const val MIN_GAP = 0.02f

private fun secs(ms: Long) = String.format(java.util.Locale.US, "%.1fs", ms / 1000f)

/**
 * Speed > Curve. Preset row (None, Custom, Montage, Hero, Bullet, Jump Cut); Custom (or a tap on the chosen preset)
 * opens the graph editor: drag beats up / down (0.1x..10x, log scale), Add / Delete beat at the playhead and Reset.
 * The check sits at the top, right of the Add / Delete beat button. Every change is applied to the clip at once
 * ([onApply]); the check keeps it and returns to the preset row.
 */
@Composable
fun CurvePanel(
    clip: MediaClip,
    clipStartMs: Long,
    playheadMs: Long,
    isPlaying: Boolean,
    onApply: (SpeedCurve?, Boolean) -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit
) {
    val span = clip.rawSpanMs
    val applied = SpeedCurves.active(clip)
    var editing by remember { mutableStateOf(false) }
    // Smooth slow-mo is gone: a curve saved with it on is normalised off here, so the graph,
    // the duration readout and the applied curve all agree again.
    var draft by remember {
        mutableStateOf(applied?.copy(smooth = false) ?: SpeedCurve(CurvePreset.CUSTOM, SpeedCurves.flatPoints(), false, span))
    }
    var chosen by remember { mutableStateOf(applied?.preset ?: CurvePreset.NONE) }
    var recorded by remember { mutableStateOf(false) }

    fun push(c: SpeedCurve?) { onApply(c, !recorded); recorded = true }
    fun commit(c: SpeedCurve) {
        val next = c.copy(preset = CurvePreset.CUSTOM, smooth = false, spanMs = span)
        draft = next; chosen = CurvePreset.CUSTOM; push(next)
    }

    if (!editing) {
        ToolPanelScaffold(title = "Curve", onConfirm = onClose) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                items(CurvePreset.entries.toList(), key = { it.name }) { p ->
                    PresetCell(p, selected = chosen == p) {
                        when (p) {
                            CurvePreset.NONE -> {
                                chosen = p
                                draft = SpeedCurve(CurvePreset.CUSTOM, SpeedCurves.flatPoints(), false, span)
                                push(null)
                            }
                            CurvePreset.CUSTOM -> {
                                if (chosen != CurvePreset.CUSTOM) {
                                    chosen = p
                                    draft = draft.copy(preset = CurvePreset.CUSTOM, smooth = false, spanMs = span)
                                    if (!SpeedCurves.isFlat(draft)) push(draft)
                                }
                                editing = true
                            }
                            else -> {
                                if (chosen == p) {
                                    editing = true
                                } else {
                                    chosen = p
                                    draft = SpeedCurves.preset(p, span)
                                    push(draft)
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // ---- Graph editor ----
    val playX = SpeedCurves.sourceFracAt(clip, (playheadMs - clipStartMs).coerceAtLeast(0L))
    val pts = draft.points
    val selectedIdx = pts.indexOfFirst { abs(it.x - playX) < 0.012f }
    val canDelete = selectedIdx in 1 until pts.lastIndex && pts.size > 2
    val nearAny = pts.any { abs(it.x - playX) < MIN_GAP }
    val canAdd = !nearAny && playX > MIN_GAP && playX < 1f - MIN_GAP
    val newDur = SpeedCurves.durationMs(if (SpeedCurves.isFlat(draft)) SpeedCurve(CurvePreset.CUSTOM, SpeedCurves.flatPoints(), false, span) else draft, span)

    Surface(
        color = StudioPanel,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            // Top row: duration on the left; Add / Delete beat and the check on the right.
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Duration: ", color = StudioTextSecondary, fontSize = 13.sp)
                Text(secs(span), color = StudioTextSecondary, fontSize = 13.sp)
                Text("  \u2192  ", color = CurveYellow, fontSize = 13.sp)
                Text(secs(newDur), color = StudioTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                val active = canDelete || canAdd
                val label = if (canDelete || !canAdd) "\u2212  Delete beat" else "+  Add beat"
                Box(
                    Modifier.clip(RoundedCornerShape(6.dp))
                        .background(if (active) Color.White else Color(0xFF3A3D45))
                        .clickable(enabled = active) {
                            if (canDelete) {
                                commit(draft.copy(points = pts.filterIndexed { i, _ -> i != selectedIdx }))
                            } else if (canAdd) {
                                val np = CurvePoint(playX, SpeedCurves.speedAt(pts, playX))
                                commit(draft.copy(points = (pts + np).sortedBy { it.x }))
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(label, color = if (active) Color.Black else StudioTextSecondary, fontSize = 13.sp)
                }
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = { editing = false }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Check, contentDescription = "Confirm", tint = StudioTextPrimary)
                }
            }
            Spacer(Modifier.height(10.dp))
            CurveGraph(
                draft = draft,
                playX = playX,
                selectedIdx = selectedIdx,
                seekOnGrab = !isPlaying,
                onDrag = { draft = it },
                onCommit = { idx ->
                    commit(draft)
                    // Paused: show the beat that was just moved. Playing: never seek or pause -
                    // the preview keeps rolling and the new curve takes over seamlessly.
                    if (!isPlaying && idx >= 0) onSeek(clipStartMs + SpeedCurves.timelineAtX(draft, span, draft.points[idx].x))
                },
                onSeekX = { x -> onSeek(clipStartMs + SpeedCurves.timelineAtX(draft, span, x)) }
            )
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = {
                    commit(SpeedCurve(CurvePreset.CUSTOM, SpeedCurves.flatPoints(), false, span))
                }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = StudioTextSecondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset", color = StudioTextSecondary)
                }
                Text("Drag beats up / down", color = StudioTextSecondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PresetCell(preset: CurvePreset, selected: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(66.dp).clickable(onClick = onClick)) {
        Box(
            Modifier.size(width = 62.dp, height = 56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(CellBg)
                .then(if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            when (preset) {
                CurvePreset.NONE -> Icon(Icons.Rounded.Block, contentDescription = null, tint = StudioTextSecondary)
                CurvePreset.CUSTOM -> Icon(Icons.Rounded.Tune, contentDescription = null, tint = CurveYellow)
                else -> {
                    val pts = SpeedCurves.presetPoints(preset)
                    Canvas(Modifier.fillMaxSize().padding(8.dp)) {
                        val path = Path()
                        for (i in 0..60) {
                            val x = i / 60f
                            val y = 1f - SpeedCurves.speedToFrac(SpeedCurves.speedAt(pts, x))
                            val o = Offset(x * size.width, y * size.height)
                            if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                        }
                        drawPath(path, CurveYellow, style = Stroke(width = 2.dp.toPx()))
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            preset.label, fontSize = 11.sp, maxLines = 1,
            color = if (selected) StudioTextPrimary else StudioTextSecondary
        )
    }
}

@Composable
private fun CurveGraph(
    draft: SpeedCurve,
    playX: Float,
    selectedIdx: Int,
    /** False while the preview plays: grabbing a beat must not jump / pause the picture. */
    seekOnGrab: Boolean = true,
    onDrag: (SpeedCurve) -> Unit,
    onCommit: (Int) -> Unit,
    onSeekX: (Float) -> Unit
) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    val pad = with(LocalDensity.current) { 18.dp.toPx() }
    val hit = with(LocalDensity.current) { 30.dp.toPx() }
    val curDraft by rememberUpdatedState(draft)
    val curDrag by rememberUpdatedState(onDrag)
    val curCommit by rememberUpdatedState(onCommit)
    val curSeek by rememberUpdatedState(onSeekX)
    val curSeekOnGrab by rememberUpdatedState(seekOnGrab)

    fun xFrac(px: Float) = ((px - pad) / (box.width - 2 * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
    fun yFrac(py: Float) = 1f - ((py - pad) / (box.height - 2 * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
    fun nearest(o: Offset): Int {
        var best = -1
        var bestD = hit
        curDraft.points.forEachIndexed { i, p ->
            val px = pad + p.x * (box.width - 2 * pad)
            val py = pad + (1f - SpeedCurves.speedToFrac(p.speed)) * (box.height - 2 * pad)
            val d = kotlin.math.hypot(px - o.x, py - o.y)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    Box(
        Modifier.fillMaxWidth().height(190.dp)
            .background(Color(0xFF222428))
            .border(1.dp, Color(0xFF3A3D45))
            .onSizeChanged { box = it }
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    val i = nearest(o)
                    curSeek(if (i >= 0) curDraft.points[i].x else xFrac(o.x))
                }
            }
            .pointerInput(Unit) {
                var idx = -1
                detectDragGestures(
                    onDragStart = { o ->
                        idx = nearest(o)
                        if (curSeekOnGrab) {
                            if (idx >= 0) curSeek(curDraft.points[idx].x) else curSeek(xFrac(o.x))
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val pos = change.position
                        val d = curDraft
                        if (idx >= 0) {
                            val p = d.points[idx]
                            val last = d.points.lastIndex
                            val nx = if (idx == 0 || idx == last) p.x else
                                xFrac(pos.x).coerceIn(d.points[idx - 1].x + MIN_GAP, d.points[idx + 1].x - MIN_GAP)
                            val ns = SpeedCurves.fracToSpeed(yFrac(pos.y))
                            curDrag(d.copy(points = d.points.mapIndexed { i, q -> if (i == idx) CurvePoint(nx, ns) else q }))
                        } else if (curSeekOnGrab) {
                            curSeek(xFrac(pos.x))
                        }
                    },
                    onDragEnd = { val i = idx; idx = -1; if (i >= 0) curCommit(i) },
                    onDragCancel = { val i = idx; idx = -1; if (i >= 0) curCommit(i) }
                )
            }
    ) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width - 2 * pad
            val h = size.height - 2 * pad
            val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 12f))
            listOf(0.25f, 0.75f).forEach { f ->
                val y = pad + (1f - f) * h
                drawLine(Color(0xFF55585F), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f, pathEffect = dash)
            }
            val path = Path()
            for (i in 0..200) {
                val x = i / 200f
                val y = pad + (1f - SpeedCurves.speedToFrac(SpeedCurves.speedAt(draft.points, x))) * h
                if (i == 0) path.moveTo(pad + x * w, y) else path.lineTo(pad + x * w, y)
            }
            drawPath(path, CurveYellow, style = Stroke(width = 2.2.dp.toPx()))
            val px = pad + playX * w
            drawLine(Color.White, Offset(px, 0f), Offset(px, size.height), strokeWidth = 3.dp.toPx())
            draft.points.forEachIndexed { i, p ->
                val c = Offset(pad + p.x * w, pad + (1f - SpeedCurves.speedToFrac(p.speed)) * h)
                val sel = i == selectedIdx || (selectedIdx < 0 && abs(p.x - playX) < 0.012f)
                drawCircle(Color.White, radius = 11.dp.toPx(), center = c)
                if (!sel) drawCircle(Color.Black, radius = 8.dp.toPx(), center = c)
            }
        }
        Text("10x", color = StudioTextSecondary, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 2.dp))
        Text("0.1x", color = StudioTextSecondary, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 2.dp))
    }
}
