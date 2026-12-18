package com.example.ui.editor

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CustomFonts
import com.example.data.PresetCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.data.StickerAsset
import com.example.model.*
import com.example.ui.theme.*

@Composable
fun CropPanel(
    ratio: CropRatio,
    isPlaying: Boolean,
    onRatio: (CropRatio) -> Unit,
    onReset: () -> Unit,
    onRestart: () -> Unit,
    onPlayPause: () -> Unit,
    onConfirm: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioSurface)
            .navigationBarsPadding()
            .padding(bottom = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onReset, modifier = Modifier.testTag("crop_reset")) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reset", tint = StudioTextPrimary)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRestart, modifier = Modifier.testTag("crop_restart")) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Back to start", tint = StudioTextPrimary)
            }
            IconButton(onClick = onPlayPause, modifier = Modifier.testTag("crop_play")) {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause preview" else "Play preview",
                    tint = StudioTextPrimary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onConfirm, modifier = Modifier.testTag("crop_confirm")) {
                Icon(Icons.Rounded.Check, contentDescription = "Apply crop", tint = StudioTextPrimary)
            }
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(CropRatio.entries.toList(), key = { it.name }) { r ->
                SizeCard(
                    label = r.label,
                    icon = when (r) {
                        CropRatio.FREE -> Icons.Rounded.CropFree
                        CropRatio.ORIGINAL -> Icons.Rounded.Fullscreen
                        else -> sizeIconFor(r.aspect ?: 1f)
                    },
                    picked = r == ratio,
                    onClick = { onRatio(r) },
                    tag = "crop_ratio_${r.name.lowercase()}"
                )
            }
        }
    }
}

@Composable
fun RotatePanel(
    rotationDegrees: Float,
    flipH: Boolean,
    flipV: Boolean,
    onUpdate: (Float, Boolean, Boolean) -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Rotate & Flip", onConfirm = onConfirm) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { onUpdate((rotationDegrees + 90f) % 360f, flipH, flipV) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.RotateRight, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("90°")
            }
            FilledTonalButton(
                onClick = { onUpdate(rotationDegrees, !flipH, flipV) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Flip, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Flip H")
            }
            FilledTonalButton(
                onClick = { onUpdate(rotationDegrees, flipH, !flipV) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Flip V")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${rotationDegrees.toInt()}°", style = MaterialTheme.typography.labelSmall, color = CyanPrimary, modifier = Modifier.width(44.dp))
            Slider(
                value = rotationDegrees,
                onValueChange = { onUpdate(it, flipH, flipV) },
                valueRange = -180f..360f,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
            )
        }
    }
}

@Composable
fun OpacityPanel(
    opacity: Float,
    onChange: (Float) -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Opacity", onConfirm = onConfirm) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${(opacity * 100).toInt()}%", style = MaterialTheme.typography.titleSmall, color = CyanPrimary, modifier = Modifier.width(50.dp))
            Slider(
                value = opacity,
                onValueChange = onChange,
                valueRange = 0.05f..1f,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
            )
        }
    }
}

/** Blend modes of a PIP overlay: tap one and the overlay blends with everything under it. */
@Composable
fun BlendPanel(
    selected: PipBlend,
    onSelect: (PipBlend) -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Blend", onConfirm = onConfirm) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PipBlend.entries.toList(), key = { it.name }) { mode ->
                val on = mode == selected
                Surface(
                    onClick = { onSelect(mode) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (on) CyanPrimary.copy(alpha = 0.25f) else StudioPanelElevated,
                    border = if (on) androidx.compose.foundation.BorderStroke(1.5.dp, CyanPrimary) else null,
                    modifier = Modifier.testTag("blend_${mode.name}")
                ) {
                    Text(
                        mode.label.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (on) CyanPrimary else Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AnimationPanel(
    animation: AnimationParams,
    onChange: (AnimationParams) -> Unit,
    onConfirm: () -> Unit,
    source: PreviewSource? = null
) {
    var out by remember { mutableStateOf(false) }
    val time by previewLoop()
    OptionGridPanel(
        searchHint = "Search animations", options = AnimationType.entries,
        selected = if (out) animation.outType else animation.inType, label = { it.label },
        categories = listOf("All" to { _: AnimationType -> true }),
        onSelect = { onChange(if (out) animation.copy(outType = it) else animation.copy(inType = it)) },
        onConfirm = onConfirm,
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !out, onClick = { out = false }, label = { Text("In") })
                Spacer(Modifier.width(6.dp))
                FilterChip(selected = out, onClick = { out = true }, label = { Text("Out") })
                Spacer(Modifier.width(8.dp))
                Slider(value = animation.durationMs.toFloat(),
                    onValueChange = { onChange(animation.copy(durationMs = it.toLong())) },
                    valueRange = 200f..2000f, modifier = Modifier.weight(1f))
            }
        }
    ) { type ->
        PreviewImage(source, Modifier.fillMaxSize().graphicsLayer {
            val p = (time * 1.4f).coerceAtMost(1f)
            demoMotion(type.name, if (out) 1f - p else p)
        })
    }
}

@Composable
fun TransitionPanel(
    transition: TransitionParams,
    hasNextClip: Boolean,
    progress: Float,
    onChange: (TransitionParams) -> Unit,
    onSeekToStart: () -> Unit,
    onPlayFromStart: () -> Unit,
    onConfirm: () -> Unit,
    source: PreviewSource? = null,
    nextSource: PreviewSource? = null
) {
    val time by previewLoop()
    OptionGridPanel(
        searchHint = "Search transitions", options = TransitionType.entries, selected = transition.type, label = { it.label },
        categories = listOf("All" to { _: TransitionType -> true },
            "Basic" to { t: TransitionType -> t == TransitionType.NONE || t == TransitionType.FADE },
            "Slide" to { t: TransitionType -> t.name.startsWith("SLIDE") },
            "Zoom" to { t: TransitionType -> t.name.startsWith("ZOOM") }),
        enabled = { hasNextClip || it == TransitionType.NONE },
        onSelect = { onChange(transition.copy(type = it)); onPlayFromStart() }, onConfirm = onConfirm,
        footer = {
            if (!hasNextClip) Text("Add another clip after this one to use a transition.",
                style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
            else if (transition.type != TransitionType.NONE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(String.format("%.1fs", transition.durationMs / 1000f), color = StudioTextSecondary)
                    Slider(value = transition.durationMs.toFloat(),
                        onValueChange = { onChange(transition.copy(durationMs = it.toLong())); onSeekToStart() },
                        onValueChangeFinished = onPlayFromStart,
                        valueRange = ClipTransition.MIN_MS.toFloat()..ClipTransition.MAX_MS.toFloat(),
                        modifier = Modifier.weight(1f))
                }
                TransitionDotsIndicator(durationMs = transition.durationMs, progress = progress)
            }
        }
    ) { type ->
        PreviewImage(source, Modifier.fillMaxSize())
        if (type != TransitionType.NONE) PreviewImage(nextSource ?: source,
            Modifier.fillMaxSize().graphicsLayer { demoMotion(type.name, (time * 1.4f).coerceAtMost(1f)) },
            if (nextSource == null) ColorFilter.tint(Color(0xFFB39DDB), BlendMode.Multiply) else null)
    }
}

/**
 * Row of dots (.........) showing how long the transition lasts. One dot per 50 ms, so the row grows and
 * shrinks with the Speed slider; dots fill up as the playhead moves through the transition.
 */
@Composable
fun TransitionDotsIndicator(durationMs: Long, progress: Float, modifier: Modifier = Modifier) {
    val count = (durationMs / 50L).toInt().coerceIn(4, 40)
    val filled = (progress * count).toInt().let { if (progress > 0f) it.coerceAtLeast(1) else 0 }
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp).testTag("transition_dots"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(count) { i ->
            Box(
                Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (i < filled) CyanPrimary else StudioTextSecondary.copy(alpha = 0.45f))
            )
        }
    }
}

@Composable
fun MaskPanel(
    mask: MaskParams,
    onChange: (MaskParams) -> Unit,
    onConfirm: () -> Unit
) {
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = CyanContainer,
        selectedLabelColor = CyanPrimary
    )
    ToolPanelScaffold(title = "Mask", onConfirm = onConfirm) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(MaskShape.entries) { shape ->
                FilterChip(
                    selected = mask.shape == shape,
                    onClick = {
                        // A new shape always starts the normal way: the inside shows, the outside is hidden.
                        onChange(
                            if (mask.shape == MaskShape.NONE || shape == MaskShape.NONE)
                                mask.copy(shape = shape, inverted = false, featherAmount = 0f, tiltX = 0f, tiltY = 0f)
                            else mask.copy(shape = shape)
                        )
                    },
                    label = { Text(shape.label) },
                    colors = chipColors
                )
            }
        }
        if (mask.shape != MaskShape.NONE) {
            // Normal: outside hidden. Option: hide the inside instead. No sliders: move / turn / resize on the canvas.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = !mask.inverted,
                        onClick = { onChange(mask.copy(inverted = false)) },
                        label = { Text("Hide outside") },
                        colors = chipColors,
                        modifier = Modifier.testTag("mask_hide_outside")
                    )
                }
                item {
                    FilterChip(
                        selected = mask.inverted,
                        onClick = { onChange(mask.copy(inverted = true)) },
                        label = { Text("Hide inside") },
                        colors = chipColors,
                        modifier = Modifier.testTag("mask_hide_inside")
                    )
                }
            }
        }
    }
}

@Composable
fun CutoutPanel(
    cutout: CutoutParams,
    onChange: (CutoutParams) -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Cutout & Chroma Key", onConfirm = onConfirm) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CutoutMode.entries) { mode ->
                FilterChip(
                    selected = cutout.mode == mode,
                    onClick = { onChange(cutout.copy(mode = mode)) },
                    label = { Text(mode.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyanContainer,
                        selectedLabelColor = CyanPrimary
                    )
                )
            }
        }
        if (cutout.mode != CutoutMode.OFF) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Intensity ${(cutout.tolerance * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                Spacer(Modifier.width(8.dp))
                Slider(
                    value = cutout.tolerance,
                    onValueChange = { onChange(cutout.copy(tolerance = it)) },
                    valueRange = 0.05f..0.95f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
                )
            }
        }
    }
}

@Composable
fun StabilizerPanel(
    level: StabilizerLevel,
    onSelect: (StabilizerLevel) -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Video Stabilizer", onConfirm = onConfirm) {
        Text(
            "Smooths handheld camera shake with dynamic motion crop compensation.",
            style = MaterialTheme.typography.bodySmall,
            color = StudioTextSecondary
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StabilizerLevel.entries.forEach { st ->
                FilterChip(
                    selected = st == level,
                    onClick = { onSelect(st) },
                    label = { Text(st.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyanContainer,
                        selectedLabelColor = CyanPrimary
                    )
                )
            }
        }
    }
}

@Composable
fun PrecutPanel(
    clip: MediaClip,
    onUpdateTrim: (Long, Long) -> Unit,
    onConfirm: () -> Unit
) {
    val maxDur = clip.sourceDurationMs.coerceAtLeast(1000L).toFloat()
    var range by remember(clip.id, clip.trimStartMs, clip.trimEndMs) {
        mutableStateOf(clip.trimStartMs.toFloat()..clip.trimEndMs.toFloat().coerceAtMost(maxDur))
    }
    ToolPanelScaffold(title = "Precut & Trim", onConfirm = onConfirm) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("In: ${formatTimecode(range.start.toLong())}", style = MaterialTheme.typography.labelSmall, color = CyanPrimary)
            Text("Duration: ${String.format("%.1fs", (range.endInclusive - range.start) / 1000f)}", style = MaterialTheme.typography.labelSmall, color = StudioTextPrimary)
            Text("Out: ${formatTimecode(range.endInclusive.toLong())}", style = MaterialTheme.typography.labelSmall, color = CyanPrimary)
        }
        RangeSlider(
            value = range,
            onValueChange = {
                if (it.endInclusive - it.start >= 300f) {
                    range = it
                    onUpdateTrim(it.start.toLong(), it.endInclusive.toLong())
                }
            },
            valueRange = 0f..maxDur,
            colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
        )
    }
}

@Composable
fun EditTextPanel(
    layer: TextLayer,
    onChange: (TextLayer) -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Edit Text", onConfirm = onConfirm) {
        val currentLayer by rememberUpdatedState(layer)
        val currentOnChange by rememberUpdatedState(onChange)
        val context = androidx.compose.ui.platform.LocalContext.current
        val scope = rememberCoroutineScope()
        // Upload Font: pick a TTF / OTF from the device; it joins the list and is applied to this text at once.
        val fontPicker = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) scope.launch {
                val result = withContext(Dispatchers.IO) { CustomFonts.import(context, uri) }
                when (result) {
                    is CustomFonts.Result.Ok -> currentOnChange(currentLayer.copy(fontKey = result.option.key))
                    is CustomFonts.Result.Failed ->
                        android.widget.Toast.makeText(context, result.reason, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        // Font Template: animated text designs (built in + loaded from the database); picking one styles this text.
        var showTemplates by remember { mutableStateOf(false) }
        if (showTemplates) {
            FontTemplateDialog(
                onPick = { tpl ->
                    currentOnChange(tpl.style.applyTo(currentLayer))
                    showTemplates = false
                },
                onDismiss = { showTemplates = false }
            )
        }
        OutlinedTextField(
            value = layer.text,
            onValueChange = { onChange(layer.copy(text = it)) },
            singleLine = false,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = StudioTextPrimary,
                unfocusedTextColor = StudioTextPrimary,
                focusedBorderColor = CyanPrimary,
                unfocusedBorderColor = StudioBorder
            )
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "font_template") {
                AssistChip(
                    onClick = { showTemplates = true },
                    label = { Text("Font Template") },
                    leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("font_template")
                )
            }
            item(key = "upload_font") {
                AssistChip(
                    onClick = { fontPicker.launch(arrayOf("*/*")) },
                    label = { Text("Upload Font") },
                    leadingIcon = { Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("upload_font")
                )
            }
            items(PresetCatalog.fontOptions + CustomFonts.fonts.toList()) { font ->
                FilterChip(
                    selected = layer.fontKey == font.key,
                    onClick = { onChange(layer.copy(fontKey = font.key)) },
                    label = { Text(font.label, fontFamily = font.fontFamily) }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        // Align: Left / Center / Right / Justify, applied to the text as soon as it is tapped.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            TextAlignMode.entries.forEach { mode ->
                FilterChip(
                    selected = layer.textAlign == mode,
                    onClick = { onChange(layer.copy(textAlign = mode)) },
                    label = { Text(mode.label, fontSize = 12.sp, maxLines = 1) },
                    leadingIcon = {
                        Icon(
                            when (mode) {
                                TextAlignMode.LEFT -> Icons.Rounded.FormatAlignLeft
                                TextAlignMode.CENTER -> Icons.Rounded.FormatAlignCenter
                                TextAlignMode.RIGHT -> Icons.Rounded.FormatAlignRight
                                TextAlignMode.JUSTIFY -> Icons.Rounded.FormatAlignJustify
                            },
                            contentDescription = null, modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("align_${mode.name.lowercase()}")
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            items(PresetCatalog.solidColors.take(10)) { argb ->
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(if (layer.colorArgb == argb) 2.dp else 0.dp, CyanPrimary, CircleShape)
                        .clickable { onChange(layer.copy(colorArgb = argb)) }
                )
            }
        }
    }
}

@Composable
fun StickerPanel(
    onSelectSticker: (StickerAsset) -> Unit,
    onConfirm: () -> Unit,
    details: List<com.example.model.DetailRegion> = emptyList(),
    onDetails: (List<com.example.model.DetailRegion>) -> Unit = {},
    playheadMs: Long = 0L,
    showDetail: Boolean = false,
    onAddDetail: () -> Unit = {}
) {
    ToolPanelScaffold(title = "Stickers", onConfirm = onConfirm) {
        val active = if (showDetail) details.lastOrNull() else null
        if (active != null) {
            DetailControls(active, { onDetails(details.dropLast(1) + it) }, onAddDetail, playheadMs)
            return@ToolPanelScaffold
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.AssistChip(
                onClick = onAddDetail,
                label = { androidx.compose.material3.Text("Detail") }
            )
        }
        Spacer(Modifier.height(4.dp))
        StickerChooser(onSelectSticker)
    }
}

@Composable
fun AudioPickerPanel(
    isRecording: Boolean,
    onPickDeviceAudio: () -> Unit,
    onToggleRecord: () -> Unit,
    onConfirm: () -> Unit,
    title: String = "Audio & Voiceover",
    showRecord: Boolean = true
) {
    ToolPanelScaffold(title = title, onConfirm = onConfirm) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = onPickDeviceAudio,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.AudioFile, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Device Audio")
            }
            if (showRecord) Button(
                onClick = onToggleRecord,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecording) CoralDanger else CyanPrimary,
                    contentColor = if (isRecording) Color.White else StudioBg
                ),
                modifier = Modifier.weight(1f)
            ) {
                Icon(if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(if (isRecording) "Stop Rec" else "Voiceover")
            }
        }
    }
}


/** Icon that matches the shape of a size (w / h). Shared by the Crop and Canvas panels. */
fun sizeIconFor(aspect: Float): androidx.compose.ui.graphics.vector.ImageVector = when {
    aspect > 1.05f -> Icons.Rounded.CropLandscape
    aspect < 0.95f -> Icons.Rounded.CropPortrait
    else -> Icons.Rounded.CropSquare
}

/** One size card. The Crop and the Canvas panel both use it, so a size looks and behaves the same in both. */
@Composable
fun SizeCard(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    picked: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Column(
        modifier = Modifier
            .width(72.dp)
            .height(64.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (picked) Color.White else StudioPanelElevated)
            .clickable(onClick = onClick)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (picked) StudioBg else StudioTextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (picked) StudioBg else StudioTextSecondary
        )
    }
}
