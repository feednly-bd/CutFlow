package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.model.Keyframe
import com.example.model.KeyframeEngine
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioPanelElevated
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

private val KeyframeGold = Color(0xFFFFD54F)

/**
 * Keyframe tool for the selected image / video / text / sticker overlay.
 *
 * Workflow: put the playhead at a time inside the layer -> "Add keyframe" (stores the layer's current
 * Position, Scale, Rotation, 3D tilt and Opacity) -> move the playhead -> change the layer on the
 * preview (drag, resize, rotate, tilt) or in the Opacity / Rotate panels. Once a layer has keyframes,
 * every change at a new time becomes a keyframe automatically and the layer animates between them.
 */
@Composable
fun KeyframePanel(
    keyframes: List<Keyframe>,
    layerStartMs: Long,
    playheadMs: Long,
    onAddKeyframe: () -> Unit,
    onSeek: (Long) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onConfirm: () -> Unit
) {
    val localMs = playheadMs - layerStartMs
    val onKeyframe = KeyframeEngine.hasKeyframeAt(keyframes, localMs)

    ToolPanelScaffold(title = "Keyframe", onConfirm = onConfirm) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onAddKeyframe,
                colors = ButtonDefaults.buttonColors(containerColor = KeyframeGold, contentColor = StudioBg),
                modifier = Modifier.weight(1f)
            ) {
                DiamondShape(StudioBg, 10)
                Spacer(Modifier.width(8.dp))
                Text(if (onKeyframe) "Update keyframe" else "Add keyframe", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
            if (keyframes.isNotEmpty()) {
                OutlinedButton(onClick = onClearAll) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Clear all keyframes", tint = CoralDanger, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear", color = CoralDanger)
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (keyframes.isEmpty()) {
            Text(
                "No keyframes yet. Move the playhead to a point inside the layer and tap Add keyframe. " +
                    "Then change position, size, rotation, 3D tilt or opacity at another time to animate the layer.",
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )
        } else {
            Text(
                "Tap a keyframe to jump to it. Edits at a new time create a keyframe automatically.",
                style = MaterialTheme.typography.labelSmall,
                color = StudioTextSecondary
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(keyframes, key = { it.id }) { k ->
                    val active = kotlin.math.abs(k.timeMs - localMs) <= KeyframeEngine.MATCH_TOLERANCE_MS
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(StudioPanelElevated)
                            .border(1.dp, if (active) KeyframeGold else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable { onSeek(layerStartMs + k.timeMs) }
                            .padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DiamondShape(KeyframeGold, 8)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            String.format("%.1fs", k.timeMs / 1000f),
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioTextPrimary
                        )
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .clickable { onRemove(k.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove keyframe", tint = StudioTextSecondary, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiamondShape(color: Color, sizeDp: Int) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .rotate(45f)
            .background(color)
    )
}
