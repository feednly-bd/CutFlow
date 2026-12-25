package com.example.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PresetCatalog
import com.example.model.CinematicBarReveal
import com.example.model.TextAlignMode
import com.example.model.TextBgStyle
import com.example.model.TextLayer

/**
 * A text layer as the preview draws it. OverlayFrameRenderer.buildTextContent mirrors this for export.
 *
 * [barRevealProgress] is the BAR_REVEAL entrance progress (see
 * com.example.model.barRevealProgress): null for every other animation, 0..1
 * while the cinematic bar stages play, 1 for the finished, held look. The
 * background (solid or gradient) is drawn here for every bg style, exactly
 * like the exporter — before this, only HIGHLIGHT was drawn in the preview,
 * so BOX / SQUARE / PILL / OUTLINE backgrounds looked different on screen
 * from the exported video.
 */
@Composable
fun TextLayerContent(
    layer: TextLayer,
    barRevealProgress: Float? = null,
    /** TYPEWRITER visible-letter fraction (see typewriterProgress); null otherwise. */
    typewriterProgress: Float? = null
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val bgColor = Color(layer.backgroundArgb)
    // Gradient stops if the layer has them; a BAR_REVEAL layer with no
    // background colour set falls back to the reference gradient so picking
    // "Bar Reveal" in Animations shows the cinematic bar straight away.
    val gradientStops: IntArray? = layer.backgroundGradientArgb
        ?: if (barRevealProgress != null && (layer.bgColorArgb ushr 24) == 0L) {
            intArrayOf(
                CinematicBarReveal.withOpacity(CinematicBarReveal.BAR_GRADIENT_START_ARGB, layer.bgOpacity),
                CinematicBarReveal.withOpacity(CinematicBarReveal.BAR_GRADIENT_MID_ARGB, layer.bgOpacity),
                CinematicBarReveal.withOpacity(CinematicBarReveal.BAR_GRADIENT_END_ARGB, layer.bgOpacity)
            )
        } else null
    // BAR_REVEAL always has a bar, even if the background style is None.
    val bgStyle = if (barRevealProgress != null && layer.bgStyle == TextBgStyle.NONE) {
        TextBgStyle.SQUARE
    } else layer.bgStyle
    // Staged state while the entrance is still playing; null = finished look.
    val barState = barRevealProgress
        ?.let { CinematicBarReveal.stateAtProgress(it) }
        ?.takeIf { it.clipTextToBar }
    val extra = layer.bgExtra
    val shadow = if (!layer.shadowEnabled) null else with(LocalDensity.current) {
        Shadow(
            color = Color(layer.shadowArgb),
            offset = Offset(layer.shadowOffsetX.dp.toPx(), layer.shadowOffsetY.dp.toPx()),
            blurRadius = layer.shadowBlur.dp.toPx().coerceAtLeast(0.1f)
        )
    }
    // Glow: a soft halo all around the letters (no offset), drawn under everything.
    val glow = if (!layer.glowEnabled) null else with(LocalDensity.current) {
        Shadow(
            color = Color(layer.glowArgb),
            offset = Offset.Zero,
            blurRadius = layer.glowBlur.dp.toPx().coerceAtLeast(0.1f)
        )
    }
    // The box can never be wider than the text on one line, and the text is laid out at
    // exactly the box's inner width: whatever width was stored (it can be dragged
    // past one line), the words wrap INSIDE the box and never spill outside it. The old
    // requiredWidth + fillMaxWidth let the text lay out wider than the measured box, so
    // it hung out of both sides of the selection frame.
    val density = LocalDensity.current
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val headline = MaterialTheme.typography.headlineSmall
    val padHDp = 10f + extra
    val measureStyle = headline.copy(
        fontFamily = PresetCatalog.fontFamilyFor(layer.fontKey),
        fontSize = layer.fontSizeSp.sp,
        fontWeight = if (layer.boldEnabled) FontWeight.Bold else FontWeight.Normal,
        fontStyle = if (layer.isItalic) FontStyle.Italic else FontStyle.Normal,
        letterSpacing = layer.letterSpacingSp.sp,
        lineHeight = if (layer.lineHeightSp > 0f) layer.lineHeightSp.sp else headline.lineHeight
    )
    val singleLineDp = remember(
        layer.text, layer.fontKey, layer.fontSizeSp, layer.boldEnabled,
        layer.isItalic, layer.letterSpacingSp, density
    ) {
        val longestPx = layer.text.split("\n").maxOfOrNull { line ->
            measurer.measure(
                text = line.ifEmpty { " " }, style = measureStyle, softWrap = false, density = density
            ).size.width
        } ?: 0
        longestPx / density.density + 2f * padHDp + 2f
    }
    val boxWidthDp = if (layer.boxWidthDp > 0f) {
        minOf(layer.boxWidthDp, singleLineDp)
    } else {
        singleLineDp
    }
    val textWidthDp = (boxWidthDp - 2f * padHDp).coerceAtLeast(8f)

    // BAR_REVEAL geometry, in px from the text's own left edge. The separator
    // stays at its final place; the rest slides in clipped by the outer Box
    // (whose bounds are the full final bar, padding included).
    val (separatorPrefix, slidingText) = remember(layer.text) {
        CinematicBarReveal.splitSeparator(layer.text)
    }
    fun measurePx(text: String): Float = if (text.isEmpty()) 0f else measurer.measure(
        text = text, style = measureStyle, softWrap = false, density = density
    ).size.width.toFloat()
    val textWidthPx = with(density) { textWidthDp.dp.toPx() }
    val padHPx = with(density) { padHDp.dp.toPx() }
    val fullWidthPx = measurePx(layer.text.split("\n").maxByOrNull { it.length } ?: layer.text)
    val alignOffsetPx = when (layer.textAlign) {
        TextAlignMode.CENTER -> ((textWidthPx - fullWidthPx) / 2f).coerceAtLeast(0f)
        TextAlignMode.RIGHT -> (textWidthPx - fullWidthPx).coerceAtLeast(0f)
        else -> 0f
    }
    val separatorXPx = alignOffsetPx + measurePx(separatorPrefix?.takeWhile { it == ' ' } ?: "")
    val slidingFinalLeftPx = alignOffsetPx + measurePx(separatorPrefix ?: "")
    val slidingOffsetPx = if (barState == null) 0f else barState.textOffsetPx(
        barLeftPx = -padHPx,
        finalTextLeftPx = slidingFinalLeftPx,
        textWidthPx = measurePx(slidingText)
    )

    // Typewriter: hidden letters stay in the layout (transparent), so the
    // background box keeps its final size while letters appear one by one.
    fun displayText(text: String): AnnotatedString {
        val progress = typewriterProgress ?: return AnnotatedString(text)
        if (progress >= 1f) return AnnotatedString(text)
        val visible = com.example.model.typewriterVisibleChars(progress, text.length)
        return buildAnnotatedString {
            append(text.substring(0, visible))
            if (visible < text.length) {
                withStyle(
                    SpanStyle(
                        color = Color.Transparent,
                        shadow = Shadow(color = Color.Transparent),
                        textDecoration = TextDecoration.None
                    )
                ) {
                    append(text.substring(visible))
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .requiredWidth(boxWidthDp.dp)
            .clipToBounds()
            .drawBehind {
                // The background bar / box, mirroring OverlayFrameRenderer:
                // full final size, except while BAR_REVEAL expands it from
                // the left edge (the gradient stretches with the bar).
                if (bgStyle == TextBgStyle.NONE) return@drawBehind
                if (bgStyle == TextBgStyle.HIGHLIGHT && barState == null) return@drawBehind
                val barW = size.width * (barState?.barWidthFraction ?: 1f)
                if (barW <= 0f) return@drawBehind
                val brush = gradientStops?.let { stops ->
                    Brush.horizontalGradient(
                        colors = stops.map { Color(it) },
                        startX = 0f,
                        endX = barW.coerceAtLeast(1f)
                    )
                }
                val corner = when (bgStyle) {
                    TextBgStyle.SQUARE -> CornerRadius.Zero
                    TextBgStyle.PILL -> CornerRadius(size.height / 2f)
                    else -> CornerRadius(layer.bgCorner.dp.toPx())
                }
                if (bgStyle == TextBgStyle.OUTLINE) {
                    val stroke = 2f.dp.toPx()
                    val topLeft = Offset(stroke / 2f, stroke / 2f)
                    val rectSize = Size(
                        (barW - stroke).coerceAtLeast(0f),
                        (size.height - stroke).coerceAtLeast(0f)
                    )
                    if (brush != null) {
                        drawRoundRect(brush, topLeft, rectSize, corner, style = Stroke(stroke))
                    } else {
                        drawRoundRect(bgColor, topLeft, rectSize, corner, style = Stroke(stroke))
                    }
                } else if (brush != null) {
                    drawRoundRect(brush, Offset.Zero, Size(barW, size.height), corner)
                } else {
                    drawRoundRect(bgColor, Offset.Zero, Size(barW, size.height), corner)
                }
            }
            .padding(horizontal = padHDp.dp, vertical = (4f + extra * 0.5f).dp)
    ) {
        // One text layout, drawn in layers: glow halo first, then the border outline
        // around the letters, then the letters themselves (with their shadow). The
        // exporter draws the same three passes in the same order.
        val align = when (layer.textAlign) {
            TextAlignMode.LEFT -> TextAlign.Left
            TextAlignMode.CENTER -> TextAlign.Center
            TextAlignMode.RIGHT -> TextAlign.Right
            TextAlignMode.JUSTIFY -> TextAlign.Justify
        }
        // (colour, shadow, border stroke width in dp or null, is the main pass)
        val passes = buildList {
            if (glow != null) add(PassSpec(Color(layer.colorArgb), glow, null, false))
            if (layer.borderEnabled && layer.borderWidth > 0f) {
                add(PassSpec(Color(layer.borderArgb), null, layer.borderWidth, false))
            }
            add(PassSpec(Color(layer.colorArgb), shadow, null, true))
        }
        passes.forEach { pass ->
            if (barState != null && separatorPrefix != null) {
                // "|" appears when the bar finishes and never moves.
                TextPass(
                    layer = layer,
                    text = AnnotatedString("|"),
                    modifier = Modifier.requiredWidth(textWidthDp.dp).graphicsLayer {
                        translationX = separatorXPx
                        alpha = barState.separatorAlpha
                    },
                    color = pass.color,
                    shadow = pass.shadow,
                    borderWidthDp = pass.borderWidthDp,
                    underline = pass.main && layer.isUnderline,
                    align = TextAlign.Left,
                    onTextLayout = null
                )
                // The rest slides in from behind the bar's left edge.
                TextPass(
                    layer = layer,
                    text = AnnotatedString(slidingText),
                    modifier = Modifier.requiredWidth(textWidthDp.dp).graphicsLayer {
                        translationX = slidingFinalLeftPx + slidingOffsetPx
                    },
                    color = pass.color,
                    shadow = pass.shadow,
                    borderWidthDp = pass.borderWidthDp,
                    underline = pass.main && layer.isUnderline,
                    align = TextAlign.Left,
                    onTextLayout = null
                )
            } else {
                val base = Modifier.requiredWidth(textWidthDp.dp)
                val modifier = if (barState != null) {
                    // No separator: the whole text slides, clipped to the bar
                    // by the outer Box (no inner clip, or it would clip at
                    // the text edge instead of the bar edge).
                    base.graphicsLayer { translationX = slidingOffsetPx }
                } else {
                    base.clipToBounds()
                }
                TextPass(
                    layer = layer,
                    text = displayText(layer.text),
                    modifier = if (pass.main) {
                        modifier.drawBehind {
                            val result = layout ?: return@drawBehind
                            if (layer.bgStyle != TextBgStyle.HIGHLIGHT || barState != null) {
                                return@drawBehind
                            }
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
                            val brush = gradientStops?.let { stops ->
                                Brush.horizontalGradient(
                                    colors = stops.map { Color(it) },
                                    startX = -padHPx,
                                    endX = size.width + padHPx
                                )
                            }
                            if (brush != null) drawPath(path, brush) else drawPath(path, bgColor)
                        }
                    } else modifier,
                    color = pass.color,
                    shadow = pass.shadow,
                    borderWidthDp = pass.borderWidthDp,
                    underline = pass.main && layer.isUnderline,
                    align = align,
                    onTextLayout = if (pass.main) ({ layout = it }) else null
                )
            }
        }
    }
}

private data class PassSpec(
    val color: Color,
    val shadow: Shadow?,
    val borderWidthDp: Float?,
    val main: Boolean
)

@Composable
private fun TextPass(
    layer: TextLayer,
    text: AnnotatedString,
    modifier: Modifier,
    color: Color,
    shadow: Shadow?,
    borderWidthDp: Float?,
    underline: Boolean,
    align: TextAlign,
    onTextLayout: ((TextLayoutResult) -> Unit)?
) {
    val density = LocalDensity.current
    Text(
        text = text,
        softWrap = true,
        overflow = TextOverflow.Clip,
        modifier = modifier,
        onTextLayout = onTextLayout ?: {},
        fontFamily = PresetCatalog.fontFamilyFor(layer.fontKey),
        fontSize = layer.fontSizeSp.sp,
        fontWeight = if (layer.boldEnabled) FontWeight.Bold else FontWeight.Normal,
        fontStyle = if (layer.isItalic) FontStyle.Italic else FontStyle.Normal,
        textDecoration = if (underline) TextDecoration.Underline else TextDecoration.None,
        color = color,
        textAlign = align,
        // headlineSmall is SemiBold by default; the weight above overrides it.
        style = MaterialTheme.typography.headlineSmall.copy(
            letterSpacing = layer.letterSpacingSp.sp,
            lineHeight = if (layer.lineHeightSp > 0f) layer.lineHeightSp.sp
                else MaterialTheme.typography.headlineSmall.lineHeight,
            shadow = shadow,
            drawStyle = borderWidthDp?.let {
                Stroke(width = with(density) { it.dp.toPx() })
            }
        )
    )
}
