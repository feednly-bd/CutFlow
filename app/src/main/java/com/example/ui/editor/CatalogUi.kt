@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.ui.editor

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

/**
 * Long press on an UPLOADED gallery item (Effect / Visualizer / Filter / Font
 * Template): its options — Settings (as before) and Delete. Delete asks once more
 * before anything is removed, so a long press can never delete by accident.
 */
@Composable
fun UploadedLongPressDialog(
    title: String,
    onSettings: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    /** "Save" / "Remove from Saved" for this item, or null to hide the option. */
    saveLabel: String? = null,
    onSaveToggle: (() -> Unit)? = null
) {
    var confirmingDelete by remember(title) { mutableStateOf(false) }
    if (!confirmingDelete) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title, style = MaterialTheme.typography.titleMedium) },
            text = {
                Column {
                    TextButton(onClick = { onDismiss(); onSettings() }) {
                        Text("Settings", color = CyanPrimary)
                    }
                    if (saveLabel != null && onSaveToggle != null) {
                        TextButton(onClick = { onDismiss(); onSaveToggle() }) {
                            Text(saveLabel, color = CyanPrimary)
                        }
                    }
                    TextButton(onClick = { confirmingDelete = true }) {
                        Text("Delete", color = Color(0xFFFF6B6B))
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Delete \"$title\"?", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "This uploaded file will be permanently deleted from the app. " +
                        "A project that uses it will no longer be able to load it. " +
                        "This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = { onDismiss(); onDelete() }) {
                    Text("Delete", color = Color(0xFFFF6B6B))
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
        )
    }
}

/**
 * Deletes one uploaded item everywhere it is listed: its stored file and Settings
 * ([com.example.catalog.UploadedItems.delete]), its Saved entry and its Trending
 * engagement. The gallery list updates at once through the uploaded-items flow.
 */
fun deleteUploadedItem(context: android.content.Context, kind: String, id: String, title: String) {
    val gone = com.example.catalog.UploadedItems.delete(context, kind, id)
    CatalogStore.get(context).forgetUploaded(kind, id)
    catalogToast(context, if (gone) "Deleted \"$title\"" else "\"$title\" was already deleted")
}

/**
 * Upload File button of a panel (Font Template / Effects / Visualizer / Filters): opens the
 * device file manager with NO format restriction, several files can be picked at once, and
 * every file is processed and stored by [com.example.catalog.UploadedItems] so it appears in
 * this panel ready to use. The toast names what was added and what could not be used.
 */
@Composable
fun UploadFileButton(kind: String, testTag: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.example.media.UniversalImport.importIntoEditor(ctx, kind, uris)
            }
            busy = false
            val msg = buildString {
                if (result.added.isNotEmpty()) {
                    append("Uploaded ")
                    append(result.added.size)
                    append(if (result.added.size == 1) " file: " else " files: ")
                    append(result.added.take(4).joinToString(", "))
                    if (result.added.size > 4) append("…")
                }
                if (result.failed.isNotEmpty()) {
                    if (isNotEmpty()) append("\n")
                    append("Could not use: ")
                    append(result.failed.take(3).joinToString("\n"))
                    if (result.failed.size > 3) append("\n… and ${result.failed.size - 3} more")
                }
                if (isEmpty()) append("No file was uploaded")
            }
            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        }
    }
    Box(
        Modifier.size(36.dp).clip(CircleShape)
            .clickable(enabled = !busy) { picker.launch(arrayOf("*/*")) }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = CyanPrimary, strokeWidth = 2.dp)
        else Icon(
            Icons.Rounded.UploadFile, "Upload file",
            tint = CyanPrimary, modifier = Modifier.size(21.dp)
        )
    }
}

/** Picture shown for a catalog item before it is downloaded: the kept preview of a saved item, else the web preview. */
fun previewModel(store: CatalogStore, item: CatalogItem): Any? = store.cachedPreview(item) ?: item.previewUrl

private sealed interface StickerEntry {
    val key: String
    data class Builtin(val asset: StickerAsset) : StickerEntry { override val key get() = "$SOURCE_BUILTIN:${asset.id}" }
    data class Remote(val item: CatalogItem) : StickerEntry { override val key get() = "$SOURCE_REMOTE:${item.id}" }
}

/** The sticker options, left to right. Each one has its own content: built-in stickers carry the same category name. */
val STICKER_OPTIONS: List<String> = listOf(
    "Sticker", "GIPHY", "Detail", "Arrow", "Doodle", "Social Media", "Emoji", "Bubble", "Highlight"
)

private fun normalizeCategory(s: String): String = s.filter { !it.isWhitespace() }.lowercase()

/**
 * Online (catalog) item → the option whose name matches its category (spaces and case ignored);
 * anything that matches no option is shown under GIPHY.
 */
private fun optionForRemote(category: String): String =
    STICKER_OPTIONS.firstOrNull { normalizeCategory(it) == normalizeCategory(category) } ?: "GIPHY"

/**
 * Sticker chooser: one scrolling line of the nine options, then the content of the chosen one.
 * The bookmark at the end of the line shows the saved stickers. Tap = use (a catalog sticker is downloaded
 * first, once); long press = save / unsave.
 */
@Composable
fun StickerChooser(onSelectSticker: (StickerAsset) -> Unit, onAddDetail: () -> Unit = {}, onStartDoodle: () -> Unit = {}) {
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
    var option by rememberSaveable { mutableStateOf(STICKER_OPTIONS.first()) }
    var showSaved by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { store.refresh(KIND_STICKER) }

    val savedKeys = remember(saved) { saved.filter { it.kind == KIND_STICKER }.map { "${it.source}:${it.id}" }.toSet() }
    // Remembered so a recomposition that does not change the list does not hand the
    // grid a brand-new list (and recompose every visible tile) mid-scroll.
    val shown: List<StickerEntry> = remember(showSaved, option, remote, saved) {
        if (!showSaved) {
            PresetCatalog.stickers.filter { it.category == option }.map { StickerEntry.Builtin(it) } +
                remote.filter { optionForRemote(it.category) == option }.map { StickerEntry.Remote(it) }
        } else {
            // newest saved first; a saved catalog sticker is listed from its own stored description, so it also shows offline
            saved.filter { it.kind == KIND_STICKER }.mapNotNull { e ->
                when (e.source) {
                    SOURCE_BUILTIN -> PresetCatalog.stickers.firstOrNull { it.id == e.id }?.let { StickerEntry.Builtin(it) }
                    else -> e.item?.takeIf { it.usable }?.let { StickerEntry.Remote(it) }
                }
            }
        }
    }
    val gridScope = if (showSaved) "saved" else option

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

    // One line: the nine options in order, scrolling sideways when they do not fit; the bookmark stays at the end.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            STICKER_OPTIONS.forEach { opt ->
                // "Detail" is the one and only Detail entry (3rd in the line): it adds a Detail instead of opening a list.
                val isDetail = opt == "Detail"
                // "Doodle" opens the drawing mode on the canvas (like Detail, it is an action and not a list).
                val isDoodle = opt == "Doodle"
                FilterChip(
                    selected = !isDetail && !isDoodle && !showSaved && option == opt,
                    onClick = {
                        if (isDetail) onAddDetail()
                        else if (isDoodle) onStartDoodle()
                        else { option = opt; showSaved = false }
                    },
                    label = { Text(opt) },
                    modifier = Modifier.testTag("stickers_cat_" + normalizeCategory(opt))
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier.size(36.dp).clip(CircleShape).clickable { showSaved = !showSaved }.testTag("stickers_tab_saved"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Bookmark, "Saved stickers",
                tint = if (showSaved) CyanPrimary else StudioTextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
    // Catalog status, only relevant while looking at the online content.
    if (!showSaved) {
        if (KIND_STICKER in loading) Text(
            "Loading…", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = TextAlign.End
        )
        else if (remote.isEmpty() && KIND_STICKER in errors) Text(
            "Online stickers unavailable · Retry", style = MaterialTheme.typography.labelSmall, color = CyanPrimary,
            modifier = Modifier.fillMaxWidth().clickable { store.refresh(KIND_STICKER, force = true) }.padding(top = 4.dp, bottom = 2.dp),
            textAlign = TextAlign.End
        )
    }
    Spacer(Modifier.height(6.dp))
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp), modifier = Modifier.fillMaxWidth().height(300.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (showSaved) "No saved stickers yet.\nPress and hold a sticker to save it."
                    else "Nothing in $option yet.",
                    color = StudioTextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center
                )
            }
        }
        items(shown, key = { "$gridScope/${it.key}" }, contentType = { "sticker" }) { e ->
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
                        // Remembered: previewModel checks the disk for a cached preview,
                        // which must not run again on every recomposition of the tile.
                        val model: Any? = remember(item.key, local) {
                            local ?: if (item.assetType == "image") previewModel(store, item) else null
                        }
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
