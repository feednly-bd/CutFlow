package com.example.model

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * iPhone-Photos-style Adjust values. Every value is on the same -100..100 scale (0 = neutral), except
 * Sharpness / Definition / Noise Reduction / Vignette, which are 0..100 here too but only go one way
 * (the iPhone slider for them also starts at 0).
 *
 * [autoIntensity] is the strength of the Auto adjustment (0 = Auto off). The values Auto computes are
 * added by the pipeline on top of the manual values (Step 5), so the user can still change every option.
 */
@Serializable
data class AdjustParams(
    val autoIntensity: Float = 0f,
    val exposure: Float = 0f,
    val brilliance: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val contrast: Float = 0f,
    val brightness: Float = 0f,
    val blackPoint: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val sharpness: Float = 0f,
    val definition: Float = 0f,
    val noiseReduction: Float = 0f,
    val vignette: Float = 0f,
    /**
     * What Auto worked out for this clip (the values it would set at 100 %). They are stored with the project so
     * preview and export never re-analyse the video: Auto is just "these values, scaled by [autoIntensity]".
     */
    val autoExposure: Float = 0f,
    val autoBrilliance: Float = 0f,
    val autoHighlights: Float = 0f,
    val autoShadows: Float = 0f,
    val autoContrast: Float = 0f,
    val autoBrightness: Float = 0f,
    val autoBlackPoint: Float = 0f,
    val autoSaturation: Float = 0f,
    val autoVibrance: Float = 0f,
    val autoWarmth: Float = 0f,
    val autoTint: Float = 0f
) {
    /**
     * The values the pipeline really uses: the manual values plus Auto's values scaled by the Auto intensity.
     * Preview and export both read THIS, so they always agree and the user can still move every option by hand.
     */
    fun effective(): AdjustParams {
        val k = (autoIntensity / 100f).coerceIn(0f, 1f)
        if (k <= 0f) return this
        fun mix(manual: Float, auto: Float) = (manual + auto * k).coerceIn(-100f, 100f)
        return copy(
            exposure = mix(exposure, autoExposure),
            brilliance = mix(brilliance, autoBrilliance),
            highlights = mix(highlights, autoHighlights),
            shadows = mix(shadows, autoShadows),
            contrast = mix(contrast, autoContrast),
            brightness = mix(brightness, autoBrightness),
            blackPoint = mix(blackPoint, autoBlackPoint),
            saturation = mix(saturation, autoSaturation),
            vibrance = mix(vibrance, autoVibrance),
            warmth = mix(warmth, autoWarmth),
            tint = mix(tint, autoTint)
        )
    }

    /** Interpolated values toward [o] (keyframed Adjust). */
    fun lerpTo(o: AdjustParams, p: Float): AdjustParams {
        fun l(a: Float, b: Float) = a + (b - a) * p
        return copy(
            autoIntensity = l(autoIntensity, o.autoIntensity), exposure = l(exposure, o.exposure),
            brilliance = l(brilliance, o.brilliance), highlights = l(highlights, o.highlights),
            shadows = l(shadows, o.shadows), contrast = l(contrast, o.contrast),
            brightness = l(brightness, o.brightness), blackPoint = l(blackPoint, o.blackPoint),
            saturation = l(saturation, o.saturation), vibrance = l(vibrance, o.vibrance),
            warmth = l(warmth, o.warmth), tint = l(tint, o.tint),
            sharpness = l(sharpness, o.sharpness), definition = l(definition, o.definition),
            noiseReduction = l(noiseReduction, o.noiseReduction), vignette = l(vignette, o.vignette)
        )
    }

    /** Stores Auto's result (run once per press of Auto) and switches it on at full strength. */
    fun withAuto(a: AdjustParams, intensity: Float = 100f): AdjustParams = copy(
        autoIntensity = intensity,
        autoExposure = a.exposure, autoBrilliance = a.brilliance, autoHighlights = a.highlights,
        autoShadows = a.shadows, autoContrast = a.contrast, autoBrightness = a.brightness,
        autoBlackPoint = a.blackPoint, autoSaturation = a.saturation, autoVibrance = a.vibrance,
        autoWarmth = a.warmth, autoTint = a.tint
    )

    /** True once Auto has analysed the picture (its values are stored, whatever the intensity is now). */
    val hasAutoValues: Boolean
        get() = listOf(
            autoExposure, autoBrilliance, autoHighlights, autoShadows, autoContrast, autoBrightness,
            autoBlackPoint, autoSaturation, autoVibrance, autoWarmth, autoTint
        ).any { abs(it) >= 0.5f }

    private fun clearAuto(): AdjustParams = copy(
        autoIntensity = 0f, autoExposure = 0f, autoBrilliance = 0f, autoHighlights = 0f, autoShadows = 0f,
        autoContrast = 0f, autoBrightness = 0f, autoBlackPoint = 0f, autoSaturation = 0f, autoVibrance = 0f,
        autoWarmth = 0f, autoTint = 0f
    )

    fun valueOf(option: AdjustOption): Float = when (option) {
        AdjustOption.AUTO -> autoIntensity
        AdjustOption.EXPOSURE -> exposure
        AdjustOption.BRILLIANCE -> brilliance
        AdjustOption.HIGHLIGHTS -> highlights
        AdjustOption.SHADOWS -> shadows
        AdjustOption.CONTRAST -> contrast
        AdjustOption.BRIGHTNESS -> brightness
        AdjustOption.BLACK_POINT -> blackPoint
        AdjustOption.SATURATION -> saturation
        AdjustOption.VIBRANCE -> vibrance
        AdjustOption.WARMTH -> warmth
        AdjustOption.TINT -> tint
        AdjustOption.SHARPNESS -> sharpness
        AdjustOption.DEFINITION -> definition
        AdjustOption.NOISE_REDUCTION -> noiseReduction
        AdjustOption.VIGNETTE -> vignette
    }

    fun with(option: AdjustOption, v: Float): AdjustParams {
        val x = v.coerceIn(option.min, option.max)
        return when (option) {
            AdjustOption.AUTO -> copy(autoIntensity = x)
            AdjustOption.EXPOSURE -> copy(exposure = x)
            AdjustOption.BRILLIANCE -> copy(brilliance = x)
            AdjustOption.HIGHLIGHTS -> copy(highlights = x)
            AdjustOption.SHADOWS -> copy(shadows = x)
            AdjustOption.CONTRAST -> copy(contrast = x)
            AdjustOption.BRIGHTNESS -> copy(brightness = x)
            AdjustOption.BLACK_POINT -> copy(blackPoint = x)
            AdjustOption.SATURATION -> copy(saturation = x)
            AdjustOption.VIBRANCE -> copy(vibrance = x)
            AdjustOption.WARMTH -> copy(warmth = x)
            AdjustOption.TINT -> copy(tint = x)
            AdjustOption.SHARPNESS -> copy(sharpness = x)
            AdjustOption.DEFINITION -> copy(definition = x)
            AdjustOption.NOISE_REDUCTION -> copy(noiseReduction = x)
            AdjustOption.VIGNETTE -> copy(vignette = x)
        }
    }

    fun reset(option: AdjustOption): AdjustParams = if (option == AdjustOption.AUTO) clearAuto() else with(option, 0f)

    fun isChanged(option: AdjustOption): Boolean = abs(valueOf(option)) >= 0.5f

    val isDefault: Boolean get() = AdjustOption.entries.none { isChanged(it) }

    /** True when the pipeline has nothing to do for these values (no shader pass needed at all). */
    val isNeutral: Boolean
        get() = effective().let { e -> AdjustOption.entries.none { it != AdjustOption.AUTO && abs(e.valueOf(it)) >= 0.5f } }

    /** How many options differ from neutral. */
    val changedCount: Int get() = AdjustOption.entries.count { isChanged(it) }
}

/** The 16 entries of the Adjust list (Auto + the 15 adjustments), in the on-screen order. */
enum class AdjustOption(val label: String, val min: Float, val max: Float, val group: AdjustGroup) {
    AUTO("Auto", 0f, 100f, AdjustGroup.AUTO),
    EXPOSURE("Exposure", -100f, 100f, AdjustGroup.LIGHT),
    BRILLIANCE("Brilliance", -100f, 100f, AdjustGroup.LIGHT),
    HIGHLIGHTS("Highlights", -100f, 100f, AdjustGroup.LIGHT),
    SHADOWS("Shadows", -100f, 100f, AdjustGroup.LIGHT),
    CONTRAST("Contrast", -100f, 100f, AdjustGroup.LIGHT),
    BRIGHTNESS("Brightness", -100f, 100f, AdjustGroup.LIGHT),
    BLACK_POINT("Black Point", -100f, 100f, AdjustGroup.LIGHT),
    SATURATION("Saturation", -100f, 100f, AdjustGroup.COLOR),
    VIBRANCE("Vibrance", -100f, 100f, AdjustGroup.COLOR),
    WARMTH("Warmth", -100f, 100f, AdjustGroup.COLOR),
    TINT("Tint", -100f, 100f, AdjustGroup.COLOR),
    SHARPNESS("Sharpness", 0f, 100f, AdjustGroup.DETAIL),
    DEFINITION("Definition", 0f, 100f, AdjustGroup.DETAIL),
    NOISE_REDUCTION("Noise Reduction", 0f, 100f, AdjustGroup.DETAIL),
    VIGNETTE("Vignette", -100f, 100f, AdjustGroup.DETAIL);
}

enum class AdjustGroup { AUTO, LIGHT, COLOR, DETAIL }
