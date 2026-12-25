package com.example.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/**
 * A font template: an animated text design (news title, lower third, headline ...) as pure data. Applying it only sets
 * options a text layer already has (font, colours, background, shadow, border, glow, entrance / exit animation), so
 * the live preview and the exported video use the very same drawing code and always match. Templates come with the app
 * ([FontTemplates.builtIn]), from the database (catalog kind "fonttemplate", see cloudflare-worker/src/fonttemplate.js)
 * and from files the user uploads.
 *
 * Uploaded files are NORMALISED on the way in ([FontTemplates.parse]): alias keys
 * (textColor / fontFamily / background / animation ...), any letter case, colour
 * formats (#RGB, #AARRGGBB, rgb(), rgba(), named colours, [r,g,b] arrays),
 * percent opacities and second-based durations all become the canonical design
 * below, so no element of the file is silently dropped or degraded. Every
 * visual element a text layer has is representable here; [FontTemplateStyle.applyTo]
 * resets every style-owned field the template does not set, so nothing leaks
 * from the previously applied template into the next one.
 */
@Serializable
data class FontTemplateBg(
    val style: String = "NONE",
    val color: String = "#000000",
    val opacity: Float = 1f,
    val padding: Float = 0f,
    val corner: Float = 8f,
    /** Optional gradient middle / right stops; [color] is the left stop. One stop alone is completed from [color]. */
    val gradientMid: String? = null,
    val gradientEnd: String? = null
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
data class FontTemplateBorder(
    val color: String = "#000000",
    val width: Float = 2f,
    val opacity: Float = 1f
)

@Serializable
data class FontTemplateGlow(
    val color: String = "#1BE3DA",
    val blur: Float = 12f,
    val opacity: Float = 0.9f
)

@Serializable
data class FontTemplateAnim(
    @SerialName("in") val inType: String = "NONE",
    @SerialName("out") val outType: String = "NONE",
    val durationMs: Long = 500L,
    val delayMs: Long = 0L,
    val intensity: Float = 1f,
    val easing: String = "LINEAR",
    /** Exit timing; null = the exit uses the entrance values. */
    val outDurationMs: Long? = null,
    val outDelayMs: Long? = null,
    val outIntensity: Float? = null,
    val outEasing: String? = null
) {
    val inSetting: AnimationSetting
        get() = AnimationSetting(durationMs, delayMs, intensity, easing).clamped()
    val outSetting: AnimationSetting
        get() = AnimationSetting(
            outDurationMs ?: durationMs, outDelayMs ?: delayMs,
            outIntensity ?: intensity, outEasing ?: easing
        ).clamped()
}

/** Optional placement the file itself declares; absent fields keep the layer's own place. */
@Serializable
data class FontTemplateLayout(
    val offsetX: Float? = null,
    val offsetY: Float? = null,
    val scale: Float? = null,
    val rotation: Float? = null,
    val boxWidth: Float? = null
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
    val opacity: Float = 1f,
    val letterSpacing: Float = 0f,
    val lineHeight: Float = 0f,
    val bg: FontTemplateBg = FontTemplateBg(),
    val shadow: FontTemplateShadow? = null,
    val border: FontTemplateBorder? = null,
    val glow: FontTemplateGlow? = null,
    val anim: FontTemplateAnim = FontTemplateAnim(),
    /** The words shown on the template's tile. */
    val sample: String = "",
    val layout: FontTemplateLayout? = null,
    /** True only for a plain uploaded font FILE (a font, not a design). Designs, animated or static, are false. */
    val fontFile: Boolean = false
) {
    /**
     * [layer] with this design applied. The words, the timing on the timeline and
     * (unless the file declares a [layout]) the place / scale / rotation the user
     * set stay as they are; EVERYTHING about how the text looks and moves is
     * replaced by this template's own values, including switching off a border,
     * glow or shadow the previous template had and this one does not.
     * [keepLayout] is for live Adjust-panel edits of an already-applied template.
     */
    fun applyTo(layer: TextLayer, keepLayout: Boolean = false): TextLayer {
        val sh = shadow
        val bo = border
        val gl = glow
        val hasGradient = bg.gradientMid != null || bg.gradientEnd != null
        var bgStyle = FontTemplates.bgStyleOf(bg.style)
        if (bgStyle == TextBgStyle.NONE && hasGradient) bgStyle = TextBgStyle.BOX
        // A single gradient stop is completed from the background colour, so the
        // gradient always renders (the layer needs both stops).
        val gradientMid = if (!hasGradient) null
            else FontTemplates.argb(bg.gradientMid ?: bg.color, 0xFF000000L)
        val gradientEnd = if (!hasGradient) null
            else FontTemplates.argb(bg.gradientEnd ?: bg.color, 0xFF000000L)
        val textArgb = FontTemplates.argb(color, 0xFFFFFFFFL)
        val bgArgb = FontTemplates.argb(bg.color, 0xFF000000L)
        val shadowArgb = FontTemplates.argb(sh?.color ?: "#000000", 0xFF000000L)
        val borderArgb = FontTemplates.argb(bo?.color ?: "#000000", 0xFF000000L)
        val glowArgb = FontTemplates.argb(gl?.color ?: "#1BE3DA", 0xFF1BE3DAL)
        val inType = FontTemplates.animationOf(anim.inType)
        val outType = FontTemplates.animationOf(anim.outType)
        val inS = anim.inSetting
        val outS = anim.outSetting
        val remembered = buildMap {
            if (inType != AnimationType.NONE) put("IN:" + inType.name, inS)
            if (outType != AnimationType.NONE) put("OUT:" + outType.name, outS)
        }
        val lay = if (keepLayout) null else layout
        return layer.copy(
            offsetX = lay?.offsetX?.coerceIn(-1f, 1f) ?: layer.offsetX,
            offsetY = lay?.offsetY?.coerceIn(-1f, 1f) ?: layer.offsetY,
            scale = lay?.scale?.coerceIn(0.1f, 10f) ?: layer.scale,
            rotationDegrees = lay?.rotation?.let {
                ((it + 180f) % 360f + 360f) % 360f - 180f
            } ?: layer.rotationDegrees,
            opacity = (opacity.coerceIn(0f, 1f) * alphaOf(textArgb)).coerceIn(0f, 1f),
            fontKey = FontTemplates.fontKeyOf(font) ?: layer.fontKey,
            fontSizeSp = size.coerceIn(8f, 96f),
            colorArgb = opaque(textArgb),
            boldEnabled = bold,
            isItalic = italic,
            isUnderline = underline,
            textAlign = TextAlignMode.entries.firstOrNull {
                it.name.equals(align, ignoreCase = true)
            } ?: TextAlignMode.LEFT,
            letterSpacingSp = letterSpacing.coerceIn(-10f, 40f),
            lineHeightSp = if (lineHeight > 0f) lineHeight.coerceIn(10f, 140f) else 0f,
            boxWidthDp = if (keepLayout) layer.boxWidthDp
                else (lay?.boxWidth?.coerceIn(0f, 2000f) ?: 0f),
            bgStyle = bgStyle,
            bgColorArgb = if (hasGradient) bgArgb else opaque(bgArgb),
            bgGradientMidArgb = gradientMid,
            bgGradientEndArgb = gradientEnd,
            bgOpacity = (bg.opacity.coerceIn(0f, 1f) *
                if (hasGradient) 1f else alphaOf(bgArgb)).coerceIn(0f, 1f),
            bgPadding = bg.padding.coerceIn(0f, 60f),
            bgCorner = bg.corner.coerceIn(0f, 80f),
            shadowEnabled = sh != null,
            shadowColorArgb = opaque(shadowArgb),
            shadowBlur = (sh?.blur ?: 6f).coerceIn(0f, 60f),
            shadowOpacity = ((sh?.opacity ?: 0.7f).coerceIn(0f, 1f) * alphaOf(shadowArgb))
                .coerceIn(0f, 1f),
            shadowOffsetX = (sh?.dx ?: 2f).coerceIn(-60f, 60f),
            shadowOffsetY = (sh?.dy ?: 3f).coerceIn(-60f, 60f),
            borderEnabled = bo != null,
            strokeColorArgb = opaque(borderArgb),
            borderWidth = (bo?.width ?: 2f).coerceIn(0f, 30f),
            borderOpacity = ((bo?.opacity ?: 1f).coerceIn(0f, 1f) * alphaOf(borderArgb))
                .coerceIn(0f, 1f),
            glowEnabled = gl != null,
            glowColorArgb = opaque(glowArgb),
            glowBlur = (gl?.blur ?: 12f).coerceIn(0f, 80f),
            glowOpacity = ((gl?.opacity ?: 0.9f).coerceIn(0f, 1f) * alphaOf(glowArgb))
                .coerceIn(0f, 1f),
            flipH = false,
            flipV = false,
            rotationX = 0f,
            rotationY = 0f,
            animation = AnimationParams(
                inType = inType,
                outType = outType,
                durationMs = inS.durationMs,
                delayMs = inS.delayMs,
                intensity = inS.intensity,
                easing = inS.easing,
                outDurationMs = outS.durationMs,
                outDelayMs = outS.delayMs,
                outIntensity = outS.intensity,
                outEasing = outS.easing,
                settingsByType = remembered
            )
        )
    }

    private fun alphaOf(argb: Long): Float = ((argb ushr 24) and 0xFFL) / 255f
    private fun opaque(argb: Long): Long = 0xFF000000L or (argb and 0x00FFFFFFL)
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

    /** It moves in and/or out. Static designs are still templates and still listed. */
    val isAnimationTemplate: Boolean
        get() = FontTemplates.animationOf(style.anim.inType) != AnimationType.NONE ||
            FontTemplates.animationOf(style.anim.outType) != AnimationType.NONE

    /**
     * A plain uploaded font file belongs in the Font option, never in Font
     * Template. Older uploads have no fontFile marker; they are recognised by
     * the exact plain design the font importer used to store.
     */
    val isFontFile: Boolean
        get() = style.fontFile || (
            style.font.startsWith("custom:") &&
                FontTemplates.animationOf(style.anim.inType) == AnimationType.NONE &&
                FontTemplates.animationOf(style.anim.outType) == AnimationType.NONE &&
                style.color == "#FFFFFF" && style.size == 30f && style.align == "center" &&
                !style.bold && !style.italic && !style.underline &&
                FontTemplates.bgStyleOf(style.bg.style) == TextBgStyle.NONE &&
                style.shadow == null && style.border == null && style.glow == null
            )
}

object FontTemplates {
    /** Fonts the app has built in; a template naming any other font keeps the layer's current one. */
    val FONT_KEYS = setOf("jakarta", "space", "bebas", "playfair", "pacifico", "mono")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /**
     * The design in [text] (JSON), normalised (see the file header), or null when
     * it carries no recognisable design field at all — an arbitrary JSON object
     * is never silently turned into a default template.
     */
    fun parse(text: String): FontTemplateStyle? {
        if (text.isBlank() || text.length > 120000) return null
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return null
        if (!hasDesignFields(root)) return null
        val normalized = normalizeObject(root)
        return runCatching {
            json.decodeFromString(FontTemplateStyle.serializer(), normalized.toString())
        }.getOrNull()
    }

    fun encode(style: FontTemplateStyle): String =
        json.encodeToString(FontTemplateStyle.serializer(), style)

    /** True when [obj] (or a nested style/design object) names at least one design element. */
    fun hasDesignFields(obj: JsonObject): Boolean {
        if (obj.keys.any { it.lowercase() in DESIGN_KEYS_LOWER }) return true
        for (key in listOf("style", "design", "template", "data", "config")) {
            val nested = obj[key] as? JsonObject
            if (nested != null && hasDesignFields(nested)) return true
            val nestedText = (obj[key] as? JsonPrimitive)?.contentOrNull
            if (nestedText != null && parse(nestedText) != null) return true
        }
        return false
    }

    private val DESIGN_KEYS_LOWER = setOf(
        "font", "fontfamily", "fontname", "typeface", "color", "colour", "textcolor",
        "textcolour", "foregroundcolor", "bold", "italic", "underline", "fontweight",
        "fontstyle", "size", "fontsize", "textsize", "align", "textalign", "alignment",
        "opacity", "alpha", "letterspacing", "tracking", "lineheight", "leading",
        "bg", "background", "bgcolor", "backgroundcolor", "shadow", "shadowcolor",
        "border", "stroke", "outline", "bordercolor", "strokecolor", "glow", "glowcolor",
        "anim", "animation", "entrance", "exit", "inanimation", "outanimation",
        "sample", "sampletext", "previewtext", "layout", "position", "offsetx", "offsety",
        "scale", "rotation", "boxwidth", "fontfile", "fontcolor", "fillcolor",
        "bgstyle", "backgroundstyle", "shadowblur", "shadowopacity", "glowblur",
        "glowopacity", "gradient", "gradientcolors", "gradientmid", "gradientend"
    )

    // ---- canonical values -------------------------------------------------

    /** "#RRGGBB" / "#AARRGGBB" / "#RGB" / "rgb(..)" / named colour -> ARGB; anything else -> [fallback]. */
    fun argb(hex: String, fallback: Long): Long {
        val canonical = normalizeColor(JsonPrimitive(hex)) ?: return fallback
        val h = canonical.removePrefix("#")
        val value = h.toLongOrNull(16) ?: return fallback
        return if (h.length == 8) value else 0xFF000000L or value
    }

    /** ARGB -> canonical "#RRGGBB" (opaque) or "#AARRGGBB". */
    fun hexOf(argb: Long): String {
        val a = (argb ushr 24) and 0xFFL
        return if (a == 0xFFL) String.format("#%06X", argb and 0x00FFFFFFL)
        else String.format("#%08X", argb and 0xFFFFFFFFL)
    }

    /** A font name/key from a file -> the app's font key, or null when the app has no such font. */
    fun fontKeyOf(font: String): String? {
        val raw = font.trim()
        if (raw.isEmpty()) return null
        if (raw.startsWith("custom:")) return raw
        if (raw.startsWith("custom/")) return "custom:" + raw.removePrefix("custom/")
        val file = raw.substringAfterLast('/')
        if (file.substringAfterLast('.', "").lowercase() in setOf("ttf", "otf", "ttc")) {
            return "custom:$file"
        }
        val token = raw.lowercase().filter { it.isLetterOrDigit() }
        return when (token) {
            "jakarta", "plusjakartasans", "modernsans", "sans", "sansserif" -> "jakarta"
            "space", "spacegrotesk", "spacetech" -> "space"
            "bebas", "bebasneue", "cinemabold" -> "bebas"
            "playfair", "playfairdisplay", "editorialserif", "serif" -> "playfair"
            "pacifico", "brushscript", "script" -> "pacifico"
            "mono", "jetbrainsmono", "timecodemono", "monospace" -> "mono"
            else -> null
        }
    }

    /** An animation name from a file (any case, spaces/hyphens, synonyms) -> the app's animation. */
    fun animationOf(name: String): AnimationType {
        val token = name.trim().uppercase().replace(Regex("[\\s\\-]+"), "_")
        val canonical = when (token) {
            "FADE_IN", "FADE_OUT", "CROSSFADE", "DISSOLVE" -> "FADE"
            "SLIDE_FROM_LEFT", "ENTER_FROM_LEFT", "FROM_LEFT" -> "SLIDE_RIGHT"
            "SLIDE_FROM_RIGHT", "ENTER_FROM_RIGHT", "FROM_RIGHT" -> "SLIDE_LEFT"
            "SLIDE_FROM_TOP", "ENTER_FROM_TOP", "FROM_TOP", "DROP_IN" -> "SLIDE_DOWN"
            "SLIDE_FROM_BOTTOM", "ENTER_FROM_BOTTOM", "FROM_BOTTOM", "RISE" -> "SLIDE_UP"
            "SLIDE_TO_LEFT" -> "SLIDE_LEFT"
            "SLIDE_TO_RIGHT" -> "SLIDE_RIGHT"
            "SLIDE_TO_TOP" -> "SLIDE_UP"
            "SLIDE_TO_BOTTOM" -> "SLIDE_DOWN"
            "ZOOM", "POP", "POP_IN", "SCALE_IN", "GROW" -> "ZOOM_IN"
            "SCALE_OUT", "SHRINK" -> "ZOOM_OUT"
            "ROTATE", "ROTATION" -> "SPIN"
            "BOUNCE_IN", "BOUNCE_OUT" -> "BOUNCE"
            "BAR", "CINEMATIC", "CINEMATIC_BAR" -> "BAR_REVEAL"
            "TYPE", "TYPING", "LETTER_BY_LETTER", "CHAR_BY_CHAR" -> "TYPEWRITER"
            "NO_ANIMATION", "STATIC", "OFF" -> "NONE"
            else -> token
        }
        return AnimationType.entries.firstOrNull { it.name == canonical } ?: AnimationType.NONE
    }

    /** A background style name from a file -> the app's background style. */
    fun bgStyleOf(name: String): TextBgStyle {
        val token = name.trim().uppercase().replace(Regex("[\\s\\-]+"), "_")
        val canonical = when (token) {
            "ROUNDED", "ROUNDED_BOX", "CARD", "LABEL" -> "BOX"
            "RECTANGLE", "RECT", "BAR", "SQUARE_BOX" -> "SQUARE"
            "CAPSULE", "ROUNDED_PILL" -> "PILL"
            "MARKER", "HIGHLIGHTER" -> "HIGHLIGHT"
            "STROKE", "BORDER", "FRAME" -> "OUTLINE"
            "TRANSPARENT", "OFF", "NO_BACKGROUND" -> "NONE"
            else -> token
        }
        return TextBgStyle.entries.firstOrNull { it.name == canonical } ?: TextBgStyle.NONE
    }

    fun easingOf(name: String?): String {
        val token = (name ?: "").trim().uppercase().replace(Regex("[\\s\\-]+"), "_")
        return when (token) {
            "EASE_IN", "EASEIN", "IN" -> "EASE_IN"
            "EASE_OUT", "EASEOUT", "OUT" -> "EASE_OUT"
            "EASE_IN_OUT", "EASEINOUT", "EASE", "SMOOTH" -> "EASE_IN_OUT"
            else -> "LINEAR"
        }
    }

    // ---- normalisation ----------------------------------------------------

    private fun JsonObject.getAny(vararg keys: String): JsonElement? {
        for (k in keys) {
            val v = this[k]
            if (v != null && v !is JsonNull) return v
        }
        // Case-insensitive fallback: "TextColor", "BG", "Anim" ...
        val byLower = keys.map { it.lowercase() }.toSet()
        for ((k, v) in this) {
            if (k.lowercase() in byLower && v !is JsonNull) return v
        }
        return null
    }

    private fun asString(el: JsonElement?): String? =
        (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun asFloat(el: JsonElement?): Float? {
        val prim = el as? JsonPrimitive ?: return null
        prim.doubleOrNull?.let { return it.toFloat() }
        val text = prim.contentOrNull?.trim() ?: return null
        return Regex("-?\\d+(?:\\.\\d+)?").find(text)?.value?.toFloatOrNull()
    }

    private fun asBool(el: JsonElement?): Boolean? {
        val prim = el as? JsonPrimitive ?: return null
        val text = prim.contentOrNull?.trim()?.lowercase() ?: return null
        return when (text) {
            "true", "yes", "on", "1" -> true
            "false", "no", "off", "0" -> false
            else -> null
        }
    }

    /** Opacity-like value: 0..1, or a percent 0..100. */
    private fun asOpacity(el: JsonElement?): Float? =
        asFloat(el)?.let { if (it > 1f && it <= 100f) it / 100f else it }?.coerceIn(0f, 1f)

    private fun asDurationMs(
        el: JsonElement?, seconds: Boolean, explicitMs: Boolean = false
    ): Long? {
        val v = asFloat(el) ?: return null
        // An explicit *Ms value is already milliseconds, however small;
        // only a bare "duration" of 20 or less is read as seconds.
        val ms = if (seconds || (!explicitMs && v <= 20f)) v * 1000f else v
        return ms.toLong().coerceIn(50L, 10000L)
    }

    private val NAMED_COLORS = mapOf(
        "black" to 0xFF000000L, "white" to 0xFFFFFFFFL, "red" to 0xFFFF0000L,
        "green" to 0xFF008000L, "lime" to 0xFF00FF00L, "blue" to 0xFF0000FFL,
        "yellow" to 0xFFFFFF00L, "cyan" to 0xFF00FFFFL, "aqua" to 0xFF00FFFFL,
        "magenta" to 0xFFFF00FFL, "fuchsia" to 0xFFFF00FFL, "orange" to 0xFFFFA500L,
        "purple" to 0xFF800080L, "pink" to 0xFFFFC0CBL, "brown" to 0xFFA52A2AL,
        "gray" to 0xFF808080L, "grey" to 0xFF808080L, "silver" to 0xFFC0C0C0L,
        "gold" to 0xFFFFD700L, "navy" to 0xFF000080L, "teal" to 0xFF008080L,
        "maroon" to 0xFF800000L, "olive" to 0xFF808000L, "transparent" to 0x00000000L
    )

    /** Any colour representation a file may use -> canonical hex, or null. */
    fun normalizeColor(el: JsonElement?): String? {
        when (el) {
            is JsonPrimitive -> {
                el.doubleOrNull?.let { n ->
                    val v = n.toLong()
                    return hexOf(if (v > 0xFFFFFFL) v else 0xFF000000L or v)
                }
                val raw = el.contentOrNull?.trim() ?: return null
                NAMED_COLORS[raw.lowercase()]?.let { return hexOf(it) }
                val rgb = Regex(
                    """rgba?\(\s*([\d.]+%?)\s*[, ]\s*([\d.]+%?)\s*[, ]\s*([\d.]+%?)\s*(?:[,/]\s*([\d.]+%?))?\s*\)""",
                    RegexOption.IGNORE_CASE
                ).find(raw)
                if (rgb != null) {
                    fun channel(s0: String): Int {
                        val s = s0.trim()
                        val v = s.removeSuffix("%").toFloatOrNull() ?: 0f
                        return (when {
                            s.endsWith("%") -> v / 100f * 255f
                            v <= 1f && s.contains('.') -> v * 255f
                            else -> v
                        }).roundToInt().coerceIn(0, 255)
                    }
                    val aText = rgb.groupValues[4].trim()
                    val a = if (aText.isEmpty()) 255 else {
                        val v = aText.removeSuffix("%").toFloatOrNull() ?: 1f
                        (when {
                            aText.endsWith("%") -> v / 100f * 255f
                            v <= 1f -> v * 255f
                            else -> v
                        }).roundToInt().coerceIn(0, 255)
                    }
                    return hexOf(
                        (a.toLong() shl 24) or (channel(rgb.groupValues[1]).toLong() shl 16) or
                            (channel(rgb.groupValues[2]).toLong() shl 8) or
                            channel(rgb.groupValues[3]).toLong()
                    )
                }
                val h = raw.removePrefix("#").removePrefix("0x").removePrefix("0X")
                if (!h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
                return when (h.length) {
                    3 -> hexOf(
                        0xFF000000L or
                            (h[0].toString().repeat(2).toLong(16) shl 16) or
                            (h[1].toString().repeat(2).toLong(16) shl 8) or
                            h[2].toString().repeat(2).toLong(16)
                    )
                    4 -> hexOf(
                        (h[0].toString().repeat(2).toLong(16) shl 24) or
                            (h[1].toString().repeat(2).toLong(16) shl 16) or
                            (h[2].toString().repeat(2).toLong(16) shl 8) or
                            h[3].toString().repeat(2).toLong(16)
                    )
                    6 -> hexOf(0xFF000000L or h.toLong(16))
                    8 -> hexOf(h.toLong(16))
                    else -> null
                }
            }
            is JsonArray -> {
                val nums = el.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
                if (nums.size < 3) return null
                fun channel(v: Double): Long =
                    (if (v <= 1.0) v * 255.0 else v).toLong().coerceIn(0L, 255L)
                val a = if (nums.size >= 4) channel(nums[3]) else 255L
                return hexOf(
                    (a shl 24) or (channel(nums[0]) shl 16) or
                        (channel(nums[1]) shl 8) or channel(nums[2])
                )
            }
            is JsonObject -> {
                normalizeColor(el.getAny("hex", "value", "color", "colour"))?.let { return it }
                val r = asFloat(el.getAny("r", "red")) ?: return null
                val g = asFloat(el.getAny("g", "green")) ?: return null
                val b = asFloat(el.getAny("b", "blue")) ?: return null
                val a = asFloat(el.getAny("a", "alpha", "opacity")) ?: 1f
                fun channel(v: Float): Long =
                    (if (v <= 1f) v * 255f else v).toLong().coerceIn(0L, 255L)
                return hexOf(
                    (channel(a) shl 24) or (channel(r) shl 16) or
                        (channel(g) shl 8) or channel(b)
                )
            }
            else -> return null
        }
    }

    /** [obj] with every alias / format folded into the canonical design fields. */
    fun normalizeObject(obj: JsonObject): JsonObject {
        // A wrapper: {"style": {...}} / {"design": {...}} as the design itself.
        val nested = listOf("style", "design", "template", "data", "config")
            .firstNotNullOfOrNull { k ->
                (obj[k] as? JsonObject)?.takeIf { hasDesignFields(it) }
            }
        // A wrapper may still carry title/sample/params next to the nested
        // design; those alone must not shadow the design itself.
        val outerSubstantive = obj.keys.any {
            val k = it.lowercase()
            k in DESIGN_KEYS_LOWER && k !in setOf("sample", "sampletext", "previewtext")
        }
        val src = if (nested != null && !outerSubstantive) nested else obj
        val outerSample = if (src === nested) {
            asString(obj.getAny("sample", "sampleText", "previewText", "text"))
        } else null

        return buildJsonObject {
            val fontRaw = asString(src.getAny("font", "fontFamily", "fontName", "typeface"))
            if (fontRaw != null) put("font", fontKeyOf(fontRaw) ?: fontRaw)
            normalizeColor(src.getAny("color", "colour", "textColor", "textColour", "foregroundColor", "fontColor", "fillColor"))
                ?.let { put("color", it) }

            val weight = src.getAny("fontWeight", "weight")
            val bold = asBool(src.getAny("bold", "isBold"))
                ?: asString(weight)?.lowercase()?.let {
                    it in setOf("bold", "semibold", "semi-bold", "black", "heavy", "extrabold")
                }
                ?: asFloat(weight)?.let { it >= 600f }
            if (bold != null) put("bold", bold)
            val italic = asBool(src.getAny("italic", "isItalic"))
                ?: asString(src.getAny("fontStyle"))?.lowercase()
                    ?.let { it == "italic" || it == "oblique" }
            if (italic != null) put("italic", italic)
            asBool(src.getAny("underline", "isUnderline", "underlined"))
                ?.let { put("underline", it) }
            asFloat(src.getAny("size", "fontSize", "textSize"))?.let { put("size", it) }
            asString(src.getAny("align", "textAlign", "alignment"))?.lowercase()?.let { a ->
                put(
                    "align", when (a) {
                        "start" -> "left"
                        "end" -> "right"
                        "centre" -> "center"
                        "justified" -> "justify"
                        else -> a
                    }
                )
            }
            asOpacity(src.getAny("opacity", "alpha", "textOpacity"))?.let { put("opacity", it) }
            asFloat(src.getAny("letterSpacing", "tracking", "charSpacing"))
                ?.let { put("letterSpacing", it) }
            asFloat(src.getAny("lineHeight", "leading"))?.let { put("lineHeight", it) }

            normalizeBg(src)?.let { put("bg", it) }
            normalizeEffect(
                src, listOf("shadow"), listOf("shadowColor"),
                blurKeys = listOf("blur", "blurRadius", "radius"),
                withOffset = true
            )?.let { put("shadow", it) }
            normalizeBorder(src)?.let { put("border", it) }
            normalizeEffect(
                src, listOf("glow"), listOf("glowColor"),
                blurKeys = listOf("blur", "blurRadius", "radius", "size"),
                withOffset = false
            )?.let { put("glow", it) }
            normalizeAnim(src)?.let { put("anim", it) }

            (asString(src.getAny("sample", "sampleText", "previewText", "text"))
                ?: outerSample)?.let { put("sample", it.take(200)) }
            normalizeLayout(src)?.let { put("layout", it) }
            if (asBool(src.getAny("fontFile")) == true) put("fontFile", true)
        }
    }

    /** Midpoint colour of two canonical hex colours (for a two-stop gradient). */
    private fun blendHex(a: String, b: String): String {
        val x = argb(a, 0xFF000000L); val y = argb(b, 0xFF000000L)
        var out = 0L
        for (shift in listOf(24, 16, 8, 0)) {
            val c = (((x ushr shift) and 0xFFL) + ((y ushr shift) and 0xFFL) + 1L) / 2L
            out = out or (c shl shift)
        }
        return hexOf(out)
    }

    private fun normalizeBg(src: JsonObject): JsonObject? {
        val bgEl = src.getAny("bg", "background")
        val flatColor = src.getAny("bgColor", "backgroundColor", "labelColor")
        val flatStyle = src.getAny("bgStyle", "backgroundStyle")
        val flatGradient = src.getAny("gradient", "gradientColors", "gradientStops",
            "gradientMid", "gradientEnd", "gradientStart")
        if (bgEl == null && flatColor == null && flatStyle == null &&
            flatGradient == null
        ) return null
        val bg = bgEl as? JsonObject
        // Flat background fields next to a nested bg object still count.
        fun field(vararg keys: String): JsonElement? {
            bg?.getAny(*keys)?.let { return it }
            val flatKeys = keys.mapNotNull {
                when (it) {
                    "style" -> "bgStyle"; "color" -> "bgColor"
                    "opacity" -> "bgOpacity"; "padding" -> "bgPadding"
                    "corner" -> "bgCorner"
                    "gradientStart", "gradientFrom", "gradientMid",
                    "gradientMiddle", "gradientEnd", "gradientTo" -> it
                    else -> null
                }
            }
            return if (flatKeys.isEmpty()) null
            else src.getAny(*flatKeys.toTypedArray())
        }
        return buildJsonObject {
            var style = asString(field("style", "shape", "type"))
                ?: asString(bgEl?.takeIf { normalizeColor(it) == null })
            val color = normalizeColor(field("color", "colour", "fill"))
                ?: normalizeColor(bgEl)
            // Gradient: {gradient:{start,mid,end}} / gradientColors:[...] / flat stops.
            val gradient = (bg?.getAny("gradient") ?: src.getAny("gradient")) as? JsonObject
            val gradientArray = ((bg?.getAny("gradientColors", "gradientStops")
                ?: src.getAny("gradientColors", "gradientStops")) as? JsonArray)
                ?.mapNotNull { normalizeColor(it) }
            val gStart = normalizeColor(gradient?.getAny("start", "from", "left", "color1"))
                ?: gradientArray?.firstOrNull()
                ?: normalizeColor(field("gradientStart", "gradientFrom"))
            val gEnd = normalizeColor(gradient?.getAny("end", "to", "right", "color3"))
                ?: gradientArray?.takeIf { it.size >= 2 }?.last()
                ?: normalizeColor(field("gradientEnd", "gradientTo"))
            var gMid = normalizeColor(gradient?.getAny("mid", "middle", "center", "color2"))
                ?: gradientArray?.takeIf { it.size >= 3 }
                    ?.let { stops -> stops[stops.size / 2] }
                ?: normalizeColor(field("gradientMid", "gradientMiddle"))
            val startColor = color ?: gStart ?: "#000000"
            // A two-stop gradient gets a true midpoint, not a copy of the end.
            if (gMid == null && gEnd != null) gMid = blendHex(startColor, gEnd)
            if (style == null && (color != null || gStart != null ||
                    gMid != null || gEnd != null)
            ) {
                style = "BOX"
            }
            put("style", bgStyleOf(style ?: "NONE").name)
            put("color", startColor)
            asOpacity(field("opacity", "alpha"))?.let { put("opacity", it) }
            asFloat(field("padding", "size", "inset"))?.let { put("padding", it) }
            asFloat(field("corner", "cornerRadius", "radius"))
                ?.let { put("corner", it) }
            if (gMid != null || gEnd != null) {
                put("gradientMid", gMid ?: startColor)
                put("gradientEnd", gEnd ?: gMid ?: startColor)
            }
        }
    }

    /** Shadow / glow object from an object, a colour, `true`, or a flat colour key. */
    private fun normalizeEffect(
        src: JsonObject,
        keys: List<String>,
        flatColorKeys: List<String>,
        blurKeys: List<String>,
        withOffset: Boolean
    ): JsonObject? {
        val el = src.getAny(*keys.toTypedArray())
        val flatColor = src.getAny(*flatColorKeys.toTypedArray())
        val flatBlur = src.getAny(keys[0] + "Blur")
        val flatOpacity = src.getAny(keys[0] + "Opacity")
        if (el == null && flatColor == null && flatBlur == null &&
            flatOpacity == null
        ) return null
        if (asBool(el) == false) return null
        val obj = el as? JsonObject
        if (obj != null && asBool(obj.getAny("enabled", "on")) == false) return null
        return buildJsonObject {
            put(
                "color",
                normalizeColor(obj?.getAny("color", "colour"))
                    ?: normalizeColor(el) ?: normalizeColor(flatColor) ?: "#000000"
            )
            (asFloat(obj?.getAny(*blurKeys.toTypedArray())) ?: asFloat(flatBlur))
                ?.let { put("blur", it) }
            (asOpacity(obj?.getAny("opacity", "alpha", "strength"))
                ?: asOpacity(flatOpacity))?.let { put("opacity", it) }
            if (withOffset) {
                asFloat(obj?.getAny("dx", "offsetX", "x"))?.let { put("dx", it) }
                asFloat(obj?.getAny("dy", "offsetY", "y"))?.let { put("dy", it) }
            }
        }
    }

    private fun normalizeBorder(src: JsonObject): JsonObject? {
        val el = src.getAny("border", "stroke", "outline")
        val flatColor = src.getAny("borderColor", "strokeColor", "outlineColor")
        if (el == null && flatColor == null) return null
        if (asBool(el) == false) return null
        // "outline" naming the background style is not a letter border.
        if (el != null && asString(el)?.uppercase() == "OUTLINE" && flatColor == null) return null
        val obj = el as? JsonObject
        if (obj != null && asBool(obj.getAny("enabled", "on")) == false) return null
        return buildJsonObject {
            put(
                "color",
                normalizeColor(obj?.getAny("color", "colour"))
                    ?: normalizeColor(el) ?: normalizeColor(flatColor) ?: "#000000"
            )
            asFloat(obj?.getAny("width", "size", "thickness"))
                ?.let { put("width", it) }
                ?: asFloat(src.getAny("borderWidth", "strokeWidth"))?.let { put("width", it) }
            asOpacity(obj?.getAny("opacity", "alpha"))?.let { put("opacity", it) }
        }
    }

    private fun normalizeAnim(src: JsonObject): JsonObject? {
        val el = src.getAny("anim", "animation")
        val obj = el as? JsonObject
        // A side may be a name ("in":"FADE") or its own object
        // ("in":{"type":"FADE","durationMs":600,"delay":0.2,...}).
        fun sideObject(vararg holders: JsonObject?): JsonObject? {
            for (h in holders) {
                val v = h?.getAny("in", "entrance", "enter", "inType", "inAnimation")
                if (v is JsonObject) return v
            }
            return null
        }
        fun sideObjectOut(vararg holders: JsonObject?): JsonObject? {
            for (h in holders) {
                val v = h?.getAny("out", "exit", "leave", "outType", "outAnimation")
                if (v is JsonObject) return v
            }
            return null
        }
        val inObj = sideObject(obj, src)
            ?: (obj?.getAny("inSettings", "entranceSettings") as? JsonObject)
        val outObj = sideObjectOut(obj, src)
            ?: (obj?.getAny("outSettings", "exitSettings") as? JsonObject)
        fun sideName(side: JsonObject?, vararg keys: String): String? =
            asString(side?.getAny("type", "name", "animation", *keys))
        val inName = sideName(inObj)
            ?: asString(obj?.getAny("in", "entrance", "enter", "inType", "inAnimation", "type"))
            ?: asString(el)
            ?: asString(src.getAny("inAnimation", "entrance", "entranceAnimation"))
        val outName = sideName(outObj)
            ?: asString(obj?.getAny("out", "exit", "leave", "outType", "outAnimation"))
            ?: asString(src.getAny("outAnimation", "exit", "exitAnimation"))
        if (el == null && inName == null && outName == null &&
            inObj == null && outObj == null
        ) return null
        fun duration(o: JsonObject?, vararg keys: String): Long? {
            if (o == null) return null
            asDurationMs(o.getAny("durationMs", "durationMillis"),
                seconds = false, explicitMs = true)?.let { return it }
            asDurationMs(o.getAny("durationSec", "durationSeconds", "durationS"),
                seconds = true)?.let { return it }
            return asDurationMs(o.getAny(*keys), seconds = false)
        }
        fun delay(o: JsonObject?): Long? {
            if (o == null) return null
            asFloat(o.getAny("delayMs"))?.let { return it.toLong().coerceIn(0L, 5000L) }
            asFloat(o.getAny("delaySec", "delaySeconds"))?.let {
                return (it * 1000f).toLong().coerceIn(0L, 5000L)
            }
            return asFloat(o.getAny("delay"))?.let {
                (if (it <= 5f) it * 1000f else it).toLong().coerceIn(0L, 5000L)
            }
        }
        fun intensity(o: JsonObject?): Float? =
            asFloat(o?.getAny("intensity", "strength", "power"))?.let {
                (if (it > 2f && it <= 200f) it / 100f else it).coerceIn(0f, 2f)
            }
        fun easing(o: JsonObject?): String? =
            asString(o?.getAny("easing", "ease", "curve"))?.let { easingOf(it) }
        return buildJsonObject {
            put("in", animationOf(inName ?: "NONE").name)
            put("out", animationOf(outName ?: "NONE").name)
            // Entrance timing: its own object first, then the shared fields.
            (duration(inObj, "duration") ?: duration(obj, "duration")
                ?: duration(src, "animationDuration", "animDuration"))
                ?.let { put("durationMs", it) }
            (delay(inObj) ?: delay(obj))?.let { put("delayMs", it) }
            (intensity(inObj) ?: intensity(obj))?.let { put("intensity", it) }
            (easing(inObj) ?: easing(obj))?.let { put("easing", it) }
            // Separate exit timing, when the file declares it.
            (duration(outObj, "duration")
                ?: asDurationMs(obj?.getAny("outDurationMs"),
                    seconds = false, explicitMs = true))
                ?.let { put("outDurationMs", it) }
            (delay(outObj) ?: asFloat(obj?.getAny("outDelayMs"))
                ?.let { it.toLong().coerceIn(0L, 5000L) })
                ?.let { put("outDelayMs", it) }
            (intensity(outObj) ?: asFloat(obj?.getAny("outIntensity"))
                ?.let { (if (it > 2f && it <= 200f) it / 100f else it)
                    .coerceIn(0f, 2f) })
                ?.let { put("outIntensity", it) }
            (easing(outObj) ?: asString(obj?.getAny("outEasing"))
                ?.let { easingOf(it) })?.let { put("outEasing", it) }
        }
    }

    private fun normalizeLayout(src: JsonObject): JsonObject? {
        val obj = (src.getAny("layout", "position") as? JsonObject) ?: src
        val offsetX = asFloat(obj.getAny("offsetX", "positionX"))
        val offsetY = asFloat(obj.getAny("offsetY", "positionY"))
        val scale = asFloat(obj.getAny("scale"))
        val rotation = asFloat(obj.getAny("rotation", "rotationDegrees", "angle"))
        val boxWidth = asFloat(obj.getAny("boxWidth", "boxWidthDp", "width"))
            ?.takeIf { src.getAny("layout", "position") != null || src.containsKey("boxWidth") }
        if (offsetX == null && offsetY == null && scale == null &&
            rotation == null && boxWidth == null
        ) return null
        return buildJsonObject {
            offsetX?.let { put("offsetX", it) }
            offsetY?.let { put("offsetY", it) }
            scale?.let { put("scale", it) }
            rotation?.let { put("rotation", it) }
            boxWidth?.let { put("boxWidth", it) }
        }
    }

    // ---- built-in templates ------------------------------------------------

    private fun t(
        id: String, title: String, category: String, sample: String,
        font: String, color: String, size: Float = 28f, bold: Boolean = false, italic: Boolean = false,
        align: String = "center",
        bg: FontTemplateBg = FontTemplateBg(),
        shadow: FontTemplateShadow? = null,
        border: FontTemplateBorder? = null,
        glow: FontTemplateGlow? = null,
        inType: String, outType: String, durationMs: Long = 600L
    ) = FontTemplate(
        id, title, category,
        FontTemplateStyle(
            font = font, color = color, bold = bold, italic = italic, size = size, align = align,
            bg = bg, shadow = shadow, border = border, glow = glow,
            anim = FontTemplateAnim(inType, outType, durationMs), sample = sample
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
            glow = FontTemplateGlow("#1BE3DA", 14f, 0.95f), inType = "ZOOM_IN", outType = "FADE"),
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
            bg = FontTemplateBg("BOX", "#6A1B9A", 1f, 10f, 10f), shadow = softShadow, inType = "SPIN", outType = "ZOOM_OUT", durationMs = 700L),
        t("typewriter", "Typewriter", "Style", "Typewriter", "mono", "#FFFFFF", 28f, bold = true,
            shadow = softShadow, inType = "TYPEWRITER", outType = "FADE", durationMs = 1400L),
        // Exact staged reveal (see CinematicBarReveal): bar 0-370 ms, "|" from
        // 370 ms, text slides clipped 460-1320 ms, then holds. jakarta/35/
        // SQUARE/padding 14 reproduce the measured 128 px bar height. The
        // per-stop alphas (0.93 / 0.87 / 0.77) are explicit in the colours.
        t("cinematic_bar", "Cinematic Bar", "Style", "| CINEMATIC", "jakarta", "#FFFFFF", 35f, bold = true, align = "left",
            bg = FontTemplateBg(
                "SQUARE", "#ED800820", 1f, 14f, 0f,
                gradientMid = "#DE691226", gradientEnd = "#C4342630"
            ),
            inType = "BAR_REVEAL", outType = "NONE", durationMs = CinematicBarReveal.DEFAULT_DURATION_MS)
    )

    /** A database item as a picker entry, or null when it carries no usable design. */
    fun fromCatalog(item: com.example.catalog.CatalogItem): FontTemplate? {
        val style = parse(item.style) ?: return null
        return FontTemplate(item.id, item.title, item.category, style, remote = true)
    }
}
