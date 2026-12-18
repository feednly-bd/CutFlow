package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.PresetCatalog
import com.example.model.TextBgStyle
import com.example.model.TextLayer
import com.example.ui.theme.*
import kotlin.math.roundToInt

private val textPanelColors: List<Long> =
    listOf(0xFF000000L, 0xFFE53935L, 0xFFFFEB3BL, 0xFF43A047L, 0xFFEC407AL) + PresetCatalog.solidColors

/** Style: Bold / Italic / Underline, each switched on its own. */
@Composable
fun TextStylePanel(layer: TextLayer, onChange: (TextLayer) -> Unit, onConfirm: () -> Unit) {
    ToolPanelScaffold(title = "Style", onConfirm = onConfirm) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StyleToggle("Bold", Icons.Rounded.FormatBold, layer.boldEnabled, Modifier.weight(1f)) {
                onChange(layer.copy(boldEnabled = !layer.boldEnabled))
            }
            StyleToggle("Italic", Icons.Rounded.FormatItalic, layer.isItalic, Modifier.weight(1f)) {
                onChange(layer.copy(isItalic = !layer.isItalic))
            }
            StyleToggle("Underline", Icons.Rounded.FormatUnderlined, layer.isUnderline, Modifier.weight(1f)) {
                onChange(layer.copy(isUnderline = !layer.isUnderline))
            }
        }
    }
}

@Composable
private fun StyleToggle(label: String, icon: ImageVector, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FilterChip(
        selected = on,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
        modifier = modifier.testTag("text_${label.lowercase()}")
    )
}

/** Shadow: on/off, colour, blur, opacity and position. */
@Composable
fun TextShadowPanel(
    layer: TextLayer,
    onPick: (TextLayer) -> Unit,
    onDrag: (TextLayer) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Shadow", onConfirm = onConfirm) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Shadow", color = StudioTextPrimary, modifier = Modifier.weight(1f))
            Switch(
                checked = layer.shadowEnabled,
                onCheckedChange = { onPick(layer.copy(shadowEnabled = it)) },
                modifier = Modifier.testTag("shadow_switch")
            )
        }
        if (layer.shadowEnabled) {
            ScrollingControls {
                ColorRow(layer.shadowColorArgb) { onPick(layer.copy(shadowColorArgb = it)) }
                val slider = SliderActions(onDragStart, onDragEnd)
                LabeledSlider("Blur", layer.shadowBlur, 0f..25f, "${layer.shadowBlur.roundToInt()}", slider) {
                    onDrag(layer.copy(shadowBlur = it))
                }
                LabeledSlider("Opacity", layer.shadowOpacity, 0f..1f, percent(layer.shadowOpacity), slider) {
                    onDrag(layer.copy(shadowOpacity = it))
                }
                LabeledSlider("Position X", layer.shadowOffsetX, -20f..20f, "${layer.shadowOffsetX.roundToInt()}", slider) {
                    onDrag(layer.copy(shadowOffsetX = it))
                }
                LabeledSlider("Position Y", layer.shadowOffsetY, -20f..20f, "${layer.shadowOffsetY.roundToInt()}", slider) {
                    onDrag(layer.copy(shadowOffsetY = it))
                }
            }
        }
    }
}

/** Text background: shape, colour, opacity, size and corner radius. */
@Composable
fun TextBackgroundPanel(
    layer: TextLayer,
    onPick: (TextLayer) -> Unit,
    onDrag: (TextLayer) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onConfirm: () -> Unit
) {
    ToolPanelScaffold(title = "Text Background", onConfirm = onConfirm) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(TextBgStyle.entries.toList()) { style ->
                FilterChip(
                    selected = layer.bgStyle == style,
                    onClick = {
                        // A colour that was never set is black; keep it visible against black text.
                        val unset = (layer.bgColorArgb ushr 24) == 0L
                        val color = if (!unset) layer.bgColorArgb
                        else if (layer.colorArgb == 0xFF000000L) 0xFFFFFFFFL else 0xFF000000L
                        onPick(layer.copy(bgStyle = style, bgColorArgb = color))
                    },
                    label = { Text(style.label) },
                    modifier = Modifier.testTag("text_bg_${style.name.lowercase()}")
                )
            }
        }
        if (layer.bgStyle != TextBgStyle.NONE) {
            ScrollingControls {
                ColorRow(layer.bgColorArgb) { onPick(layer.copy(bgColorArgb = it)) }
                val slider = SliderActions(onDragStart, onDragEnd)
                LabeledSlider("Opacity", layer.bgOpacity, 0f..1f, percent(layer.bgOpacity), slider) {
                    onDrag(layer.copy(bgOpacity = it))
                }
                LabeledSlider("Size", layer.bgPadding, 0f..24f, "${layer.bgPadding.roundToInt()}", slider) {
                    onDrag(layer.copy(bgPadding = it))
                }
                if (layer.bgStyle.hasCorner) {
                    LabeledSlider("Corner", layer.bgCorner, 0f..30f, "${layer.bgCorner.roundToInt()}", slider) {
                        onDrag(layer.copy(bgCorner = it))
                    }
                }
            }
        }
    }
}

/** Keeps a panel short enough that the canvas preview stays visible. */
@Composable
private fun ScrollingControls(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(max = 190.dp).verticalScroll(rememberScrollState()),
        content = content
    )
}

@Composable
private fun ColorRow(selected: Long, onSelect: (Long) -> Unit) {
    LazyRow(
        modifier = Modifier.padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(textPanelColors) { argb ->
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        if (selected == argb) 2.dp else 1.dp,
                        if (selected == argb) CyanPrimary else StudioBorder,
                        CircleShape
                    )
                    .clickable { onSelect(argb) }
            )
        }
    }
}

private class SliderActions(val start: () -> Unit, val end: () -> Unit)

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    actions: SliderActions,
    onChange: (Float) -> Unit
) {
    var dragging by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary,
            maxLines = 1, modifier = Modifier.width(72.dp)
        )
        ThinSlider(
            value = value,
            onValueChange = {
                if (!dragging) {
                    dragging = true
                    actions.start()
                }
                onChange(it)
            },
            onValueChangeFinished = {
                dragging = false
                actions.end()
            },
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
        Text(
            valueText, style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary,
            modifier = Modifier.width(40.dp), textAlign = TextAlign.End
        )
    }
}

private fun percent(v: Float) = "${(v * 100).roundToInt()}%"
