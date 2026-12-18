package com.example.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PresetCatalog
import com.example.model.TextAlignMode
import com.example.model.TextBgStyle
import com.example.model.TextLayer

/** A text layer as the preview draws it. OverlayFrameRenderer.buildTextContent mirrors this for export. */
@Composable
fun TextLayerContent(layer: TextLayer) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val bgColor = Color(layer.backgroundArgb)
    val extra = layer.bgExtra
    val shadow = if (!layer.shadowEnabled) null else with(LocalDensity.current) {
        Shadow(
            color = Color(layer.shadowArgb),
            offset = Offset(layer.shadowOffsetX.dp.toPx(), layer.shadowOffsetY.dp.toPx()),
            blurRadius = layer.shadowBlur.dp.toPx().coerceAtLeast(0.1f)
        )
    }
    Box(
        modifier = Modifier
            .drawBehind {
                val radius = CornerRadius(layer.bgCorner.dp.toPx())
                when (layer.bgStyle) {
                    TextBgStyle.NONE, TextBgStyle.HIGHLIGHT -> Unit
                    TextBgStyle.BOX -> drawRoundRect(bgColor, cornerRadius = radius)
                    TextBgStyle.SQUARE -> drawRect(bgColor)
                    TextBgStyle.PILL -> drawRoundRect(bgColor, cornerRadius = CornerRadius(size.height / 2f))
                    TextBgStyle.OUTLINE -> {
                        val stroke = 2.dp.toPx()
                        drawRoundRect(
                            bgColor,
                            topLeft = Offset(stroke / 2f, stroke / 2f),
                            size = Size(size.width - stroke, size.height - stroke),
                            cornerRadius = radius,
                            style = Stroke(stroke)
                        )
                    }
                }
            }
            .padding(horizontal = (10f + extra).dp, vertical = (4f + extra * 0.5f).dp)
    ) {
        Text(
            text = layer.text,
            modifier = Modifier.drawBehind {
                val result = layout ?: return@drawBehind
                if (layer.bgStyle != TextBgStyle.HIGHLIGHT) return@drawBehind
                val hx = (6f + extra).dp.toPx()
                val vy = (extra * 0.5f).dp.toPx()
                val radius = CornerRadius(layer.bgCorner.dp.toPx())
                // One path, so touching lines never double up a see-through colour.
                val path = Path()
                for (i in 0 until result.lineCount) {
                    val left = result.getLineLeft(i)
                    val right = result.getLineRight(i)
                    if (right <= left) continue
                    path.addRoundRect(
                        RoundRect(
                            Rect(left - hx, result.getLineTop(i) - vy, right + hx, result.getLineBottom(i) + vy),
                            radius
                        )
                    )
                }
                drawPath(path, bgColor)
            },
            onTextLayout = { layout = it },
            fontFamily = PresetCatalog.fontFamilyFor(layer.fontKey),
            fontSize = layer.fontSizeSp.sp,
            fontWeight = if (layer.boldEnabled) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (layer.isItalic) FontStyle.Italic else FontStyle.Normal,
            textDecoration = if (layer.isUnderline) TextDecoration.Underline else TextDecoration.None,
            color = Color(layer.colorArgb),
            textAlign = when (layer.textAlign) {
                TextAlignMode.LEFT -> TextAlign.Left
                TextAlignMode.CENTER -> TextAlign.Center
                TextAlignMode.RIGHT -> TextAlign.Right
                TextAlignMode.JUSTIFY -> TextAlign.Justify
            },
            // headlineSmall is SemiBold by default; the weight above overrides it.
            style = MaterialTheme.typography.headlineSmall.copy(shadow = shadow)
        )
    }
}
