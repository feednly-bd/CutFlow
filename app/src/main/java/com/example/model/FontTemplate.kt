package com.example.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A font template: an animated text design (news title, lower third, headline ...) as pure data. Applying it only sets
 * options a text layer already has (font, colours, background, shadow, entrance / exit animation), so the live preview
 * and the exported video use the very same drawing code and always match. Templates come with the app
 * ([FontTemplates.builtIn]) and from the database (catalog kind "fonttemplate", see cloudflare-worker/src/fonttemplate.js).
 */
@Serializable
data class FontTemplateBg(
    val style: String = "NONE",
    val color: String = "#000000",
    val opacity: Float = 1f,
    val padding: Float = 0f,
    val corner: Float = 8f
)

@Serializable
data class FontTemplateShadow(
    val color: String = "#000000",
    val blur: Float = 6f,
    val opacity: Float = 0.7f,
    val dx: Float = 2f,
    val dy: Float = 3f
)

@Serializable
data class FontTemplateAnim(
    @SerialName("in") val inType: String = "NONE",
    @SerialName("out") val outType: String = "NONE",
    val durationMs: Long = 500L
)

@Serializable
data class FontTemplateStyle(
    val font: String = "jakarta",
    val color: String = "#FFFFFF",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val size: Float = 26f,
    val align: String = "left",
    val bg: FontTemplateBg = FontTemplateBg(),
    val shadow: FontTemplateShadow? = null,
    val anim: FontTemplateAnim = FontTemplateAnim(),
    /** The words shown on the template's tile. */
    val sample: String = ""
) {
    /**
     * [layer] with this design applied. The words, the place on the screen, the timing and the size/rotation the user
     * set stay as they are; everything about how the text LOOKS and how it moves in and out is replaced.
     */
    fun applyTo(layer: TextLayer): TextLayer {
        val bgStyle = TextBgStyle.entries.firstOrNull { it.name == bg.style } ?: TextBgStyle.NONE
        val sh = shadow
        return layer.copy(
            fontKey = if (font in FontTemplates.FONT_KEYS) font else layer.fontKey,
            fontSizeSp = size.coerceIn(14f, 60f),
            colorArgb = FontTemplates.argb(color, 0xFFFFFFFFL),
            boldEnabled = bold,
            isItalic = italic,
            isUnderline = underline,
            textAlign = TextAlignMode.entries.firstOrNull { it.name.equals(align, ignoreCase = true) } ?: TextAlignMode.LEFT,
            bgStyle = bgStyle,
            bgColorArgb = FontTemplates.argb(bg.color, 0xFF000000L),
            bgOpacity = bg.opacity.coerceIn(0f, 1f),
            bgPadding = bg.padding.coerceIn(0f, 30f),
            bgCorner = bg.corner.coerceIn(0f, 40f),
            shadowEnabled = sh != null,
            shadowColorArgb = FontTemplates.argb(sh?.color ?: "#000000", 0xFF000000L),
            shadowBlur = (sh?.blur ?: layer.shadowBlur).coerceIn(0f, 20f),
            shadowOpacity = (sh?.opacity ?: layer.shadowOpacity).coerceIn(0f, 1f),
            shadowOffsetX = (sh?.dx ?: layer.shadowOffsetX).coerceIn(-20f, 20f),
            shadowOffsetY = (sh?.dy ?: layer.shadowOffsetY).coerceIn(-20f, 20f),
            animation = AnimationParams(
                inType = animationOf(anim.inType),
                outType = animationOf(anim.outType),
                durationMs = anim.durationMs.coerceIn(100L, 2000L)
            )
        )
    }

    private fun animationOf(name: String): AnimationType =
        AnimationType.entries.firstOrNull { it.name == name } ?: AnimationType.NONE
}

/** One template as the picker lists it. */
data class FontTemplate(
    val id: String,
    val title: String,
    val category: String,
    val style: FontTemplateStyle,
    /** true = loaded from the database, false = comes with the app. */
    val remote: Boolean = false
) {
    /** The words on the tile (the template's own sample, else its name). */
    val sampleText: String get() = style.sample.ifBlank { title }
}

object FontTemplates {
    /** Fonts the app has built in; a template naming any other font keeps the layer's current one. */
    val FONT_KEYS = setOf("jakarta", "space", "bebas", "playfair", "pacifico", "mono")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /** The design in [text] (JSON), or null when it is not a usable template. */
    fun parse(text: String): FontTemplateStyle? =
        if (text.isBlank() || text.length > 4000) null
        else runCatching { json.decodeFromString(FontTemplateStyle.serializer(), text) }.getOrNull()

    fun encode(style: FontTemplateStyle): String = json.encodeToString(FontTemplateStyle.serializer(), style)

    /** "#RRGGBB" -> opaque ARGB; anything else -> [fallback]. */
    fun argb(hex: String, fallback: Long): Long {
        val h = hex.trim().removePrefix("#")
        if (h.length != 6) return fallback
        return h.toLongOrNull(16)?.let { 0xFF000000L or it } ?: fallback
    }

    private fun t(
        id: String, title: String, category: String, sample: String,
        font: String, color: String, size: Float = 28f, bold: Boolean = false, italic: Boolean = false,
        align: String = "center",
        bg: FontTemplateBg = FontTemplateBg(),
        shadow: FontTemplateShadow? = null,
        inType: String, outType: String, durationMs: Long = 600L
    ) = FontTemplate(
        id, title, category,
        FontTemplateStyle(
            font = font, color = color, bold = bold, italic = italic, size = size, align = align, bg = bg,
            shadow = shadow, anim = FontTemplateAnim(inType, outType, durationMs), sample = sample
        )
    )

    private val softShadow = FontTemplateShadow("#000000", 6f, 0.7f, 2f, 3f)

    /** Templates that ship with the app. Database templates are listed after these. */
    val builtIn: List<FontTemplate> = listOf(
        t("breaking", "Breaking News", "News", "BREAKING NEWS", "bebas", "#FFFFFF", 32f, bold = true,
            bg = FontTemplateBg("BOX", "#D50000", 1f, 10f, 4f), shadow = softShadow, inType = "SLIDE_LEFT", outType = "FADE"),
        t("headline", "Headline", "News", "Top Story Today", "bebas", "#FFFFFF", 34f,
            bg = FontTemplateBg("SQUARE", "#0D1B2A", 0.92f, 12f, 0f), inType = "SLIDE_UP", outType = "SLIDE_DOWN"),
        t("lower_third", "Lower Third", "News", "Reporter Name", "jakarta", "#FFFFFF", 22f, bold = true, align = "left",
            bg = FontTemplateBg("PILL", "#1565C0", 1f, 8f, 20f), inType = "SLIDE_RIGHT", outType = "SLIDE_RIGHT"),
        t("live_now", "Live Now", "News", "● LIVE", "space", "#FFFFFF", 24f, bold = true,
            bg = FontTemplateBg("PILL", "#E53935", 1f, 6f, 20f), inType = "ZOOM_IN", outType = "FADE", durationMs = 450L),
        t("highlight", "Highlight", "News", "Key Point", "jakarta", "#111111", 26f, bold = true,
            bg = FontTemplateBg("HIGHLIGHT", "#FFD600", 1f, 6f, 4f), inType = "BOUNCE", outType = "FADE"),
        t("editorial", "Editorial", "Story", "The Full Story", "playfair", "#FFFFFF", 30f, italic = true,
            shadow = FontTemplateShadow("#000000", 10f, 0.8f, 0f, 3f), inType = "FADE", outType = "FADE", durationMs = 900L),
        t("sports", "Sports Flash", "Sports", "FINAL SCORE", "bebas", "#FFD600", 34f, bold = true,
            bg = FontTemplateBg("SQUARE", "#000000", 0.85f, 10f, 0f), inType = "SLIDE_LEFT", outType = "SLIDE_LEFT", durationMs = 500L),
        t("neon", "Neon Title", "Style", "NEON NIGHTS", "space", "#1BE3DA", 30f, bold = true,
            shadow = FontTemplateShadow("#1BE3DA", 14f, 0.95f, 0f, 0f), inType = "ZOOM_IN", outType = "FADE"),
        t("timecode", "Update Ticker", "News", "UPDATE 10:45", "mono", "#00E676", 22f, bold = true,
            bg = FontTemplateBg("BOX", "#000000", 0.7f, 8f, 6f), inType = "SLIDE_DOWN", outType = "FADE"),
        t("quote", "Story Quote", "Story", "Words that matter", "pacifico", "#FFFFFF", 30f,
            shadow = softShadow, inType = "SLIDE_UP", outType = "FADE", durationMs = 700L),
        t("alert", "Alert Outline", "News", "ALERT", "bebas", "#FFFFFF", 34f, bold = true,
            bg = FontTemplateBg("OUTLINE", "#FF1744", 1f, 10f, 6f), inType = "BOUNCE", outType = "ZOOM_OUT"),
        t("info", "Info Pill", "News", "Weather Update", "jakarta", "#FFFFFF", 22f, bold = true,
            bg = FontTemplateBg("PILL", "#00897B", 1f, 8f, 20f), inType = "SLIDE_UP", outType = "SLIDE_DOWN"),
        t("ticker", "Ticker Bar", "News", "MARKETS RISE", "mono", "#FFFFFF", 22f, bold = true, align = "left",
            bg = FontTemplateBg("SQUARE", "#B71C1C", 1f, 8f, 0f), inType = "SLIDE_RIGHT", outType = "FADE", durationMs = 700L),
        t("spin_pop", "Spin Pop", "Style", "NEW!", "bebas", "#FFFFFF", 36f, bold = true,
            bg = FontTemplateBg("BOX", "#6A1B9A", 1f, 10f, 10f), shadow = softShadow, inType = "SPIN", outType = "ZOOM_OUT", durationMs = 700L)
    )

    /** A database item as a picker entry, or null when it carries no usable design. */
    fun fromCatalog(item: com.example.catalog.CatalogItem): FontTemplate? {
        val style = parse(item.style) ?: return null
        return FontTemplate(item.id, item.title, item.category, style, remote = true)
    }
}
