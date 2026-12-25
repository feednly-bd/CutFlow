package com.example.ui.screens

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.Toast
import androidx.compose.ui.platform.testTag
import com.example.media.Imported
import com.example.media.UniversalImport
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.example.templates.SlotPick
import com.example.ui.theme.*
import com.example.model.GalleryMerge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/*
 * ONE gallery picker for the whole app: top bar with the "Recent" folder switcher, the All / Videos / Photos tabs
 * and the media grid. Template clip picking, new projects, Replace, Overlay, Background, Extract audio ...
 * all use it, so the picker looks and behaves the same everywhere.
 */

/** Pass as `max` to pick(...) for no limit on how many items can be selected. */
const val NO_PICK_LIMIT = Int.MAX_VALUE

/** What a caller wants to pick. */
enum class PickKind { IMAGE_AND_VIDEO, VIDEO_ONLY, IMAGE_ONLY }

/** A photo or video of the phone's gallery shown in the picker grid. */
internal data class GalleryItem(
    val uri: Uri,
    val isVideo: Boolean,
    val durationMs: Long,
    val dateAdded: Long,
    val bucketId: Long,
    val bucketName: String
)

/** A gallery folder (album). */
internal data class GalleryFolder(val id: Long, val name: String, val count: Int, val cover: GalleryItem)

internal enum class PickerTab(val label: String) { ALL("All"), VIDEOS("Videos"), PHOTOS("Photos") }

private fun galleryPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

private fun hasGalleryAccess(ctx: Context): Boolean {
    // Android 14 "selected photos only" still grants READ_MEDIA_VISUAL_USER_SELECTED: the grid then shows those.
    if (Build.VERSION.SDK_INT >= 34 &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
    ) return true
    return galleryPermissions().all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
}

/** First paint needs only the newest page; the full library follows in the background. */
private const val GALLERY_FIRST_PAGE = 240

/** Same cap as before: at most this many of each type are listed. */
private const val GALLERY_CAP = 5000

/**
 * One MediaStore page, newest first, cheap columns only. The LIMIT is pushed into the query, so the
 * cost of the first page does not grow with the size of the library (previously every open iterated
 * up to 5000 videos + 5000 images and only then showed anything).
 */
private fun queryMedia(ctx: Context, isVideo: Boolean, limit: Int): List<GalleryItem> {
    val base = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val idName = if (isVideo) MediaStore.Video.Media._ID else MediaStore.Images.Media._ID
    val dateName = if (isVideo) MediaStore.Video.Media.DATE_ADDED else MediaStore.Images.Media.DATE_ADDED
    val bucketIdName = if (isVideo) MediaStore.Video.Media.BUCKET_ID else MediaStore.Images.Media.BUCKET_ID
    val bucketNameName =
        if (isVideo) MediaStore.Video.Media.BUCKET_DISPLAY_NAME else MediaStore.Images.Media.BUCKET_DISPLAY_NAME
    val proj = if (isVideo) arrayOf(idName, dateName, bucketIdName, bucketNameName, MediaStore.Video.Media.DURATION)
    else arrayOf(idName, dateName, bucketIdName, bucketNameName)
    val cursor = if (Build.VERSION.SDK_INT >= 30) {
        ctx.contentResolver.query(
            base, proj,
            Bundle().apply {
                putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(dateName))
                putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
                putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            },
            null
        )
    } else {
        ctx.contentResolver.query(base, proj, null, null, "$dateName DESC LIMIT $limit")
    }
    val out = ArrayList<GalleryItem>()
    cursor?.use { c ->
        val id = c.getColumnIndexOrThrow(idName)
        val da = c.getColumnIndexOrThrow(dateName)
        val bi = c.getColumnIndex(bucketIdName)
        val bn = c.getColumnIndex(bucketNameName)
        val du = if (isVideo) c.getColumnIndex(MediaStore.Video.Media.DURATION) else -1
        while (c.moveToNext()) {
            out += GalleryItem(
                uri = ContentUris.withAppendedId(base, c.getLong(id)),
                isVideo = isVideo,
                durationMs = if (du >= 0) c.getLong(du) else 0L,
                dateAdded = c.getLong(da),
                bucketId = if (bi >= 0) c.getLong(bi) else 0L,
                bucketName = (if (bn >= 0) c.getString(bn) else null)?.takeIf { it.isNotBlank() } ?: "Other"
            )
        }
    }
    return out
}

/** Videos and photos of one page, queried in parallel and merged newest-first. */
/** Null only when both queries failed, so a transient failure never wipes the cached list. */
private suspend fun loadGalleryPage(ctx: Context, limit: Int): List<GalleryItem>? = coroutineScope {
    val videos = async(Dispatchers.IO) { runCatching { queryMedia(ctx, true, limit) }.getOrNull() }
    val images = async(Dispatchers.IO) { runCatching { queryMedia(ctx, false, limit) }.getOrNull() }
    val v = videos.await()
    val i = images.await()
    if (v == null && i == null) null
    else GalleryMerge.newestFirst(v.orEmpty(), i.orEmpty()) { it.dateAdded }
}

/**
 * The gallery list, cached for the whole app session and shared by every picker entry point.
 *
 * Opening the picker used to start from an empty list and a spinner while the entire library was
 * queried again. Now the picker paints instantly from this cache (warmed in the background when the
 * app starts, if access was already granted), a first page of the newest items is published as soon
 * as it lands when the cache is still empty, and the full list refreshes behind the UI on every
 * open — so media added while the app was running shows up, deleted media disappears, and an
 * unchanged library causes no recomposition at all. Refresh is single-flight: opening, closing and
 * reopening the picker, switching tabs or folders never starts a second scan.
 */
internal object GalleryRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _items = MutableStateFlow<List<GalleryItem>>(emptyList())
    val items: StateFlow<List<GalleryItem>> = _items
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    @Volatile private var job: Job? = null
    @Volatile private var lastDoneMs: Long = 0L

    /** Background warm-up (app start): only when access is already granted, never prompts. */
    fun warm(ctx: Context) {
        if (hasGalleryAccess(ctx)) refresh(ctx)
    }

    fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        synchronized(this) {
            if (job?.isActive == true) return
            // A refresh that just finished already saw the current library; don't rescan on a
            // quick close/reopen. With an empty cache we always load.
            if (_items.value.isNotEmpty() && System.currentTimeMillis() - lastDoneMs < 3_000L) return
            job = scope.launch {
                _loading.value = true
                try {
                    if (_items.value.isEmpty()) publish(loadGalleryPage(app, GALLERY_FIRST_PAGE))
                    publish(loadGalleryPage(app, GALLERY_CAP))
                    lastDoneMs = System.currentTimeMillis()
                } finally {
                    _loading.value = false
                }
            }
        }
    }

    private fun publish(next: List<GalleryItem>?) {
        if (next == null) return
        // Only a real change (new/deleted/renamed media) reaches the UI: no flicker, no grid reload.
        if (next != _items.value) _items.value = next
    }
}

internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format("%02d:%02d", s / 60, s % 60)
}

private fun tabsFor(kind: PickKind): List<PickerTab> = when (kind) {
    PickKind.IMAGE_AND_VIDEO -> listOf(PickerTab.ALL, PickerTab.VIDEOS, PickerTab.PHOTOS)
    PickKind.VIDEO_ONLY -> listOf(PickerTab.VIDEOS)
    PickKind.IMAGE_ONLY -> listOf(PickerTab.PHOTOS)
}

/**
 * Grid thumbnails come from MediaStore's own thumbnail cache (loadThumbnail), not from decoding the
 * file: a video cell used to run a full VideoFrameDecoder frame extraction, which is what made the
 * grid fill in slowly. Decoded thumbs are kept in a bounded memory cache, so scrolling back and
 * reopening the picker paint instantly. Coil remains only as a fallback for old Android versions
 * and for an item MediaStore has no thumbnail for.
 */
private object GalleryThumbCache : LruCache<String, Bitmap>(32 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

@Composable
private fun GalleryThumb(ctx: Context, item: GalleryItem, size: Int, modifier: Modifier) {
    val key = "${item.uri}@$size"
    var bitmap by remember(key) { mutableStateOf<Bitmap?>(GalleryThumbCache.get(key)) }
    var failed by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        if (bitmap == null && Build.VERSION.SDK_INT >= 29) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.loadThumbnail(item.uri, Size(size, size), null) }.getOrNull()
            }
            if (loaded != null) {
                GalleryThumbCache.put(key, loaded)
                bitmap = loaded
            } else {
                failed = true
            }
        }
    }
    Box(modifier.background(StudioPanelElevated)) {
        val bmp = bitmap
        when {
            bmp != null -> Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Build.VERSION.SDK_INT < 29 || failed -> AsyncImage(
                model = remember(key) {
                    // No request placeholder: Coil 2.7's placeholder() takes a
                    // Drawable/res id, not a Painter. The Box behind already
                    // paints StudioPanelElevated, so the cell looks the same.
                    ImageRequest.Builder(ctx).data(item.uri).size(size)
                        .crossfade(false)
                        .apply { if (item.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                        .build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // else: placeholder colour shows while the MediaStore thumbnail loads
        }
    }
}

/**
 * The shared picker body: close button, "Recent" folder switcher, tabs and the grid.
 * Tapping "Recent" (or the folder name) opens the list of gallery folders; choosing one shows that folder only.
 *
 * [badge] returns the text drawn in the corner of a grid cell (null = nothing), [onItemClick] gets every tap.
 * [onNoPermission] is called when gallery access is refused, so the caller can fall back to the system picker.
 */
@Composable
internal fun GalleryBrowser(
    kind: PickKind,
    onClose: () -> Unit,
    onNoPermission: () -> Unit,
    badge: (Uri) -> String?,
    onItemClick: (GalleryItem) -> Unit,
    modifier: Modifier = Modifier,
    initialTab: PickerTab? = null
) {
    val ctx = LocalContext.current

    var granted by remember { mutableStateOf(hasGalleryAccess(ctx)) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasGalleryAccess(ctx)
        if (!granted) onNoPermission()
    }
    LaunchedEffect(Unit) {
        if (!granted) {
            val extra = if (Build.VERSION.SDK_INT >= 34) arrayOf(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) else emptyArray()
            permissionLauncher.launch(galleryPermissions() + extra)
        }
    }

    // Paint instantly from the session cache; refresh behind the UI on every open so new media
    // appears and deleted media disappears without ever blocking the first frame on a scan.
    val allItems by GalleryRepository.items.collectAsState()
    val repoLoading by GalleryRepository.loading.collectAsState()
    val items = remember(allItems, kind) {
        when (kind) {
            PickKind.IMAGE_AND_VIDEO -> allItems
            PickKind.VIDEO_ONLY -> allItems.filter { it.isVideo }
            PickKind.IMAGE_ONLY -> allItems.filter { !it.isVideo }
        }
    }
    val loading = repoLoading && items.isEmpty()
    LaunchedEffect(granted, kind) {
        if (granted) GalleryRepository.refresh(ctx)
    }

    val tabs = remember(kind) { tabsFor(kind) }
    var tab by remember(kind) { mutableStateOf(initialTab?.takeIf { it in tabs } ?: tabs.first()) }
    // null = "Recent" (every folder together)
    var folderId by remember { mutableStateOf<Long?>(null) }
    var showFolders by remember { mutableStateOf(false) }

    val folders = remember(items) {
        items.groupBy { it.bucketId }
            .map { (id, list) -> GalleryFolder(id, list.first().bucketName, list.size, list.first()) }
            .sortedByDescending { it.cover.dateAdded }
    }
    // a folder that no longer exists (gallery changed) falls back to Recent
    LaunchedEffect(folders) { if (folderId != null && folders.none { it.id == folderId }) folderId = null }
    val folderTitle = folderId?.let { id -> folders.firstOrNull { it.id == id }?.name } ?: "Recent"

    val visible = remember(items, tab, folderId) {
        items.asSequence()
            .filter { folderId == null || it.bucketId == folderId }
            .filter {
                when (tab) {
                    PickerTab.ALL -> true
                    PickerTab.VIDEOS -> it.isVideo
                    PickerTab.PHOTOS -> !it.isVideo
                }
            }
            .toList()
    }

    BackHandler(enabled = showFolders) { showFolders = false }

    Column(modifier.background(StudioBg)) {
        // ---- top bar: close + "Recent" / folder name (tap = folder list) ----
        Box(Modifier.fillMaxWidth().height(52.dp)) {
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
            }
            Row(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(10.dp))
                    .clickable { showFolders = !showFolders }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    folderTitle, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp)
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (showFolders) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null,
                    tint = StudioBg,
                    modifier = Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)).background(Color.White)
                )
            }
        }
        HorizontalDivider(color = StudioBorder)

        // ---- tabs ----
        Row(Modifier.fillMaxWidth()) {
            tabs.forEach { t ->
                Column(
                    Modifier.weight(1f).clickable { tab = t; showFolders = false }.padding(top = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        t.label,
                        color = if (tab == t) CyanPrimary else StudioTextSecondary,
                        fontWeight = FontWeight.Bold, fontSize = 16.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.fillMaxWidth().height(2.dp)
                            .background(if (tab == t) CyanPrimary else Color.Transparent)
                    )
                }
            }
        }

        // ---- folder list or gallery grid ----
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !granted -> Text(
                    "Allow gallery access to choose your media.", color = StudioTextSecondary,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                )
                loading -> LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = false
                ) {
                    items(24) {
                        Box(Modifier.aspectRatio(1f).background(StudioPanelElevated))
                    }
                }
                showFolders -> {
                    if (items.isEmpty()) {
                        Text("No media found.", color = StudioTextSecondary, modifier = Modifier.align(Alignment.Center))
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            item(key = "recent") {
                                FolderRow(ctx, "Recent", items.size, items.first(), folderId == null) {
                                    folderId = null; showFolders = false
                                }
                            }
                            items(folders, key = { it.id }) { f ->
                                FolderRow(ctx, f.name, f.count, f.cover, folderId == f.id) {
                                    folderId = f.id; showFolders = false
                                }
                            }
                        }
                    }
                }
                visible.isEmpty() -> Text(
                    "No media found.", color = StudioTextSecondary, modifier = Modifier.align(Alignment.Center)
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visible, key = { it.uri.toString() }) { g ->
                        val tag = badge(g.uri)
                        Box(Modifier.aspectRatio(1f).clickable { onItemClick(g) }) {
                            GalleryThumb(ctx, g, 256, Modifier.fillMaxSize())
                            if (g.isVideo) {
                                Text(
                                    clock(g.durationMs), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 4.dp)
                                )
                            }
                            if (tag != null) {
                                Box(
                                    Modifier.padding(6.dp).clip(RoundedCornerShape(8.dp)).background(CyanPrimary)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) { Text(tag, color = StudioBg, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderRow(ctx: Context, name: String, count: Int, cover: GalleryItem, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GalleryThumb(ctx, cover, 192, Modifier.size(60.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name, color = if (selected) CyanPrimary else Color.White, fontWeight = FontWeight.Medium,
                fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text("$count", color = StudioTextSecondary, fontSize = 13.sp)
        }
    }
}

// =====================================================================================================
// App-wide entry point: any screen asks for media with picker.pick(...), one host shows the picker.
// =====================================================================================================

internal class PickRequest(val kind: PickKind, val max: Int, val onResult: (List<SlotPick>) -> Unit)

/** Holds the open picker request. Provided once by MainActivity through [LocalMediaPicker]. */
class MediaPickerState {
    internal var request by mutableStateOf<PickRequest?>(null)

    /**
     * Opens the shared picker. [max] = 1 returns on the first tap; more shows numbered selection and an "Add" button.
     * [onResult] gets the picked items in tap order (never called when the user cancels).
     */
    fun pick(kind: PickKind = PickKind.IMAGE_AND_VIDEO, max: Int = 1, onResult: (List<SlotPick>) -> Unit) {
        request = PickRequest(kind, max.coerceAtLeast(1), onResult)
    }

    internal fun finish(picks: List<SlotPick>) {
        val r = request ?: return
        request = null
        if (picks.isNotEmpty()) r.onResult(picks)
    }
}

val LocalMediaPicker = staticCompositionLocalOf<MediaPickerState> {
    error("LocalMediaPicker is provided by MainActivity")
}

/** Draws the picker over the whole app while a request is open. Place it last in the root Box. */
@Composable
fun MediaPickerHost(state: MediaPickerState) {
    val ctx = LocalContext.current
    // Used only when gallery access is refused: the system photo picker.
    var pendingFallback by remember { mutableStateOf<PickRequest?>(null) }
    val singleFallback = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        pendingFallback = null
        state.finish(listOfNotNull(uri?.let { toPick(ctx, it) }))
    }
    val multiFallback = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        val max = pendingFallback?.max ?: uris.size
        pendingFallback = null
        state.finish(uris.take(max).map { toPick(ctx, it) })
    }

    // Warm the gallery cache in the background as soon as the app is up (only if access was
    // already granted), so the first tap on "add photo/video" paints from cache, not from a scan.
    LaunchedEffect(Unit) { GalleryRepository.warm(ctx) }

    val req = state.request ?: return
    if (pendingFallback === req) return   // the system picker is on screen

    Box(
        Modifier.fillMaxSize().background(StudioBg).clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null
        ) {}
    ) {
        AppMediaPicker(
            req = req,
            onCancel = { state.request = null },
            onDone = { state.finish(it) },
            onNoPermission = {
                pendingFallback = req
                val type = when (req.kind) {
                    PickKind.IMAGE_AND_VIDEO -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
                    PickKind.VIDEO_ONLY -> ActivityResultContracts.PickVisualMedia.VideoOnly
                    PickKind.IMAGE_ONLY -> ActivityResultContracts.PickVisualMedia.ImageOnly
                }
                if (req.max == 1) singleFallback.launch(PickVisualMediaRequest(type))
                else multiFallback.launch(PickVisualMediaRequest(type))
            }
        )
    }
}

private fun toPick(ctx: Context, uri: Uri): SlotPick =
    SlotPick(uri, (ctx.contentResolver.getType(uri) ?: "").startsWith("video"))

@Composable
private fun AppMediaPicker(
    req: PickRequest,
    onCancel: () -> Unit,
    onDone: (List<SlotPick>) -> Unit,
    onNoPermission: () -> Unit
) {
    BackHandler { onCancel() }
    val picks = remember(req) { mutableStateListOf<SlotPick>() }
    val multi = req.max > 1

    // Any file from the phone's file manager, not only what the gallery lists.
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { UniversalImport.importVisuals(ctx, uris) }
            busy = false
            val wanted = result.timeline.filterIsInstance<Imported.Visual>().filter {
                when (req.kind) {
                    PickKind.IMAGE_AND_VIDEO -> true
                    PickKind.VIDEO_ONLY -> it.isVideo
                    PickKind.IMAGE_ONLY -> !it.isVideo
                }
            }.take(req.max).map { SlotPick(it.uri, it.isVideo) }
            val problem = result.failed.firstOrNull()
                ?: if (wanted.isEmpty()) "This file cannot be used here" else null
            if (problem != null) Toast.makeText(ctx, problem, Toast.LENGTH_LONG).show()
            if (wanted.isNotEmpty()) onDone(wanted)
        }
    }

    Column(Modifier.fillMaxSize().background(StudioBg).statusBarsPadding()) {
        TextButton(
            enabled = !busy,
            onClick = { files.launch(arrayOf("*/*")) },
            modifier = Modifier.align(Alignment.End).testTag("browse_files")
        ) { Text(if (busy) "Importing…" else "Browse files", color = CyanPrimary) }
        GalleryBrowser(
            kind = req.kind,
            onClose = onCancel,
            onNoPermission = onNoPermission,
            badge = { uri -> if (multi) picks.indexOfFirst { it.uri == uri }.takeIf { it >= 0 }?.let { "${it + 1}" } else null },
            onItemClick = { g ->
                val pick = SlotPick(g.uri, g.isVideo, g.durationMs)
                if (!multi) {
                    onDone(listOf(pick))
                } else {
                    val at = picks.indexOfFirst { it.uri == g.uri }
                    if (at >= 0) picks.removeAt(at)
                    else if (picks.size < req.max) picks.add(pick)
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth()
        )
        if (multi) {
            Row(
                Modifier.fillMaxWidth().background(StudioSurface).navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (picks.isEmpty()) (if (req.max == NO_PICK_LIMIT) "Select items" else "Select up to ${req.max} items") else "${picks.size} selected",
                    color = StudioTextSecondary, fontSize = 16.sp, modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = picks.isNotEmpty(),
                    onClick = { onDone(picks.toList()) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPrimary, contentColor = StudioBg,
                        disabledContainerColor = StudioPanelElevated, disabledContentColor = StudioTextMuted
                    ),
                    modifier = Modifier.width(120.dp).height(46.dp)
                ) { Text("Add", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            }
        } else {
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}
