package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.catalog.UploadedItems
import com.example.catalog.UploadedParam
import com.example.catalog.UploadedParamType
import com.example.catalog.effectiveValues
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioTextSecondary

/**
 * Settings of ONE uploaded file, built from the parameters that file itself declares:
 * a slider for numbers, a toggle for booleans, RGB sliders + swatches for colours,
 * chips for enums, X/Y sliders for positions. Only this file's parameters are shown.
 * Changes preview live; Save stores them as this file's user configuration (its
 * original defaults stay untouched), Reset returns to the original, Restore brings
 * back the configuration saved before the last save.
 */
@Composable
fun UploadedSettingsDialog(
    itemId: String,
    title: String,
    params: List<UploadedParam>,
    onDismiss: () -> Unit,
    preview: @Composable (Map<String, List<Float>>) -> Unit = {}
) {
    val ctx = LocalContext.current
    // Keyed by the parameter set too: a re-uploaded file with new settings
    // never inherits the previous draft.
    var draft by remember(itemId, params) {
        mutableStateOf(effectiveValues(params, UploadedItems.userConfig(ctx, itemId).user))
    }
    var saved by remember(itemId, params) { mutableStateOf(false) }

    fun update(name: String, values: List<Float>) {
        draft = draft + (name to values)
        UploadedItems.previewParams(ctx, itemId, draft)
    }

    DisposableEffect(itemId, params) {
        onDispose { if (!saved) UploadedItems.revertPreview(ctx, itemId) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$title — Settings", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Box(
                    Modifier.fillMaxWidth().height(150.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Color(0xFF20242B)),
                    contentAlignment = Alignment.Center
                ) { preview(draft) }
                Spacer(Modifier.height(10.dp))
                if (params.isEmpty()) {
                    Text(
                        "This file declares no adjustable parameters; it runs with its own original configuration.",
                        style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary
                    )
                }
                params.forEach { p ->
                    ParamControl(p, draft[p.name] ?: p.values) { update(p.name, it) }
                    Spacer(Modifier.height(6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        draft = params.associate { it.name to it.values }
                        UploadedItems.previewParams(ctx, itemId, draft)
                    }) { Text("Reset to Original", color = CyanPrimary) }
                    val previous = UploadedItems.previousConfig(ctx, itemId)
                    if (previous != null) {
                        TextButton(onClick = {
                            draft = effectiveValues(params, previous)
                            UploadedItems.previewParams(ctx, itemId, draft)
                        }) { Text("Restore Previous", color = CyanPrimary) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                UploadedItems.saveConfig(ctx, itemId, draft)
                saved = true
                catalogToast(ctx, "Settings saved for $title")
                onDismiss()
            }) { Text("Save Changes", color = CyanPrimary) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParamControl(
    param: UploadedParam,
    values: List<Float>,
    onChange: (List<Float>) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                param.displayLabel, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f)
            )
            if (param.type == UploadedParamType.FLOAT || param.type == UploadedParamType.INT) {
                Text(
                    if (param.type == UploadedParamType.INT) "${values.firstOrNull()?.toInt() ?: 0}"
                    else String.format("%.2f", values.firstOrNull() ?: 0f),
                    style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary
                )
            }
        }
        when (param.type) {
            UploadedParamType.FLOAT, UploadedParamType.INT -> {
                val lo = param.min
                val hi = if (param.max > param.min) param.max else param.min + 1f
                Slider(
                    value = (values.firstOrNull() ?: lo).coerceIn(lo, hi),
                    onValueChange = {
                        onChange(listOf(if (param.type == UploadedParamType.INT) it.toInt().toFloat() else it))
                    },
                    valueRange = lo..hi,
                    colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
                )
            }
            UploadedParamType.BOOL -> {
                Switch(
                    checked = (values.firstOrNull() ?: 0f) > 0.5f,
                    onCheckedChange = { onChange(listOf(if (it) 1f else 0f)) }
                )
            }
            UploadedParamType.ENUM -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    param.options.forEachIndexed { i, option ->
                        FilterChip(
                            selected = (values.firstOrNull()?.toInt() ?: 0) == i,
                            onClick = { onChange(listOf(i.toFloat())) },
                            label = { Text(option) }
                        )
                    }
                }
            }
            UploadedParamType.COLOR -> {
                val rgb = listOf(
                    values.getOrElse(0) { 1f }, values.getOrElse(1) { 1f }, values.getOrElse(2) { 1f }
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(
                        androidx.compose.foundation.rememberScrollState()
                    )
                ) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape)
                            .background(Color(rgb[0], rgb[1], rgb[2]))
                            .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                    )
                    Spacer(Modifier.width(8.dp))
                    // Eyedropper, then Color Wheel, before the existing colour swatches.
                    ColorToolButtons(
                        selected = com.example.model.ColorMath.argb(
                            (rgb[0] * 255).toInt(), (rgb[1] * 255).toInt(), (rgb[2] * 255).toInt()
                        ),
                        onSelect = { picked ->
                            onChange(
                                listOf(
                                    com.example.model.ColorMath.red(picked) / 255f,
                                    com.example.model.ColorMath.green(picked) / 255f,
                                    com.example.model.ColorMath.blue(picked) / 255f
                                )
                            )
                        },
                        width = 22.dp, height = 22.dp, spacing = 5.dp, tagPrefix = "uploaded_color"
                    )
                    Spacer(Modifier.width(5.dp))
                    listOf(
                        Color(1f, 0f, 0f), Color(0f, 1f, 0f), Color(0f, 0f, 1f),
                        Color(1f, 1f, 0f), Color(0f, 1f, 1f), Color(1f, 0f, 1f),
                        Color.White, Color.Black
                    ).forEach { c ->
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).background(c)
                                .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                                .clickable { onChange(listOf(c.red, c.green, c.blue)) }
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                }
                listOf("Red", "Green", "Blue").forEachIndexed { i, label ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.labelSmall,
                            color = StudioTextSecondary, modifier = Modifier.width(44.dp))
                        Slider(
                            value = rgb[i].coerceIn(0f, 1f),
                            onValueChange = { v ->
                                onChange(rgb.mapIndexed { j, old -> if (j == i) v else old })
                            },
                            valueRange = 0f..1f, modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
                        )
                    }
                }
            }
            UploadedParamType.VEC2 -> {
                val xy = listOf(values.getOrElse(0) { 0.5f }, values.getOrElse(1) { 0.5f })
                listOf("X", "Y").forEachIndexed { i, label ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.labelSmall,
                            color = StudioTextSecondary, modifier = Modifier.width(20.dp))
                        Slider(
                            value = xy[i].coerceIn(param.min, if (param.max > param.min) param.max else 1f),
                            onValueChange = { v ->
                                onChange(xy.mapIndexed { j, old -> if (j == i) v else old })
                            },
                            valueRange = param.min..(if (param.max > param.min) param.max else 1f),
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
                        )
                    }
                }
            }
        }
    }
}
