package com.example.ui.screens

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.example.templates.SlotPick
import com.example.templates.TemplateSlot
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A photo or video of the phone's gallery shown in the picker grid. */
private data class GalleryItem(val uri: Uri, val isVideo: Boolean, val durationMs: Long, val dateAdded: Long)

private enum class PickerTab(val label: String) { ALL("All"), VIDEOS("Videos"), PHOTOS("Photos") }

private fun galleryPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

private fun hasGalleryAccess(ctx: android.content.Context): Boolean {
    // Android 14 "selected photos only" still grants READ_MEDIA_VISUAL_USER_SELECTED: the grid then shows those.
    if (Build.VERSION.SDK_INT >= 34 &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
    ) return true
    return galleryPermissions().all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
}

private suspend fun loadGallery(ctx: android.content.Context): List<GalleryItem> = withContext(Dispatchers.IO) {
    val out = ArrayList<GalleryItem>()
    runCatching {
        val vProj = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATE_ADDED)
        ctx.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, vProj, null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val du = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val da = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            while (c.moveToNext() && out.size < 1500) {
                out += GalleryItem(
                    ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(id)),
                    true, c.getLong(du), c.getLong(da)
                )
            }
        }
    }
    runCatching {
        val iProj = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED)
        ctx.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, iProj, null, null, "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val da = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            var n = 0
            while (c.moveToNext() && n < 1500) {
                out += GalleryItem(
                    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(id)),
                    false, 0L, c.getLong(da)
                )
                n++
            }
        }
    }
    out.sortedByDescending { it.dateAdded }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format("%02d:%02d", s / 60, s % 60)
}

private fun slotLabel(ms: Long): String = String.format("%.1fs", ms / 1000f)

/**
 * Template clip picker. One bar of slots at the bottom (each shows its exact length); every tap on a gallery
 * item fills the next empty slot, the same item can be used again (x1, x2 ...), the minus button empties a
 * slot, "Next" unlocks when every slot is filled.
 *
 * [onNoPermission] is called when gallery access is refused, so the caller can fall back to the system picker.
 */
@Composable
fun TemplateClipPicker(
    slots: List<TemplateSlot>,
    onClose: () -> Unit,
    onNoPermission: () -> Unit,
    onDone: (List<SlotPick>) -> Unit
) {
    val ctx = LocalContext.current
    BackHandler { onClose() }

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

    var items by remember { mutableStateOf<List<GalleryItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(granted) {
        if (granted) {
            loading = true
            items = loadGallery(ctx)
            loading = false
        }
    }

    var tab by remember { mutableStateOf(PickerTab.VIDEOS) }
    val picks = remember { mutableStateListOf<SlotPick>() }
    val visible = remember(items, tab) {
        when (tab) {
            PickerTab.ALL -> items
            PickerTab.VIDEOS -> items.filter { it.isVideo }
            PickerTab.PHOTOS -> items.filter { !it.isVideo }
        }
    }
    val total = slots.size
    val complete = picks.size >= total

    Column(Modifier.fillMaxSize().background(StudioBg).statusBarsPadding()) {
        // ---- top bar: close + "Recent" ----
        Box(Modifier.fillMaxWidth().height(52.dp)) {
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
            }
            Row(
                Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recent", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = StudioBg,
                    modifier = Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)).background(Color.White))
            }
        }
        HorizontalDivider(color = StudioBorder)

        // ---- tabs ----
        Row(Modifier.fillMaxWidth()) {
            PickerTab.entries.forEach { t ->
                Column(
                    Modifier.weight(1f).clickable { tab = t }.padding(top = 12.dp),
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

        // ---- gallery grid ----
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !granted -> Text(
                    "Allow gallery access to choose your clips.", color = StudioTextSecondary,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                )
                loading -> CircularProgressIndicator(color = CyanPrimary, modifier = Modifier.align(Alignment.Center))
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
                        val count = picks.count { it.uri == g.uri }
                        Box(
                            Modifier.aspectRatio(1f).clickable {
                                if (picks.size >= total) {
                                    Toast.makeText(ctx, "All $total clips are already selected.", Toast.LENGTH_SHORT).show()
                                } else {
                                    picks.add(SlotPick(g.uri, g.isVideo, g.durationMs))
                                }
                            }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(ctx).data(g.uri).size(256)
                                    .apply { if (g.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                                    .build(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (g.isVideo) {
                                Text(
                                    clock(g.durationMs), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 4.dp)
                                )
                            }
                            if (count > 0) {
                                Box(
                                    Modifier.padding(6.dp).clip(RoundedCornerShape(8.dp)).background(CyanPrimary)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) { Text("x$count", color = StudioBg, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                            }
                        }
                    }
                }
            }
        }

        // ---- slot strip ----
        val stripState = rememberLazyListState()
        LaunchedEffect(picks.size) {
            val target = picks.size.coerceAtMost(total - 1)
            if (target >= 0) stripState.animateScrollToItem((target - 1).coerceAtLeast(0))
        }
        LazyRow(
            state = stripState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().background(StudioSurface)
        ) {
            itemsIndexed(slots) { index, slot ->
                val pick = picks.getOrNull(index)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(width = 68.dp, height = 74.dp)) {
                        Box(
                            Modifier.align(Alignment.BottomStart).size(width = 62.dp, height = 62.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(StudioPanelElevated)
                                .then(
                                    if (index == picks.size) Modifier.border(BorderStroke(2.dp, Color.White), RoundedCornerShape(8.dp))
                                    else Modifier
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (pick != null) {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(pick.uri).size(192)
                                        .apply { if (pick.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                                        .build(),
                                    contentDescription = null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Text(
                                slotLabel(slot.ms), color = Color.White, fontWeight = FontWeight.Medium, fontSize = 15.sp
                            )
                            Text(
                                "${index + 1}", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp,
                                modifier = Modifier.align(Alignment.TopStart).padding(start = 5.dp, top = 3.dp)
                            )
                        }
                        if (pick != null) {
                            Box(
                                Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape).background(Color.White)
                                    .clickable { picks.removeAt(index) },
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.Remove, "Remove", tint = StudioBg, modifier = Modifier.size(16.dp)) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.size(7.dp).clip(CircleShape)
                            .background(if (slot.overlay) Color(0xFFFFC83D) else Color(0xFFFF5A5F))
                    )
                }
            }
        }

        // ---- footer: count + Next ----
        Row(
            Modifier.fillMaxWidth().background(StudioSurface).navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (complete) "$total items selected" else "Select $total items",
                color = StudioTextSecondary, fontSize = 16.sp, modifier = Modifier.weight(1f)
            )
            Button(
                enabled = complete,
                onClick = { onDone(picks.toList()) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanPrimary, contentColor = StudioBg,
                    disabledContainerColor = StudioPanelElevated, disabledContentColor = StudioTextMuted
                ),
                modifier = Modifier.width(120.dp).height(46.dp)
            ) { Text("Next", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
    }
}
