package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AdjustOption
import com.example.model.AdjustParams
import com.example.ui.theme.*
import kotlin.math.abs
import kotlin.math.roundToInt

private fun AdjustOption.icon(): ImageVector = when (this) {
    AdjustOption.AUTO -> Icons.Outlined.AutoFixHigh
    AdjustOption.EXPOSURE -> Icons.Outlined.Exposure
    AdjustOption.BRILLIANCE -> Icons.Outlined.AutoAwesome
    AdjustOption.HIGHLIGHTS -> Icons.Outlined.LightMode
    AdjustOption.SHADOWS -> Icons.Outlined.Tonality
    AdjustOption.CONTRAST -> Icons.Outlined.Contrast
    AdjustOption.BRIGHTNESS -> Icons.Outlined.Brightness6
    AdjustOption.BLACK_POINT -> Icons.Outlined.Circle
    AdjustOption.SATURATION -> Icons.Outlined.Palette
    AdjustOption.VIBRANCE -> Icons.Outlined.Gradient
    AdjustOption.WARMTH -> Icons.Outlined.Thermostat
    AdjustOption.TINT -> Icons.Outlined.Colorize
    AdjustOption.SHARPNESS -> Icons.Outlined.Details
    AdjustOption.DEFINITION -> Icons.Outlined.Deblur
    AdjustOption.NOISE_REDUCTION -> Icons.Outlined.Grain
    AdjustOption.VIGNETTE -> Icons.Outlined.Vignette
}

/**
 * iPhone-Photos-style Adjust panel: one horizontal row of options (icon + name, with a ring that shows how far the
 * option is moved), a slider for the selected option (0 = neutral, live number) and Reset / Reset All.
 *
 * [onChange] is called on every slider move (live preview). [onGestureStart] / [onGestureEnd] bracket one drag so
 * the whole drag is ONE undo step.
 */
@Composable
fun AdjustPanel(
    adjust: AdjustParams,
    onChange: (AdjustParams) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    onAuto: () -> Unit,
    isAnalyzing: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onApplyAll: () -> Unit,
    onConfirm: () -> Unit
) {
    var selected by remember { mutableStateOf(AdjustOption.EXPOSURE) }
    val listState = rememberLazyListState()
    val value = adjust.valueOf(selected)

    // A tap on Reset / Reset All / Auto is ONE undo step (a slider drag brackets itself the same way).
    fun commit(next: AdjustParams) { onGestureStart(); onChange(next); onGestureEnd() }

    // Capped height + internal scrolling: this panel never covers the canvas preview.
    ToolPanelScaffold(
        title = "Adjust",
        showApplyAll = true,
        onApplyAll = { onApplyAll(); onConfirm() },
        onConfirm = onConfirm,
        scrollable = true
    ) {
        // Selected option: name + live value.
        Row(
            Modifier.fillMaxWidth().height(32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                selected.label,
                color = StudioTextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (isAnalyzing) {
                Spacer(Modifier.width(10.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp).testTag("adjust_busy"),
                    strokeWidth = 2.dp, color = CyanPrimary
                )
                Spacer(Modifier.width(6.dp))
                Text("Analyzing…", color = StudioTextSecondary, fontSize = 11.sp)
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = value.roundToInt().toString(),
                color = if (adjust.isChanged(selected)) CyanPrimary else StudioTextSecondary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
                modifier = Modifier.width(48.dp).testTag("adjust_value")
            )
        }

        AdjustSlider(
            value = value,
            range = selected.min..selected.max,
            onValueChange = { v -> onChange(adjust.with(selected, v)) },
            onDragStart = onGestureStart,
            onDragEnd = onGestureEnd,
            modifier = Modifier.fillMaxWidth().testTag("adjust_slider")
        )

        Spacer(Modifier.height(6.dp))

        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(AdjustOption.entries.toList(), key = { it.name }) { opt ->
                AdjustOptionTile(
                    option = opt,
                    value = adjust.valueOf(opt),
                    changed = adjust.isChanged(opt),
                    isSelected = opt == selected,
                    onClick = {
                        selected = opt
                        // First tap on Auto looks at the picture and switches Auto on; the slider is then its strength.
                        if (opt == AdjustOption.AUTO && !adjust.hasAutoValues && !isAnalyzing) onAuto()
                    }
                )
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(36.dp).testTag("adjust_undo")) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, "Undo", tint = if (canUndo) StudioTextPrimary else StudioTextMuted)
                }
                IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(36.dp).testTag("adjust_redo")) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, "Redo", tint = if (canRedo) StudioTextPrimary else StudioTextMuted)
                }
            }
            if (selected == AdjustOption.AUTO) {
                TextButton(enabled = !isAnalyzing, onClick = onAuto, modifier = Modifier.testTag("adjust_reanalyze")) {
                    Text("Analyze again", color = if (isAnalyzing) StudioTextMuted else CyanPrimary, fontSize = 12.sp)
                }
            }
            TextButton(
                enabled = adjust.isChanged(selected),
                onClick = { commit(adjust.reset(selected)) },
                modifier = Modifier.testTag("adjust_reset")
            ) {
                Text(
                    "Reset",
                    color = if (adjust.isChanged(selected)) CyanPrimary else StudioTextMuted,
                    fontSize = 12.sp
                )
            }
            TextButton(
                enabled = !adjust.isDefault,
                onClick = { commit(AdjustParams()) },
                modifier = Modifier.testTag("adjust_reset_all")
            ) {
                Text(
                    "Reset All",
                    color = if (!adjust.isDefault) CoralDanger else StudioTextMuted,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun AdjustOptionTile(
    option: AdjustOption,
    value: Float,
    changed: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val span = maxOf(abs(option.min), abs(option.max)).coerceAtLeast(1f)
    val fraction = (abs(value) / span).coerceIn(0f, 1f)
    val tint = when {
        isSelected -> CyanPrimary
        changed -> StudioTextPrimary
        else -> StudioTextSecondary
    }
    Column(
        modifier = Modifier
            .width(66.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag("adjust_option_${option.name}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(46.dp)
                .background(if (isSelected) CyanContainer else StudioPanelElevated, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            // Ring = how far the option is moved. Full ring = at the end of the slider.
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 2.5.dp.toPx()
                val inset = stroke / 2f
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawCircle(
                    color = Color.White.copy(alpha = 0.10f),
                    style = Stroke(width = stroke)
                )
                if (fraction > 0.004f) {
                    drawArc(
                        color = CyanPrimary,
                        startAngle = -90f,
                        sweepAngle = 360f * fraction,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
            }
            Icon(option.icon(), contentDescription = option.label, tint = tint, modifier = Modifier.size(22.dp))
            if (changed) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(7.dp)
                        .background(CyanPrimary, CircleShape)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            option.label,
            color = if (isSelected) CyanPrimary else StudioTextSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Slider whose fill starts at the NEUTRAL point (0) for two-way options, like the iPhone slider: moving left
 * fills towards the left, moving right fills towards the right. One-way options (min = 0) fill from the left.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdjustSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    var dragging by remember { mutableStateOf(false) }
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    val neutralFraction = ((0f - range.start) / span).coerceIn(0f, 1f)

    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = { v ->
            if (!dragging) { dragging = true; onDragStart() }
            // Snap to whole numbers (the value is shown as an integer) and give 0 a little magnet.
            val r = v.roundToInt().toFloat()
            onValueChange(if (abs(r) <= 1f && range.start < 0f) 0f else r)
        },
        onValueChangeFinished = { if (dragging) { dragging = false; onDragEnd() } },
        valueRange = range,
        modifier = modifier.height(30.dp),
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = CyanPrimary),
        thumb = {
            Box(
                Modifier
                    .size(16.dp)
                    .shadow(2.dp, CircleShape)
                    .background(Color.White, CircleShape)
            )
        },
        track = { state ->
            val f = ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f)
            val from = minOf(f, neutralFraction)
            val to = maxOf(f, neutralFraction)
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val h = size.height
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.18f),
                    size = size,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f)
                )
                drawRoundRect(
                    color = CyanPrimary,
                    topLeft = Offset(size.width * from, 0f),
                    size = Size(size.width * (to - from), h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f)
                )
                if (neutralFraction in 0.01f..0.99f) {
                    // Small tick at the neutral (0) position.
                    drawRect(
                        color = Color.White.copy(alpha = 0.7f),
                        topLeft = Offset(size.width * neutralFraction - 1.dp.toPx(), -3.dp.toPx()),
                        size = Size(2.dp.toPx(), h + 6.dp.toPx())
                    )
                }
            }
        }
    )
}
