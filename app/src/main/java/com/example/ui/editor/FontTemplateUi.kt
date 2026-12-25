package com.example.ui.editor

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.example.catalog.CatalogItem
import com.example.catalog.SOURCE_BUILTIN
import com.example.catalog.SOURCE_REMOTE
import com.example.catalog.SavedEntry
import com.example.catalog.CatalogStore
import com.example.catalog.KIND_FONT_TEMPLATE
import com.example.model.FontTemplate
import com.example.model.FontTemplates
import com.example.model.TextLayer
import com.example.model.barRevealProgress
import com.example.model.computeAnimationTransform
import com.example.model.typewriterProgress
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioPanelElevated
import com.example.ui.theme.StudioTextSecondary

/**
 * The Font Template picker of the Text panel: every font template design —
 * animated or static, built-in, uploaded or from the database. Only plain
 * uploaded font FILES are excluded (fonts live in the Font option).
 * It is shown IN the panel (not as a pop-up): "Saved", then "Font Template".
 * Each tile plays the template's own entrance / exit animation in a loop.
 * Tap = apply to the selected text; long press = save / unsave, or Settings /
 * Save / Delete options on an uploaded template.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FontTemplateChooser(onPick: (FontTemplate, CatalogItem?) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { CatalogStore.get(ctx) }
    val haptic = LocalHapticFeedback.current
    val remoteItems by store.fontTemplates.collectAsState()
    val uploadedItems by com.example.catalog.UploadedItems.fontTemplates.collectAsState()
    val saved by store.saved.collectAsState()
    val loading by store.loading.collectAsState()
    val errors by store.errors.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) } // 0 = Templates, 1 = Saved
    LaunchedEffect(Unit) {
        com.example.catalog.UploadedItems.init(ctx)
        store.refresh(KIND_FONT_TEMPLATE)
    }

    // (template, its catalog item when it comes from the database)
    // Uploaded templates first, then the built-ins, then the database ones.
    val all: List<Pair<FontTemplate, CatalogItem?>> = remember(remoteItems, uploadedItems) {
        (uploadedItems.mapNotNull { item -> FontTemplates.fromCatalog(item)?.let { it to item } } +
            FontTemplates.builtIn.map { it to null } +
            remoteItems.filter { r -> uploadedItems.none { it.id == r.id } }
                .mapNotNull { item -> FontTemplates.fromCatalog(item)?.let { it to item } })
            // Every design shows, animated or static; only plain font files are excluded.
            .filter { (tpl, _) -> !tpl.isFontFile }
    }
    fun entryOf(tpl: FontTemplate, item: CatalogItem?) =
        if (item == null) SavedEntry(SOURCE_BUILTIN, KIND_FONT_TEMPLATE, tpl.id)
        else SavedEntry(SOURCE_REMOTE, KIND_FONT_TEMPLATE, item.id, item)
    val savedKeys = remember(saved) { saved.filter { it.kind == KIND_FONT_TEMPLATE }.map { it.key }.toSet() }
    val shown: List<Pair<FontTemplate, CatalogItem?>> = if (tab == 0) all else {
        // Newest saved first. A saved template resolves against the LIVE lists
        // first, so its current animation / colour / settings are what shows
        // and applies; the stored snapshot is only the offline fallback.
        saved.filter { it.kind == KIND_FONT_TEMPLATE }.mapNotNull { e ->
            val live = (uploadedItems + remoteItems).firstOrNull { it.id == e.id }
            when {
                live != null -> FontTemplates.fromCatalog(live)?.let { it to live }
                e.source == SOURCE_BUILTIN ->
                    FontTemplates.builtIn.firstOrNull { it.id == e.id }?.let { it to null }
                else -> e.item?.let { item ->
                    FontTemplates.fromCatalog(item)?.let { it to item }
                }
            }
        }.filter { (tpl, _) -> !tpl.isFontFile }
    }

    var settingsItem by remember { mutableStateOf<CatalogItem?>(null) }
    // Long-pressed uploaded template: Settings / Delete options (see UploadedLongPressDialog).
    var longPressItem by remember { mutableStateOf<CatalogItem?>(null) }
    longPressItem?.let { snapshot ->
        // Always the live item, never a stale snapshot.
        val item = uploadedItems.firstOrNull { it.id == snapshot.id } ?: snapshot
        val entry = SavedEntry(SOURCE_REMOTE, KIND_FONT_TEMPLATE, item.id, item)
        UploadedLongPressDialog(
            title = item.title,
            onSettings = { settingsItem = item },
            onDelete = { deleteUploadedItem(ctx, KIND_FONT_TEMPLATE, item.id, item.title) },
            onDismiss = { longPressItem = null },
            saveLabel = if (entry.key in savedKeys) "Remove from Saved" else "Save",
            onSaveToggle = {
                catalogToast(
                    ctx,
                    if (store.toggleSaved(entry)) "Template saved"
                    else "Removed from saved templates"
                )
            }
        )
    }
    settingsItem?.let { snapshot ->
        val item = uploadedItems.firstOrNull { it.id == snapshot.id } ?: snapshot
        val refreshed = com.example.catalog.UploadedItems.refreshFontParams(item)
        UploadedSettingsDialog(
            item.id, item.title, refreshed.params,
            onDismiss = { settingsItem = null }
        ) { draft ->
            // The template's complete design, exactly as it applies to text:
            // font, colours, background, shadow, border, glow, alignment.
            val style = FontTemplates.parse(item.style)
            if (style != null) {
                val adjusted = com.example.catalog.UploadedItems
                    .applyFontValues(style, draft)
                val layer = adjusted.applyTo(
                    TextLayer(text = adjusted.sample.ifBlank { item.title })
                )
                Box(
                    Modifier.graphicsLayer {
                        val fit = (32f / adjusted.size.coerceAtLeast(8f)).coerceIn(0.3f, 1f)
                        scaleX = fit
                        scaleY = fit
                    }
                ) { TextLayerContent(layer) }
            } else {
                Text(item.title, color = androidx.compose.ui.graphics.Color.White)
            }
        }
    }
    Column(Modifier.fillMaxWidth().testTag("font_template_dialog")) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Saved") }, modifier = Modifier.testTag("font_templates_tab_saved"))
            FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Font Template") }, modifier = Modifier.testTag("font_templates_tab_all"))
            Spacer(Modifier.weight(1f))
            // Uploads a font ANIMATION template file. Uploaded fonts themselves
            // never show here (filtered above); fonts live in the Font option.
            UploadFileButton(KIND_FONT_TEMPLATE, "upload_font_template_file")
            if (KIND_FONT_TEMPLATE in loading) Text("Loading…", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
            else if (tab == 0 && remoteItems.isEmpty() && KIND_FONT_TEMPLATE in errors) Text(
                "Online templates unavailable · Retry", style = MaterialTheme.typography.labelSmall, color = CyanPrimary,
                modifier = Modifier.clickable { store.refresh(KIND_FONT_TEMPLATE, force = true) }.padding(6.dp)
            )
            Text("Back", style = MaterialTheme.typography.labelMedium, color = CyanPrimary,
                modifier = Modifier.clickable(onClick = onBack).padding(horizontal = 8.dp, vertical = 6.dp).testTag("font_template_back"))
        }
        Spacer(Modifier.height(6.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxWidth().height(300.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (tab == 1) "No saved templates yet.\nPress and hold a template to save it." else "No templates.",
                        color = StudioTextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center
                    )
                }
            }
            items(shown, key = { pr -> "$tab/" + (if (pr.second != null) "r_" else "b_") + pr.first.id }) { (tpl, item) ->
                val entry = entryOf(tpl, item)
                FontTemplateTile(
                    tpl = tpl, saved = entry.key in savedKeys,
                    onClick = { onPick(tpl, item) },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        // Long-press an uploaded template: Settings / Delete options. Others: save / unsave.
                        if (item != null && com.example.catalog.UploadedItems.isUploadedId(item.id)) {
                            longPressItem = item
                        } else {
                            catalogToast(ctx, if (store.toggleSaved(entry)) "Template saved" else "Removed from saved templates")
                        }
                    }
                )
            }
        }
    }
}

/** Loop length for a tile: its own entrance + a hold + its own exit. */
private fun tileLoopMs(tpl: FontTemplate): Int {
    val anim = tpl.style.anim
    val inMs = if (FontTemplates.animationOf(anim.inType) ==
        com.example.model.AnimationType.NONE
    ) 0L else anim.inSetting.delayMs + anim.inSetting.durationMs
    val outMs = if (FontTemplates.animationOf(anim.outType) ==
        com.example.model.AnimationType.NONE
    ) 0L else anim.outSetting.delayMs + anim.outSetting.durationMs
    return (inMs + 900L + outMs).coerceIn(1800L, 9000L).toInt()
}

/** One template: its sample words in its own design, moving in and out in a loop. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FontTemplateTile(tpl: FontTemplate, saved: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val layer = remember(tpl) { tpl.style.applyTo(TextLayer(text = tpl.sampleText)) }
    val clock = rememberInfiniteTransition(label = "font_template_tile")
    // State, not `by`: the progress is read inside the graphics layer below, so the
    // ticking clock redraws the tile's layer instead of recomposing the tile at 60fps
    // (the same scroll-lag cause as in the effect galleries).
    val loopMs = remember(tpl) { tileLoopMs(tpl) }
    val progress = clock.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(loopMs, easing = LinearEasing), RepeatMode.Restart),
        label = "tile_progress"
    )
    // Fit the sample in the tile whatever the template's own size is.
    val fitScale = 0.6f * (32f / tpl.style.size.coerceAtLeast(8f)).coerceIn(0.35f, 1f)
    val density = LocalDensity.current
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).background(StudioPanelElevated)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).testTag("font_template_tile"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(StudioBorder),
            contentAlignment = Alignment.Center
        ) {
            if (saved) SavedMark()
            Box(
                Modifier
                    .wrapContentWidth(unbounded = true)
                    .graphicsLayer {
                        // Same animation maths as the preview and the exporter; the tile
                        // only plays it on a short loop, computed in the layer phase.
                        val a = computeAnimationTransform(
                            layer.animation, (progress.value * loopMs).toLong(), loopMs.toLong()
                        )
                        alpha = a.alpha
                        scaleX = fitScale * a.scale
                        scaleY = fitScale * a.scale
                        rotationZ = a.rotation
                        translationX = a.offsetX * with(density) { 160.dp.toPx() }
                        translationY = a.offsetY * with(density) { 84.dp.toPx() }
                    }
            ) {
                // BAR_REVEAL / TYPEWRITER tiles stage inside the text itself;
                // other tiles never read the clock here, so they don't recompose.
                val staged = layer.animation.inType ==
                    com.example.model.AnimationType.BAR_REVEAL ||
                    layer.animation.inType ==
                    com.example.model.AnimationType.TYPEWRITER ||
                    layer.animation.outType ==
                    com.example.model.AnimationType.TYPEWRITER
                val localMs = if (staged) (progress.value * loopMs).toLong() else 0L
                val barProgress = if (layer.animation.inType ==
                    com.example.model.AnimationType.BAR_REVEAL
                ) barRevealProgress(layer.animation, localMs) else null
                val typeProgress = if (staged) typewriterProgress(
                    layer.animation, localMs, loopMs.toLong()
                ) else null
                TextLayerContent(layer, barProgress, typeProgress)
            }
        }
        Text(
            tpl.title, style = MaterialTheme.typography.labelMedium, color = StudioTextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
        )
    }
}
