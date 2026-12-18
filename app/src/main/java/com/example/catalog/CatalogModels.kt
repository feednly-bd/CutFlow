package com.example.catalog

import com.example.model.EffectKnobs
import com.example.model.EffectShader
import com.example.model.VideoEffectPreset
import kotlinx.serialization.Serializable

const val KIND_STICKER = "sticker"
const val KIND_EFFECT = "effect"
/** Animated text designs (see model/FontTemplate.kt). */
const val KIND_FONT_TEMPLATE = "fonttemplate"

/**
 * One entry of the server catalog (see /cloudflare-worker/src/catalog.js). The list endpoint returns only this
 * description (title, category, preview address); the sticker picture / effect definition itself is fetched
 * later, and only for the item the user taps.
 */
@Serializable
data class CatalogItem(
    val id: String,
    val kind: String,
    val title: String,
    val category: String = "",
    /** Sticker: emoji / short text. For a picture sticker it is only the fallback shown where no picture can be. */
    val glyph: String = "",
    /** "glyph" | "image" (stickers), "definition" (effects). */
    val assetType: String = "glyph",
    /** Effects: name of the built-in shader preset plus its start values. */
    val baseEffect: String = "",
    val power: Float = 0.7f,
    val speed: Float = 1f,
    val size: Float = 1f,
    val blend: Float = 1f,
    val previewUrl: String? = null,
    val fileUrl: String = "",
    /**
     * Effects with their OWN shader (baseEffect = "CUSTOM"): the creator's GLSL, exactly as published, and the name of
     * its entry function. Only the definition file ([fileUrl]) carries the code; the preview list does not.
     */
    val shader: String = "",
    val entry: String = "",
    /** What the effect's own Size slider is called. */
    val sizeLabel: String = "",
    /** Font templates: the design as JSON (see [com.example.model.FontTemplateStyle]). Small, so it comes with the list. */
    val style: String = ""
) {
    val key: String get() = "$kind:$id"
    val isSticker: Boolean get() = kind == KIND_STICKER
    val isEffect: Boolean get() = kind == KIND_EFFECT
    val isFontTemplate: Boolean get() = kind == KIND_FONT_TEMPLATE

    /** The built-in shader this effect is made of, or null when this app version cannot render it. */
    val basePreset: VideoEffectPreset?
        get() = if (!isEffect) null
        else VideoEffectPreset.entries.firstOrNull { it.name == baseEffect }
            ?.takeIf { it != VideoEffectPreset.CUSTOM && EffectShader.isShaderEffect(it) }

    /** An effect that ships its own shader code instead of reusing one of the built-in looks. */
    val isCustom: Boolean get() = isEffect && baseEffect == VideoEffectPreset.CUSTOM.name

    /** What a renderer must use for this effect: its own shader (CUSTOM + id) or the built-in preset. */
    val renderPreset: VideoEffectPreset? get() = if (isCustom) VideoEffectPreset.CUSTOM else basePreset

    /** The shader code of a custom effect as an app-side definition; null when the code is missing or not allowed. */
    fun customDef(): com.example.model.CustomEffectDef? =
        if (!isCustom || !com.example.model.CustomEffects.isSafe(shader, entry)) null
        else com.example.model.CustomEffectDef(id, title, shader, entry, sizeLabel.ifBlank { null })

    /** This effect's own original start values (what it was published with), valid for every slider range. */
    val originalKnobs: EffectKnobs get() = EffectKnobs(power, speed, size, blend).clamped()

    /** Items this app version cannot show (unknown effect shader, picture sticker without address) are left out. */
    val usable: Boolean
        get() = id.isNotBlank() && title.isNotBlank() && when (kind) {
            KIND_EFFECT -> basePreset != null || isCustom
            KIND_STICKER -> assetType != "image" || fileUrl.isNotBlank()
            KIND_FONT_TEMPLATE -> com.example.model.FontTemplates.parse(style) != null
            else -> false
        }
}

/**
 * One saved (long-pressed) sticker or effect. Built-in ones are only remembered by id; catalog ones keep their
 * whole description so the Saved list still shows them without a connection.
 */
@Serializable
data class SavedEntry(
    val source: String,   // SOURCE_BUILTIN | SOURCE_REMOTE
    val kind: String,     // KIND_STICKER | KIND_EFFECT
    val id: String,
    val item: CatalogItem? = null
) {
    val key: String get() = "$source:$kind:$id"
}

const val SOURCE_BUILTIN = "builtin"
const val SOURCE_REMOTE = "remote"

@Serializable
data class SavedFile(val entries: List<SavedEntry> = emptyList())

@Serializable
data class IndexFile(val items: List<CatalogItem> = emptyList())
