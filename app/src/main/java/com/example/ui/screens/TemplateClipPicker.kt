package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.example.templates.SlotPick
import com.example.templates.TemplateSlot
import com.example.ui.theme.*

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

    val picks = remember { mutableStateListOf<SlotPick>() }
    val total = slots.size
    val complete = picks.size >= total

    Column(Modifier.fillMaxSize().background(StudioBg).statusBarsPadding()) {
        // ---- the shared app picker: Recent (folders) + All / Videos / Photos + grid ----
        GalleryBrowser(
            kind = PickKind.IMAGE_AND_VIDEO,
            onClose = onClose,
            onNoPermission = onNoPermission,
            badge = { uri -> picks.count { it.uri == uri }.takeIf { it > 0 }?.let { "x$it" } },
            onItemClick = { g ->
                if (picks.size >= total) {
                    Toast.makeText(ctx, "All $total clips are already selected.", Toast.LENGTH_SHORT).show()
                } else {
                    picks.add(SlotPick(g.uri, g.isVideo, g.durationMs))
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            initialTab = PickerTab.VIDEOS
        )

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
                            .background(if (slot.overlay) Color(0xFFFFC400) else Color.White)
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
                    containerColor = Color(0xFFFFC400), contentColor = Color.White,
                    disabledContainerColor = StudioPanelElevated, disabledContentColor = StudioTextMuted
                ),
                modifier = Modifier.width(120.dp).height(46.dp)
            ) { Text("Next", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
    }
}
