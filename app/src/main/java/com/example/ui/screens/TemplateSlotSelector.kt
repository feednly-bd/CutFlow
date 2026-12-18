package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.PipBlend
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioPanelElevated

/** One box of the slot strip: what the creator sees for a clip of the project. */
private data class SlotBox(
    val thumb: String,
    val isVideo: Boolean,
    val ms: Long,
    val overlay: Boolean,
    val blend: Boolean
)

private fun boxesOf(p: EditorProject): List<SlotBox> =
    p.clips.map { c ->
        SlotBox(
            thumb = c.thumbnailUris.firstOrNull() ?: c.activeUri,
            isVideo = c.type == ClipMediaType.VIDEO,
            ms = c.timelineDurationMs, overlay = false, blend = false
        )
    } + p.pipLayers.map { l ->
        SlotBox(
            thumb = l.uri, isVideo = l.isVideo, ms = l.timelineDurationMs,
            overlay = true, blend = l.blendMode != PipBlend.NORMAL
        )
    }

/**
 * "Add Media Slots": shown when a template is published, laid out like the slot strip the user sees when picking clips.
 * Every clip of the project is one box. A selected box (cyan border + check) is Enabled: whoever uses the template
 * replaces it with their own clip. An unselected box is Disabled (lock): it stays exactly as the creator made it and is
 * stored with the template. Everything starts selected; clips that use a Blend effect start Disabled (the system
 * decides that by itself). The creator can tap any box to change that by hand, or tap Auto to go back to the
 * system's choice.
 */
@Composable
fun AddMediaSlots(
    project: EditorProject,
    enabled: List<Boolean>,
    onToggle: (Int) -> Boolean,
    onAuto: () -> Unit,
    onSelectAll: () -> Unit,
    editable: Boolean
) {
    val ctx = LocalContext.current
    val boxes = remember(project) { boxesOf(project) }
    val selectedCount = enabled.count { it }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Add Media Slots", fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f)
            )
            TextButton(enabled = editable, onClick = onAuto, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Auto") }
            TextButton(enabled = editable, onClick = onSelectAll, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Select all") }
        }
        Text(
            "$selectedCount of ${boxes.size} selected. Selected clips can be replaced by whoever uses the template. " +
                "The others are Disabled: they stay exactly as you made them and are saved inside the template.",
            style = MaterialTheme.typography.bodySmall
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            boxes.forEachIndexed { index, b ->
                val on = enabled.getOrElse(index) { true }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(width = 68.dp, height = 74.dp)) {
                        Box(
                            Modifier.align(Alignment.BottomStart).size(62.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(StudioPanelElevated)
                                .then(if (on) Modifier.border(BorderStroke(2.dp, CyanPrimary), RoundedCornerShape(8.dp)) else Modifier)
                                .clickable(enabled = editable) {
                                    if (!onToggle(index)) {
                                        Toast.makeText(
                                            ctx, "Keep at least one clip selected.", Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(ctx).data(b.thumb).size(192)
                                    .apply { if (b.isVideo && !b.thumb.startsWith("file")) decoderFactory(VideoFrameDecoder.Factory()) }
                                    .build(),
                                contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (!on) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
                            Text(
                                String.format("%.1fs", b.ms / 1000f), color = Color.White,
                                fontWeight = FontWeight.Medium, fontSize = 14.sp
                            )
                            Text(
                                "${index + 1}", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp,
                                modifier = Modifier.align(Alignment.TopStart).padding(start = 5.dp, top = 3.dp)
                            )
                            if (!on) {
                                Icon(
                                    Icons.Rounded.Lock, "Disabled", tint = Color.White,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(16.dp)
                                )
                            }
                        }
                        if (on) {
                            Box(
                                Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape).background(CyanPrimary),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.Check, "Enabled", tint = StudioBg, modifier = Modifier.size(16.dp)) }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.size(7.dp).clip(CircleShape)
                            .background(if (b.overlay) Color(0xFFFFC83D) else Color(0xFFFF5A5F))
                    )
                    if (b.blend) {
                        Text("Blend", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
