package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.catalog.UploadedParam
import com.example.data.PresetCatalog
import com.example.model.AnimationParams
import com.example.model.AnimationSetting
import com.example.model.AnimationType
import com.example.model.TextAlignMode
import com.example.model.TextBgStyle
import com.example.model.TextLayer
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlin.math.roundToInt

/**
 * The Adjust panel for ONE selected animation / font template.
 *
 * It opens directly when the user taps the top Check after selecting an
 * animation (Animations gallery) or a font template (Template gallery), and it
 * shows ONLY that animation's / template's own settings: every slider starts
 * from the selected item's own values, and changing a slider changes only
 * that item — never another animation's or template's settings.
 */

@Composable
fun AdjustSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    tag: String,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit = {}
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().testTag(tag)
    ) {
        Text(
            label, style = MaterialTheme.typography.labelSmall,
            color = StudioTextSecondary, maxLines = 1,
            modifier = Modifier.width(118.dp)
        )
        ThinSlider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
        Text(
            valueText, style = MaterialTheme.typography.labelSmall,
            color = StudioTextSecondary, textAlign = TextAlign.End,
            modifier = Modifier.width(52.dp)
        )
    }
}

@Composable
private fun AdjustSectionTitle(text: String) {
    Spacer(Modifier.height(10.dp))
    Text(
        text, style = MaterialTheme.typography.labelMedium,
        color = StudioTextPrimary
    )
    Spacer(Modifier.height(4.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EasingChips(easing: String, onPick: (String) -> Unit) {
    val options = listOf(
        "LINEAR" to "Linear", "EASE_IN" to "Ease In",
        "EASE_OUT" to "Ease Out", "EASE_IN_OUT" to "Ease In Out"
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = easing == value,
                onClick = { onPick(value) },
                label = { Text(label, maxLines = 1) }
            )
        }
    }
}

/** Duration / Delay / Intensity / Easing sliders for one direction of one animation. */
@Composable
private fun AnimationSettingSliders(
    title: String,
    type: AnimationType,
    setting: AnimationSetting,
    tagPrefix: String,
    onChange: (AnimationSetting) -> Unit,
    onFinished: () -> Unit
) {
    AdjustSectionTitle("$title — ${type.label}")
    AdjustSliderRow(
        "Duration", setting.durationMs.toFloat(), 50f..10000f,
        "${setting.durationMs} ms", "${tagPrefix}_duration",
        onChange = { onChange(setting.copy(durationMs = it.toLong())) },
        onFinished = onFinished
    )
    AdjustSliderRow(
        "Delay", setting.delayMs.toFloat(), 0f..5000f,
        "${setting.delayMs} ms", "${tagPrefix}_delay",
        onChange = { onChange(setting.copy(delayMs = it.toLong())) },
        onFinished = onFinished
    )
    AdjustSliderRow(
        "Intensity", setting.intensity, 0f..2f,
        "${(setting.intensity * 100).roundToInt()}%", "${tagPrefix}_intensity",
        onChange = { onChange(setting.copy(intensity = it)) },
        onFinished = onFinished
    )
    EasingChips(setting.easing) { onChange(setting.copy(easing = it)); onFinished() }
}

/**
 * Adjust content for the Animations gallery: the selected entrance and exit,
 * each with its own sliders. An animation that is not selected is not shown,
 * and its settings are never touched.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnimationAdjustContent(
    animation: AnimationParams,
    onChange: (AnimationParams) -> Unit,
    onPreview: (out: Boolean) -> Unit = {},
    /** Font-template Adjust also lets the entrance / exit type itself be changed here. */
    showTypePicker: Boolean = false
) {
    Column(Modifier.fillMaxWidth().testTag("animation_adjust_panel")) {
        if (animation.inType == AnimationType.NONE &&
            animation.outType == AnimationType.NONE
        ) {
            Text(
                "No animation selected. Go back and select an animation first.",
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )
        }
        if (showTypePicker) {
            AdjustSectionTitle("Animation In")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AnimationType.entries.forEach { type ->
                    FilterChip(
                        selected = animation.inType == type,
                        onClick = {
                            onChange(animation.withType(false, type))
                            if (type != AnimationType.NONE) onPreview(false)
                        },
                        label = { Text(type.label, maxLines = 1) }
                    )
                }
            }
            AdjustSectionTitle("Animation Out")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AnimationType.entries.forEach { type ->
                    FilterChip(
                        selected = animation.outType == type,
                        onClick = {
                            onChange(animation.withType(true, type))
                            if (type != AnimationType.NONE) onPreview(true)
                        },
                        label = { Text(type.label, maxLines = 1) }
                    )
                }
            }
        }
        if (animation.inType != AnimationType.NONE) {
            AnimationSettingSliders(
                "Animation In", animation.inType, animation.inSetting,
                "adjust_in",
                onChange = { onChange(animation.withSetting(false, it)) },
                onFinished = { onPreview(false) }
            )
        }
        if (animation.outType != AnimationType.NONE) {
            AnimationSettingSliders(
                "Animation Out", animation.outType, animation.outSetting,
                "adjust_out",
                onChange = { onChange(animation.withSetting(true, it)) },
                onFinished = { onPreview(true) }
            )
        }
    }
}

@Composable
private fun AdjustColorRow(label: String, selected: Long, tag: String, onSelect: (Long) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Text(
            label, style = MaterialTheme.typography.labelSmall,
            color = StudioTextSecondary, maxLines = 1,
            modifier = Modifier.width(118.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
                .horizontalScroll(rememberScrollState())
        ) {
            ColorToolButtons(
                selected = selected, onSelect = onSelect,
                width = 28.dp, height = 28.dp, spacing = 8.dp, tagPrefix = tag
            )
            PresetCatalog.solidColors.forEach { argb ->
                Box(
                    Modifier.size(28.dp).clip(CircleShape)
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
}

@Composable
private fun AdjustSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            label, style = MaterialTheme.typography.labelSmall,
            color = StudioTextSecondary, modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> AdjustChips(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onPick: (T) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onPick(option) },
                label = { Text(label(option), maxLines = 1) }
            )
        }
    }
}

private fun percent(v: Float): String = "${(v * 100).roundToInt()}%"

/**
 * Adjust content for ONE selected font template, applied to [layer]: every
 * element of the template — text, background, gradient, shadow, border, glow,
 * placement and its entrance / exit animation — with its own slider, starting
 * from this template's own values. [extraParams] are free parameters the
 * uploaded file itself declared; they are shown only for that file.
 */
@Composable
fun FontTemplateAdjustContent(
    layer: TextLayer,
    onChange: (TextLayer) -> Unit,
    onPreview: (out: Boolean) -> Unit = {},
    extraParams: List<UploadedParam> = emptyList(),
    extraValues: Map<String, List<Float>> = emptyMap(),
    onExtraChange: (String, List<Float>) -> Unit = { _, _ -> }
) {
    Column(Modifier.fillMaxWidth().testTag("font_template_adjust_panel")) {
        AdjustSectionTitle("Text")
        // This template's own font (its uploaded font included when it has one).
        val fontOptions = listOf(
            "jakarta", "space", "bebas", "playfair", "pacifico", "mono"
        ).let { if (layer.fontKey in it) it else it + layer.fontKey }
        AdjustChips(fontOptions, layer.fontKey, { key ->
            if (key.startsWith("custom:")) "Uploaded Font"
            else key.replaceFirstChar { it.uppercase() }
        }) { onChange(layer.copy(fontKey = it)) }
        AdjustSliderRow(
            "Text Size", layer.fontSizeSp, 8f..96f,
            "${layer.fontSizeSp.roundToInt()}", "adjust_text_size",
            onChange = { onChange(layer.copy(fontSizeSp = it)) }
        )
        AdjustSliderRow(
            "Text Opacity", layer.opacity, 0f..1f,
            percent(layer.opacity), "adjust_text_opacity",
            onChange = { onChange(layer.copy(opacity = it)) }
        )
        AdjustSliderRow(
            "Letter Spacing", layer.letterSpacingSp, -10f..40f,
            "${layer.letterSpacingSp.roundToInt()}", "adjust_letter_spacing",
            onChange = { onChange(layer.copy(letterSpacingSp = it)) }
        )
        AdjustSliderRow(
            "Line Height", if (layer.lineHeightSp > 0f) layer.lineHeightSp else 26f,
            10f..140f,
            if (layer.lineHeightSp > 0f) "${layer.lineHeightSp.roundToInt()}" else "Auto",
            "adjust_line_height",
            onChange = { onChange(layer.copy(lineHeightSp = it)) }
        )
        AdjustColorRow("Text Colour", layer.colorArgb, "adjust_text_color") {
            onChange(layer.copy(colorArgb = it))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = layer.boldEnabled,
                onClick = { onChange(layer.copy(boldEnabled = !layer.boldEnabled)) },
                label = { Text("Bold") }
            )
            FilterChip(
                selected = layer.isItalic,
                onClick = { onChange(layer.copy(isItalic = !layer.isItalic)) },
                label = { Text("Italic") }
            )
            FilterChip(
                selected = layer.isUnderline,
                onClick = { onChange(layer.copy(isUnderline = !layer.isUnderline)) },
                label = { Text("Underline") }
            )
        }
        AdjustChips(TextAlignMode.entries, layer.textAlign, { it.label }) {
            onChange(layer.copy(textAlign = it))
        }

        AdjustSectionTitle("Background")
        AdjustChips(TextBgStyle.entries, layer.bgStyle, { it.label }) { style ->
            val unset = (layer.bgColorArgb ushr 24) == 0L
            onChange(
                layer.copy(
                    bgStyle = style,
                    bgColorArgb = if (!unset) layer.bgColorArgb else 0xFF000000L
                )
            )
        }
        if (layer.bgStyle != TextBgStyle.NONE) {
            AdjustColorRow("Background Colour", layer.bgColorArgb, "adjust_bg_color") {
                onChange(layer.copy(bgColorArgb = it))
            }
            AdjustSliderRow(
                "Background Opacity", layer.bgOpacity, 0f..1f,
                percent(layer.bgOpacity), "adjust_bg_opacity",
                onChange = { onChange(layer.copy(bgOpacity = it)) }
            )
            AdjustSliderRow(
                "Background Padding", layer.bgPadding, 0f..60f,
                "${layer.bgPadding.roundToInt()}", "adjust_bg_padding",
                onChange = { onChange(layer.copy(bgPadding = it)) }
            )
            AdjustSliderRow(
                "Background Corner", layer.bgCorner, 0f..80f,
                "${layer.bgCorner.roundToInt()}", "adjust_bg_corner",
                onChange = { onChange(layer.copy(bgCorner = it)) }
            )
            val hasGradient = layer.bgGradientMidArgb != null ||
                layer.bgGradientEndArgb != null
            AdjustSwitchRow("Gradient Background", hasGradient) { on ->
                fun opaque(argb: Long): Long =
                    if ((argb ushr 24) == 0L) 0xFF000000L or (argb and 0x00FFFFFFL)
                    else argb
                onChange(
                    if (on) layer.copy(
                        bgGradientMidArgb = opaque(
                            layer.bgGradientMidArgb ?: layer.bgColorArgb
                        ),
                        bgGradientEndArgb = opaque(
                            layer.bgGradientEndArgb ?: layer.bgColorArgb
                        )
                    ) else layer.copy(bgGradientMidArgb = null, bgGradientEndArgb = null)
                )
            }
            if (hasGradient) {
                AdjustColorRow(
                    "Gradient Middle",
                    layer.bgGradientMidArgb ?: layer.bgColorArgb, "adjust_gradient_mid"
                ) { onChange(layer.copy(bgGradientMidArgb = it)) }
                AdjustColorRow(
                    "Gradient End",
                    layer.bgGradientEndArgb ?: layer.bgColorArgb, "adjust_gradient_end"
                ) { onChange(layer.copy(bgGradientEndArgb = it)) }
                fun stopOpacity(argb: Long?): Float =
                    (((argb ?: layer.bgColorArgb) ushr 24) and 0xFFL) / 255f
                fun withStopOpacity(argb: Long?, opacity: Float): Long =
                    ((opacity.coerceIn(0f, 1f) * 255f).toLong() shl 24) or
                        ((argb ?: layer.bgColorArgb) and 0x00FFFFFFL)
                AdjustSliderRow(
                    "Gradient Middle Opacity",
                    stopOpacity(layer.bgGradientMidArgb), 0f..1f,
                    percent(stopOpacity(layer.bgGradientMidArgb)),
                    "adjust_gradient_mid_opacity",
                    onChange = {
                        onChange(layer.copy(
                            bgGradientMidArgb = withStopOpacity(
                                layer.bgGradientMidArgb, it
                            )
                        ))
                    }
                )
                AdjustSliderRow(
                    "Gradient End Opacity",
                    stopOpacity(layer.bgGradientEndArgb), 0f..1f,
                    percent(stopOpacity(layer.bgGradientEndArgb)),
                    "adjust_gradient_end_opacity",
                    onChange = {
                        onChange(layer.copy(
                            bgGradientEndArgb = withStopOpacity(
                                layer.bgGradientEndArgb, it
                            )
                        ))
                    }
                )
            }
        }

        AdjustSectionTitle("Shadow")
        AdjustSwitchRow("Shadow", layer.shadowEnabled) {
            onChange(layer.copy(shadowEnabled = it))
        }
        if (layer.shadowEnabled) {
            AdjustColorRow("Shadow Colour", layer.shadowColorArgb, "adjust_shadow_color") {
                onChange(layer.copy(shadowColorArgb = it))
            }
            AdjustSliderRow(
                "Shadow Blur", layer.shadowBlur, 0f..60f,
                "${layer.shadowBlur.roundToInt()}", "adjust_shadow_blur",
                onChange = { onChange(layer.copy(shadowBlur = it)) }
            )
            AdjustSliderRow(
                "Shadow Opacity", layer.shadowOpacity, 0f..1f,
                percent(layer.shadowOpacity), "adjust_shadow_opacity",
                onChange = { onChange(layer.copy(shadowOpacity = it)) }
            )
            AdjustSliderRow(
                "Shadow Position X", layer.shadowOffsetX, -60f..60f,
                "${layer.shadowOffsetX.roundToInt()}", "adjust_shadow_dx",
                onChange = { onChange(layer.copy(shadowOffsetX = it)) }
            )
            AdjustSliderRow(
                "Shadow Position Y", layer.shadowOffsetY, -60f..60f,
                "${layer.shadowOffsetY.roundToInt()}", "adjust_shadow_dy",
                onChange = { onChange(layer.copy(shadowOffsetY = it)) }
            )
        }

        AdjustSectionTitle("Border")
        AdjustSwitchRow("Border", layer.borderEnabled) {
            onChange(layer.copy(borderEnabled = it))
        }
        if (layer.borderEnabled) {
            AdjustColorRow("Border Colour", layer.strokeColorArgb, "adjust_border_color") {
                onChange(layer.copy(strokeColorArgb = it))
            }
            AdjustSliderRow(
                "Border Width", layer.borderWidth, 0f..30f,
                "${layer.borderWidth.roundToInt()}", "adjust_border_width",
                onChange = { onChange(layer.copy(borderWidth = it)) }
            )
            AdjustSliderRow(
                "Border Opacity", layer.borderOpacity, 0f..1f,
                percent(layer.borderOpacity), "adjust_border_opacity",
                onChange = { onChange(layer.copy(borderOpacity = it)) }
            )
        }

        AdjustSectionTitle("Glow")
        AdjustSwitchRow("Glow", layer.glowEnabled) {
            onChange(layer.copy(glowEnabled = it))
        }
        if (layer.glowEnabled) {
            AdjustColorRow("Glow Colour", layer.glowColorArgb, "adjust_glow_color") {
                onChange(layer.copy(glowColorArgb = it))
            }
            AdjustSliderRow(
                "Glow Blur", layer.glowBlur, 0f..80f,
                "${layer.glowBlur.roundToInt()}", "adjust_glow_blur",
                onChange = { onChange(layer.copy(glowBlur = it)) }
            )
            AdjustSliderRow(
                "Glow Opacity", layer.glowOpacity, 0f..1f,
                percent(layer.glowOpacity), "adjust_glow_opacity",
                onChange = { onChange(layer.copy(glowOpacity = it)) }
            )
        }

        AdjustSectionTitle("Placement")
        AdjustSliderRow(
            "Position X", layer.offsetX, -1f..1f,
            percent(layer.offsetX), "adjust_position_x",
            onChange = { onChange(layer.copy(offsetX = it)) }
        )
        AdjustSliderRow(
            "Position Y", layer.offsetY, -1f..1f,
            percent(layer.offsetY), "adjust_position_y",
            onChange = { onChange(layer.copy(offsetY = it)) }
        )
        AdjustSliderRow(
            "Scale", layer.scale.coerceIn(0.1f, 10f), 0.1f..10f,
            percent(layer.scale), "adjust_scale",
            onChange = { onChange(layer.copy(scale = it)) }
        )
        AdjustSliderRow(
            "Rotation",
            ((layer.rotationDegrees + 180f) % 360f + 360f) % 360f - 180f,
            -180f..180f,
            "${layer.rotationDegrees.roundToInt()}°", "adjust_rotation",
            onChange = { onChange(layer.copy(rotationDegrees = it)) }
        )
        AdjustSliderRow(
            "Box Width", layer.boxWidthDp.coerceIn(0f, 2000f), 0f..2000f,
            if (layer.boxWidthDp > 0f) "${layer.boxWidthDp.roundToInt()}"
            else "Auto",
            "adjust_box_width",
            onChange = { onChange(layer.copy(boxWidthDp = it)) }
        )

        // This template's own animation, entrance and exit separately.
        AnimationAdjustContent(
            animation = layer.animation,
            onChange = { onChange(layer.copy(animation = it)) },
            onPreview = onPreview,
            showTypePicker = true
        )

        if (extraParams.isNotEmpty()) {
            AdjustSectionTitle("This File's Settings")
            extraParams.forEach { param ->
                ParamControl(param, extraValues[param.name] ?: param.values) { values ->
                    onExtraChange(param.name, values)
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}
