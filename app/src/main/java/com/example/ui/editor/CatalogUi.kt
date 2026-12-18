@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.ui.editor

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.catalog.CatalogItem
import com.example.catalog.CatalogStore
import com.example.catalog.KIND_STICKER
import com.example.catalog.SOURCE_BUILTIN
import com.example.catalog.SOURCE_REMOTE
import com.example.catalog.SavedEntry
import com.example.data.PresetCatalog
import com.example.data.StickerAsset
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioPanelElevated
import com.example.ui.theme.StudioTextSecondary
import kotlinx.coroutines.launch

/** Small round badge in a tile corner: a download arrow (not on the device yet) or a progress ring (downloading). */
@Composable
fun BoxScope.CatalogStateBadge(downloaded: Boolean, downloading: Boolean) {
    if (downloaded && !downloading) return
    Box(
        Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp).clip(CircleShape).background(Color(0xAA000000)),
        contentAlignment = Alignment.Center
    ) {
        if (downloading) CircularProgressIndicator(Modifier.size(12.dp), color = CyanPrimary, strokeWidth = 1.5.dp)
        else Icon(Icons.Rounded.CloudDownload, "Download on tap", tint = Color.White, modifier = Modifier.size(12.dp))
    }
}

/** Bookmark in the top-left corner of a saved tile. */
@Composable
fun BoxScope.SavedMark() {
    Icon(
        Icons.Rounded.Bookmark, "Saved", tint = CyanPrimary,
        modifier = Modifier.align(Alignment.TopStart).padding(3.dp).size(16.dp)
    )
}

fun catalogToast(context: android.content.Context, text: String) =
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

/** Picture shown for a catalog item before it is downloaded: the kept preview of a saved item, else the web preview. */
fun previewModel(store: CatalogStore, item: CatalogItem): Any? = store.cachedPreview(item) ?: item.previewUrl

private sealed interface StickerEntry {
    val key: String
    data class Builtin(val asset: StickerAsset) : StickerEntry { override val key get() = "$SOURCE_BUILTIN:${asset.id}" }
    data class Remote(val item: CatalogItem) : StickerEntry { override val key get() = "$SOURCE_REMOTE:${item.id}" }
}

/**
 * Sticker chooser. "All": the built-in stickers first, then the ones of the server catalog (preview only until tapped).
 * "Saved": only saved stickers. Tap = use (a catalog sticker is downloaded first, once); long press = save / unsave.
 */
@Composable
fun StickerChooser(onSelectSticker: (StickerAsset) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { CatalogStore.get(ctx) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val remote by store.stickers.collectAsState()
    val downloaded by store.downloaded.collectAsState()
    val downloading by store.downloading.collectAsState()
    val saved by store.saved.collectAsState()
    val loading by store.loading.collectAsState()
    val errors by store.errors.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { store.refresh(KIND_STICKER) }

    val builtin = remember { PresetCatalog.stickers.map { StickerEntry.Builtin(it) } }
    val savedKeys = remember(saved) { saved.filter { it.kind == KIND_STICKER }.map { "${it.source}:${it.id}" }.toSet() }
    val shown: List<StickerEntry> = if (tab == 0) {
        builtin + remote.map { StickerEntry.Remote(it) }
    } else {
        // newest saved first; a saved catalog sticker is listed from its own stored description, so it also shows offline
        saved.filter { it.kind == KIND_STICKER }.mapNotNull { e ->
            when (e.source) {
                SOURCE_BUILTIN -> PresetCatalog.stickers.firstOrNull { it.id == e.id }?.let { StickerEntry.Builtin(it) }
                else -> e.item?.takeIf { it.usable }?.let { StickerEntry.Remote(it) }
            }
        }
    }

    fun use(e: StickerEntry) {
        when (e) {
            is StickerEntry.Builtin -> onSelectSticker(e.asset)
            is StickerEntry.Remote -> scope.launch {
                val item = e.item
                if (!store.ensureDownloaded(item)) {
                    catalogToast(ctx, store.failureMessage(item))
                    return@launch
                }
                val def = store.localDefinition(item)
                onSelectSticker(
                    StickerAsset(
                        id = "r_${item.id}",
                        glyph = def.glyph.ifBlank { "🖼" },
                        label = def.title,
                        category = def.category,
                        imagePath = if (item.assetType == "image") store.stickerFile(item)?.path else null
                    )
                )
            }
        }
    }

    fun toggleSave(e: StickerEntry) {
        val entry = when (e) {
            is StickerEntry.Builtin -> SavedEntry(SOURCE_BUILTIN, KIND_STICKER, e.asset.id)
            is StickerEntry.Remote -> SavedEntry(SOURCE_REMOTE, KIND_STICKER, e.item.id, e.item)
        }
        catalogToast(ctx, if (store.toggleSaved(entry)) "Sticker saved" else "Removed from saved stickers")
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Stickers") }, modifier = Modifier.testTag("stickers_tab_all"))
        FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Saved") }, modifier = Modifier.testTag("stickers_tab_saved"))
        Spacer(Modifier.weight(1f))
        if (KIND_STICKER in loading) Text("Loading…", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
        else if (tab == 0 && remote.isEmpty() && KIND_STICKER in errors) Text(
            "Online stickers unavailable · Retry", style = MaterialTheme.typography.labelSmall, color = CyanPrimary,
            modifier = Modifier.clickable { store.refresh(KIND_STICKER) }.padding(6.dp)
        )
    }
    Spacer(Modifier.height(6.dp))
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp), modifier = Modifier.fillMaxWidth().height(300.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (shown.isEmpty() && tab == 1) item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                Text("No saved stickers yet.\nPress and hold a sticker to save it.", color = StudioTextSecondary,
                    fontSize = 13.sp, textAlign = TextAlign.Center)
            }
        }
        items(shown, key = { "$tab/${it.key}" }) { e ->
            val isSaved = e.key in savedKeys
            val name = when (e) { is StickerEntry.Builtin -> e.asset.label; is StickerEntry.Remote -> e.item.title }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // The preview box holds ONLY the sticker, drawn as large as the box allows; the name sits below the box.
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(StudioPanelElevated)
                    .combinedClickable(
                        onClick = { use(e) },
                        onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); toggleSave(e) }
                    )
                    .testTag("sticker_tile"),
                contentAlignment = Alignment.Center
            ) {
                when (e) {
                    is StickerEntry.Builtin -> {
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(e.asset.glyph, fontSize = (maxWidth.value * 0.68f).sp, color = Color.White, maxLines = 1, softWrap = false)
                        }
                    }
                    is StickerEntry.Remote -> {
                        val item = e.item
                        val isDownloaded = item.key in downloaded
                        val local = remember(item.key, isDownloaded) {
                            if (item.assetType == "image" && isDownloaded) store.stickerFile(item) else null
                        }
                        val model: Any? = local ?: if (item.assetType == "image") previewModel(store, item) else null
                        if (model != null) {
                            AsyncImage(model, item.title, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
                        } else {
                            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(item.glyph.ifBlank { "🖼" }, fontSize = (maxWidth.value * 0.68f).sp, color = Color.White, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                if (e is StickerEntry.Remote) CatalogStateBadge(e.item.key in downloaded, e.item.key in downloading)
                if (isSaved) SavedMark()
            }
            Text(name, style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
    }
}
