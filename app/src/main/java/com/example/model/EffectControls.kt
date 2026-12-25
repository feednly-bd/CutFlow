package com.example.model

/** The adjustable knobs an effect can offer. Power / Speed / Blend are common; Size is effect-specific. */
enum class EffectKnob { POWER, SPEED, SIZE, BLEND }

data class EffectControl(
    val knob: EffectKnob,
    val label: String,
    val min: Float,
    val max: Float,
    val default: Float
)

private val POWER = EffectControl(EffectKnob.POWER, "Power", 0.1f, 1f, 0.7f)
private val SPEED = EffectControl(EffectKnob.SPEED, "Speed", 0.25f, 3f, 1f)
private val BLEND = EffectControl(EffectKnob.BLEND, "Blend", 0f, 1f, 1f)
private fun size(label: String) = EffectControl(EffectKnob.SIZE, label, 0.5f, 2f, 1f)

/** What the effect's own "Size" slider is called, per shader mode (see EffectShader.modeOf). Null = no such knob. */
private fun sizeLabel(mode: Int): String? = when (mode) {
    1 -> "Pulse Rate"
    2 -> "Wave Size"
    3 -> "Spread"
    4 -> "Block Size"
    5 -> null // Shiny Billboard: a fixed stage scene
    6 -> "Grain Size"
    7 -> "Twist"
    8 -> "Block Size"
    9 -> "Split Distance"
    10 -> "Color Shift"
    11 -> "Grain"
    12 -> "Glow Radius"
    13 -> "Block Size"
    14 -> "Segments"
    15 -> "Flash Rate"
    16 -> "Leak Size"
    17 -> "Distortion"
    18 -> "Wave Size"
    19 -> "Beat Rate"
    20 -> "Flake Size"
    21 -> "Shake Rate"
    22 -> "Scanlines"
    23 -> "Sway"
    24 -> "Zoom Length"
    25 -> "Line Width"
    26 -> "Color Spread"
    else -> null
}

/**
 * The complete set of start values of ONE effect (Power, Speed, Size, Blend). A downloaded effect carries its own
 * original values; applying it writes all four, so nothing is inherited from the app's defaults or from whatever
 * effect was used before.
 */
data class EffectKnobs(
    val power: Float = 0.7f,
    val speed: Float = 1f,
    val size: Float = 1f,
    val blend: Float = 1f
) {
    fun clamped() = EffectKnobs(power.coerceIn(0.1f, 1f), speed.coerceIn(0.25f, 3f), size.coerceIn(0.5f, 2f), blend.coerceIn(0f, 1f))
}

/** The sliders to show for [effect], in display order: Power, Speed, the effect's own knob, Blend. */
fun effectControls(effect: VideoEffectPreset, ref: String = ""): List<EffectControl> {
    if (effect == VideoEffectPreset.NONE) return emptyList()
    val mode = EffectShader.modeOf(effect)
    if (mode == 0) return listOf(POWER) // older non-shader presets: power only
    // A downloaded shader effect always has the four sliders; its Size slider carries the name its creator gave it.
    val own = if (effect == VideoEffectPreset.CUSTOM) CustomEffects.sizeLabel(ref) else sizeLabel(mode)
    return listOfNotNull(POWER, SPEED, own?.let { size(it) }) // Opacity (blend) lives in the clip toolbar, keyframe-linked
}
