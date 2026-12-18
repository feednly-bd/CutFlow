package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EditorProject
import com.example.model.FX_ALL
import com.example.model.FX_MAIN
import com.example.model.VideoEffectPreset
import com.example.model.objectKeys
import com.example.ui.theme.StudioPanel

/** Short name of an effect's target, for the timeline item. */
fun fxObjectLabel(keys: List<String>): String = when {
    FX_ALL in keys -> "All videos"
    keys == listOf(FX_MAIN) -> "Main video"
    keys.size == 1 -> "Overlay"
    else -> "${keys.size} objects"
}

/** "Object" row of the effect toolbar: All videos, Main video and every overlay. Several can be selected. */
@Composable
fun EffectObjectPicker(project: EditorProject, effectId: String, onToggle: (String) -> Unit) {
    val selected = project.effectLayers.firstOrNull { it.id == effectId }?.objectKeys
        ?: listOf(
            project.pipLayers.firstOrNull { it.id == effectId && it.effect != VideoEffectPreset.NONE }?.id ?: FX_MAIN
        )
    Row(
        Modifier.fillMaxWidth().background(StudioPanel).horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ObjectTile("All videos", FX_ALL in selected, "fx_object_all", { onToggle(FX_ALL) }) {
            Icon(Icons.Rounded.Layers, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        project.clips.firstOrNull()?.let { c ->
            ObjectTile("Main video", FX_MAIN in selected, "fx_object_main", { onToggle(FX_MAIN) }) {
                PreviewImage(PreviewSource(c.activeUri, c.type == com.example.model.ClipMediaType.VIDEO), Modifier.fillMaxSize())
            }
        }
        project.pipLayers.forEachIndexed { i, p ->
            ObjectTile("Overlay ${i + 1}", p.id in selected, "fx_object_overlay_$i", { onToggle(p.id) }) {
                PreviewImage(PreviewSource(p.uri, p.isVideo), Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun ObjectTile(label: String, selected: Boolean, tag: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier.width(64.dp).clickable(onClick = onClick).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val shape = RoundedCornerShape(10.dp)
        Box(
            Modifier.size(60.dp).border(2.dp, if (selected) Color.White else Color.Transparent, shape)
                .padding(4.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) { content() }
        Spacer(Modifier.height(6.dp))
        Text(
            label, color = if (selected) Color.White else Color.Gray, maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall
        )
    }
}
