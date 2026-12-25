package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.example.model.AudioLayer
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.SelectionTarget
import com.example.ui.editor.ExportSheet
import com.example.ui.editor.PreviewCanvas
import com.example.ui.theme.*
import com.example.viewmodel.EditorViewModel

private enum class TemplatePanel(val title: String) {
    TRIM("Trim"), ADJUST("Adjust"), VOLUME("Volume"), MUSIC("Music")
}

/** What the editor needs to know about one template slot (a main clip or an overlay). */
private data class SlotUi(
    val thumb: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val sourceMs: Long,
    val spanMs: Long,
    val trimStartMs: Long,
    val volume: Float,
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
    val overlay: Boolean,
    /** Disabled by the template's creator: cannot be replaced, trimmed, adjusted or muted. */
    val locked: Boolean = false
)

private fun slotsOf(p: EditorProject): List<SlotUi> =
    p.clips.map { c ->
        val video = c.type == ClipMediaType.VIDEO
        SlotUi(
            thumb = c.thumbnailUris.firstOrNull() ?: c.uri, isVideo = video,
            durationMs = c.timelineDurationMs, sourceMs = c.sourceDurationMs,
            spanMs = c.trimEndMs - c.trimStartMs, trimStartMs = c.trimStartMs,
            volume = if (c.isMuted) 0f else c.volume.coerceIn(0f, 1f),
            scale = c.scale, offsetX = c.offsetX, offsetY = c.offsetY, overlay = false,
            locked = c.templateLocked
        )
    } + p.pipLayers.map { l ->
        SlotUi(
            thumb = l.uri, isVideo = l.isVideo,
            durationMs = l.timelineDurationMs, sourceMs = l.sourceDurationMs,
            spanMs = l.trimEndMs - l.trimStartMs, trimStartMs = l.trimStartMs,
            volume = if (l.isMuted) 0f else l.volume.coerceIn(0f, 1f),
            scale = l.scale, offsetX = l.offsetX, offsetY = l.offsetY, overlay = true,
            locked = l.templateLocked
        )
    }

private fun clockMs(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format("%02d:%02d", s / 60, s % 60)
}

/**
 * Editor for a project made from a template (same flow as the reference): preview on top, one thumbnail per
 * template slot with its length, and Replace / Trim / Adjust / Volume for the selected slot. The template's
 * structure (timing, effects, text, overlay positions) is not editable; export renders the result.
 * The template's original music (the sound of the creator's exported video) plays automatically with the preview;
 * the Music tool changes its volume, swaps in the user's own music, or brings the original back.
 */
@Composable
fun TemplateEditorScreen(viewModel: EditorViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val project by viewModel.project.collectAsStateWithLifecycle()
    val playheadMs by viewModel.playheadMs.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val processingLabel by viewModel.processingLabel.collectAsStateWithLifecycle()
    val slotIndex by viewModel.templateSlot.collectAsStateWithLifecycle()

    BackHandler { viewModel.pausePlayback(); onClose() }
    // While the app is working, the back button does nothing (it would leave a half-finished job behind).
    BackHandler(enabled = processingLabel != null) { }
    DisposableEffect(Unit) { onDispose { viewModel.pausePlayback() } }

    val slots = remember(project) { slotsOf(project) }
    val selected = slots.getOrNull(slotIndex.coerceIn(0, (slots.size - 1).coerceAtLeast(0)))
    var panel by remember { mutableStateOf<TemplatePanel?>(null) }

    val mediaPicker = LocalMediaPicker.current
    val pickReplacement: () -> Unit = {
        mediaPicker.pick(PickKind.IMAGE_AND_VIDEO, 1) { picks ->
            val p = picks.first()
            viewModel.templateReplaceSlot(slotIndex, p.uri, p.isVideo)
        }
    }

    val musicLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            com.example.media.MediaAccess.persist(ctx, uri)
            viewModel.templateUseOwnMusic(uri)
        }
    }

    // start on the first slot
    LaunchedEffect(project.id) { viewModel.templateSelectSlot(0) }

    CutFlowTheme(darkTheme = true) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(containerColor = StudioBg) { inner ->
                Column(
                    Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()).navigationBarsPadding()
                ) {
                    // ---- top bar: back + Export ----
                    Row(
                        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { viewModel.pausePlayback(); onClose() },
                            modifier = Modifier.testTag("editor_close_button")
                        ) { Icon(Icons.Rounded.ChevronLeft, "Back", tint = StudioTextPrimary, modifier = Modifier.size(30.dp)) }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = { viewModel.showExportDialog() },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = StudioBg),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier.height(42.dp).testTag("editor_export_button")
                        ) {
                            Icon(Icons.Rounded.Download, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        }
                    }

                    // ---- preview (view-only: no gestures, no selection) ----
                    Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 24.dp, vertical = 4.dp)) {
                        PreviewCanvas(
                            project = project,
                            playheadMs = playheadMs,
                            isPlaying = isPlaying,
                            selection = SelectionTarget.None,
                            activeTool = null,
                            compareOriginal = false,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                            onSelectTarget = {},
                            onTransformLayer = { _, _ -> },
                            onFlipLayer = {},
                            onDeleteLayer = {},
                            onEditLayer = { _, _ -> },
                            onGestureStart = {},
                            onGestureEnd = {},
                            onStageMeasured = { w, h, d, f -> viewModel.setPreviewStage(w, h, d, f) },
                            onUpdateCrop = {},
                            onMediaReady = { viewModel.mediaReady = it }
                        )
                        statusBanner?.let {
                            Surface(
                                color = StudioPanelElevated, shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                            ) { Text(it, color = CyanPrimary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
                        }
                    }

                    // ---- time + play / pause ----
                    val total = project.playheadLimitMs.coerceAtLeast(1L)
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                            Text(clockMs(playheadMs), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text("  |  ", color = StudioTextMuted, fontSize = 15.sp)
                            Text(clockMs(total), color = StudioTextSecondary, fontSize = 15.sp)
                        }
                        IconButton(
                            onClick = { viewModel.togglePlayPause() },
                            modifier = Modifier.align(Alignment.Center).testTag("editor_play_pause_button")
                        ) {
                            Icon(
                                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.White, modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = StudioBorder)

                    // ---- slot strip ----
                    val stripState = rememberLazyListState()
                    LaunchedEffect(slotIndex) { stripState.animateScrollToItem(slotIndex.coerceAtLeast(0)) }
                    LazyRow(
                        state = stripState,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(slots) { i, s ->
                            val on = i == slotIndex
                            Box(
                                Modifier.size(76.dp).clip(RoundedCornerShape(8.dp))
                                    .background(StudioPanelElevated)
                                    .then(if (on) Modifier.border(BorderStroke(2.5.dp, Color.White), RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable { viewModel.templateSelectSlot(i); panel = null }
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(s.thumb).size(228)
                                        .apply { if (s.isVideo && !s.thumb.startsWith("file")) decoderFactory(VideoFrameDecoder.Factory()) }
                                        .build(),
                                    contentDescription = null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Text(
                                    "${i + 1}", color = Color.White, fontSize = 12.sp,
                                    modifier = Modifier.align(Alignment.TopStart).padding(start = 5.dp, top = 3.dp)
                                )
                                if (s.locked) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
                                Text(
                                    String.format("%.1fs", s.durationMs / 1000f), color = Color.White,
                                    fontWeight = FontWeight.Medium, fontSize = 15.sp,
                                    modifier = Modifier.align(Alignment.Center)
                                )
                                if (s.locked) {
                                    Icon(
                                        Icons.Rounded.Lock, "Disabled", tint = Color.White,
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // ---- tool panel of the selected slot (Trim / Adjust / Volume) ----
                    if (panel == TemplatePanel.MUSIC) {
                        MusicPanel(
                            layers = project.audioLayers,
                            canRestoreOriginal = remember(project.id, project.audioLayers) { viewModel.templateHasOriginalMusic() },
                            onVolume = { viewModel.templateSetMusicVolume(it) },
                            onOwnMusic = {
                                viewModel.pausePlayback()
                                musicLauncher.launch(arrayOf("audio/*"))
                            },
                            onOriginal = { viewModel.templateUseOriginalMusic() },
                            onDone = { panel = null }
                        )
                    } else if (panel != null && selected != null) {
                        SlotPanel(
                            panel = panel!!, slot = selected, index = slotIndex, viewModel = viewModel,
                            onDone = { panel = null }
                        )
                    }

                    // ---- bottom toolbar ----
                    Row(
                        Modifier.fillMaxWidth().background(StudioSurface).padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        val lockedMsg = "This clip is fixed by the template's creator and can't be changed."
                        ToolButton("Replace", Icons.Rounded.SwapHoriz) {
                            if (selected?.locked == true) { Toast.makeText(ctx, lockedMsg, Toast.LENGTH_SHORT).show(); return@ToolButton }
                            viewModel.pausePlayback()
                            pickReplacement()
                        }
                        ToolButton("Trim", Icons.Rounded.ContentCut, active = panel == TemplatePanel.TRIM) {
                            if (selected?.locked == true) Toast.makeText(ctx, lockedMsg, Toast.LENGTH_SHORT).show()
                            else if (selected?.isVideo == true) panel = if (panel == TemplatePanel.TRIM) null else TemplatePanel.TRIM
                            else Toast.makeText(ctx, "A photo has nothing to trim.", Toast.LENGTH_SHORT).show()
                        }
                        ToolButton("Adjust", Icons.Rounded.Tune, active = panel == TemplatePanel.ADJUST) {
                            if (selected?.locked == true) Toast.makeText(ctx, lockedMsg, Toast.LENGTH_SHORT).show()
                            else panel = if (panel == TemplatePanel.ADJUST) null else TemplatePanel.ADJUST
                        }
                        ToolButton("Volume", Icons.Rounded.VolumeUp, active = panel == TemplatePanel.VOLUME) {
                            if (selected?.locked == true) Toast.makeText(ctx, lockedMsg, Toast.LENGTH_SHORT).show()
                            else if (selected?.isVideo == true) panel = if (panel == TemplatePanel.VOLUME) null else TemplatePanel.VOLUME
                            else Toast.makeText(ctx, "A photo has no sound.", Toast.LENGTH_SHORT).show()
                        }
                        ToolButton("Music", Icons.Rounded.MusicNote, active = panel == TemplatePanel.MUSIC) {
                            panel = if (panel == TemplatePanel.MUSIC) null else TemplatePanel.MUSIC
                        }
                    }
                }
            }

            ExportSheet(
                state = exportState,
                coverUri = project.displayCoverUri,
                coverIsVideo = project.displayCoverIsVideo,
                coverFrameMs = project.displayCoverFrameMs,
                canvasRatio = project.canvasRatio,
                onDismiss = { viewModel.dismissExportDialog() },
                onConfigChange = { res, fps -> viewModel.setExportConfig(res, fps) },
                onStartExport = { viewModel.startExport() },
                onCoverLongPress = { viewModel.analyseCoverOnLongPress() },
                precutClips = project.clips,
                onAnalyseRange = { s, e -> viewModel.analyseCoverRange(s, e) },
                onCancelPrecut = { viewModel.cancelCoverPrecut() },
                onPublishTemplate = null
            )

            // Processing overlay: top-most layer, centred, blocks all touches until the work is finished.
            com.example.ui.editor.ProcessingOverlay(label = processingLabel)
        }
    }
}

@Composable
private fun ToolButton(label: String, icon: ImageVector, active: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (active) CyanPrimary else Color.White, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (active) CyanPrimary else StudioTextSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun SlotPanel(
    panel: TemplatePanel,
    slot: SlotUi,
    index: Int,
    viewModel: EditorViewModel,
    onDone: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().background(StudioPanel).padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(panel.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onDone) { Icon(Icons.Rounded.Check, "Done", tint = CyanPrimary) }
        }
        when (panel) {
            TemplatePanel.TRIM -> {
                val room = (slot.sourceMs - slot.spanMs).coerceAtLeast(0L)
                if (room < 100L) {
                    Text(
                        "This clip is as long as the slot, so there is nothing to trim.",
                        color = StudioTextSecondary, fontSize = 13.sp
                    )
                } else {
                    Text(
                        "Choose which part of your clip is used (slot length ${String.format("%.1f", slot.durationMs / 1000f)}s). " +
                            "Starts at ${String.format("%.1f", slot.trimStartMs / 1000f)}s",
                        color = StudioTextSecondary, fontSize = 13.sp
                    )
                    Slider(
                        value = slot.trimStartMs.toFloat().coerceIn(0f, room.toFloat()),
                        onValueChange = { v ->
                            viewModel.templateTrimSlot(index, v.toLong())
                            viewModel.seekTo(viewModel.templateSlotStartMs(viewModel.project.value, index))
                        },
                        onValueChangeFinished = { viewModel.templateRefreshSlotThumbs(index) },
                        valueRange = 0f..room.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
                    )
                }
            }
            TemplatePanel.ADJUST -> {
                // values when the panel opened: "Reset" brings the slot back to how the template had it
                val base = remember(index) { Triple(slot.scale, slot.offsetX, slot.offsetY) }
                var scale by remember(index) { mutableFloatStateOf(slot.scale) }
                var ox by remember(index) { mutableFloatStateOf(slot.offsetX) }
                var oy by remember(index) { mutableFloatStateOf(slot.offsetY) }
                val range = if (slot.overlay) 0.1f..2f else 0.5f..3f
                fun push() = viewModel.templateAdjustSlot(index, scale, ox, oy)
                LabeledSlider("Zoom", scale, range) { scale = it; push() }
                LabeledSlider("Left / Right", ox, -0.5f..0.5f) { ox = it; push() }
                LabeledSlider("Up / Down", oy, -0.5f..0.5f) { oy = it; push() }
                TextButton(onClick = {
                    scale = base.first; ox = base.second; oy = base.third; push()
                }) { Text("Reset", color = CyanPrimary) }
            }
            TemplatePanel.MUSIC -> Unit   // shown by MusicPanel, never through SlotPanel
            TemplatePanel.VOLUME -> {
                var vol by remember(index) { mutableFloatStateOf(slot.volume) }
                LabeledSlider("Clip sound ${(vol * 100).toInt()}%", vol, 0f..1f) {
                    vol = it; viewModel.templateSetSlotVolume(index, it)
                }
            }
        }
    }
}

/** Volume of the template's music, plus "use my own music" / "use the original music". */
@Composable
private fun MusicPanel(
    layers: List<AudioLayer>,
    canRestoreOriginal: Boolean,
    onVolume: (Float) -> Unit,
    onOwnMusic: () -> Unit,
    onOriginal: () -> Unit,
    onDone: () -> Unit
) {
    val current = layers.firstOrNull()
    val isOriginal = current?.title == com.example.templates.TemplateMusic.TITLE
    Column(Modifier.fillMaxWidth().background(StudioPanel).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Music", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onDone) { Icon(Icons.Rounded.Check, "Done", tint = CyanPrimary) }
        }
        if (current == null) {
            Text("This template has no music. You can add your own.", color = StudioTextSecondary, fontSize = 13.sp)
        } else {
            Text(
                if (isOriginal) "Playing: the template's original music (starts automatically)"
                else "Playing: ${current.title} (your music)",
                color = StudioTextSecondary, fontSize = 13.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            var vol by remember(current.id) { mutableFloatStateOf(if (current.isMuted) 0f else current.volume.coerceIn(0f, 1f)) }
            LabeledSlider("Music volume ${(vol * 100).toInt()}%", vol, 0f..1f) { vol = it; onVolume(it) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOwnMusic, shape = RoundedCornerShape(10.dp)) { Text("Use my own music") }
            if (canRestoreOriginal && !isOriginal) {
                OutlinedButton(onClick = onOriginal, shape = RoundedCornerShape(10.dp)) { Text("Original music") }
            }
        }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text(label, color = StudioTextSecondary, fontSize = 13.sp)
    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = onChange,
        valueRange = range,
        colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
    )
}
