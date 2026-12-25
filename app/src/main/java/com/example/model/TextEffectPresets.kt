package com.example.model

/**
 * Text Effect presets (the Effect option in the text toolbar, separate from
 * Animations): one tap applies a ready-made look — label, glow, shadow, border
 * and letter colour together — exactly as the gallery tile shows it. Only the
 * look changes: the words, font, size, place, animation and tracking stay.
 * Everything is built from the Style fields, so a preset can still be fine-tuned
 * afterwards in Style, and preview and export draw it the same way.
 */
class TextEffectPreset(
    val name: String,
    val apply: (TextLayer) -> TextLayer
)

/** Plain letters again: every effect part off, white text. */
private fun plain(layer: TextLayer): TextLayer = layer.copy(
    colorArgb = 0xFFFFFFFFL,
    boldEnabled = true,
    isItalic = false,
    isUnderline = false,
    shadowEnabled = false,
    bgStyle = TextBgStyle.NONE,
    bgGradientMidArgb = null,
    bgGradientEndArgb = null,
    bgOpacity = 1f,
    bgPadding = 0f,
    borderEnabled = false,
    glowEnabled = false
)

private fun label(
    layer: TextLayer,
    bg: Long,
    text: Long = 0xFFFFFFFFL,
    style: TextBgStyle = TextBgStyle.HIGHLIGHT,
    opacity: Float = 1f,
    padding: Float = 6f
): TextLayer = plain(layer).copy(
    colorArgb = text,
    bgStyle = style,
    bgColorArgb = bg,
    bgOpacity = opacity,
    bgPadding = padding,
    bgCorner = 4f
)

private fun glow(layer: TextLayer, color: Long, blur: Float = 18f, text: Long = 0xFFFFFFFFL): TextLayer =
    plain(layer).copy(
        colorArgb = text,
        glowEnabled = true,
        glowColorArgb = color,
        glowBlur = blur,
        glowOpacity = 1f
    )

private fun shadow(
    layer: TextLayer,
    color: Long = 0xFF000000L,
    blur: Float = 8f,
    offsetX: Float = 3f,
    offsetY: Float = 4f,
    text: Long = 0xFFFFFFFFL
): TextLayer = plain(layer).copy(
    colorArgb = text,
    shadowEnabled = true,
    shadowColorArgb = color,
    shadowBlur = blur,
    shadowOpacity = 0.9f,
    shadowOffsetX = offsetX,
    shadowOffsetY = offsetY
)

private fun border(layer: TextLayer, text: Long, stroke: Long, width: Float = 3f): TextLayer =
    plain(layer).copy(
        colorArgb = text,
        borderEnabled = true,
        strokeColorArgb = stroke,
        borderWidth = width,
        borderOpacity = 1f
    )

object TextEffectPresets {
    val all: List<TextEffectPreset> = listOf(
        TextEffectPreset("None") { plain(it).copy(boldEnabled = it.boldEnabled) },
        TextEffectPreset("Red Brush") { label(it, 0xFFE8112DL) },
        TextEffectPreset("Red Glow") {
            glow(it, 0xFFFF1A1AL, blur = 20f).copy(
                borderEnabled = true, strokeColorArgb = 0xFF1B1B6BL, borderWidth = 2f
            )
        },
        TextEffectPreset("Orange Brush") { label(it, 0xFFFF6A00L) },
        TextEffectPreset("Grunge") { label(it, 0xFFF2F2F2L, text = 0xFF111111L) },
        TextEffectPreset("Red Label") {
            label(it, 0xFFE8112DL, style = TextBgStyle.BOX, opacity = 0.9f, padding = 8f)
        },
        TextEffectPreset("Black Shadow") { shadow(it, blur = 6f, offsetX = 4f, offsetY = 4f) },
        TextEffectPreset("Soft Shadow") { shadow(it, blur = 22f, offsetX = 0f, offsetY = 0f) },
        TextEffectPreset("Red Torn") {
            label(it, 0xFFD90429L, style = TextBgStyle.BOX, padding = 8f).copy(
                borderEnabled = true, strokeColorArgb = 0xFF000000L, borderWidth = 2f
            )
        },
        TextEffectPreset("Cracked") {
            glow(it, 0xFF8B0000L, blur = 14f).copy(
                shadowEnabled = true, shadowColorArgb = 0xFF000000L,
                shadowBlur = 10f, shadowOpacity = 0.9f,
                shadowOffsetX = 0f, shadowOffsetY = 0f
            )
        },
        TextEffectPreset("Gold") {
            border(it, text = 0xFFFFC61AL, stroke = 0xFF6B4A00L, width = 2f).copy(
                shadowEnabled = true, shadowColorArgb = 0xFF3A2A00L,
                shadowBlur = 6f, shadowOpacity = 0.8f,
                shadowOffsetX = 2f, shadowOffsetY = 3f
            )
        },
        TextEffectPreset("Red Outline") { border(it, text = 0xFFE8112DL, stroke = 0xFF000000L) },
        TextEffectPreset("Yellow Brush") { label(it, 0xFFFFC400L, text = 0xFF111111L) },
        TextEffectPreset("Torn Paper") {
            label(it, 0xFFE3CDA3L, text = 0xFF2B2118L, style = TextBgStyle.BOX, padding = 8f)
        },
        TextEffectPreset("White Outline") { border(it, text = 0xFF222228L, stroke = 0xFFFFFFFFL) },
        TextEffectPreset("Cyan Glow") { glow(it, 0xFF00E5FFL) },
        TextEffectPreset("Purple Glow") { glow(it, 0xFFB537F2L) },
        TextEffectPreset("Green Brush") { label(it, 0xFF00A651L) },
        TextEffectPreset("Blue Label") {
            label(it, 0xFF1565D8L, style = TextBgStyle.BOX, padding = 8f)
        },
        TextEffectPreset("Pink Glow") { glow(it, 0xFFFF2E88L) },
        TextEffectPreset("Black Label") {
            label(it, 0xFF111114L, style = TextBgStyle.BOX, padding = 8f)
        },
        TextEffectPreset("Neon") {
            glow(it, 0xFF39FF14L, blur = 16f, text = 0xFFEFFFF0L).copy(
                borderEnabled = true, strokeColorArgb = 0xFF0B3D00L, borderWidth = 2f
            )
        },
        TextEffectPreset("Fire") {
            glow(it, 0xFFFF6A00L, blur = 18f, text = 0xFFFFE9A8L).copy(
                borderEnabled = true, strokeColorArgb = 0xFF7A1F00L, borderWidth = 2f
            )
        },
        TextEffectPreset("Ice") {
            glow(it, 0xFF7FD4FFL, blur = 16f, text = 0xFFFFFFFFL).copy(
                borderEnabled = true, strokeColorArgb = 0xFF1B4F72L, borderWidth = 2f
            )
        }
    )
}
