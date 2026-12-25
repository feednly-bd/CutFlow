package com.example.data

import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.text.font.FontFamily
import com.example.model.FilterPreset
import com.example.ui.theme.BebasNeueFontFamily
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PacificoFontFamily
import com.example.ui.theme.PlayfairDisplayFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily

data class StickerAsset(
    val id: String,
    val glyph: String,
    val label: String,
    val category: String,
    /** Downloaded picture sticker: private file of the app. Null = a glyph sticker. */
    val imagePath: String? = null
)

data class FontOption(
    val key: String,
    val label: String,
    val fontFamily: FontFamily
)

data class GradientPreset(
    val id: String,
    val startArgb: Long,
    val endArgb: Long
)

object PresetCatalog {

    val fontOptions: List<FontOption> = listOf(
        FontOption("jakarta", "Modern Sans", PlusJakartaSansFontFamily),
        FontOption("space", "Space Tech", SpaceGroteskFontFamily),
        FontOption("bebas", "Cinema Bold", BebasNeueFontFamily),
        FontOption("playfair", "Editorial Serif", PlayfairDisplayFontFamily),
        FontOption("pacifico", "Brush Script", PacificoFontFamily),
        FontOption("mono", "Timecode Mono", JetBrainsMonoFontFamily)
    )

    fun fontFamilyFor(key: String): FontFamily =
        fontOptions.firstOrNull { it.key == key }?.fontFamily
            ?: CustomFonts.familyFor(key)
            ?: PlusJakartaSansFontFamily

    val solidColors: List<Long> = listOf(
        0xFFFFFFFFL, 0xFFF5EFE6L, 0xFFD9D9D9L, 0xFFB0B5BEL,
        0xFF6B7280L, 0xFF2B2F3AL, 0xFF0A0B0EL, 0xFFFDE2E4L,
        0xFFFAD2E1L, 0xFFE07A5FL, 0xFFA44A52L, 0xFFD4A373L,
        0xFFE9C46AL, 0xFF1BE3DAL, 0xFF3A86FFL, 0xFF8338ECL
    )

    val gradientPresets: List<GradientPreset> = listOf(
        GradientPreset("ocean", 0xFF1A2980L, 0xFF26D0CEL),
        GradientPreset("sand", 0xFFECE9E6L, 0xFFC8C2B8L),
        GradientPreset("ice", 0xFFD7E8FAL, 0xFFC5D8F6L),
        GradientPreset("neon_pink", 0xFFF953C6L, 0xFFB91D73L),
        GradientPreset("mint", 0xFF43E97BL, 0xFF38F9D7L),
        GradientPreset("lime", 0xFFD4FC79L, 0xFF96E6A1L),
        GradientPreset("sunset", 0xFFFF7E5FL, 0xFFFEB47BL),
        GradientPreset("midnight", 0xFF0F2027L, 0xFF2C5364L)
    )

    /**
     * Built-in stickers, grouped by the option they belong to (see StickerChooser for the order on screen).
     * Ids are kept stable: saved stickers refer to them.
     */
    val stickers: List<StickerAsset> = listOf(
        // Sticker
        StickerAsset("rec", "● REC", "REC Badge", "Sticker"),
        StickerAsset("live", "LIVE", "Live Pill", "Sticker"),
        StickerAsset("hd", "4K UHD", "4K Stamp", "Sticker"),
        StickerAsset("cam", "🎬", "Clapper", "Sticker"),
        StickerAsset("crown", "👑", "Crown", "Sticker"),
        StickerAsset("music", "🎵", "Music Note", "Sticker"),
        // Detail
        StickerAsset("spark", "✨", "Sparkles", "Detail"),
        StickerAsset("star", "⭐", "Star", "Detail"),
        StickerAsset("bolt", "⚡", "Energy", "Detail"),
        StickerAsset("boom", "💥", "Impact", "Detail"),
        StickerAsset("play", "▶", "Play", "Detail"),
        // Arrow
        StickerAsset("arrow_r", "➜", "Arrow", "Arrow"),
        StickerAsset("arrow_l", "⬅", "Arrow Left", "Arrow"),
        StickerAsset("arrow_u", "⬆", "Arrow Up", "Arrow"),
        StickerAsset("arrow_d", "⬇", "Arrow Down", "Arrow"),
        StickerAsset("arrow_ur", "↗", "Arrow Up-Right", "Arrow"),
        StickerAsset("arrow_curve", "↪", "Curved Arrow", "Arrow"),
        StickerAsset("arrow_dbl", "⇒", "Double Arrow", "Arrow"),
        // Doodle
        StickerAsset("doodle_pen", "✏️", "Pencil", "Doodle"),
        StickerAsset("doodle_pen2", "✒️", "Pen", "Doodle"),
        StickerAsset("doodle_wave", "〰️", "Wave", "Doodle"),
        StickerAsset("doodle_swirl", "🌀", "Swirl", "Doodle"),
        StickerAsset("doodle_cloud", "☁️", "Cloud", "Doodle"),
        StickerAsset("doodle_check", "✔️", "Check Mark", "Doodle"),
        // Social Media
        StickerAsset("sub", "SUBSCRIBE", "Subscribe", "Social Media"),
        StickerAsset("like", "👍 LIKE", "Like", "Social Media"),
        StickerAsset("share", "↗ SHARE", "Share", "Social Media"),
        StickerAsset("follow", "+ FOLLOW", "Follow", "Social Media"),
        StickerAsset("bell", "🔔", "Bell", "Social Media"),
        StickerAsset("comment", "💬 COMMENT", "Comment", "Social Media"),
        // Emoji
        StickerAsset("fire", "🔥", "Fire", "Emoji"),
        StickerAsset("heart", "❤️", "Heart", "Emoji"),
        StickerAsset("clap", "👏", "Applause", "Emoji"),
        StickerAsset("laugh", "😂", "Laugh", "Emoji"),
        StickerAsset("love", "😍", "Love Eyes", "Emoji"),
        StickerAsset("wow", "🤩", "Wow", "Emoji"),
        StickerAsset("cool", "😎", "Cool", "Emoji"),
        StickerAsset("party", "🥳", "Party", "Emoji"),
        StickerAsset("hundred", "💯", "Hundred", "Emoji"),
        StickerAsset("hands", "🙌", "Hands Up", "Emoji"),
        // Bubble
        StickerAsset("bub_speech", "💬", "Speech Bubble", "Bubble"),
        StickerAsset("bub_think", "💭", "Thought Bubble", "Bubble"),
        StickerAsset("bub_shout", "🗯️", "Shout Bubble", "Bubble"),
        StickerAsset("bub_chat", "🗨️", "Chat Bubble", "Bubble"),
        StickerAsset("bub_wow", "WOW!", "Wow Bubble", "Bubble"),
        StickerAsset("bub_omg", "OMG", "OMG Bubble", "Bubble"),
        StickerAsset("bub_lol", "LOL", "LOL Bubble", "Bubble"),
        StickerAsset("bub_yes", "YES!", "Yes Bubble", "Bubble"),
        // Highlight
        StickerAsset("hl_new", "NEW", "New", "Highlight"),
        StickerAsset("hl_hot", "HOT", "Hot", "Highlight"),
        StickerAsset("hl_sale", "SALE", "Sale", "Highlight"),
        StickerAsset("hl_top", "TOP", "Top", "Highlight"),
        StickerAsset("hl_pick", "★ PICK", "Pick", "Highlight"),
        StickerAsset("hl_now", "NOW", "Now", "Highlight"),
        StickerAsset("hl_best", "BEST", "Best", "Highlight")
    )

    /** The colour matrix of a preset filter at [filterIntensity] (identity for "no filter"). Adjust is a separate shader pass. */
    fun buildComposeColorMatrix(
        filter: FilterPreset,
        filterIntensity: Float
    ): ColorMatrix {
        val result = ColorMatrix()

        // Preset Filter blended by filterIntensity
        if (filter != FilterPreset.NONE && filterIntensity > 0.01f) {
            val target = presetMatrix(filter)
            val t = filterIntensity.coerceIn(0f, 1f)
            val blended = FloatArray(20)
            val id = floatArrayOf(
                1f, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, 1f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
            for (i in 0 until 20) {
                blended[i] = id[i] * (1f - t) + target[i] * t
            }
            result.timesAssign(ColorMatrix(blended))
        }
        return result
    }

    /** An uploaded filter's own 20-value matrix, blended toward identity by [intensity]. */
    fun buildMatrix(matrix: List<Float>, intensity: Float): ColorMatrix {
        if (matrix.size != 20) return ColorMatrix()
        val t = intensity.coerceIn(0f, 1f)
        val id = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
        return ColorMatrix(FloatArray(20) { i -> id[i] * (1f - t) + matrix[i] * t })
    }

    /** The matrix of one running Filter item: its uploaded matrix when it has one, else its preset. */
    fun filterLookMatrix(look: com.example.model.FilterLook): ColorMatrix =
        if (look.matrix.size == 20) buildMatrix(look.matrix, look.intensity)
        else buildComposeColorMatrix(look.preset, look.intensity)

    fun presetMatrix(preset: FilterPreset): FloatArray = when (preset) {
        FilterPreset.NONE -> floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
        FilterPreset.VIVID -> floatArrayOf(
            1.22f, -0.08f, -0.04f, 0f, 6f,
            -0.06f, 1.20f, -0.06f, 0f, 6f,
            -0.04f, -0.08f, 1.24f, 0f, 6f,
            0f, 0f, 0f, 1f, 0f
        )
        FilterPreset.TEAL_ORANGE -> floatArrayOf(
            1.18f, 0.05f, -0.10f, 0f, 12f,
            -0.04f, 1.05f, 0.04f, 0f, 2f,
            -0.12f, 0.10f, 1.15f, 0f, 8f,
            0f, 0f, 0f, 1f, 0f
        )
        FilterPreset.CINEMA -> floatArrayOf(
            1.10f, 0f, 0f, 0f, -10f,
            0f, 1.06f, 0.04f, 0f, -8f,
            0f, 0.04f, 1.14f, 0f, -4f,
            0f, 0f, 0f, 1f, 0f
        )
        FilterPreset.NOIR -> floatArrayOf(
            0.35f, 0.59f, 0.11f, 0f, -10f,
            0.35f, 0.59f, 0.11f, 0f, -10f,
            0.35f, 0.59f, 0.11f, 0f, -10f,
            0f, 0f, 0f, 1f, 0f
        )
        FilterPreset.RETRO -> floatArrayOf(
            1.05f, 0.12f, 0.0f, 0f, 18f,
            0.02f, 0.96f, 0.06f, 0f, 10f,
            0.0f, 0.06f, 0.80f, 0f, 16f,
            0f, 0f, 0f, 1f, 0f
        )
        FilterPreset.COOL -> floatArrayOf(
            0.90f, 0f, 0.06f, 0f, -6f,
            0f, 1.02f, 0.06f, 0f, 2f,
            0.04f, 0.08f, 1.20f, 0f, 16f,
            0f, 0f, 0f, 1f, 0f
        )
        FilterPreset.WARM -> floatArrayOf(
            1.18f, 0.06f, 0f, 0f, 16f,
            0.04f, 1.06f, 0f, 0f, 8f,
            0f, 0f, 0.85f, 0f, -10f,
            0f, 0f, 0f, 1f, 0f
        )
        FilterPreset.CYBER -> floatArrayOf(
            1.16f, -0.10f, 0.14f, 0f, 10f,
            -0.06f, 1.04f, 0.12f, 0f, 4f,
            0.14f, 0.04f, 1.24f, 0f, 18f,
            0f, 0f, 0f, 1f, 0f
        )
        FilterPreset.SEPIA -> floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    }
}
