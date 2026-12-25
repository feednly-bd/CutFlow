package com.example.ui.editor

import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import com.example.data.PresetCatalog
import com.example.model.*
import com.example.ui.theme.*

@Composable
fun ToolPanelScaffold(
    title: String,
    showApplyAll: Boolean = false,
    onApplyAll: () -> Unit = {},
    onConfirm: () -> Unit,
    /**
     * The panel / gallery lives in the layout under the Player Control Toolbar,
     * taking all the height there, as before: while it is open only the gallery
     * is shown, no timeline at all, and it can never rise over or cover the
     * canvas preview, whose size never changes. The controls scroll inside the
     * panel, under the fixed header, so every control stays reachable however
     * many there are.
     */
    scrollable: Boolean = false,
    /**
     * False when the content scrolls itself (a LazyVerticalGrid gallery): putting a
     * lazy grid inside this scaffold's verticalScroll column measures it with an
     * infinite height and crashes the app the moment the panel opens. With false,
     * the content gets the panel's full remaining height and scrolls on its own.
     */
    contentScrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = StudioPanel,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .then(if (scrollable) Modifier.testTag("adjust_panel") else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(38.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (showApplyAll) {
                    IconButton(onClick = onApplyAll, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Rounded.DoneAll,
                            contentDescription = "Apply to all clips",
                            tint = StudioTextSecondary
                        )
                    }
                } else {
                    Spacer(Modifier.width(40.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = StudioTextSecondary,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(
                    onClick = onConfirm,
                    modifier = Modifier.size(40.dp).testTag("panel_confirm_button")
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = "Confirm",
                        tint = StudioTextPrimary
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = contentScrollable.not())
                    .then(
                        if (contentScrollable) Modifier.verticalScroll(rememberScrollState())
                        else Modifier
                    )
                    .then(if (scrollable) Modifier.testTag("adjust_panel_scroll") else Modifier)
            ) {
                content()
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
fun CanvasPanel(
    currentRatio: AspectRatioPreset,
    fitFill: Boolean,
    /** True when the canvas already exactly fits the current video (its cropped size, if cropped). */
    fitPicked: Boolean,
    /** False only when there is no main-track video/image for Fit to match. */
    fitEnabled: Boolean,
    /** True when the canvas holds an exact pixel size (Fit / first media), not a ratio preset. */
    hasExactSize: Boolean,
    onUpdate: (AspectRatioPreset, Boolean) -> Unit,
    onFit: () -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Canvas", onConfirm = onConfirm) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            // Fit always comes first: it sizes the canvas to the video itself, using the
            // cropped size when the video is already cropped.
            item(key = "canvas_fit") {
                SizeCard(
                    label = "Fit",
                    icon = Icons.Rounded.Fullscreen,
                    picked = fitPicked,
                    enabled = fitEnabled,
                    onClick = onFit,
                    tag = "canvas_fit"
                )
            }
            items(AspectRatioPreset.entries.toList(), key = { it.name }) { ratio ->
                SizeCard(
                    label = ratio.label,
                    icon = sizeIconFor(ratio.ratioW / ratio.ratioH),
                    picked = !hasExactSize && ratio == currentRatio,
                    onClick = { onUpdate(ratio, fitFill) },
                    tag = "canvas_ratio_${ratio.name.lowercase()}"
                )
            }
        }
    }
}

/**
 * Matches Screenshot 4: BLUR circular live thumbnails + COLOR swatches + GRADIENT swatches
 */
@Composable
fun BackgroundPanel(
    current: BackgroundConfig,
    previewThumbUri: String?,
    onPickImage: () -> Unit,
    onUpdate: (BackgroundConfig, Boolean) -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(
        title = "Background",
        showApplyAll = true,
        onApplyAll = { onUpdate(current, true); onConfirm() },
        onConfirm = onConfirm
    ) {
        Text("BLUR", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(StudioPanelElevated)
                            .border(if (current.mode == BackgroundMode.NONE) 2.dp else 0.dp, CyanPrimary, CircleShape)
                            .clickable { onUpdate(current.copy(mode = BackgroundMode.NONE), false) }
                            .testTag("background_none"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.DoNotDisturb, contentDescription = "None", tint = StudioTextPrimary)
                    }
                    Text("None", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = StudioTextSecondary, maxLines = 1)
                }
            }
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(StudioPanelElevated)
                            .border(if (current.mode == BackgroundMode.IMAGE) 2.dp else 0.dp, CyanPrimary, CircleShape)
                            .clickable(onClick = onPickImage)
                            .testTag("background_image"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = "Pick image", tint = StudioTextPrimary)
                    }
                    Text("Image", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = StudioTextSecondary, maxLines = 1)
                }
            }
            // No Blur (sharp normal background), Light Blur (slight), then levels 1..4 as before.
            items(BackgroundBlur.levels) { level ->
                val sel = current.mode == BackgroundMode.BLUR && current.blurLevel == level
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(StudioPanelElevated)
                            .border(if (sel) 2.dp else 0.dp, CyanPrimary, CircleShape)
                            .clickable { onUpdate(current.copy(mode = BackgroundMode.BLUR, blurLevel = level), false) }
                            .testTag(
                                "background_blur_" + when (level) {
                                    BackgroundBlur.NO -> "none"
                                    BackgroundBlur.LIGHT -> "light"
                                    else -> level.toInt().toString()
                                }
                            )
                    ) {
                        if (previewThumbUri != null) {
                            AsyncImage(
                                model = previewThumbUri,
                                contentDescription = BackgroundBlur.label(level),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().blur((level * 3).dp)
                            )
                        } else {
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.radialGradient(listOf(CyanPrimary.copy(alpha = 0.6f), StudioBg))
                                )
                            )
                        }
                    }
                    Text(
                        BackgroundBlur.label(level), style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp, color = if (sel) CyanPrimary else StudioTextSecondary, maxLines = 1
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("COLOR", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            // Eyedropper, then Color Wheel, before the existing colour swatches.
            item {
                ColorToolButtons(
                    selected = current.solidColorArgb,
                    onSelect = { onUpdate(current.copy(mode = BackgroundMode.COLOR, solidColorArgb = it), false) },
                    width = 30.dp, height = 36.dp, shape = RoundedCornerShape(4.dp),
                    spacing = 4.dp, tagPrefix = "background_color"
                )
            }
            items(PresetCatalog.solidColors) { argb ->
                val sel = current.mode == BackgroundMode.COLOR && current.solidColorArgb == argb
                Box(
                    modifier = Modifier
                        .size(width = 30.dp, height = 36.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(argb))
                        .border(if (sel) 2.dp else 0.dp, CyanPrimary, RoundedCornerShape(4.dp))
                        .clickable { onUpdate(current.copy(mode = BackgroundMode.COLOR, solidColorArgb = argb), false) }
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("GRADIENT", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(PresetCatalog.gradientPresets) { grad ->
                val sel = current.mode == BackgroundMode.GRADIENT &&
                    current.gradientStartArgb == grad.startArgb &&
                    current.gradientEndArgb == grad.endArgb
                Box(
                    modifier = Modifier
                        .size(width = 52.dp, height = 28.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Brush.horizontalGradient(listOf(Color(grad.startArgb), Color(grad.endArgb))))
                        .border(if (sel) 2.dp else 0.dp, CyanPrimary, RoundedCornerShape(4.dp))
                        .clickable {
                            onUpdate(
                                current.copy(
                                    mode = BackgroundMode.GRADIENT,
                                    gradientStartArgb = grad.startArgb,
                                    gradientEndArgb = grad.endArgb
                                ),
                                false
                            )
                        }
                )
            }
        }
    }
}

@Composable
fun VolumePanel(
    volume: Float,
    isMuted: Boolean,
    onVolumeChange: (Float) -> Unit,
    onMuteToggle: () -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Volume", onConfirm = onConfirm) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("${(volume * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = CyanPrimary)
            FilterChip(
                selected = isMuted,
                onClick = onMuteToggle,
                label = { Text(if (isMuted) "Muted" else "Mute") }
            )
        }
        Slider(
            value = volume,
            onValueChange = onVolumeChange,
            valueRange = 0f..2f,
            colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
        )
    }
}

@Composable
fun SpeedPanel(
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    onSpeedChangeFinished: () -> Unit = {},
    onConfirm: () -> Unit,
    curveActive: Boolean = false,
    onCurve: (() -> Unit)? = null
) {
    // Local slider value: speed commits are throttled in the ViewModel, so the thumb and the
    // label follow the finger at once instead of snapping back to the last committed value.
    var localSpeed by remember { mutableStateOf(speed) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(speed) { if (!dragging) localSpeed = speed }
    ToolPanelScaffold(title = "Speed", onConfirm = onConfirm) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (curveActive) {
                Text("Curve", style = MaterialTheme.typography.titleMedium, color = CyanPrimary)
            } else {
                Text(String.format("%.2fx", localSpeed), style = MaterialTheme.typography.titleMedium, color = CyanPrimary)
            }
            if (onCurve != null) {
                FilterChip(
                    selected = curveActive,
                    onClick = onCurve,
                    label = { Text("Curve") }
                )
            }
        }
        Slider(
            value = localSpeed,
            onValueChange = { dragging = true; localSpeed = it; onSpeedChange(it) },
            onValueChangeFinished = { dragging = false; onSpeedChangeFinished() },
            enabled = !curveActive,
            // 0.05x steps: a drag commits a handful of real changes instead of a continuous
            // stream of near-identical edits, each of which used to relayout the timeline,
            // rebuild the filmstrip and re-sync (seek) the preview.
            steps = 74,
            valueRange = 0.25f..4.0f,
            colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(0.5f, 0.75f, 1.0f, 1.5f, 2.0f, 3.0f)) { preset ->
                FilterChip(
                    selected = !curveActive && kotlin.math.abs(localSpeed - preset) < 0.05f,
                    enabled = !curveActive,
                    onClick = { localSpeed = preset; onSpeedChange(preset); onSpeedChangeFinished() },
                    label = { Text("${preset}x") }
                )
            }
        }
    }
}

@Composable
fun VoiceEnhancePanel(
    enabled: Boolean,
    onToggle: () -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Voice Enhance", onConfirm = onConfirm) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Studio Vocal Clarity", style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                Text("Boosts speech presence & normalizes loudness in real time.", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
            }
            Switch(
                checked = enabled,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(checkedThumbColor = StudioBg, checkedTrackColor = CyanPrimary)
            )
        }
    }
}

@Composable
fun VoiceEffectPanel(
    selected: VoiceEffectType,
    onSelect: (VoiceEffectType) -> Unit,
    /** Keep Pitch lives here (Audio Effects), not in Speed. Null = not offered for this item. */
    pitchPreserved: Boolean? = null,
    onPitchToggle: (() -> Unit)? = null,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Audio Effects", onConfirm = onConfirm) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(VoiceEffectType.entries) { fx ->
                FilterChip(
                    selected = fx == selected,
                    onClick = { onSelect(fx) },
                    label = { Text(fx.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyanContainer,
                        selectedLabelColor = CyanPrimary
                    )
                )
            }
        }
        if (pitchPreserved != null && onPitchToggle != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Keep Pitch", style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                    Text(
                        "Voice pitch stays the same when speed changes.",
                        style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary
                    )
                }
                Switch(
                    checked = pitchPreserved,
                    onCheckedChange = { onPitchToggle() },
                    colors = SwitchDefaults.colors(checkedThumbColor = StudioBg, checkedTrackColor = CyanPrimary)
                )
            }
        }
    }
}

/** One tile of the filter grid: a built-in preset, or a filter the user uploaded. */
private sealed interface FilterEntry {
    val label: String
    data class Builtin(val preset: FilterPreset) : FilterEntry { override val label get() = preset.label }
    data class Uploaded(val filter: com.example.catalog.UploadedFilter) : FilterEntry {
        override val label get() = filter.title
    }
}

@Composable
fun FilterPanel(
    selected: FilterPreset,
    intensity: Float,
    onSelect: (FilterPreset, Float) -> Unit,
    onApplyAll: () -> Unit,
    onConfirm: () -> Unit,
    /**
     * Kept for the existing callers only: the gallery previews every filter on the one
     * fixed preview picture (img_effect_preview), not on the selected clip.
     */
    @Suppress("UNUSED_PARAMETER") source: PreviewSource? = null,
    /** Id of the uploaded filter being edited (empty when a preset / nothing is). */
    selectedRef: String = "",
    onSelectUploaded: (com.example.catalog.UploadedFilter, Float) -> Unit = { _, _ -> },
    onApplyAllUploaded: (com.example.catalog.UploadedFilter, Float) -> Unit = { _, _ -> },
    /** Re-adjusting an already-added filter: controls only, no filter previews, canvas stays visible. */
    adjustOnly: Boolean = false
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { com.example.catalog.UploadedItems.init(ctx) }
    val uploaded by com.example.catalog.UploadedItems.filters.collectAsState()
    // Clock for the Settings dialog preview only (read in its graphics layer); gallery
    // tiles get OptionGridPanel's quantised, scroll-frozen clock.
    val timeState = previewLoop()
    val previewBitmap = rememberGalleryPreviewBitmap()
    val mono = setOf(FilterPreset.NOIR, FilterPreset.SEPIA)
    // Remembered so a recomposition that does not change the list does not hand the
    // grid a brand-new list (and recompose every visible tile) mid-scroll.
    val all: List<FilterEntry> = remember(uploaded) {
        FilterPreset.entries.map { FilterEntry.Builtin(it) } +
            uploaded.map { FilterEntry.Uploaded(it) }
    }
    val categories = remember {
        listOf("All" to { _: FilterEntry -> true },
            "Uploaded" to { e: FilterEntry -> e is FilterEntry.Uploaded },
            "Color" to { e: FilterEntry -> e is FilterEntry.Builtin && e.preset !in mono && e.preset != FilterPreset.RETRO },
            "Retro" to { e: FilterEntry -> e is FilterEntry.Builtin && (e.preset == FilterPreset.RETRO || e.preset == FilterPreset.SEPIA) },
            "Mono" to { e: FilterEntry -> e is FilterEntry.Builtin && e.preset in mono })
    }
    val selectedEntry: FilterEntry =
        all.firstOrNull { it is FilterEntry.Uploaded && it.filter.id == selectedRef }
            ?: FilterEntry.Builtin(selected)
    val uploadedSelected = (selectedEntry as? FilterEntry.Uploaded)?.filter
    var settingsFilter by remember { mutableStateOf<com.example.catalog.UploadedFilter?>(null) }
    // Long-pressed uploaded filter: Settings / Delete options (see UploadedLongPressDialog).
    var longPressFilter by remember { mutableStateOf<com.example.catalog.UploadedFilter?>(null) }
    longPressFilter?.let { f ->
        UploadedLongPressDialog(
            title = f.title,
            onSettings = { settingsFilter = f },
            onDelete = { deleteUploadedItem(ctx, com.example.catalog.KIND_FILTER, f.id, f.title) },
            onDismiss = { longPressFilter = null }
        )
    }
    settingsFilter?.let { f ->
        UploadedSettingsDialog(f.id, f.title, f.params, onDismiss = { settingsFilter = null }) { draft ->
            if (f.isShader) {
                // Same fixed preview picture as the gallery tile this was long-pressed from.
                Box(Modifier.fillMaxSize()
                    .lookEffect(VideoEffectPreset.CUSTOM,
                        draft["power"]?.firstOrNull() ?: f.power, 0L,
                        0f, 0f,
                        draft["speed"]?.firstOrNull() ?: f.speed,
                        draft["size"]?.firstOrNull() ?: f.size,
                        draft["blend"]?.firstOrNull() ?: f.blend, ref = f.id,
                        timeMsProvider = { (timeState.value * 1600f).toLong() })) {
                    GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize())
                }
            } else {
                val adj = f.adjust.copy(
                    exposure = draft["adjust_exposure"]?.firstOrNull() ?: f.adjust.exposure,
                    contrast = draft["adjust_contrast"]?.firstOrNull() ?: f.adjust.contrast,
                    saturation = draft["adjust_saturation"]?.firstOrNull() ?: f.adjust.saturation,
                    warmth = draft["adjust_warmth"]?.firstOrNull() ?: f.adjust.warmth,
                    brightness = draft["adjust_brightness"]?.firstOrNull() ?: f.adjust.brightness,
                    vignette = draft["adjust_vignette"]?.firstOrNull() ?: f.adjust.vignette
                )
                val matrix = if (f.matrix.size == 20) PresetCatalog.buildMatrix(f.matrix, 1f)
                else androidx.compose.ui.graphics.ColorMatrix(
                    com.example.model.AdjustShader.fallbackMatrix(adj))
                GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize(), ColorFilter.colorMatrix(matrix))
            }
        }
    }
    // The item's own Adjust controls. They are shown ONLY in adjustOnly mode: adding a
    // new filter or tapping Change shows the Preset Gallery alone, with no Adjust
    // controls under it, and Adjust shows these controls alone, with no gallery.
    val controls: @Composable ColumnScope.() -> Unit = {
        if (selected == FilterPreset.NONE && uploadedSelected == null) Text(
            "No filter applied to this item.", style = MaterialTheme.typography.labelSmall,
            color = StudioTextSecondary
        )
        if (selected != FilterPreset.NONE || uploadedSelected != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Intensity", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
            Spacer(Modifier.width(8.dp))
            Slider(
                value = intensity,
                onValueChange = { v ->
                    if (uploadedSelected != null) onSelectUploaded(uploadedSelected, v)
                    else onSelect(selected, v)
                },
                valueRange = 0f..1f, modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
            )
        }
        TextButton(onClick = {
            if (uploadedSelected != null) onApplyAllUploaded(uploadedSelected, intensity) else onApplyAll()
            onConfirm()
        }) { Text("Apply to all clips", color = CyanPrimary) }
    }
    if (adjustOnly) {
        ToolPanelScaffold(title = uploadedSelected?.title ?: selected.label, onConfirm = onConfirm, scrollable = true) { controls() }
        return
    }
    OptionGridPanel(
        searchHint = "Search filters", autoHideSearchBar = true, options = all, selected = selectedEntry, label = { it.label },
        itemKey = { e ->
            when (e) {
                is FilterEntry.Builtin -> "builtin:${e.preset.name}"
                is FilterEntry.Uploaded -> "uploaded:${e.filter.id}"
            }
        },
        categories = categories,
        onSelect = { e ->
            when (e) {
                is FilterEntry.Builtin -> onSelect(e.preset, intensity)
                is FilterEntry.Uploaded -> onSelectUploaded(e.filter, intensity)
            }
        }, onConfirm = onConfirm,
        headerAction = { UploadFileButton(com.example.catalog.KIND_FILTER, "upload_filter_file") },
        onLongPress = { e -> if (e is FilterEntry.Uploaded) longPressFilter = e.filter },
        emptyText = "No uploaded filters yet.\nTap the upload icon to add filter files.",
        badge = { e -> GalleryBadge(if (e is FilterEntry.Uploaded) "Uploaded" else "Free") }
        // No footer: the Preset Gallery alone fills the panel (Adjust is separate).
    ) { e, tileTimeMs ->
        // Every filter is previewed on the same fixed picture, never the selected clip.
        // Colour matrices are remembered per tile instead of rebuilt on recomposition.
        when (e) {
            is FilterEntry.Builtin -> {
                val colorFilter = remember(e.preset) {
                    ColorFilter.colorMatrix(PresetCatalog.buildComposeColorMatrix(e.preset, 1f))
                }
                GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize(), colorFilter)
            }
            is FilterEntry.Uploaded -> {
                val f = e.filter
                if (f.isShader) {
                    Box(Modifier.fillMaxSize()
                        .lookEffect(VideoEffectPreset.CUSTOM, f.power, 0L,
                            0f, 0f, f.speed, f.size, f.blend,
                            ref = f.id, timeMsProvider = { tileTimeMs.value })) {
                        GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize())
                    }
                } else {
                    val colorFilter = remember(f) {
                        val matrix = if (f.matrix.size == 20) PresetCatalog.buildMatrix(f.matrix, 1f)
                        else androidx.compose.ui.graphics.ColorMatrix(
                            com.example.model.AdjustShader.fallbackMatrix(f.adjust)
                        )
                        ColorFilter.colorMatrix(matrix)
                    }
                    GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize(), colorFilter)
                }
            }
        }
    }
}

/** One tile of the effect grid: a built-in effect, or an effect of the server catalog. */
private sealed interface FxEntry {
    val label: String
    data class Builtin(val preset: VideoEffectPreset) : FxEntry { override val label get() = preset.label }
    data class Remote(val item: com.example.catalog.CatalogItem) : FxEntry { override val label get() = item.title }
}

/**
 * Sound-reaction buttons in one serial row: BEAT, BASS, LEVEL, MID, TREBLE
 * ([includeAll] adds the RGB Split panel's "All" in front). Tapping one makes that
 * part of the music drive the item (and turns its Music Sync on).
 */
@Composable
private fun MusicReactionButtons(
    selected: MusicReaction,
    includeAll: Boolean,
    tagPrefix: String,
    onSelect: (MusicReaction) -> Unit
) {
    val options = if (includeAll) listOf(MusicReaction.ALL) + VisualizerReactions else VisualizerReactions
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { r ->
            val on = selected == r
            Text(
                r.label, style = MaterialTheme.typography.labelSmall,
                color = if (on) StudioBg else StudioTextSecondary,
                maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .background(if (on) CyanPrimary else StudioPanelElevated)
                    .clickable { onSelect(r) }
                    .padding(vertical = 8.dp)
                    .testTag("${tagPrefix}_${r.name.lowercase()}")
            )
        }
    }
}

/**
 * One Effect gallery tile: the effect running live on the one fixed preview picture
 * ([rememberGalleryPreviewBitmap]) — the same picture for built-in, catalog and uploaded
 * effects alike, never the selected clip and never a catalog preview picture. The
 * animation clock is read inside the tile's graphics layer (see lookEffect's
 * timeMsProvider), so animating tiles do not recompose; [tileTimeMs] is quantised and
 * freezes while the gallery scrolls (see galleryTileTimeMs).
 */
@Composable
private fun EffectTilePreview(
    bitmap: androidx.compose.ui.graphics.ImageBitmap?,
    preset: VideoEffectPreset,
    power: Float,
    speed: Float,
    size: Float,
    blend: Float,
    ref: String,
    tileTimeMs: State<Long>
) {
    Box(
        Modifier.fillMaxSize().lookEffect(
            preset, power, 0L, 0f, 0f, speed, size, blend,
            ref = ref, timeMsProvider = { tileTimeMs.value }
        )
    ) {
        GalleryPreviewImage(bitmap, Modifier.fillMaxSize())
    }
}

/**
 * Effect chooser. Built-in effects come first, then the effects of the server catalog: those only show a preview until
 * the user taps one (that one is downloaded once, then applied; it works offline afterwards). A long press saves /
 * unsaves any effect (an uploaded effect instead offers its Settings / Delete options); the "Saved" tab lists
 * only saved effects (stickers have their own Saved tab). The Trending tab shows the most used effects first.
 */
@Composable
fun EffectPanel(
    selected: VideoEffectPreset,
    intensity: Float,
    /** Catalog id of the downloaded effect when [selected] is CUSTOM. */
    selectedRef: String = "",
    onSelect: (VideoEffectPreset, Float) -> Unit,
    onConfirm: () -> Unit,
    /**
     * Kept for the existing callers only: the gallery no longer previews effects on the
     * selected clip — every effect is shown on the one fixed preview picture
     * (img_effect_preview), so this is intentionally unused.
     */
    @Suppress("UNUSED_PARAMETER") source: PreviewSource? = null,
    speed: Float = 1f,
    size: Float = 1f,
    blend: Float = 1f,
    onKnob: (EffectKnob, Float) -> Unit = { _, _ -> },
    onUseCatalogEffect: (com.example.catalog.CatalogItem) -> Unit = {},
    /** The selected effect moves with the music; the switch below turns that on / off. */
    musicSync: Boolean = false,
    onMusicSync: (Boolean) -> Unit = {},
    /** RGB Split sound reaction (BEAT / BASS / LEVEL / MID / TREBLE). */
    musicReaction: com.example.model.MusicReaction = com.example.model.MusicReaction.ALL,
    onMusicReaction: (com.example.model.MusicReaction) -> Unit = {},
    /** Re-adjusting an already-added effect: controls only, no effect previews, canvas stays visible. */
    adjustOnly: Boolean = false
) {
    // Animation clock for the Settings dialog preview only, read inside its graphics
    // layer. The gallery tiles get their clock from OptionGridPanel (quantised, frozen
    // while scrolling, read in the layer) — reading a clock in composition and passing
    // the value into every tile recomposed the whole visible grid at 60fps, a main
    // cause of the galleries' scroll lag.
    val timeState = previewLoop()
    // The one fixed preview picture for every effect tile, decoded once and shared.
    val previewBitmap = rememberGalleryPreviewBitmap()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = remember { com.example.catalog.CatalogStore.get(ctx) }
    val scope = rememberCoroutineScope()
    val remote by store.effects.collectAsState()
    val uploadedFx by com.example.catalog.UploadedItems.effects.collectAsState()
    val downloaded by store.downloaded.collectAsState()
    val downloading by store.downloading.collectAsState()
    val saved by store.saved.collectAsState()
    val loading by store.loading.collectAsState()
    val errors by store.errors.collectAsState()
    LaunchedEffect(Unit) {
        com.example.catalog.UploadedItems.init(ctx)
        store.refresh(com.example.catalog.KIND_EFFECT)
    }

    val builtin = remember { VideoEffectPreset.entries.filter { it != VideoEffectPreset.CUSTOM }.map { FxEntry.Builtin(it) } }
    // saved list, newest first (a saved catalog effect is listed from its own stored description: shows offline too)
    val savedEntries: List<FxEntry> = remember(saved) {
        saved.filter { it.kind == com.example.catalog.KIND_EFFECT }.mapNotNull { e ->
            if (e.source == com.example.catalog.SOURCE_BUILTIN)
                VideoEffectPreset.entries.firstOrNull { it.name == e.id && it != VideoEffectPreset.NONE }?.let { FxEntry.Builtin(it) }
            else e.item?.takeIf { it.usable }?.let { FxEntry.Remote(it) }
        }
    }
    fun keyOf(e: FxEntry) = when (e) {
        is FxEntry.Builtin -> "builtin:${e.preset.name}"
        is FxEntry.Remote -> "remote:${e.item.id}"
    }
    // Remembered: rebuilding these lists (with their nested none{} scans) and handing the
    // grid a new `all` list on every recomposition made the grid re-diff/recompose its
    // visible tiles for changes that had nothing to do with the list itself.
    val (savedOnly, all) = remember(builtin, uploadedFx, remote, savedEntries) {
        val remoteIds = remote.map { it.id }.toSet()
        // saved catalog effects that the current online list does not contain (offline / removed): Saved tab only
        val savedOnly = savedEntries.filterIsInstance<FxEntry.Remote>()
            .filter { it.item.id !in remoteIds && uploadedFx.none { u -> u.id == it.item.id } }
        // Uploaded effects sit right after the built-ins, so a file just uploaded is easy to find.
        val all: List<FxEntry> = builtin + uploadedFx.map { FxEntry.Remote(it) } +
            remote.filter { r -> uploadedFx.none { it.id == r.id } }.map { FxEntry.Remote(it) } + savedOnly
        savedOnly to all
    }
    val savedKeys = remember(savedEntries) { savedEntries.map { keyOf(it) }.toSet() }
    fun tab(name: String, vararg n: String): Pair<String, (FxEntry) -> Boolean> = name to { e: FxEntry ->
        (e is FxEntry.Builtin && e.preset.name in n) ||
            (e is FxEntry.Remote && e.item.category.equals(name, ignoreCase = true) && e !in savedOnly)
    }

    fun useEntry(e: FxEntry) {
        when (e) {
            is FxEntry.Builtin -> {
                onSelect(e.preset, intensity)
                // Engagement for Trending: counted when the effect is actually applied.
                if (e.preset != VideoEffectPreset.NONE) store.recordUse(keyOf(e))
            }
            is FxEntry.Remote -> scope.launch {
                // An uploaded effect is already on the device: use it directly, no download.
                if (com.example.catalog.UploadedItems.isUploadedId(e.item.id)) {
                    onUseCatalogEffect(e.item); store.recordUse(keyOf(e))
                } else if (store.ensureDownloaded(e.item)) {
                    onUseCatalogEffect(store.localDefinition(e.item)); store.recordUse(keyOf(e))
                } else catalogToast(ctx, store.failureMessage(e.item))
            }
        }
    }
    fun toggleSave(e: FxEntry) {
        val entry = when (e) {
            is FxEntry.Builtin -> if (e.preset == VideoEffectPreset.NONE) return
                else com.example.catalog.SavedEntry(com.example.catalog.SOURCE_BUILTIN, com.example.catalog.KIND_EFFECT, e.preset.name)
            is FxEntry.Remote -> com.example.catalog.SavedEntry(
                com.example.catalog.SOURCE_REMOTE, com.example.catalog.KIND_EFFECT, e.item.id, e.item)
        }
        catalogToast(ctx, if (store.toggleSaved(entry)) "Effect saved" else "Removed from saved effects")
    }

    var settingsItem by remember { mutableStateOf<com.example.catalog.CatalogItem?>(null) }
    // Long-pressed uploaded effect: Settings / Delete options (see UploadedLongPressDialog).
    var longPressItem by remember { mutableStateOf<com.example.catalog.CatalogItem?>(null) }
    longPressItem?.let { item ->
        UploadedLongPressDialog(
            title = item.title,
            onSettings = { settingsItem = item },
            onDelete = { deleteUploadedItem(ctx, com.example.catalog.KIND_EFFECT, item.id, item.title) },
            onDismiss = { longPressItem = null }
        )
    }
    settingsItem?.let { item ->
        UploadedSettingsDialog(item.id, item.title, item.params, onDismiss = { settingsItem = null }) { draft ->
            // Same fixed preview picture as the gallery tile this was long-pressed from.
            Box(Modifier.fillMaxSize()
                .lookEffect(item.renderPreset ?: VideoEffectPreset.CUSTOM,
                    draft["power"]?.firstOrNull() ?: item.power, 0L,
                    0f, 0f,
                    draft["speed"]?.firstOrNull() ?: item.speed,
                    draft["size"]?.firstOrNull() ?: item.size,
                    draft["blend"]?.firstOrNull() ?: item.blend,
                    ref = if (item.isCustom) item.id else "",
                    timeMsProvider = { (timeState.value * 1600f).toLong() })) {
                GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize())
            }
        }
    }
    // Gallery-only notice (catalog loading / retry): part of the Preset Gallery, never
    // an Adjust control, so the gallery still shows alone when adding or changing.
    val galleryNotice: @Composable ColumnScope.() -> Unit = {
        if (com.example.catalog.KIND_EFFECT in loading) {
            Text("Loading more effects…", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
        } else if (remote.isEmpty() && com.example.catalog.KIND_EFFECT in errors) {
            Text(
                "Online effects unavailable · Retry", style = MaterialTheme.typography.labelSmall, color = CyanPrimary,
                modifier = Modifier.clickable { store.refresh(com.example.catalog.KIND_EFFECT, force = true) }.padding(vertical = 4.dp)
            )
        }
    }
    // The item's own Adjust controls, shown ONLY in adjustOnly mode (see FilterPanel).
    val controls: @Composable ColumnScope.() -> Unit = {
        if (selected == VideoEffectPreset.NONE) Text(
            "No effect applied to this item.", style = MaterialTheme.typography.labelSmall,
            color = StudioTextSecondary
        )
        // Music Sync on: BEAT -> BASS -> LEVEL -> MID -> TREBLE at the very top of
        // the Adjust section, each button adjusting the effect with that part of
        // the music separately.
        if (selected != VideoEffectPreset.NONE && musicSync) {
            Text(
                "Sound Reaction", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary
            )
            MusicReactionButtons(
                musicReaction,
                includeAll = selected == VideoEffectPreset.RGB_SPLIT,
                tagPrefix = "effect_reaction", onSelect = onMusicReaction
            )
        }
        if (selected != VideoEffectPreset.NONE) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Music Sync", style = MaterialTheme.typography.labelSmall,
                    color = StudioTextSecondary, modifier = Modifier.weight(1f)
                )
                Switch(checked = musicSync, onCheckedChange = onMusicSync)
            }
        }
        // One slider per control the selected effect actually has (Power, Speed, its own knob, Blend).
        val knobs = effectControls(selected, selectedRef)
        if (knobs.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
            knobs.forEach { c ->
                val v = when (c.knob) {
                    EffectKnob.POWER -> intensity
                    EffectKnob.SPEED -> speed
                    EffectKnob.SIZE -> size
                    EffectKnob.BLEND -> blend
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        c.label, style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary,
                        maxLines = 1, modifier = Modifier.width(84.dp)
                    )
                    ThinSlider(
                        value = v, onValueChange = { onKnob(c.knob, it) },
                        valueRange = c.min..c.max, modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (c.knob == EffectKnob.SPEED || c.knob == EffectKnob.SIZE) String.format("%.1fx", v)
                        else "${(v * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary,
                        modifier = Modifier.width(40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End
                    )
                }
            }
        }
    }
    // Remembered so the grid's filtered list stays the same instance across recompositions
    // that do not change the categories (see OptionGridPanel).
    val categories = remember(savedOnly, savedKeys) {
        listOf(
            "Trending" to { e: FxEntry -> e !in savedOnly },
            "Uploaded" to { e: FxEntry -> e is FxEntry.Remote && com.example.catalog.UploadedItems.isUploadedId(e.item.id) },
            tab("Retro", "RETRO_VHS", "FILM_GRAIN", "RETRO_TV", "GLITCHY_DIGITS", "RGB_SPLIT", "CYBER_TRACKING"),
            tab("Motion", "SHAKE_PRO", "ZOOM_BURST", "HEARTBEAT", "WAVY", "RIPPLE", "STROBE"),
            tab("Light", "LIGHT_LEAK", "DREAMY_GLOW", "SHINY_BILLBOARD", "NEON_OUTLINE", "RAINBOW", "INTO_STARDUST", "SNOWFALL"),
            "Saved" to { e: FxEntry -> keyOf(e) in savedKeys })
    }
    // Trending: most used first, higher engagement towards the top (see trendingOrder).
    // The counts are the ones from when this gallery opened, so applying an effect
    // never reshuffles the tiles being browsed; it orders the next opening instead.
    // Every other tab keeps its usual order.
    val trendingUsage = remember { store.usageCounts.value }
    val trendingSaved = remember { savedKeys }
    val trendingDownloaded = remember { downloaded }
    val orderShown = remember(trendingUsage, trendingSaved, trendingDownloaded) {
        { tabName: String, items: List<FxEntry> ->
            if (tabName != "Trending") items else com.example.catalog.trendingOrder(
                items,
                useCount = { trendingUsage[keyOf(it)] ?: 0 },
                saved = { keyOf(it) in trendingSaved },
                downloaded = { it is FxEntry.Remote && it.item.key in trendingDownloaded }
            )
        }
    }
    if (adjustOnly) {
        ToolPanelScaffold(title = effectLabel(selected, selectedRef), onConfirm = onConfirm, scrollable = true) { controls() }
        return
    }
    OptionGridPanel(
        searchHint = "Search effects", autoHideSearchBar = true, options = all,
        itemKey = { keyOf(it) },
        selected = (if (selected == VideoEffectPreset.CUSTOM) all.firstOrNull { it is FxEntry.Remote && it.item.id == selectedRef } else null)
            ?: FxEntry.Builtin(selected) as FxEntry,
        label = { it.label },
        categories = categories,
        orderShown = orderShown,
        onSelect = { useEntry(it) }, onConfirm = onConfirm,
        headerAction = { UploadFileButton(com.example.catalog.KIND_EFFECT, "upload_effect_file") },
        onLongPress = { e ->
            // Long-press an uploaded file: Settings / Delete options. Others: save / unsave as before.
            if (e is FxEntry.Remote && com.example.catalog.UploadedItems.isUploadedId(e.item.id)) {
                longPressItem = e.item
            } else toggleSave(e)
        },
        emptyText = "No saved effects yet.\nPress and hold an effect to save it.",
        badge = { e ->
            when (e) {
                is FxEntry.Builtin -> if (e.preset != VideoEffectPreset.NONE) GalleryBadge("Free")
                is FxEntry.Remote -> if (com.example.catalog.UploadedItems.isUploadedId(e.item.id)) GalleryBadge("Uploaded")
                else CatalogStateBadge(e.item.key in downloaded, e.item.key in downloading)
            }
            if (keyOf(e) in savedKeys) SavedMark()
        },
        footer = galleryNotice,
    ) { e, tileTimeMs ->
        // Every effect — built-in, catalog or uploaded — is previewed live on the same
        // fixed picture. A catalog preview picture is deliberately not used here, and
        // neither is the selected clip. A downloaded shader effect previews live once its
        // code is on the device (after the first tap); before that the tile shows the
        // plain fixed picture, never another effect's look.
        when (e) {
            is FxEntry.Builtin -> EffectTilePreview(
                previewBitmap, e.preset, 0.8f, 1f, 1f, 1f, "", tileTimeMs
            )
            is FxEntry.Remote -> {
                val fx = e.item
                EffectTilePreview(
                    previewBitmap, fx.renderPreset ?: VideoEffectPreset.NONE,
                    fx.power, fx.speed, fx.size, fx.blend,
                    if (fx.isCustom) fx.id else "", tileTimeMs
                )
            }
        }
    }
}

/** One visualizer tile: a built-in one, or one loaded from the database (catalog kind "visualizer"). */
private sealed interface VizEntry {
    val label: String
    val ref: String
    data class Builtin(val viz: com.example.model.BuiltinVisualizers.Viz) : VizEntry {
        override val label get() = viz.title
        override val ref get() = viz.ref
    }
    data class Remote(val item: com.example.catalog.CatalogItem) : VizEntry {
        override val label get() = item.title
        override val ref get() = item.id
    }
}

/**
 * Visualizer chooser: built-in visualizers first, then the visualizer effects loaded from
 * the database. Picking one adds it over the music with music sync on, so it adjusts to
 * the music and moves with the beat automatically (preview and export).
 */
@Composable
fun VisualizerPanel(
    selectedRef: String = "",
    onSelectBuiltin: (String) -> Unit,
    onUseCatalogVisualizer: (com.example.catalog.CatalogItem) -> Unit,
    onConfirm: () -> Unit,
    /**
     * Kept for the existing callers only: the gallery previews every visualizer on the
     * one fixed preview picture (img_effect_preview), not on the selected clip.
     */
    @Suppress("UNUSED_PARAMETER") source: PreviewSource? = null,
    /** The Visualizer item being edited (its settings show below), null when adding a new one. */
    settings: com.example.model.EffectLayer? = null,
    onSetting: (String, Float) -> Unit = { _, _ -> },
    onMusicSync: (Boolean) -> Unit = {},
    /** BEAT / BASS / LEVEL / MID / TREBLE button tapped: that part of the music drives the visualizer. */
    onMusicReaction: (MusicReaction) -> Unit = {},
    onResetSettings: () -> Unit = {},
    /** Re-adjusting an already-added visualizer: controls only, no previews, canvas stays visible. */
    adjustOnly: Boolean = false
) {
    // Clock for the Settings dialog preview only (read in its graphics layer); gallery
    // tiles get OptionGridPanel's quantised, scroll-frozen clock.
    val timeState = previewLoop()
    val previewBitmap = rememberGalleryPreviewBitmap()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Instant entry: the first frame must not pay for the catalog store
    // (its constructor reads every index + uploaded item from disk), the
    // uploaded-items scan, or a dozen tile shader compiles — that was the
    // first-click delay. Built-in visualizers show at once and every tile,
    // Check, Upload, tab and the search field is clickable from the first
    // frame (no timed click-blocking of any kind); the store loads on IO
    // and its items join when ready (the editor also prewarms it on open,
    // so usually it is already there).
    var store by remember { mutableStateOf(com.example.catalog.CatalogStore.peek()) }
    val scope = rememberCoroutineScope()
    val emptyItems = remember { kotlinx.coroutines.flow.MutableStateFlow<List<com.example.catalog.CatalogItem>>(emptyList()) }
    val emptyKeys = remember { kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet()) }
    val emptyErrors = remember { kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap()) }
    val remote by (store?.visualizers ?: emptyItems).collectAsState()
    val uploadedViz by com.example.catalog.UploadedItems.visualizers.collectAsState()
    val downloaded by (store?.downloaded ?: emptyKeys).collectAsState()
    val downloading by (store?.downloading ?: emptyKeys).collectAsState()
    val loading by (store?.loading ?: emptyKeys).collectAsState()
    val errors by (store?.errors ?: emptyErrors).collectAsState()
    val openedAtMs = remember { System.currentTimeMillis() }
    LaunchedEffect(Unit) {
        com.example.model.BuiltinVisualizers.register()
        val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.example.catalog.UploadedItems.init(ctx.applicationContext)
            com.example.catalog.CatalogStore.get(ctx.applicationContext)
        }
        store = loaded
        loaded.refresh(com.example.catalog.KIND_VISUALIZER)
    }
    // Remembered so a recomposition that does not change the list does not hand the
    // grid a brand-new list (and recompose every visible tile) mid-scroll.
    val all: List<VizEntry> = remember(uploadedViz, remote) {
        com.example.model.BuiltinVisualizers.all.map { VizEntry.Builtin(it) } +
            uploadedViz.map { VizEntry.Remote(it) } +
            remote.filter { r -> uploadedViz.none { it.id == r.id } }.map { VizEntry.Remote(it) }
    }
    val categories = remember {
        listOf(
            "Visualizer" to { _: VizEntry -> true },
            "Uploaded" to { e: VizEntry -> e is VizEntry.Remote && com.example.catalog.UploadedItems.isUploadedId(e.item.id) }
        )
    }

    fun useEntry(e: VizEntry) {
        when (e) {
            is VizEntry.Builtin -> onSelectBuiltin(e.ref)
            is VizEntry.Remote -> scope.launch {
                val s = store ?: return@launch
                if (com.example.catalog.UploadedItems.isUploadedId(e.item.id)) onUseCatalogVisualizer(e.item)
                else if (s.ensureDownloaded(e.item)) onUseCatalogVisualizer(s.localDefinition(e.item))
                else catalogToast(ctx, s.failureMessage(e.item))
            }
        }
    }

    var settingsViz by remember { mutableStateOf<com.example.catalog.CatalogItem?>(null) }
    // Long-pressed uploaded visualizer: Settings / Delete options (see UploadedLongPressDialog).
    var longPressViz by remember { mutableStateOf<com.example.catalog.CatalogItem?>(null) }
    longPressViz?.let { item ->
        UploadedLongPressDialog(
            title = item.title,
            onSettings = { settingsViz = item },
            onDelete = { deleteUploadedItem(ctx, com.example.catalog.KIND_VISUALIZER, item.id, item.title) },
            onDismiss = { longPressViz = null }
        )
    }
    settingsViz?.let { item ->
        UploadedSettingsDialog(item.id, item.title, item.params, onDismiss = { settingsViz = null }) { draft ->
            // Same fixed preview picture as the gallery tile this was long-pressed from.
            Box(Modifier.fillMaxSize()
                .lookEffect(item.renderPreset ?: VideoEffectPreset.CUSTOM,
                    draft["power"]?.firstOrNull() ?: item.power, 0L,
                    0f, 0f,
                    draft["speed"]?.firstOrNull() ?: item.speed,
                    draft["size"]?.firstOrNull() ?: item.size,
                    draft["blend"]?.firstOrNull() ?: item.blend,
                    ref = if (item.isCustom) item.id else "", demoMusic = true,
                    timeMsProvider = { (timeState.value * 1600f).toLong() })) {
                GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize())
            }
        }
    }
    // Gallery-only notice (catalog loading / retry), as in EffectPanel.
    val galleryNotice: @Composable ColumnScope.() -> Unit = {
        if (com.example.catalog.KIND_VISUALIZER in loading) {
            Text(
                "Loading visualizers from the database…",
                style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary
            )
        } else if (remote.isEmpty() && com.example.catalog.KIND_VISUALIZER in errors) {
            Text(
                "Database visualizers unavailable · Retry",
                style = MaterialTheme.typography.labelSmall, color = CyanPrimary,
                modifier = Modifier.clickable {
                    store?.refresh(com.example.catalog.KIND_VISUALIZER, force = true)
                }.padding(vertical = 4.dp)
            )
        }
    }
    // The item's own Adjust controls, shown ONLY in adjustOnly mode (see FilterPanel):
    // adding a new visualizer or tapping Change shows the Preset Gallery alone.
    val controls: @Composable ColumnScope.() -> Unit = {
        // Reaction buttons first, at the very top of the edit panel, in serial order:
        // BEAT -> BASS -> LEVEL -> MID -> TREBLE. Each tap makes that part of the
        // music drive this visualizer.
        if (settings != null) {
            Text(
                "Sound Reaction", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary
            )
            Spacer(Modifier.height(6.dp))
            MusicReactionButtons(
                selected = settings.musicReaction, includeAll = false,
                tagPrefix = "viz_reaction", onSelect = onMusicReaction
            )
            Spacer(Modifier.height(8.dp))
        }
        Text(
            "The visualizer adjusts to the music and moves with the beat automatically.",
            style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary
        )
        // Settings of the selected Visualizer item: sensitivity, size, opacity, speed,
        // colour and position - live in the preview and in the export.
        if (settings != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Music Sync", style = MaterialTheme.typography.labelSmall,
                    color = StudioTextSecondary, modifier = Modifier.weight(1f)
                )
                Switch(checked = settings.musicSync, onCheckedChange = onMusicSync)
            }
            val rows = listOf(
                Triple("Sensitivity", "sensitivity", settings.vizSensitivity to (0.2f..2.5f)),
                Triple("Power", "power", settings.intensity to (0.1f..1f)),
                Triple("Size", "size", settings.size to (0.5f..2f)),
                // Opacity lives in the clip toolbar (keyframe-linked), not in Adjust.
                Triple("Speed", "speed", settings.speed to (0.25f..3f)),
                Triple("Colour", "hue", settings.vizHue to (-180f..180f)),
                Triple("Position X", "posX", settings.vizPosX to (-0.5f..0.5f)),
                Triple("Position Y", "posY", settings.vizPosY to (-0.5f..0.5f))
            )
            Column(Modifier.fillMaxWidth()) {
                rows.forEach { (label, key, vr) ->
                    val (v, range) = vr
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            label, style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary,
                            maxLines = 1, modifier = Modifier.width(84.dp)
                        )
                        ThinSlider(
                            value = v, onValueChange = { onSetting(key, it) },
                            valueRange = range, modifier = Modifier.weight(1f)
                        )
                        Text(
                            when (key) {
                                "hue" -> "${v.toInt()}°"
                                "posX", "posY" -> "${(v * 100).toInt()}%"
                                "power" -> "${(v * 100).toInt()}%"
                                else -> String.format("%.1fx", v)
                            },
                            style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary,
                            modifier = Modifier.width(44.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.End
                        )
                    }
                }
            }
            Text(
                "Reset settings", style = MaterialTheme.typography.labelSmall, color = CyanPrimary,
                modifier = Modifier.clickable { onResetSettings() }.padding(vertical = 4.dp)
            )
        }
    }
    if (adjustOnly) {
        ToolPanelScaffold(title = all.firstOrNull { it.ref == selectedRef }?.label ?: "Visualizer", onConfirm = onConfirm, scrollable = true) { controls() }
        return
    }
    OptionGridPanel(
        searchHint = "Search visualizers", autoHideSearchBar = true, options = all,
        itemKey = { e ->
            when (e) {
                is VizEntry.Builtin -> "builtin:${e.ref}"
                is VizEntry.Remote -> "remote:${e.ref}"
            }
        },
        selected = all.firstOrNull { it.ref == selectedRef } ?: all.first(),
        label = { it.label },
        categories = categories,
        onSelect = { useEntry(it) }, onConfirm = onConfirm,
        headerAction = { UploadFileButton(com.example.catalog.KIND_VISUALIZER, "upload_visualizer_file") },
        onLongPress = { e ->
            // Long-press an uploaded file: Settings / Delete options.
            if (e is VizEntry.Remote && com.example.catalog.UploadedItems.isUploadedId(e.item.id)) {
                longPressViz = e.item
            }
        },
        emptyText = "No visualizers yet.",
        badge = { e ->
            when (e) {
                is VizEntry.Builtin -> GalleryBadge("Free")
                is VizEntry.Remote -> if (com.example.catalog.UploadedItems.isUploadedId(e.item.id)) GalleryBadge("Uploaded")
                else CatalogStateBadge(e.item.key in downloaded, e.item.key in downloading)
            }
        },
        footer = galleryNotice,
    ) { e, tileTimeMs ->
        // Every visualizer is previewed live on the same fixed picture — never the
        // selected clip and never a catalog preview picture. A downloaded visualizer
        // whose code is not on the device yet shows the plain fixed picture.
        // The shader previews switch on staggered, a few per frame, AFTER the
        // panel is already on screen: compiling every visible tile's shader in
        // the opening frame was the other half of the first-click delay.
        // Tiles entering later (scrolling) are past the stagger and start at once.
        // The stagger is visual only: the tile shows the fixed picture meanwhile
        // and stays tappable the whole time.
        val staggerMs = galleryPreviewStaggerMs(all.indexOf(e))
        var previewReady by remember(e.ref) {
            mutableStateOf(System.currentTimeMillis() - openedAtMs >= staggerMs)
        }
        LaunchedEffect(e.ref) {
            if (!previewReady) {
                val remaining = staggerMs - (System.currentTimeMillis() - openedAtMs)
                if (remaining > 0L) kotlinx.coroutines.delay(remaining)
                previewReady = true
            }
        }
        Box(
            if (previewReady) {
                Modifier.fillMaxSize()
                    .lookEffect(
                        VideoEffectPreset.CUSTOM, 0.9f, 0L,
                        0f, 0f,
                        ref = e.ref, demoMusic = true,
                        timeMsProvider = { tileTimeMs.value }
                    )
            } else Modifier.fillMaxSize()
        ) {
            GalleryPreviewImage(previewBitmap, Modifier.fillMaxSize())
        }
    }
}
