package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.DoodleBrush
import com.example.model.DoodleDraw
import com.example.model.DoodleShape
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.viewmodel.EditorViewModel.DoodleSession

/** Colours of the Doodle pen: bright pens first, then neutrals. */
private val DOODLE_COLORS: List<Long> = listOf(
    0xFFFFFFFFL, 0xFF0A0B0EL, 0xFFFF3B30L, 0xFFFF9500L, 0xFFFFD60AL, 0xFF34C759L,
    0xFF1BE3DAL, 0xFF3A86FFL, 0xFF8338ECL, 0xFFFF2D95L, 0xFFE07A5FL, 0xFFB0B5BEL
)

/**
 * Bottom panel of the Doodle mode. The drawing itself happens on the canvas above (see DoodleDrawOverlay);
 * this panel only chooses HOW to draw: shape, brush, colour, size, opacity, and has undo / redo / clear.
 * The check mark (Done) turns the drawing into a sticker layer.
 */
@Composable
fun DoodlePanel(
    session: DoodleSession,
    onChange: ((DoodleSession) -> DoodleSession) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClear: () -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Doodle", onConfirm = onConfirm) {
        // What to draw: free hand, a clean shape, or the eraser.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            items(DoodleShape.entries.toList(), key = { it.name }) { shape ->
                FilterChip(
                    selected = !session.eraser && session.shape == shape,
                    onClick = { onChange { it.copy(shape = shape, eraser = false) } },
                    label = { Text(shape.label) },
                    modifier = Modifier.testTag("doodle_shape_" + shape.name.lowercase())
                )
            }
            item {
                FilterChip(
                    selected = session.eraser,
                    onClick = { onChange { it.copy(eraser = !it.eraser) } },
                    label = { Text("Eraser") },
                    modifier = Modifier.testTag("doodle_eraser")
                )
            }
        }
        if (!session.eraser) {
            Spacer(Modifier.height(2.dp))
            // How the line looks.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(DoodleBrush.entries.toList(), key = { it.name }) { brush ->
                    FilterChip(
                        selected = session.brush == brush,
                        onClick = { onChange { it.copy(brush = brush) } },
                        label = { Text(brush.label) },
                        modifier = Modifier.testTag("doodle_brush_" + brush.name.lowercase())
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // Eyedropper, then Color Wheel, before the existing colour swatches.
                item {
                    ColorToolButtons(
                        selected = session.color,
                        onSelect = { picked -> onChange { it.copy(color = picked) } },
                        width = 28.dp, height = 28.dp, spacing = 10.dp, tagPrefix = "doodle_color_tool"
                    )
                }
                items(DOODLE_COLORS, key = { it }) { argb ->
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                if (session.color == argb) 2.dp else 1.dp,
                                if (session.color == argb) CyanPrimary else Color.White.copy(alpha = 0.25f),
                                CircleShape
                            )
                            .clickable { onChange { it.copy(color = argb) } }
                            .testTag("doodle_color")
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        LabeledSlider(
            label = if (session.eraser) "Eraser size" else "Size",
            value = session.widthDp, range = DoodleDraw.MIN_WIDTH..DoodleDraw.MAX_WIDTH,
            readout = "${session.widthDp.toInt()}"
        ) { v -> onChange { it.copy(widthDp = v) } }
        if (!session.eraser) {
            LabeledSlider(
                label = "Opacity", value = session.opacity, range = 0.1f..1f,
                readout = "${(session.opacity * 100).toInt()}%"
            ) { v -> onChange { it.copy(opacity = v) } }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ActionItem(Icons.AutoMirrored.Rounded.Undo, "Undo", session.strokes.isNotEmpty(), "doodle_undo", onUndo)
            ActionItem(Icons.AutoMirrored.Rounded.Redo, "Redo", session.redo.isNotEmpty(), "doodle_redo", onRedo)
            ActionItem(Icons.Rounded.DeleteSweep, "Clear", session.strokes.isNotEmpty(), "doodle_clear", onClear)
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, readout: String, onValue: (Float) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = StudioTextSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(72.dp))
        ThinSlider(value = value, onValueChange = onValue, valueRange = range, modifier = Modifier.weight(1f))
        Text(
            readout, color = StudioTextPrimary, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}

@Composable
private fun ActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, tag: String, onClick: () -> Unit
) {
    val tint = if (enabled) StudioTextPrimary else StudioTextSecondary.copy(alpha = 0.4f)
    Row(
        Modifier.clip(CircleShape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelMedium)
    }
}
