package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AudioFade
import com.example.model.AudioLayer
import com.example.ui.theme.*
import kotlin.math.abs
import kotlin.math.roundToInt

/** What dragging the waveform does: trim the ends (and scrub the playhead), or slide the kept part over the file. */
private enum class AudioEditMode { TRIM, SLIDE }

private enum class DragTarget { LEFT, RIGHT, BODY }

private val STRIP_HEIGHT = 44.dp
private val HANDLE_WIDTH = 16.dp

/**
 * Audio editor for the selected audio layer: waveform with trim handles and a playhead, the clip duration and
 * Fade in / Fade out sliders (0 to 4 s). Every change is applied to the layer at once (so the preview and the export
 * follow it); the check mark closes the editor and keeps everything.
 *
 * @param onTrim new trim range in source milliseconds (called while dragging; one undo step per drag).
 * @param onFades new fades in milliseconds.
 * @param onSeekLocal moves the project playhead to [localMs] after the layer's start.
 */
@Composable
fun AudioEditPanel(
    layer: AudioLayer,
    playheadMs: Long,
    onTrim: (trimStartMs: Long, trimEndMs: Long, recordUndo: Boolean) -> Unit,
    onFades: (fadeInMs: Long, fadeOutMs: Long, changedIn: Boolean, recordUndo: Boolean) -> Unit,
    onSeekLocal: (localMs: Long) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    onConfirm: () -> Unit
) {
    var mode by remember { mutableStateOf(AudioEditMode.TRIM) }
    var showDurationDialog by remember { mutableStateOf(false) }

    val durationMs = layer.timelineDurationMs
    val localMs = (playheadMs - layer.startTimeMs).coerceIn(0L, durationMs)

    // Opening the editor with the playhead outside this layer: park it on the layer's first moment.
    LaunchedEffect(layer.id) {
        if (playheadMs < layer.startTimeMs || playheadMs > layer.endTimeMs) onSeekLocal(0L)
    }

    Surface(
        color = StudioPanel,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().testTag("audio_edit_panel")
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            // Title + confirm
            Row(
                Modifier.fillMaxWidth().height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = layer.title,
                    color = AudioEditPurple,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 2.dp)
                )
                IconButton(onClick = onConfirm, modifier = Modifier.size(44.dp).testTag("audio_edit_confirm")) {
                    Icon(Icons.Rounded.Check, contentDescription = "Confirm", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }

            Spacer(Modifier.height(6.dp))

            // Playhead time (centre) and duration (right)
            Box(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                Text(
                    text = AudioFade.clock(localMs),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).testTag("audio_edit_time")
                )
                Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                    Text("Duration ", color = StudioTextSecondary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        text = AudioFade.clock(durationMs),
                        color = AudioEditPurple,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier
                            .clickable { showDurationDialog = true }
                            .padding(vertical = 4.dp)
                            .testTag("audio_edit_duration")
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            WaveformStrip(
                layer = layer,
                localMs = localMs,
                mode = mode,
                onTrim = onTrim,
                onSeekLocal = onSeekLocal,
                onGestureStart = onGestureStart,
                onGestureEnd = onGestureEnd
            )

            Spacer(Modifier.height(14.dp))

            // Mode buttons: trim (handles + playhead) and slide (move the kept part over the file)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModeButton(Icons.Outlined.Crop, "Trim", mode == AudioEditMode.TRIM, "audio_edit_mode_trim") { mode = AudioEditMode.TRIM }
                Spacer(Modifier.width(20.dp))
                ModeButton(Icons.Outlined.SwapHoriz, "Slide", mode == AudioEditMode.SLIDE, "audio_edit_mode_slide") { mode = AudioEditMode.SLIDE }
            }

            Spacer(Modifier.height(14.dp))

            // Fade in / Fade out
            val maxFade = AudioFade.maxFadeMs(durationMs)
            var fadeDragging by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                FadeControl(
                    label = "Fade in",
                    valueMs = layer.fadeInMs,
                    maxMs = maxFade,
                    tag = "audio_edit_fade_in",
                    modifier = Modifier.weight(1f),
                    onChange = { ms ->
                        if (!fadeDragging) { fadeDragging = true; onGestureStart() }
                        onFades(ms, layer.fadeOutMs, true, false)
                    },
                    onFinished = { fadeDragging = false; onGestureEnd() }
                )
                FadeControl(
                    label = "Fade out",
                    valueMs = layer.fadeOutMs,
                    maxMs = maxFade,
                    tag = "audio_edit_fade_out",
                    modifier = Modifier.weight(1f),
                    onChange = { ms ->
                        if (!fadeDragging) { fadeDragging = true; onGestureStart() }
                        onFades(layer.fadeInMs, ms, false, false)
                    },
                    onFinished = { fadeDragging = false; onGestureEnd() }
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }

    if (showDurationDialog) {
        DurationDialog(
            layer = layer,
            onDismiss = { showDurationDialog = false },
            onApply = { newTrimEnd ->
                showDurationDialog = false
                onTrim(layer.trimStartMs, newTrimEnd, true)
            }
        )
    }
}

@Composable
private fun ModeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (selected) Color.White else Color(0xFF3B3B3F))
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = if (selected) Color(0xFF1A1C22) else Color.White, modifier = Modifier.size(24.dp))
    }
}

/** "Fade in 1.5S" over a slider that runs from 0 to [maxMs] (4 s at most). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FadeControl(
    label: String,
    valueMs: Long,
    maxMs: Long,
    tag: String,
    modifier: Modifier = Modifier,
    onChange: (Long) -> Unit,
    onFinished: () -> Unit
) {
    Column(modifier) {
        Row {
            Text("$label ", color = StudioTextSecondary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(
                text = String.format(java.util.Locale.US, "%.1fS", valueMs / 1000f),
                color = AudioEditPurple,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                modifier = Modifier.testTag("${tag}_value")
            )
        }
        val enabled = maxMs > 0L
        Slider(
            value = valueMs.coerceIn(0L, maxMs).toFloat(),
            onValueChange = { v -> onChange((v / 100f).roundToInt() * 100L) },
            onValueChangeFinished = onFinished,
            valueRange = 0f..maxMs.coerceAtLeast(1L).toFloat(),
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().height(34.dp).testTag(tag),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AudioEditPurple),
            thumb = { Box(Modifier.size(22.dp).background(Color.White, CircleShape)) },
            track = { state ->
                val span = (state.valueRange.endInclusive - state.valueRange.start).coerceAtLeast(0.0001f)
                val fraction = ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f)
                Box(
                    Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(AudioEditPurple))
                }
            }
        )
    }
}

/**
 * The waveform of the WHOLE file. The part that plays (between the trim handles) is filled and shaped by the fades;
 * what is trimmed away stays dim. Handles sit just outside the kept part, so an untrimmed clip has them at both ends.
 */
@Composable
private fun WaveformStrip(
    layer: AudioLayer,
    localMs: Long,
    mode: AudioEditMode,
    onTrim: (Long, Long, Boolean) -> Unit,
    onSeekLocal: (Long) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit
) {
    val density = LocalDensity.current
    val handlePx = with(density) { HANDLE_WIDTH.toPx() }
    val layerNow by rememberUpdatedState(layer)
    val modeNow by rememberUpdatedState(mode)
    val onTrimNow by rememberUpdatedState(onTrim)
    val onSeekNow by rememberUpdatedState(onSeekLocal)
    val onStartNow by rememberUpdatedState(onGestureStart)
    val onEndNow by rememberUpdatedState(onGestureEnd)

    BoxWithConstraints(Modifier.fillMaxWidth().height(STRIP_HEIGHT).testTag("audio_edit_strip")) {
        val totalPx = with(density) { maxWidth.toPx() }
        val innerPx = (totalPx - 2f * handlePx).coerceAtLeast(1f)
        val src = layer.sourceDurationMs.coerceAtLeast(1L)
        val xStart = handlePx + layer.trimStartMs.toFloat() / src * innerPx
        val xEnd = handlePx + layer.trimEndMs.toFloat() / src * innerPx
        val durationMs = layer.timelineDurationMs.coerceAtLeast(1L)
        val frac = (localMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val xPlayhead = xStart + frac * (xEnd - xStart)

        // 1) Dim base, kept part (fade envelope)
        Canvas(Modifier.fillMaxSize().padding(horizontal = HANDLE_WIDTH)) {
            val w = size.width
            val h = size.height
            drawRect(AudioEditPurple.copy(alpha = 0.28f))
            val xs = layer.trimStartMs.toFloat() / src * w
            val xe = layer.trimEndMs.toFloat() / src * w
            val keptW = xe - xs
            val fi = (layer.fadeInMs.toFloat() / durationMs).coerceIn(0f, 1f)
            val fo = (layer.fadeOutMs.toFloat() / durationMs).coerceIn(0f, 1f)
            val path = Path().apply {
                moveTo(xs, h)
                lineTo(xs, if (fi > 0f) h else 0f)
                lineTo(xs + fi * keptW, 0f)
                lineTo(xe - fo * keptW, 0f)
                lineTo(xe, if (fo > 0f) h else 0f)
                lineTo(xe, h)
                close()
            }
            drawPath(path, AudioEditPurple)
        }

        // 2) Waveform of the whole file
        AudioWaveformView(
            uri = layer.uri,
            trimStartMs = 0L,
            trimEndMs = src,
            modifier = Modifier.fillMaxSize().padding(horizontal = HANDLE_WIDTH),
            color = Color.White.copy(alpha = 0.55f)
        )

        // 3) Trim handles
        TrimHandle(left = true, xPx = xStart - handlePx)
        TrimHandle(left = false, xPx = xEnd)

        // 4) Playhead
        Box(
            Modifier
                .offset { IntOffset((xPlayhead - with(density) { 1.5.dp.toPx() }).roundToInt(), 0) }
                .width(3.dp)
                .fillMaxHeight()
                .background(Color.White, RoundedCornerShape(2.dp))
                .testTag("audio_edit_playhead")
        )

        // 5) Gestures: tap / drag on the body scrubs (Trim) or slides (Slide); the handles trim the ends
        fun localAt(x: Float): Long {
            val l = layerNow
            val srcMs = ((x - handlePx) / innerPx * l.sourceDurationMs).toLong()
                .coerceIn(l.trimStartMs, l.trimEndMs)
            val span = (l.trimEndMs - l.trimStartMs).coerceAtLeast(1L)
            return ((srcMs - l.trimStartMs).toFloat() / span * l.timelineDurationMs).toLong()
        }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { pos -> onSeekNow(localAt(pos.x)) }
                }
                .pointerInput(Unit) {
                    var target = DragTarget.BODY
                    var acc = 0f
                    var baseStart = 0L
                    var baseEnd = 0L
                    detectDragGestures(
                        onDragStart = { pos ->
                            val l = layerNow
                            val s = handlePx + l.trimStartMs.toFloat() / l.sourceDurationMs.coerceAtLeast(1L) * innerPx
                            val e = handlePx + l.trimEndMs.toFloat() / l.sourceDurationMs.coerceAtLeast(1L) * innerPx
                            val lc = s - handlePx / 2f
                            val rc = e + handlePx / 2f
                            val reach = handlePx * 1.1f
                            target = when {
                                abs(pos.x - lc) <= reach && abs(pos.x - lc) <= abs(pos.x - rc) -> DragTarget.LEFT
                                abs(pos.x - rc) <= reach -> DragTarget.RIGHT
                                else -> DragTarget.BODY
                            }
                            acc = 0f
                            baseStart = l.trimStartMs
                            baseEnd = l.trimEndMs
                            onStartNow()
                            if (target == DragTarget.BODY && modeNow == AudioEditMode.TRIM) onSeekNow(localAt(pos.x))
                        },
                        onDragEnd = { onEndNow() },
                        onDragCancel = { onEndNow() }
                    ) { change, amount ->
                        change.consume()
                        acc += amount.x
                        val l = layerNow
                        val deltaMs = (acc / innerPx * l.sourceDurationMs).toLong()
                        when (target) {
                            DragTarget.LEFT -> onTrimNow(
                                (baseStart + deltaMs).coerceIn(0L, baseEnd - AudioFade.MIN_TRIM_MS), baseEnd, false
                            )
                            DragTarget.RIGHT -> onTrimNow(
                                baseStart, (baseEnd + deltaMs).coerceIn(baseStart + AudioFade.MIN_TRIM_MS, l.sourceDurationMs), false
                            )
                            DragTarget.BODY ->
                                if (modeNow == AudioEditMode.SLIDE) {
                                    val span = baseEnd - baseStart
                                    val s = (baseStart + deltaMs).coerceIn(0L, (l.sourceDurationMs - span).coerceAtLeast(0L))
                                    onTrimNow(s, s + span, false)
                                } else {
                                    onSeekNow(localAt(change.position.x))
                                }
                        }
                    }
                }
        )
    }
}

@Composable
private fun TrimHandle(left: Boolean, xPx: Float) {
    Box(
        Modifier
            .offset { IntOffset(xPx.roundToInt(), 0) }
            .width(HANDLE_WIDTH)
            .fillMaxHeight()
            .background(Color.White, RoundedCornerShape(if (left) 6.dp else 6.dp))
            .testTag(if (left) "audio_edit_handle_left" else "audio_edit_handle_right"),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (left) Icons.AutoMirrored.Rounded.KeyboardArrowLeft else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = if (left) "Trim start" else "Trim end",
            tint = Color(0xFF1A1C22),
            modifier = Modifier.size(20.dp)
        )
    }
}

/** Type the clip length in seconds. The end of the trim moves; it can never pass the end of the file. */
@Composable
private fun DurationDialog(layer: AudioLayer, onDismiss: () -> Unit, onApply: (newTrimEndMs: Long) -> Unit) {
    val span = (layer.trimEndMs - layer.trimStartMs).coerceAtLeast(1L)
    val msPerTimelineMs = span.toFloat() / layer.timelineDurationMs.coerceAtLeast(1L)
    val maxTimelineMs = ((layer.sourceDurationMs - layer.trimStartMs) / msPerTimelineMs).toLong()
    var text by remember { mutableStateOf(String.format(java.util.Locale.US, "%.1f", layer.timelineDurationMs / 1000f)) }
    val seconds = text.replace(',', '.').toFloatOrNull()
    val minTimelineMs = (AudioFade.MIN_TRIM_MS / msPerTimelineMs).toLong()
    val valid = seconds != null && seconds * 1000f >= minTimelineMs

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Duration") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    suffix = { Text("s") },
                    isError = !valid,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.testTag("audio_edit_duration_input")
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Up to ${AudioFade.clock(maxTimelineMs)} from the current start.",
                    color = StudioTextSecondary,
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val wantedTimelineMs = ((seconds ?: 0f) * 1000f).toLong().coerceIn(minTimelineMs, maxTimelineMs.coerceAtLeast(minTimelineMs))
                    onApply((layer.trimStartMs + wantedTimelineMs * msPerTimelineMs).toLong())
                }
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
