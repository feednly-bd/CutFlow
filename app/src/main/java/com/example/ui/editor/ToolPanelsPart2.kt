package com.example.ui.editor

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import com.example.viewmodel.EditorViewModel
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
    /** Replay the entrance (false) or exit (true) on the canvas, as the tile shows it. */
    onPreview: (out: Boolean) -> Unit = {},
    /**
     * Kept for the existing callers only: the gallery previews every animation on the
     * one fixed preview picture (img_effect_preview), not on the selected clip.
     */
    @Suppress("UNUSED_PARAMETER") source: PreviewSource? = null
) {
    var out by remember { mutableStateOf(false) }
    // Select an animation, then tap the top Check: the Adjust panel for THAT
    // animation opens directly, with only its own settings.
    var showAdjust by remember { mutableStateOf(false) }
    val previewBitmap = rememberGalleryPreviewBitmap()
    val categories = remember { listOf("All" to { _: AnimationType -> true }) }
    if (showAdjust) {
        ToolPanelScaffold(title = "Adjust", onConfirm = onConfirm) {
            Text(
                "← Animations",
                color = CyanPrimary,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clickable { showAdjust = false }
                    .padding(vertical = 6.dp)
                    .testTag("animation_adjust_back")
            )
            AnimationAdjustContent(
                animation = animation,
                onChange = onChange,
                onPreview = onPreview
            )
        }
        return
    }
    OptionGridPanel(
        searchHint = "Search animations", options = AnimationType.entries,
        itemKey = { it.name },
        selected = if (out) animation.outType else animation.inType, label = { it.label },
        categories = categories,
        onSelect = {
            // Each animation keeps its own settings: selecting one restores
            // ITS duration/delay/intensity, never the previous animation's.
            onChange(animation.withType(out, it))
            if (it != AnimationType.NONE) onPreview(out)
        },
        onConfirm = {
            if (animation.inType != AnimationType.NONE ||
                animation.outType != AnimationType.NONE
            ) showAdjust = true else onConfirm()
        },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !out, onClick = { out = false; onPreview(false) }, label = { Text("In") })
                Spacer(Modifier.width(6.dp))
                FilterChip(selected = out, onClick = { out = true; onPreview(true) }, label = { Text("Out") })
                Spacer(Modifier.width(8.dp))
                val setting = animation.setting(out)
                if (animation.typeOf(out) == AnimationType.NONE) {
                    Text(
                        "Select an animation, then tap ✓ to adjust it",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    return@Row
                }
                Text(
                    "${setting.durationMs} ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioTextSecondary
                )
                Slider(
                    value = setting.durationMs.toFloat(),
                    onValueChange = {
                        onChange(
                            animation.withSetting(
                                out, setting.copy(durationMs = it.toLong())
                            )
                        )
                    },
                    onValueChangeFinished = { onPreview(out) },
                    valueRange = 50f..10000f, modifier = Modifier.weight(1f)
                )
            }
        }
    ) { type, tileTimeMs ->
        // Fixed preview picture; the clock (and the In/Out choice) is read inside the
        // graphics layer, so animating tiles recompose nothing and freeze while scrolling.
        GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize().graphicsLayer {
            val p = ((tileTimeMs.value / 1600f) * 1.4f).coerceAtMost(1f)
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
    /**
     * Kept for the existing callers only: the gallery previews every transition between
     * the two fixed preview pictures (img_effect_preview -> img_effect_preview_next),
     * not between the selected clips.
     */
    @Suppress("UNUSED_PARAMETER") source: PreviewSource? = null,
    @Suppress("UNUSED_PARAMETER") nextSource: PreviewSource? = null
) {
    val previewBitmap = rememberGalleryPreviewBitmap()
    val nextPreviewBitmap = rememberGalleryPreviewBitmap(next = true)
    val categories = remember {
        listOf("All" to { _: TransitionType -> true },
            "Basic" to { t: TransitionType -> t == TransitionType.NONE || t == TransitionType.FADE ||
                t == TransitionType.MIX || t == TransitionType.BLACK_FADE },
            "Slide" to { t: TransitionType -> t.name.startsWith("SLIDE") },
            "Zoom" to { t: TransitionType -> t.name.startsWith("ZOOM") },
            "Light" to { t: TransitionType -> t == TransitionType.SOFT_FLASH || t == TransitionType.GLARE_II },
            "Motion" to { t: TransitionType -> t == TransitionType.PULL_OUT || t == TransitionType.ECHO_SHIFT ||
                t == TransitionType.PAGE_FOLD || t == TransitionType.VERTICAL_BLUR_II })
    }
    OptionGridPanel(
        searchHint = "Search transitions", options = TransitionType.entries, selected = transition.type, label = { it.label },
        itemKey = { it.name },
        categories = categories,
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
    ) { type, tileTimeMs ->
        // Between the two fixed preview pictures. The clock is read only inside the
        // graphics layer / draw phase, so animating tiles recompose nothing and freeze
        // while the gallery scrolls.
        GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize())
        if (type != TransitionType.NONE) {
            GalleryPreviewImage(nextPreviewBitmap,
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        val p = ((tileTimeMs.value / 1600f) * 1.4f).coerceAtMost(1f)
                        // The newer transitions play their real motion + light in the tile; the older ones keep the demo motion.
                        val fx = if (TransitionFx.handles(type)) ClipTransition.demoIn(type, p) else null
                        if (fx == null) demoMotion(type.name, p) else {
                            // Mix is a real dissolve of the next picture over this one (no fade to black).
                            alpha = if (type == TransitionType.MIX) p else fx.alpha
                            scaleX = fx.scale * fx.squeezeX
                            scaleY = fx.scale
                            rotationZ = fx.rotation
                            translationX = fx.offsetX * size.width
                            translationY = fx.offsetY * size.height
                        }
                    }
                    .transitionLight {
                        val p = ((tileTimeMs.value / 1600f) * 1.4f).coerceAtMost(1f)
                        if (TransitionFx.handles(type)) ClipTransition.demoIn(type, p)
                        else AnimTransform()
                    }
                    .verticalBlurSmear {
                        if (TransitionFx.handles(type))
                            ClipTransition.demoIn(type, ((tileTimeMs.value / 1600f) * 1.4f).coerceAtMost(1f)).verticalBlur
                        else 0f
                    })
        }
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
        // Radius: rounds only the corners of the picture / video. Works with or without a mask shape.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Radius ${(mask.cornerRadius * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary
            )
            Spacer(Modifier.width(8.dp))
            Slider(
                value = mask.cornerRadius.coerceIn(0f, 1f),
                onValueChange = { onChange(mask.copy(cornerRadius = it)) },
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f).testTag("mask_radius"),
                colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
            )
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
    onConfirm: () -> Unit,
    isImage: Boolean = false,
    onRestoreBackground: () -> Unit = {},
    onBackgroundEraser: () -> Unit = {}
) {
    ToolPanelScaffold(title = "Background Eraser", onConfirm = onConfirm) {
        if (isImage) {
            Text(
                "Rub with your finger or the brush over the background to erase " +
                    "only where you brush, like a photo editor. Adjust the brush " +
                    "size and zoom in for precise edges. Fully offline.",
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onBackgroundEraser,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPrimary, contentColor = StudioBg
                    )
                ) { Text("Background Eraser") }
                if (cutout.resultUri.isNotBlank()) {
                    OutlinedButton(onClick = onRestoreBackground) { Text("Restore") }
                }
            }
        } else {
            Text(
                "Select a photo to erase its background.",
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )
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

/**
 * One segment's filmstrip inside Precut/Cover, drawn from the same stored preview frames as
 * the main timeline (canonical source-time grid, generated once when the clip was added).
 * Display only: it reads stored frames and never starts generation, so opening Precut/Cover
 * cannot regenerate anything. Tiles are as wide as the media's own aspect ratio at strip
 * height, each showing the frame at its centre source time.
 */
@Composable
private fun SegmentFilmstrip(clip: MediaClip, rangeStartMs: Long, rangeEndMs: Long) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isVideo = clip.type == ClipMediaType.VIDEO && !clip.isFreezeFrame
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        if (!isVideo) {
            val thumbs = clip.thumbnailUris.ifEmpty { listOfNotNull(clip.uri) }
            Row(Modifier.fillMaxSize()) {
                thumbs.forEach { uri ->
                    coil.compose.AsyncImage(
                        model = uri, contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
            return@BoxWithConstraints
        }
        val ratio = clip.sourceRatio.takeIf { it > 0f } ?: (16f / 9f)
        val tileW = (maxHeight * ratio).coerceAtLeast(12.dp)
        val tileCount = kotlin.math.ceil(maxWidth.value / tileW.value).toInt().coerceAtLeast(1)
        val spanMs = (rangeEndMs - rangeStartMs).coerceAtLeast(1L)
        val gridTimes = remember(clip.uri, clip.sourceDurationMs, rangeStartMs, rangeEndMs, tileCount, tileW, maxWidth) {
            List(tileCount) { i ->
                val frac = ((i + 0.5f) * tileW.value / maxWidth.value.coerceAtLeast(1f)).coerceIn(0f, 1f)
                PreviewFrameGrid.gridTimeFor(rangeStartMs + (spanMs * frac).toLong())
            }
        }
        val frames = remember(clip.uri, clip.sourceDurationMs) {
            mutableStateMapOf<Long, ImageBitmap>()
        }
        val revisions by com.example.media.FilmstripCache.revisions.collectAsState()
        val identity = remember(clip.uri, clip.sourceDurationMs) {
            com.example.media.FilmstripCache.identity(clip.uri, clip.sourceDurationMs)
        }
        val revision = revisions[identity] ?: 0
        LaunchedEffect(clip.uri, clip.sourceDurationMs, gridTimes, revision) {
            for (gridMs in gridTimes) {
                if (frames.containsKey(gridMs)) continue
                val bmp = com.example.media.FilmstripCache.peek(clip.uri, clip.sourceDurationMs, gridMs)
                    ?: com.example.media.FilmstripCache.loadStored(
                        context, clip.uri, clip.sourceDurationMs, gridMs
                    )
                if (bmp != null) frames[gridMs] = bmp.asImageBitmap()
            }
        }
        Row(Modifier.fillMaxSize()) {
            gridTimes.forEach { gridMs ->
                val frame = frames[gridMs]
                    ?: com.example.media.FilmstripCache.peek(clip.uri, clip.sourceDurationMs, gridMs)
                        ?.asImageBitmap()
                if (frame != null) {
                    Image(
                        bitmap = frame, contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(tileW).fillMaxHeight()
                    )
                } else {
                    coil.compose.AsyncImage(
                        model = clip.thumbnailUris.firstOrNull() ?: clip.uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(tileW).fillMaxHeight()
                    )
                }
            }
        }
    }
}

/**
 * A clip controlled exactly like a selected clip on the main timeline: filmstrip,
 * a handle OUTSIDE each end of the selected range and a playhead. No separate
 * slider/rider. [segments] are shown together as ONE timeline (Cover = every
 * main clip).
 *
 * The handles are the main timeline's trim handles: 14.dp wide, white, rounded
 * only on the outer corners (6.dp), a 2.dp x 18.dp dark grip in the middle, and
 * each one ends/starts exactly at the edge it controls - the left handle sits
 * immediately LEFT of the start edge, the right handle immediately RIGHT of
 * the end edge, never inside the clip. 14.dp of room is reserved on both sides
 * of the filmstrip so a handle at 0 / at the very end is fully visible and
 * touchable instead of being clipped by the panel.
 *
 * Dragging is one stable gesture detector for the whole strip. It must never
 * restart mid-drag: the values it reads come through rememberUpdatedState and
 * pointerInput has no changing keys (keying it on startMs/endMs restarted the
 * detector on every drag update, which is what made the handles stick and
 * jump). The finger is followed by DELTA from where it grabbed the handle, so
 * the edge never jumps to the finger, and every change is consumed so the
 * panel's scroll can never steal the drag. The touch zone around each edge is
 * 44.dp wide even though the visible handle is 14.dp, like the main timeline.
 */
@Composable
fun ClipTimelineStrip(
    segments: List<Pair<MediaClip, Long>>,
    /** Source-time range each segment's filmstrip shows (Precut: whole source; Cover: the trim). */
    sourceRange: (MediaClip) -> Pair<Long, Long> = { it.trimStartMs to it.trimEndMs },
    totalMs: Long,
    startMs: Long,
    endMs: Long,
    playheadMs: Long,
    onHandles: (Long, Long) -> Unit,
    onPlayhead: (Long) -> Unit,
    tag: String
) {
    val handleWidth = 14.dp
    val latestTotal by rememberUpdatedState(totalMs.coerceAtLeast(1L))
    val latestStart by rememberUpdatedState(startMs)
    val latestEnd by rememberUpdatedState(endMs)
    val latestOnHandles by rememberUpdatedState(onHandles)
    val latestOnPlayhead by rememberUpdatedState(onPlayhead)
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(64.dp).testTag(tag)
            .pointerInput(Unit) {
                val handlePx = handleWidth.toPx()
                val touchPx = 22.dp.toPx() // 44.dp touch zone centred on the edge
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val total = latestTotal
                    val stripLeft = handlePx
                    val stripWidth = (size.width - handlePx * 2f).coerceAtLeast(1f)
                    fun msAt(x: Float): Long =
                        ((x - stripLeft) / stripWidth * total).toLong().coerceIn(0L, total)
                    val startEdgeX = stripLeft + latestStart.toFloat() / total * stripWidth
                    val endEdgeX = stripLeft + latestEnd.toFloat() / total * stripWidth
                    val distStart = kotlin.math.abs(down.position.x - startEdgeX)
                    val distEnd = kotlin.math.abs(down.position.x - endEdgeX)
                    // 1 = start handle, 2 = end handle, 3 = playhead scrub.
                    val zone = when {
                        distStart <= touchPx && distStart <= distEnd -> 1
                        distEnd <= touchPx -> 2
                        else -> 3
                    }
                    val grabX = down.position.x
                    val grabStart = latestStart
                    val grabEnd = latestEnd
                    if (zone == 3) {
                        latestOnPlayhead(msAt(down.position.x).coerceIn(grabStart, grabEnd))
                    }
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        event.changes.forEach { it.consume() }
                        if (change == null || !change.pressed) {
                            pressed = false
                        } else {
                            // Delta from the grab point: the edge follows the
                            // finger smoothly, with no jump and no sticking.
                            val deltaMs =
                                ((change.position.x - grabX) / stripWidth * total).toLong()
                            when (zone) {
                                1 -> latestOnHandles(
                                    (grabStart + deltaMs)
                                        .coerceIn(0L, (grabEnd - 1L).coerceAtLeast(0L)),
                                    grabEnd
                                )
                                2 -> latestOnHandles(
                                    grabStart,
                                    (grabEnd + deltaMs)
                                        .coerceIn((grabStart + 1L).coerceAtMost(total), total)
                                )
                                else -> latestOnPlayhead(
                                    msAt(change.position.x)
                                        .coerceIn(latestStart, latestEnd)
                                )
                            }
                        }
                    }
                }
            }
    ) {
        val total = totalMs.coerceAtLeast(1L)
        val stripWidth = (maxWidth - handleWidth * 2).coerceAtLeast(1.dp)
        val startFrac = startMs.toFloat() / total
        val endFrac = endMs.toFloat() / total
        // One timeline: every segment side by side, width by duration, divider
        // between clips. It sits between the reserved handle room on both sides.
        Row(
            Modifier.offset(x = handleWidth).width(stripWidth).fillMaxHeight()
                .clip(RoundedCornerShape(6.dp))
        ) {
            segments.forEach { (clip, dur) ->
                Box(Modifier.weight(dur.coerceAtLeast(1L).toFloat()).fillMaxHeight()) {
                    // The same stored preview frames as the main timeline: opening Precut/Cover
                    // only reads them, it never generates frames of its own.
                    val (rangeStart, rangeEnd) = sourceRange(clip)
                    SegmentFilmstrip(clip, rangeStart, rangeEnd)
                    Box(Modifier.align(Alignment.CenterEnd).width(2.dp).fillMaxHeight().background(Color.Black))
                }
            }
        }
        // Dim outside the handles, like a selected main-timeline clip.
        if (startFrac > 0f) Box(
            Modifier.offset(x = handleWidth).width(stripWidth * startFrac).fillMaxHeight()
                .background(Color.Black.copy(alpha = 0.55f))
        )
        if (endFrac < 1f) Box(
            Modifier.offset(x = handleWidth + stripWidth * endFrac)
                .width(stripWidth * (1f - endFrac)).fillMaxHeight()
                .background(Color.Black.copy(alpha = 0.55f))
        )
        // Selected range outline between the two outside handles.
        Box(
            Modifier.offset(x = handleWidth + stripWidth * startFrac)
                .width(stripWidth * (endFrac - startFrac)).fillMaxHeight()
                .border(2.dp, Color.White, RoundedCornerShape(6.dp))
        )
        // The main timeline's trim handles, outside the clip ends: the left one
        // ends exactly at the start edge, the right one starts exactly at the
        // end edge. No gap, and neither is ever drawn inside the clip.
        Box(
            Modifier.offset(x = stripWidth * startFrac)
                .width(handleWidth).fillMaxHeight()
                .clip(RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp))
                .background(Color.White)
                .testTag("${tag}_handle_start"),
            contentAlignment = Alignment.Center
        ) { Box(Modifier.width(2.dp).height(18.dp).background(StudioBg)) }
        Box(
            Modifier.offset(x = handleWidth + stripWidth * endFrac)
                .width(handleWidth).fillMaxHeight()
                .clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
                .background(Color.White)
                .testTag("${tag}_handle_end"),
            contentAlignment = Alignment.Center
        ) { Box(Modifier.width(2.dp).height(18.dp).background(StudioBg)) }
        // Duration badge inside the selected range, top-left, like the main timeline.
        Box(
            Modifier.offset(
                x = handleWidth + stripWidth * startFrac + 4.dp, y = 4.dp
            )
                .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 5.dp, vertical = 1.dp)
        ) {
            Text(
                String.format("%.1fs", (endMs - startMs) / 1000f),
                color = Color.White, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp
            )
        }
        // Playhead.
        val phFrac = playheadMs.toFloat() / total
        Box(
            Modifier.offset(x = handleWidth + stripWidth * phFrac - 1.dp)
                .width(2.dp).fillMaxHeight()
                .background(Color.White)
        )
    }
}

@Composable
fun PrecutPanel(
    clip: MediaClip,
    onUpdateTrim: (Long, Long) -> Unit,
    onConfirm: () -> Unit,
    /** Preview: seek the canvas to a source time of this clip (ms). */
    onPreview: (Long) -> Unit = {}
) {
    val maxDur = clip.sourceDurationMs.coerceAtLeast(1000L)
    var start by remember(clip.id) { mutableStateOf(clip.trimStartMs) }
    var end by remember(clip.id) { mutableStateOf(clip.trimEndMs.coerceAtMost(maxDur)) }
    var playhead by remember(clip.id) { mutableStateOf(clip.trimStartMs) }
    LaunchedEffect(clip.id) { onPreview(clip.trimStartMs) }
    ToolPanelScaffold(title = "Precut & Trim", onConfirm = onConfirm) {
        Spacer(Modifier.height(56.dp))
        ClipTimelineStrip(
            segments = listOf(clip to maxDur),
            sourceRange = { 0L to it.sourceDurationMs },
            totalMs = maxDur, startMs = start, endMs = end, playheadMs = playhead,
            onHandles = { s, e ->
                playhead = if (s != start) s else e
                start = s; end = e
                onUpdateTrim(s, e); onPreview(playhead)
            },
            onPlayhead = { playhead = it; onPreview(it) },
            tag = "precut_preview"
        )
    }
}

/**
 * Cover: the complete main timeline, all clips together in ONE timeline (no
 * separate clip), end handles + playhead like a selected main-timeline clip.
 * Move the playhead anywhere; Save stores that exact frame as the cover.
 */
@Composable
fun CoverPanel(
    clips: List<MediaClip>,
    playheadMs: Long,
    totalMs: Long,
    onSeek: (Long) -> Unit,
    onSave: () -> Unit,
    onConfirm: () -> Unit,
    /** Save a gallery image as the cover instead of the playhead frame. */
    onSaveGallery: (String) -> Unit = {}
) {
    var start by remember(totalMs) { mutableStateOf(0L) }
    var end by remember(totalMs) { mutableStateOf(totalMs) }
    var galleryCover by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val galleryPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            galleryCover = uri.toString()
        }
    }
    ToolPanelScaffold(title = "Cover", onConfirm = onConfirm) {
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Gallery: upload/select an image as the cover (left of the timeline, as in the design).
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))
                    .background(StudioPanelElevated)
                    .border(1.5.dp, if (galleryCover != null) CyanPrimary else StudioBorder, RoundedCornerShape(10.dp))
                    .clickable { galleryPicker.launch(arrayOf("image/*")) }
                    .testTag("cover_gallery"),
                contentAlignment = Alignment.Center
            ) {
                if (galleryCover != null) coil.compose.AsyncImage(
                    model = galleryCover, contentDescription = "Gallery cover",
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                ) else Icon(
                    Icons.Rounded.AddPhotoAlternate, contentDescription = "Select cover from gallery",
                    tint = StudioTextPrimary, modifier = Modifier.size(36.dp)
                )
            }
            Box(Modifier.weight(1f)) {
        ClipTimelineStrip(
            segments = clips.map { it to it.timelineDurationMs },
            totalMs = totalMs, startMs = start, endMs = end, playheadMs = playheadMs,
            onHandles = { s, e -> start = s; end = e; onSeek(playheadMs.coerceIn(s, e)) },
            onPlayhead = { galleryCover = null; onSeek(it) },
            tag = "cover_timeline"
        )
            }
        }
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = { galleryCover?.let(onSaveGallery) ?: onSave() },
            colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().height(54.dp).testTag("cover_save")
        ) { Text("Save Cover", color = StudioBg, style = MaterialTheme.typography.titleMedium) }
    }
}

/**
 * Edit Text: ONLY the input box, nothing else — a rounded box floating just above the
 * keyboard (the editor overlays it at the bottom of the screen; the canvas behind it
 * never moves or changes size). One line tall by default, growing up to 10 lines.
 * A new text starts empty with the disabled placeholder "Edit Text", so typing never
 * has to delete anything first. The keyboard is the normal one: Enter makes a new
 * line (no "Done" button). Once something is written, a check (✓) appears inside the
 * box at the bottom right; tapping it sets the text and closes the box.
 */
@Composable
fun EditTextPanel(
    layer: TextLayer,
    onChange: (TextLayer) -> Unit,
    onConfirm: () -> Unit
) {
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // The keyboard must never push the editor up: with the default soft-input mode
    // Android pans (scrolls) the whole window so the focused field stays visible,
    // which dragged the canvas and timeline up with it. While Edit Text is open the
    // window is told to adjust NOTHING — no pan, no resize — so the canvas, player
    // controls and timeline stay exactly where they were, and only this box rides
    // on top of the keyboard (imePadding in the editor). The previous mode is
    // restored when the box closes, so every other screen keeps its own behaviour.
    val context = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? android.app.Activity)?.window
        val previous = window?.attributes?.softInputMode
        window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        )
        onDispose {
            if (window != null && previous != null) window.setSoftInputMode(previous)
        }
    }
    LaunchedEffect(layer.id) {
        focusRequester.requestFocus()
        keyboard?.show()
    }
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = layer.text,
            onValueChange = { onChange(layer.copy(text = it)) },
            placeholder = {
                Text(
                    "Edit Text",
                    color = StudioTextSecondary.copy(alpha = 0.55f),
                    fontSize = 20.sp
                )
            },
            singleLine = false,
            minLines = 1,
            maxLines = 10,
            textStyle = androidx.compose.ui.text.TextStyle(
                color = StudioTextPrimary,
                fontSize = 20.sp,
                lineHeight = 26.sp
            ),
            // Normal keyboard: Enter starts a new line, never "Done".
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = androidx.compose.ui.text.input.ImeAction.Default
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                // Room at the bottom right for the check icon, so text never runs under it.
                .padding(end = 0.dp)
                .focusRequester(focusRequester)
                .testTag("edit_text_input"),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = StudioTextPrimary,
                unfocusedTextColor = StudioTextPrimary,
                focusedBorderColor = Color.White.copy(alpha = 0.85f),
                unfocusedBorderColor = Color.White.copy(alpha = 0.85f),
                focusedContainerColor = StudioPanelElevated,
                unfocusedContainerColor = StudioPanelElevated,
                cursorColor = CyanPrimary
            )
        )
        if (layer.text.isNotEmpty()) {
            IconButton(
                onClick = { keyboard?.hide(); onConfirm() },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 4.dp, bottom = 2.dp)
                    .testTag("edit_text_check")
            ) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = "Set text",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

/** Align: Left, Center, Right, Justify — in this order, applied as soon as one is tapped. */
@Composable
fun TextAlignPanel(
    layer: TextLayer,
    onChange: (TextLayer) -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Align", onConfirm = onConfirm) {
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
    }
}

/**
 * Font, exactly as designed: "Default Font" | "My fonts" | "Upload" tabs with
 * the confirm tick at the right, then a two-column grid of font cards.
 * Default Font shows the app's built-in fonts; My fonts shows the fonts the
 * user uploaded (fonts live only here, never in Font Template). Upload adds a
 * font through the one Universal upload system and applies it at once.
 */
@Composable
fun TextFontPanel(
    layer: TextLayer,
    onChange: (TextLayer) -> Unit,
    onConfirm: () -> Unit
) {
    val currentLayer by rememberUpdatedState(layer)
    val currentOnChange by rememberUpdatedState(onChange)
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    // 0 = Default Font, 1 = My fonts. Opens on the tab holding the current font.
    var tab by remember {
        mutableIntStateOf(if (layer.fontKey.startsWith(CustomFonts.PREFIX)) 1 else 0)
    }
    val fontPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val result = withContext(Dispatchers.IO) {
                com.example.catalog.UploadedItems.importFiles(
                    context, com.example.catalog.KIND_FONT_TEMPLATE, uris)
            }
            // Prefer an actual uploaded font file over a design that came with it.
            val items = result.ids.mapNotNull { id ->
                com.example.catalog.UploadedItems.fontTemplates.value.firstOrNull { it.id == id }
            }
            val styles = items.mapNotNull { com.example.model.FontTemplates.parse(it.style) }
            val fontStyle = styles.firstOrNull { it.fontFile }
            val designStyle = styles.firstOrNull { !it.fontFile }
            if (fontStyle != null) {
                tab = 1
                currentOnChange(currentLayer.copy(fontKey = fontStyle.font))
            } else if (designStyle != null) {
                // A template design picked here applies COMPLETELY (animation,
                // colours, background, shadow...), never just its font.
                currentOnChange(designStyle.applyTo(currentLayer))
                android.widget.Toast.makeText(
                    context,
                    "Font template applied. It is also in Text > Template.",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            } else {
                android.widget.Toast.makeText(
                    context,
                    result.failed.firstOrNull() ?: "This file is not a valid font",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    Surface(
        color = StudioPanel,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = Modifier.fillMaxSize().navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FontTab(
                    "Default Font", selected = tab == 0, tag = "font_tab_default",
                    modifier = Modifier.weight(1.25f)
                ) { tab = 0 }
                FontTab(
                    "My fonts", selected = tab == 1, tag = "font_tab_my",
                    modifier = Modifier.weight(1f)
                ) { tab = 1 }
                // Upload: cyan file icon + label, outlined like the tabs.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                        .clickable { fontPicker.launch(arrayOf("*/*")) }
                        .padding(horizontal = 10.dp, vertical = 9.dp)
                        .testTag("upload_font")
                ) {
                    Icon(
                        Icons.Rounded.UploadFile, contentDescription = null,
                        tint = CyanPrimary, modifier = Modifier.size(19.dp)
                    )
                    Text(
                        "Upload", color = StudioTextPrimary, fontSize = 15.sp,
                        maxLines = 1, softWrap = false
                    )
                }
                IconButton(
                    onClick = onConfirm,
                    modifier = Modifier.size(36.dp).testTag("panel_confirm_button")
                ) {
                    Icon(
                        Icons.Rounded.Check, contentDescription = "Confirm",
                        tint = StudioTextPrimary, modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            val fonts = if (tab == 0) PresetCatalog.fontOptions else CustomFonts.fonts.toList()
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                if (fonts.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            Modifier.fillMaxWidth().height(140.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "No uploaded fonts yet.\nTap Upload to add your font.",
                                color = StudioTextSecondary, fontSize = 14.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
                gridItems(fonts, key = { it.key }) { font ->
                    val selected = layer.fontKey == font.key
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) Color(0xFF173B3F) else StudioPanelElevated)
                            .border(
                                1.dp,
                                if (selected) CyanPrimary.copy(alpha = 0.55f) else StudioBorder,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onChange(layer.copy(fontKey = font.key)) }
                            .padding(horizontal = 10.dp)
                            .testTag("font_${font.key}")
                    ) {
                        Text(
                            font.label,
                            fontFamily = font.fontFamily,
                            color = StudioTextPrimary,
                            fontSize = 17.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** One Font tab: selected = dark teal fill, otherwise outlined. */
@Composable
private fun FontTab(
    label: String,
    selected: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0xFF173B3F) else Color.Transparent)
            .border(
                1.dp,
                if (selected) Color.Transparent else StudioBorder,
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp)
            .testTag(tag)
    ) {
        Text(
            label, color = StudioTextPrimary, fontSize = 15.sp,
            maxLines = 1, softWrap = false
        )
    }
}

/**
 * Template: the font-template gallery, shown in the panel itself. Picking one
 * styles this text with the template's complete design; tapping the top Check
 * after selecting opens the Adjust panel directly, with only that template's
 * own settings (every element, as sliders). For an uploaded template the
 * Adjust values are saved as that template's own configuration, so reopening
 * it shows its own settings and no other template is affected.
 */
@Composable
fun TextTemplatePanel(
    layer: TextLayer,
    onChange: (TextLayer) -> Unit,
    onConfirm: () -> Unit,
    onPreviewAnimation: (out: Boolean) -> Unit = {},
    /** Adjust-slider drags: live updates inside one undo gesture (see below). */
    onDragChange: (TextLayer) -> Unit = onChange,
    onGestureStart: () -> Unit = {},
    onGestureEnd: () -> Unit = {}
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val currentLayer by rememberUpdatedState(layer)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnDragChange by rememberUpdatedState(onDragChange)
    // Keyed by the text layer: another text never inherits this selection,
    // its Adjust session or its extra settings.
    var selected by remember(layer.id) {
        mutableStateOf<Pair<com.example.model.FontTemplate, com.example.catalog.CatalogItem?>?>(null)
    }
    var showAdjust by remember(layer.id) { mutableStateOf(false) }
    var extraValues by remember(layer.id) {
        mutableStateOf<Map<String, List<Float>>>(emptyMap())
    }
    // Placement when the template was picked: untouched placement is the
    // layer's, not the template's, so it is not saved into the template.
    var pickedPlacement by remember(layer.id) { mutableStateOf<List<Float>?>(null) }

    fun saveUploadedSettings() {
        val (tpl, item) = selected ?: return
        if (item == null ||
            !com.example.catalog.UploadedItems.isUploadedId(item.id)
        ) return
        val values = com.example.catalog.UploadedItems
            .fontValuesOfLayer(currentLayer, tpl.style)
            .toMutableMap()
        val placementKeys = listOf(
            "font_position_x", "font_position_y", "font_scale",
            "font_rotation", "font_box_width"
        )
        val picked = pickedPlacement
        if (picked != null) {
            val now = listOf(
                currentLayer.offsetX, currentLayer.offsetY, currentLayer.scale,
                currentLayer.rotationDegrees, currentLayer.boxWidthDp
            )
            placementKeys.forEachIndexed { i, key ->
                if (kotlin.math.abs(now[i] - picked[i]) < 0.0001f) values.remove(key)
            }
        }
        com.example.catalog.UploadedItems.saveConfig(
            ctx, item.id, values + extraValues
        )
    }

    ToolPanelScaffold(
        title = if (showAdjust) "Adjust" else "Template",
        onConfirm = {
            when {
                showAdjust -> {
                    saveUploadedSettings()
                    onGestureEnd()
                    onConfirm()
                }
                selected != null -> {
                    // The whole Adjust session is one undo step, however many
                    // slider ticks it contains.
                    onGestureStart()
                    showAdjust = true
                }
                else -> onConfirm()
            }
        }
    ) {
        if (showAdjust && selected != null) {
            val (tpl, item) = selected!!
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "← Templates",
                    color = CyanPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.clickable {
                        saveUploadedSettings()
                        onGestureEnd()
                        showAdjust = false
                    }.padding(vertical = 6.dp).testTag("template_adjust_back")
                )
                Spacer(Modifier.weight(1f))
                Text(
                    tpl.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioTextSecondary,
                    maxLines = 1
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "Reset",
                    color = CyanPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.clickable {
                        // Back to this template's own original design.
                        val original = item
                            ?.takeIf {
                                com.example.catalog.UploadedItems.isUploadedId(it.id)
                            }
                            ?.let {
                                com.example.catalog.UploadedItems
                                    .originalFontStyle(ctx, it.id)
                            } ?: tpl.style
                        currentOnDragChange(original.applyTo(currentLayer))
                        if (item != null) {
                            extraValues = com.example.catalog.UploadedItems
                                .refreshFontParams(item).params
                                .filter { !it.name.startsWith("font_") }
                                .associate { it.name to it.values }
                        }
                    }.padding(vertical = 6.dp).testTag("template_adjust_reset")
                )
            }
            val extraParams = item
                ?.let { com.example.catalog.UploadedItems.refreshFontParams(it).params }
                ?.filter { !it.name.startsWith("font_") }
                ?: emptyList()
            FontTemplateAdjustContent(
                layer = currentLayer,
                onChange = currentOnDragChange,
                onPreview = onPreviewAnimation,
                extraParams = extraParams,
                extraValues = extraValues,
                onExtraChange = { name, values ->
                    extraValues = extraValues + (name to values)
                }
            )
        } else {
            FontTemplateChooser(
                onPick = { tpl, item ->
                    selected = tpl to item
                    pickedPlacement = listOf(
                        currentLayer.offsetX, currentLayer.offsetY,
                        currentLayer.scale, currentLayer.rotationDegrees,
                        currentLayer.boxWidthDp
                    )
                    extraValues = if (item == null) emptyMap() else {
                        val extra = com.example.catalog.UploadedItems
                            .refreshFontParams(item).params
                            .filter { !it.name.startsWith("font_") }
                        com.example.catalog.effectiveValues(
                            extra,
                            com.example.catalog.UploadedItems
                                .userConfig(ctx, item.id).user
                        )
                    }
                    // The template's complete design, nothing left behind
                    // from the previously applied template.
                    currentOnChange(tpl.style.applyTo(currentLayer))
                    // Play its own animation on the canvas straight away.
                    if (tpl.isAnimationTemplate) {
                        onPreviewAnimation(
                            FontTemplates.animationOf(tpl.style.anim.inType) ==
                                AnimationType.NONE
                        )
                    }
                },
                onBack = onConfirm
            )
        }
    }
}

/**
 * Tracking: place the text over the thing to follow, then Start Tracking. The video is
 * analysed and the text then moves with that thing, in the preview and the export.
 */
@Composable
fun TextTrackingPanel(
    layer: TextLayer,
    trackingState: com.example.viewmodel.EditorViewModel.TextTrackingState,
    onStart: () -> Unit,
    onRemove: () -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Tracking", onConfirm = onConfirm) {
        val tracked = layer.trackPoints.isNotEmpty()
        Text(
            when {
                trackingState.running ->
                    "Tracking the object… ${(trackingState.progress * 100).toInt()}%"
                tracked ->
                    "This text is following the tracked object. Dragging the text shifts " +
                        "the whole track with it."
                else ->
                    "Move the text over the object you want it to follow, at the moment " +
                        "the text starts. Then tap Start Tracking — wherever that object " +
                        "moves, the text will move with it."
            },
            style = MaterialTheme.typography.bodySmall,
            color = StudioTextSecondary
        )
        Spacer(Modifier.height(10.dp))
        if (trackingState.running) {
            LinearProgressIndicator(
                progress = { trackingState.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().testTag("tracking_progress"),
                color = CyanPrimary
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onStart,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPrimary, contentColor = StudioBg
                    ),
                    modifier = Modifier.testTag("tracking_start")
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (tracked) "Track Again" else "Start Tracking")
                }
                if (tracked) {
                    OutlinedButton(onClick = onRemove, modifier = Modifier.testTag("tracking_remove")) {
                        Text("Remove Tracking")
                    }
                }
            }
        }
        if (trackingState.message != null && !trackingState.running) {
            Spacer(Modifier.height(8.dp))
            Text(
                trackingState.message,
                style = MaterialTheme.typography.bodySmall,
                color = CyanPrimary
            )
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
    onAddDetail: () -> Unit = {},
    doodle: EditorViewModel.DoodleSession? = null,
    onStartDoodle: () -> Unit = {},
    onDoodleChange: ((EditorViewModel.DoodleSession) -> EditorViewModel.DoodleSession) -> Unit = {},
    onDoodleUndo: () -> Unit = {},
    onDoodleRedo: () -> Unit = {},
    onDoodleClear: () -> Unit = {}
) {
    if (doodle != null) {
        DoodlePanel(doodle, onDoodleChange, onDoodleUndo, onDoodleRedo, onDoodleClear, onConfirm)
        return
    }
    ToolPanelScaffold(title = "Stickers", onConfirm = onConfirm) {
        val active = if (showDetail) details.lastOrNull() else null
        if (active != null) {
            DetailControls(active, { onDetails(details.dropLast(1) + it) }, onAddDetail, playheadMs)
            return@ToolPanelScaffold
        }
        StickerChooser(onSelectSticker, onAddDetail, onStartDoodle)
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
    tag: String,
    enabled: Boolean = true
) {
    Column(
        modifier = Modifier
            .width(72.dp)
            .height(64.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(8.dp))
            .background(if (picked) Color.White else StudioPanelElevated)
            .clickable(enabled = enabled, onClick = onClick)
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

/**
 * Effect: ready-made text looks, separate from Animations. A 3-column gallery of
 * "ART" tiles exactly like the reference — None first, then brush labels, glows,
 * shadows, outlines and more. Tapping a tile applies that look to the text at once
 * and stays in the gallery; the check icon goes straight back to the timeline.
 * Only the look changes — words, font, size, place, animation and tracking stay,
 * and the look can still be fine-tuned in Style afterwards.
 */
@Composable
fun TextEffectPanel(
    layer: TextLayer,
    onChange: (TextLayer) -> Unit,
    onConfirm: () -> Unit
) {
    var selectedName by remember(layer.id) {
        mutableStateOf<String?>(
            if (!layer.shadowEnabled && !layer.borderEnabled && !layer.glowEnabled &&
                layer.bgStyle == TextBgStyle.NONE
            ) "None" else null
        )
    }
    // The gallery grid scrolls itself, so the scaffold must not wrap it in its
    // own verticalScroll (that measured the grid with infinite height and
    // crashed the app as soon as Effect was tapped).
    ToolPanelScaffold(title = "Effect", onConfirm = onConfirm, contentScrollable = false) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(
                TextEffectPresets.all.size,
                key = { TextEffectPresets.all[it].name }
            ) { index ->
                val preset = TextEffectPresets.all[index]
                val selected = selectedName == preset.name
                Box(
                    modifier = Modifier
                        .aspectRatio(1.25f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF2A2A2E))
                        .border(
                            width = if (selected) 2.dp else 0.dp,
                            color = if (selected) Color.White else Color.Transparent,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable {
                            selectedName = preset.name
                            onChange(preset.apply(layer))
                        }
                        .testTag("text_effect_${preset.name}"),
                    contentAlignment = Alignment.Center
                ) {
                    if (preset.name == "None") {
                        Icon(
                            Icons.Rounded.Block,
                            contentDescription = "None",
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(34.dp)
                        )
                    } else {
                        TextLayerContent(
                            preset.apply(
                                TextLayer(
                                    text = "ART",
                                    fontKey = layer.fontKey,
                                    fontSizeSp = 30f,
                                    boldEnabled = true,
                                    isItalic = true
                                )
                            )
                        )
                    }
                }
            }
        }
    }
}
