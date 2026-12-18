package com.example.data

import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.text.font.FontFamily
import com.example.model.EnhanceParams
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

    val stickers: List<StickerAsset> = listOf(
        StickerAsset("rec", "● REC", "REC Badge", "Studio"),
        StickerAsset("live", "LIVE", "Live Pill", "Studio"),
        StickerAsset("hd", "4K UHD", "4K Stamp", "Studio"),
        StickerAsset("fire", "🔥", "Fire", "Reactions"),
        StickerAsset("spark", "✨", "Sparkles", "Reactions"),
        StickerAsset("heart", "❤️", "Heart", "Reactions"),
        StickerAsset("star", "⭐", "Star", "Reactions"),
        StickerAsset("clap", "👏", "Applause", "Reactions"),
        StickerAsset("boom", "💥", "Impact", "Motion"),
        StickerAsset("bolt", "⚡", "Energy", "Motion"),
        StickerAsset("arrow_r", "➜", "Arrow", "Motion"),
        StickerAsset("play", "▶", "Play", "Motion"),
        StickerAsset("cam", "🎬", "Clapper", "Cinema"),
        StickerAsset("music", "🎵", "Music Note", "Cinema"),
        StickerAsset("crown", "👑", "Crown", "Cinema"),
        StickerAsset("sub", "SUBSCRIBE", "Subscribe", "Social")
    )

    fun buildComposeColorMatrix(
        filter: FilterPreset,
        filterIntensity: Float,
        enhance: EnhanceParams
    ): ColorMatrix {
        val result = ColorMatrix()

        // 1. Saturation
        val sat = (1f + enhance.saturation).coerceIn(0f, 2.2f)
        val satMatrix = ColorMatrix().apply { setToSaturation(sat) }
        result.timesAssign(satMatrix)

        // 2. Contrast + Brightness + Exposure
        val c = (1f + enhance.contrast).coerceIn(0.2f, 2.2f)
        val bOffset = (enhance.brightness * 90f) + (enhance.exposure * 70f)
        val translate = 128f * (1f - c) + bOffset
        val tempR = enhance.temperature * 28f
        val tempB = -enhance.temperature * 28f
        val bcMatrix = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, translate + tempR,
                0f, c, 0f, 0f, translate,
                0f, 0f, c, 0f, translate + tempB,
                0f, 0f, 0f, 1f, 0f
            )
        )
        result.timesAssign(bcMatrix)

        // 3. Preset Filter blended by filterIntensity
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
