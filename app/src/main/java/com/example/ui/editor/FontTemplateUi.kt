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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.window.Dialog
import com.example.catalog.CatalogStore
import com.example.catalog.KIND_FONT_TEMPLATE
import com.example.model.FontTemplate
import com.example.model.FontTemplates
import com.example.model.TextLayer
import com.example.model.computeAnimationTransform
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioPanelElevated
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

/**
 * The Font Template picker of the Text panel: animated text designs (news titles, lower thirds, headlines ...).
 * The app's own templates come first; the ones uploaded to the database follow (loaded like the online stickers and
 * effects, so new uploads show up without an app update). Each tile plays its entrance / exit animation in a loop.
 * Tapping a tile applies it to the selected text and closes the picker.
 */
@Composable
fun FontTemplateDialog(onPick: (FontTemplate) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { CatalogStore.get(ctx) }
    val remoteItems by store.fontTemplates.collectAsState()
    val loading by store.loading.collectAsState()
    val errors by store.errors.collectAsState()
    LaunchedEffect(Unit) { store.refresh(KIND_FONT_TEMPLATE) }

    val all = remember(remoteItems) {
        FontTemplates.builtIn + remoteItems.mapNotNull { FontTemplates.fromCatalog(it) }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(color = StudioPanel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().testTag("font_template_dialog")) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Font Template", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary, modifier = Modifier.weight(1f))
                    if (KIND_FONT_TEMPLATE in loading) {
                        Text("Loading…", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                    } else if (remoteItems.isEmpty() && KIND_FONT_TEMPLATE in errors) {
                        Text(
                            "Online templates unavailable · Retry", style = MaterialTheme.typography.labelSmall, color = CyanPrimary,
                            modifier = Modifier.clickable { store.refresh(KIND_FONT_TEMPLATE) }.padding(6.dp)
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = StudioTextSecondary)
                    }
                }
                Text(
                    "Tap a design to apply it to your text.", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary
                )
                Spacer(Modifier.height(8.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(all, key = { (if (it.remote) "r_" else "b_") + it.id }) { tpl ->
                        FontTemplateTile(tpl) { onPick(tpl) }
                    }
                    if (all.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("No templates.", color = StudioTextSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
                    }
                }
            }
        }
    }
}

private const val TILE_LOOP_MS = 3200

/** One template: its sample words in its own design, moving in and out in a loop. */
@Composable
private fun FontTemplateTile(tpl: FontTemplate, onClick: () -> Unit) {
    val layer = remember(tpl) { tpl.style.applyTo(TextLayer(text = tpl.sampleText)) }
    val clock = rememberInfiniteTransition(label = "font_template_tile")
    val progress by clock.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(TILE_LOOP_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "tile_progress"
    )
    val density = LocalDensity.current
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).background(StudioPanelElevated).clickable(onClick = onClick).testTag("font_template_tile"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(StudioBorder),
            contentAlignment = Alignment.Center
        ) {
            // Same animation maths as the preview and the exporter; the tile only plays it on a short loop.
            val a = computeAnimationTransform(layer.animation, (progress * TILE_LOOP_MS).toLong(), TILE_LOOP_MS.toLong())
            Box(
                Modifier
                    .wrapContentWidth(unbounded = true)
                    .graphicsLayer {
                        alpha = a.alpha
                        scaleX = 0.6f * a.scale
                        scaleY = 0.6f * a.scale
                        rotationZ = a.rotation
                        translationX = a.offsetX * with(density) { 160.dp.toPx() }
                        translationY = a.offsetY * with(density) { 84.dp.toPx() }
                    }
            ) { TextLayerContent(layer) }
        }
        Text(
            tpl.title, style = MaterialTheme.typography.labelMedium, color = StudioTextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
        )
    }
}
