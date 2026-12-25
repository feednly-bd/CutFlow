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

private enum class StyleTab(val label: String) {
    TEXT("Text"), BORDER("Border"), SHADOW("Shadow"), GLOW("Glow"), LABEL("Label")
}

/**
 * Style, in exactly this order and all visible at once (no scrolling):
 *   Text -> Border -> Shadow -> Glow -> Label   (tabs, top)
 *   colour picker                                (below the tabs)
 *   Opacity slider                               (below the colour picker)
 *   Size slider                                  (below Opacity)
 * The colour, Opacity and Size always belong to the selected tab: Text = the letters,
 * Border = the outline around them, Shadow / Glow = those effects, Label = the
 * background label behind the text. Picking a colour or moving Size switches that
 * tab's effect on; the switch row turns it off again.
 */
@Composable
fun TextStylePanel(
    layer: TextLayer,
    onPick: (TextLayer) -> Unit,
    onDrag: (TextLayer) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onConfirm: () -> Unit
) {
    var tab by remember { mutableStateOf(StyleTab.TEXT) }
    val slider = SliderActions(onDragStart, onDragEnd)
    ToolPanelScaffold(title = "Style", onConfirm = onConfirm) {
        // Tabs: Text -> Border -> Shadow -> Glow -> Label
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StyleTab.entries.forEach { t ->
                FilterChip(
                    selected = tab == t,
                    onClick = { tab = t },
                    label = { Text(t.label, maxLines = 1) },
                    modifier = Modifier.weight(1f).testTag("style_tab_${t.name.lowercase()}")
                )
            }
        }
        // The selected tab's own switch / choices, one compact row.
        when (tab) {
            StyleTab.TEXT -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StyleToggle("Bold", Icons.Rounded.FormatBold, layer.boldEnabled, Modifier.weight(1f)) {
                    onPick(layer.copy(boldEnabled = !layer.boldEnabled))
                }
                StyleToggle("Italic", Icons.Rounded.FormatItalic, layer.isItalic, Modifier.weight(1f)) {
                    onPick(layer.copy(isItalic = !layer.isItalic))
                }
                StyleToggle("Underline", Icons.Rounded.FormatUnderlined, layer.isUnderline, Modifier.weight(1f)) {
                    onPick(layer.copy(isUnderline = !layer.isUnderline))
                }
            }
            StyleTab.BORDER -> StyleSwitchRow("Border", layer.borderEnabled) {
                onPick(layer.copy(borderEnabled = it))
            }
            StyleTab.SHADOW -> StyleSwitchRow("Shadow", layer.shadowEnabled) {
                onPick(layer.copy(shadowEnabled = it))
            }
            StyleTab.GLOW -> StyleSwitchRow("Glow", layer.glowEnabled) {
                onPick(layer.copy(glowEnabled = it))
            }
            StyleTab.LABEL -> LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(TextBgStyle.entries.toList()) { style ->
                    FilterChip(
                        selected = layer.bgStyle == style,
                        onClick = {
                            // A colour that was never set is transparent; keep the label visible.
                            val unset = (layer.bgColorArgb ushr 24) == 0L
                            val color = if (!unset) layer.bgColorArgb
                            else if (layer.colorArgb == 0xFF000000L) 0xFFFFFFFFL else 0xFF000000L
                            onPick(layer.copy(bgStyle = style, bgColorArgb = color))
                        },
                        label = { Text(style.label) },
                        modifier = Modifier.testTag("style_label_${style.name.lowercase()}")
                    )
                }
            }
        }
        // Colour picker for the selected tab.
        ColorRow(
            selected = when (tab) {
                StyleTab.TEXT -> layer.colorArgb
                StyleTab.BORDER -> layer.strokeColorArgb
                StyleTab.SHADOW -> layer.shadowColorArgb
                StyleTab.GLOW -> layer.glowColorArgb
                StyleTab.LABEL -> layer.bgColorArgb
            }
        ) { argb ->
            onPick(
                when (tab) {
                    StyleTab.TEXT -> layer.copy(colorArgb = argb)
                    StyleTab.BORDER -> layer.copy(strokeColorArgb = argb, borderEnabled = true)
                    StyleTab.SHADOW -> layer.copy(shadowColorArgb = argb, shadowEnabled = true)
                    StyleTab.GLOW -> layer.copy(glowColorArgb = argb, glowEnabled = true)
                    StyleTab.LABEL -> layer.copy(
                        bgColorArgb = argb, bgGradientMidArgb = null, bgGradientEndArgb = null,
                        bgStyle = if (layer.bgStyle == TextBgStyle.NONE) TextBgStyle.BOX else layer.bgStyle
                    )
                }
            )
        }
        // Opacity of the selected tab.
        when (tab) {
            StyleTab.TEXT -> LabeledSlider("Opacity", layer.opacity, 0.05f..1f, percent(layer.opacity), slider) {
                onDrag(layer.copy(opacity = it))
            }
            StyleTab.BORDER -> LabeledSlider("Opacity", layer.borderOpacity, 0f..1f, percent(layer.borderOpacity), slider) {
                onDrag(layer.copy(borderOpacity = it, borderEnabled = true))
            }
            StyleTab.SHADOW -> LabeledSlider("Opacity", layer.shadowOpacity, 0f..1f, percent(layer.shadowOpacity), slider) {
                onDrag(layer.copy(shadowOpacity = it, shadowEnabled = true))
            }
            StyleTab.GLOW -> LabeledSlider("Opacity", layer.glowOpacity, 0f..1f, percent(layer.glowOpacity), slider) {
                onDrag(layer.copy(glowOpacity = it, glowEnabled = true))
            }
            StyleTab.LABEL -> LabeledSlider("Opacity", layer.bgOpacity, 0f..1f, percent(layer.bgOpacity), slider) {
                onDrag(layer.copy(bgOpacity = it))
            }
        }
        // Size of the selected tab.
        when (tab) {
            StyleTab.TEXT -> LabeledSlider("Size", layer.fontSizeSp, 14f..72f, "${layer.fontSizeSp.roundToInt()}", slider) {
                onDrag(layer.copy(fontSizeSp = it))
            }
            StyleTab.BORDER -> LabeledSlider("Size", layer.borderWidth, 0.5f..12f, "${layer.borderWidth.roundToInt()}", slider) {
                onDrag(layer.copy(borderWidth = it, borderEnabled = true))
            }
            StyleTab.SHADOW -> LabeledSlider("Size", layer.shadowBlur, 0f..25f, "${layer.shadowBlur.roundToInt()}", slider) {
                onDrag(layer.copy(shadowBlur = it, shadowEnabled = true))
            }
            StyleTab.GLOW -> LabeledSlider("Size", layer.glowBlur, 0f..30f, "${layer.glowBlur.roundToInt()}", slider) {
                onDrag(layer.copy(glowBlur = it, glowEnabled = true))
            }
            StyleTab.LABEL -> LabeledSlider("Size", layer.bgPadding, 0f..24f, "${layer.bgPadding.roundToInt()}", slider) {
                onDrag(layer.copy(bgPadding = it))
            }
        }
        // Shadow position / label corner: kept from before, still visible under Size.
        if (tab == StyleTab.SHADOW) {
            LabeledSlider("Position X", layer.shadowOffsetX, -20f..20f, "${layer.shadowOffsetX.roundToInt()}", slider) {
                onDrag(layer.copy(shadowOffsetX = it))
            }
            LabeledSlider("Position Y", layer.shadowOffsetY, -20f..20f, "${layer.shadowOffsetY.roundToInt()}", slider) {
                onDrag(layer.copy(shadowOffsetY = it))
            }
        }
        if (tab == StyleTab.LABEL && layer.bgStyle.hasCorner) {
            LabeledSlider("Corner", layer.bgCorner, 0f..30f, "${layer.bgCorner.roundToInt()}", slider) {
                onDrag(layer.copy(bgCorner = it))
            }
        }
    }
}

@Composable
private fun StyleSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = StudioTextPrimary, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag("style_${label.lowercase()}_switch")
        )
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
                ColorRow(layer.bgColorArgb) { onPick(layer.copy(bgColorArgb = it, bgGradientMidArgb = null, bgGradientEndArgb = null)) }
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
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Eyedropper, then Color Wheel, before the existing colour swatches.
        item {
            ColorToolButtons(
                selected = selected, onSelect = onSelect,
                width = 30.dp, height = 30.dp, spacing = 8.dp, tagPrefix = "text_style_color"
            )
        }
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
