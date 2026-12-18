package com.example.ui.editor

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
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
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = StudioPanel,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
            content()
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
fun CanvasPanel(
    currentRatio: AspectRatioPreset,
    fitFill: Boolean,
    customW: Int,
    customH: Int,
    onUpdate: (AspectRatioPreset, Boolean) -> Unit,
    onFitFill: (Boolean) -> Unit,
    onCustomSize: (Int, Int) -> Unit,
    onResetToMedia: () -> Unit,
    onConfirm: () -> Unit
) {
    val hasCustom = customW > 0 && customH > 0
    ToolPanelScaffold(title = "Canvas", onConfirm = onConfirm) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            items(AspectRatioPreset.entries.toList(), key = { it.name }) { ratio ->
                SizeCard(
                    label = ratio.label,
                    icon = sizeIconFor(ratio.ratioW / ratio.ratioH),
                    picked = !hasCustom && ratio == currentRatio,
                    onClick = { onUpdate(ratio, fitFill) },
                    tag = "canvas_ratio_${ratio.name.lowercase()}"
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        // Custom size: starts as the resolution of the first media, the user can type any other size.
        var wText by remember(customW, customH) { mutableStateOf(if (hasCustom) customW.toString() else "") }
        var hText by remember(customW, customH) { mutableStateOf(if (hasCustom) customH.toString() else "") }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Custom", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
            OutlinedTextField(
                value = wText,
                onValueChange = { v -> wText = v.filter { it.isDigit() }.take(5) },
                label = { Text("W") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.weight(1f).testTag("canvas_custom_w")
            )
            Text("×", color = StudioTextSecondary)
            OutlinedTextField(
                value = hText,
                onValueChange = { v -> hText = v.filter { it.isDigit() }.take(5) },
                label = { Text("H") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.weight(1f).testTag("canvas_custom_h")
            )
            FilterChip(
                selected = false,
                onClick = {
                    val w = wText.toIntOrNull() ?: 0
                    val h = hText.toIntOrNull() ?: 0
                    if (w >= 16 && h >= 16) onCustomSize(w, h)
                },
                label = { Text("Set") },
                modifier = Modifier.testTag("canvas_custom_apply")
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Frame Fit", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
            FilterChip(
                selected = !fitFill,
                onClick = { onFitFill(false) },
                label = { Text("Fit") }
            )
            FilterChip(
                selected = fitFill,
                onClick = { onFitFill(true) },
                label = { Text("Fill") }
            )
            FilterChip(
                selected = false,
                onClick = onResetToMedia,
                label = { Text("Match video") },
                modifier = Modifier.testTag("canvas_match_media")
            )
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
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            item {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(StudioPanelElevated)
                        .border(if (current.mode == BackgroundMode.NONE) 2.dp else 0.dp, CyanPrimary, CircleShape)
                        .clickable { onUpdate(current.copy(mode = BackgroundMode.NONE), false) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.DoNotDisturb, contentDescription = "None", tint = StudioTextPrimary)
                }
            }
            item {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(StudioPanelElevated)
                        .border(if (current.mode == BackgroundMode.IMAGE) 2.dp else 0.dp, CyanPrimary, CircleShape)
                        .clickable(onClick = onPickImage),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = "Pick image", tint = StudioTextPrimary)
                }
            }
            items(listOf(1, 2, 3, 4)) { level ->
                val sel = current.mode == BackgroundMode.BLUR && current.blurLevel == level
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(StudioPanelElevated)
                        .border(if (sel) 2.dp else 0.dp, CyanPrimary, CircleShape)
                        .clickable { onUpdate(current.copy(mode = BackgroundMode.BLUR, blurLevel = level), false) }
                ) {
                    if (previewThumbUri != null) {
                        AsyncImage(
                            model = previewThumbUri,
                            contentDescription = "Blur $level",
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
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("COLOR", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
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
    pitchPreserved: Boolean,
    showPitchToggle: Boolean,
    onSpeedChange: (Float) -> Unit,
    onPitchToggle: () -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Speed", onConfirm = onConfirm) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(String.format("%.2fx", speed), style = MaterialTheme.typography.titleMedium, color = CyanPrimary)
            if (showPitchToggle) {
                FilterChip(
                    selected = pitchPreserved,
                    onClick = onPitchToggle,
                    label = { Text("Keep Pitch") }
                )
            }
        }
        Slider(
            value = speed,
            onValueChange = onSpeedChange,
            valueRange = 0.25f..4.0f,
            colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(0.5f, 0.75f, 1.0f, 1.5f, 2.0f, 3.0f)) { preset ->
                FilterChip(
                    selected = kotlin.math.abs(speed - preset) < 0.05f,
                    onClick = { onSpeedChange(preset) },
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
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Voice Effect", onConfirm = onConfirm) {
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
    }
}

@Composable
fun EnhancePanel(
    enhance: EnhanceParams,
    onChange: (EnhanceParams) -> Unit,
    onApplyAll: () -> Unit,
    onConfirm: () -> Unit
) {
    var activeParam by remember { mutableIntStateOf(0) }
    val labels = listOf("Brightness", "Contrast", "Saturation", "Exposure", "Warmth", "Vignette")
    val currentVal = when (activeParam) {
        0 -> enhance.brightness
        1 -> enhance.contrast
        2 -> enhance.saturation
        3 -> enhance.exposure
        4 -> enhance.temperature
        else -> enhance.vignette
    }
    val range = if (activeParam == 5) 0f..1f else -1f..1f

    ToolPanelScaffold(
        title = "Enhance",
        showApplyAll = true,
        onApplyAll = { onApplyAll(); onConfirm() },
        onConfirm = onConfirm
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(labels.indices.toList()) { idx ->
                FilterChip(
                    selected = idx == activeParam,
                    onClick = { activeParam = idx },
                    label = { Text(labels[idx]) }
                )
            }
            item {
                TextButton(onClick = { onChange(EnhanceParams()) }) {
                    Text("Reset", color = CoralDanger, fontSize = 12.sp)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${labels[activeParam]}: ${(currentVal * 100).toInt()}",
                style = MaterialTheme.typography.labelSmall,
                color = CyanPrimary,
                modifier = Modifier.width(120.dp)
            )
            Slider(
                value = currentVal,
                onValueChange = { v ->
                    onChange(
                        when (activeParam) {
                            0 -> enhance.copy(brightness = v)
                            1 -> enhance.copy(contrast = v)
                            2 -> enhance.copy(saturation = v)
                            3 -> enhance.copy(exposure = v)
                            4 -> enhance.copy(temperature = v)
                            else -> enhance.copy(vignette = v)
                        }
                    )
                },
                valueRange = range,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
            )
        }
    }
}

@Composable
fun FilterPanel(
    selected: FilterPreset,
    intensity: Float,
    onSelect: (FilterPreset, Float) -> Unit,
    onApplyAll: () -> Unit,
    onConfirm: () -> Unit,
    source: PreviewSource? = null
) {
    val mono = setOf(FilterPreset.NOIR, FilterPreset.SEPIA)
    OptionGridPanel(
        searchHint = "Search filters", options = FilterPreset.entries, selected = selected, label = { it.label },
        categories = listOf("All" to { _: FilterPreset -> true },
            "Color" to { f: FilterPreset -> f !in mono && f != FilterPreset.RETRO },
            "Retro" to { f: FilterPreset -> f == FilterPreset.RETRO || f == FilterPreset.SEPIA },
            "Mono" to { f: FilterPreset -> f in mono }),
        onSelect = { onSelect(it, intensity) }, onConfirm = onConfirm,
        footer = {
            if (selected != FilterPreset.NONE) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Intensity", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                Spacer(Modifier.width(8.dp))
                Slider(value = intensity, onValueChange = { onSelect(selected, it) }, valueRange = 0f..1f, modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary))
            }
            TextButton(onClick = { onApplyAll(); onConfirm() }) { Text("Apply to all clips", color = CyanPrimary) }
        }
    ) { preset ->
        PreviewImage(source, Modifier.fillMaxSize(),
            ColorFilter.colorMatrix(PresetCatalog.buildComposeColorMatrix(preset, 1f, EnhanceParams())))
    }
}

/** One tile of the effect grid: a built-in effect, or an effect of the server catalog. */
private sealed interface FxEntry {
    val label: String
    data class Builtin(val preset: VideoEffectPreset) : FxEntry { override val label get() = preset.label }
    data class Remote(val item: com.example.catalog.CatalogItem) : FxEntry { override val label get() = item.title }
}

/**
 * Effect chooser. Built-in effects come first, then the effects of the server catalog: those only show a preview until
 * the user taps one (that one is downloaded once, then applied; it works offline afterwards). A long press saves /
 * unsaves any effect; the "Saved" tab lists only saved effects (stickers have their own Saved tab).
 */
@Composable
fun EffectPanel(
    selected: VideoEffectPreset,
    intensity: Float,
    /** Catalog id of the downloaded effect when [selected] is CUSTOM. */
    selectedRef: String = "",
    onSelect: (VideoEffectPreset, Float) -> Unit,
    onConfirm: () -> Unit,
    source: PreviewSource? = null,
    speed: Float = 1f,
    size: Float = 1f,
    blend: Float = 1f,
    onKnob: (EffectKnob, Float) -> Unit = { _, _ -> },
    onUseCatalogEffect: (com.example.catalog.CatalogItem) -> Unit = {}
) {
    val time by previewLoop()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = remember { com.example.catalog.CatalogStore.get(ctx) }
    val scope = rememberCoroutineScope()
    val remote by store.effects.collectAsState()
    val downloaded by store.downloaded.collectAsState()
    val downloading by store.downloading.collectAsState()
    val saved by store.saved.collectAsState()
    val loading by store.loading.collectAsState()
    val errors by store.errors.collectAsState()
    LaunchedEffect(Unit) { store.refresh(com.example.catalog.KIND_EFFECT) }

    val builtin = remember { VideoEffectPreset.entries.filter { it != VideoEffectPreset.CUSTOM }.map { FxEntry.Builtin(it) } }
    // saved list, newest first (a saved catalog effect is listed from its own stored description: shows offline too)
    val savedEntries: List<FxEntry> = remember(saved) {
        saved.filter { it.kind == com.example.catalog.KIND_EFFECT }.mapNotNull { e ->
            if (e.source == com.example.catalog.SOURCE_BUILTIN)
                VideoEffectPreset.entries.firstOrNull { it.name == e.id && it != VideoEffectPreset.NONE }?.let { FxEntry.Builtin(it) }
            else e.item?.takeIf { it.usable }?.let { FxEntry.Remote(it) }
        }
    }
    val remoteIds = remote.map { it.id }.toSet()
    // saved catalog effects that the current online list does not contain (offline / removed): Saved tab only
    val savedOnly = savedEntries.filterIsInstance<FxEntry.Remote>().filter { it.item.id !in remoteIds }
    val all: List<FxEntry> = builtin + remote.map { FxEntry.Remote(it) } + savedOnly

    fun keyOf(e: FxEntry) = when (e) {
        is FxEntry.Builtin -> "builtin:${e.preset.name}"
        is FxEntry.Remote -> "remote:${e.item.id}"
    }
    val savedKeys = savedEntries.map { keyOf(it) }.toSet()
    fun tab(name: String, vararg n: String): Pair<String, (FxEntry) -> Boolean> = name to { e: FxEntry ->
        (e is FxEntry.Builtin && e.preset.name in n) ||
            (e is FxEntry.Remote && e.item.category.equals(name, ignoreCase = true) && e !in savedOnly)
    }

    fun useEntry(e: FxEntry) {
        when (e) {
            is FxEntry.Builtin -> onSelect(e.preset, intensity)
            is FxEntry.Remote -> scope.launch {
                if (store.ensureDownloaded(e.item)) onUseCatalogEffect(store.localDefinition(e.item))
                else catalogToast(ctx, store.failureMessage(e.item))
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

    OptionGridPanel(
        searchHint = "Search effects", options = all,
        selected = (if (selected == VideoEffectPreset.CUSTOM) all.firstOrNull { it is FxEntry.Remote && it.item.id == selectedRef } else null)
            ?: FxEntry.Builtin(selected) as FxEntry,
        label = { it.label },
        categories = listOf(
            "Trending" to { e: FxEntry -> e !in savedOnly },
            tab("Retro", "RETRO_VHS", "FILM_GRAIN", "RETRO_TV", "GLITCHY_DIGITS", "RGB_SPLIT", "CYBER_TRACKING"),
            tab("Motion", "SHAKE_PRO", "ZOOM_BURST", "HEARTBEAT", "WAVY", "RIPPLE", "STROBE"),
            tab("Light", "LIGHT_LEAK", "DREAMY_GLOW", "SHINY_BILLBOARD", "NEON_OUTLINE", "RAINBOW", "INTO_STARDUST", "SNOWFALL"),
            "Saved" to { e: FxEntry -> keyOf(e) in savedKeys }),
        onSelect = { useEntry(it) }, onConfirm = onConfirm,
        onLongPress = { toggleSave(it) },
        emptyText = "No saved effects yet.\nPress and hold an effect to save it.",
        badge = { e ->
            when (e) {
                is FxEntry.Builtin -> if (e.preset != VideoEffectPreset.NONE) Text("Free", color = Color.Black, fontSize = 9.sp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                        .clip(RoundedCornerShape(4.dp)).background(CyanPrimary).padding(horizontal = 4.dp))
                is FxEntry.Remote -> CatalogStateBadge(e.item.key in downloaded, e.item.key in downloading)
            }
            if (keyOf(e) in savedKeys) SavedMark()
        },
        footer = {
            if (com.example.catalog.KIND_EFFECT in loading) {
                Text("Loading more effects…", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
            } else if (remote.isEmpty() && com.example.catalog.KIND_EFFECT in errors) {
                Text(
                    "Online effects unavailable · Retry", style = MaterialTheme.typography.labelSmall, color = CyanPrimary,
                    modifier = Modifier.clickable { store.refresh(com.example.catalog.KIND_EFFECT) }.padding(vertical = 4.dp)
                )
            }
            // One slider per control the selected effect actually has (Power, Speed, its own knob, Blend).
            val controls = effectControls(selected, selectedRef)
            if (controls.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
                controls.forEach { c ->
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
    ) { e ->
        var size2 by remember { mutableStateOf(IntSize.Zero) }
        when (e) {
            is FxEntry.Builtin -> Box(Modifier.fillMaxSize().onSizeChanged { size2 = it }
                .lookEffect(e.preset, 0.8f, (time * 1600).toLong(), size2.width.toFloat(), size2.height.toFloat())) {
                PreviewImage(source, Modifier.fillMaxSize())
            }
            is FxEntry.Remote -> {
                val fx = e.item
                // A picture the catalog gives as preview wins; otherwise the effect is previewed live on the clip itself
                // (it is a built-in shader with its start values, so nothing needs downloading for that).
                val pic = previewModel(store, fx)
                if (pic != null) {
                    AsyncImage(pic, fx.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    // A downloaded shader effect previews live once its code is on the device (after the first tap);
                    // before that the tile shows the plain picture, never another effect's look.
                    Box(Modifier.fillMaxSize().onSizeChanged { size2 = it }
                        .lookEffect(fx.renderPreset ?: VideoEffectPreset.NONE, fx.power, (time * 1600).toLong(),
                            size2.width.toFloat(), size2.height.toFloat(), fx.speed, fx.size, fx.blend,
                            ref = if (fx.isCustom) fx.id else "")) {
                        PreviewImage(source, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}
