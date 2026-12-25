package com.example.model

import kotlin.math.max
import kotlin.math.min

/**
 * Cinematic Bar ("| CINEMATIC") — exact staged reveal.
 *
 * Reference measurement (720x1280, 3067 ms, ~30 fps):
 *  - 0..370 ms: dark-red gradient bar expands from left to right.
 *  - From 370 ms: the white "|" separator is visible and stays still.
 *  - 460..1320 ms: "CINEMATIC" slides left-to-right, clipped inside the bar,
 *    so the right-hand letters become visible first.
 *  - 1320..3067 ms: everything holds still. There is no out animation.
 *
 * This file is intentionally dependency-free (no Compose / Android Canvas /
 * GL types), so preview, export and the picker-tile demo can all read the
 * same numbers. That keeps the Preview = Export rule intact.
 *
 * Implemented in-app: AnimationType.BAR_REVEAL (identity transform in
 * OverlayAnimation), gradient fields on TextLayer, FontTemplate
 * anim.in="BAR_REVEAL" + bg.gradientMid/gradientEnd, and staged drawing in
 * both TextLayerContent (preview) and OverlayFrameRenderer (export), which
 * both read [stateAtProgress] / [splitSeparator] from here.
 *
 * Font Template JSON (catalog upload body; "style" is what the app parses):
 * font jakarta / size 35 / SQUARE / left / padding 14 are kept from the
 * earlier delivered template because they reproduce the measured bar height
 * (line 26 + 2*(4+14/2) = 48 units = 128 px on the 720-wide reference);
 * bg.opacity is 1 because the per-stop alphas (0.93/0.87/0.77) are baked
 * into the gradient colours when the template is applied.
 *
 *     { "id": "cinematic_bar", "kind": "fonttemplate",
 *       "title": "Cinematic Bar", "category": "Style",
 *       "style": {
 *         "font": "jakarta", "color": "#FFFFFF",
 *         "bold": true, "italic": false, "underline": false,
 *         "size": 35, "align": "left",
 *         "bg": { "style": "SQUARE", "color": "#800820",
 *                 "gradientMid": "#691226", "gradientEnd": "#342630",
 *                 "opacity": 1, "padding": 14, "corner": 0 },
 *         "shadow": null,
 *         "anim": { "in": "BAR_REVEAL", "out": "NONE", "durationMs": 1320 },
 *         "sample": "| CINEMATIC" } }
 */
object CinematicBarReveal {

    /** In-animation length that reproduces the reference timing 1:1. */
    const val DEFAULT_DURATION_MS: Long = 1320L

    /** Bar expansion: 0..370 ms of the 1320 ms in-animation. */
    const val BAR_END_PROGRESS: Float = 370f / 1320f

    /** Separator appears the moment the bar finishes expanding. */
    const val SEPARATOR_AT_PROGRESS: Float = BAR_END_PROGRESS

    /** Text slide: 460..1320 ms of the 1320 ms in-animation. */
    const val TEXT_START_PROGRESS: Float = 460f / 1320f
    const val TEXT_END_PROGRESS: Float = 1f

    // ---- Reference geometry, as fractions of the 720x1280 canvas ----
    const val BAR_LEFT_FRACTION: Float = 60f / 720f
    const val BAR_RIGHT_FRACTION: Float = 660f / 720f
    const val BAR_TOP_FRACTION: Float = 564f / 1280f
    const val BAR_BOTTOM_FRACTION: Float = 692f / 1280f

    // ---- Separator / text geometry, as fractions of the final bar ----
    const val SEPARATOR_LEFT_FRACTION: Float = (94f - 60f) / 600f
    const val SEPARATOR_RIGHT_FRACTION: Float = (106f - 60f) / 600f
    const val SEPARATOR_TOP_FRACTION: Float = (588f - 564f) / 128f
    const val SEPARATOR_BOTTOM_FRACTION: Float = (668f - 564f) / 128f
    const val TEXT_LEFT_FRACTION: Float = (155f - 60f) / 600f
    const val TEXT_RIGHT_FRACTION: Float = (655f - 60f) / 600f

    // ---- Bar gradient (left -> middle -> right), alpha included ----
    // #800820 at alpha ~0.93, #691226 at ~0.87, #342630 at ~0.77.
    val BAR_GRADIENT_START_ARGB: Int = 0xED800820L.toInt()
    val BAR_GRADIENT_MID_ARGB: Int = 0xDE691226L.toInt()
    val BAR_GRADIENT_END_ARGB: Int = 0xC4342630L.toInt()

    /** Gradient stop positions matching the three colours above. */
    val BAR_GRADIENT_STOPS: FloatArray = floatArrayOf(0f, 0.5f, 1f)

    /**
     * One frame of the animation.
     *
     * @property barWidthFraction visible bar width / final bar width (0..1).
     * @property separatorAlpha alpha of the "|" separator (0 or 1).
     * @property textProgress eased text-slide progress (0..1); 0 = text fully
     *   hidden behind the bar's left edge, 1 = text in its final position.
     * @property clipTextToBar true while the animation is running; the text
     *   must be clipped to the full final bar rectangle. At progress 1 the
     *   state is the normal, finished look.
     */
    data class State(
        val barWidthFraction: Float,
        val separatorAlpha: Float,
        val textProgress: Float,
        val clipTextToBar: Boolean,
    ) {
        /**
         * Horizontal offset (px) to add to the text's final left position.
         *
         * At textProgress 0 the text's right edge sits exactly at the bar's
         * left edge, so clipping hides it completely; as progress grows the
         * right-hand letters enter first, exactly as in the reference.
         */
        fun textOffsetPx(barLeftPx: Float, finalTextLeftPx: Float, textWidthPx: Float): Float {
            val startOffsetPx = barLeftPx - (finalTextLeftPx + textWidthPx)
            return startOffsetPx * (1f - textProgress)
        }

        /** Visible bar right edge (px) for a bar starting at [barLeftPx]. */
        fun barRightPx(barLeftPx: Float, finalBarWidthPx: Float): Float =
            barLeftPx + finalBarWidthPx * barWidthFraction
    }

    /** State at in-animation [progress] (0 = start, 1 = finished). */
    fun stateAtProgress(progress: Float): State {
        val p = progress.coerceIn(0f, 1f)

        val barWidthFraction = smoothstep(p / BAR_END_PROGRESS)
        val separatorAlpha = if (p >= SEPARATOR_AT_PROGRESS) 1f else 0f
        val textProgress = smoothstep(
            (p - TEXT_START_PROGRESS) / (TEXT_END_PROGRESS - TEXT_START_PROGRESS)
        )

        return State(
            barWidthFraction = barWidthFraction,
            separatorAlpha = separatorAlpha,
            textProgress = textProgress,
            clipTextToBar = p < 1f,
        )
    }

    /**
     * State [elapsedMs] after the layer starts, for an in-animation of
     * [durationMs]. With the default 1320 ms this reproduces the reference
     * timings exactly (bar 0..370 ms, separator from 370 ms, text
     * 460..1320 ms, then hold). A different duration scales every stage
     * proportionally.
     */
    fun stateAtTimeMs(elapsedMs: Long, durationMs: Long = DEFAULT_DURATION_MS): State {
        if (durationMs <= 0L) return stateAtProgress(1f)
        val progress = elapsedMs.toFloat() / durationMs.toFloat()
        return stateAtProgress(progress)
    }


    /**
     * Splits a leading "|" separator off [text] for the staged draw.
     * Returns (prefix, rest) where prefix is everything up to and including
     * the "|" plus any spaces after it (measure it to place [rest] exactly
     * where the unsplit text would put it), or (null, text) when there is no
     * leading separator / the text has several lines — then the whole text
     * slides clipped instead.
     */
    fun splitSeparator(text: String): Pair<String?, String> {
        if (text.contains('\n')) return null to text
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("|")) return null to text
        val lead = text.length - trimmed.length
        var end = lead + 1
        while (end < text.length && text[end] == ' ') end++
        if (end >= text.length) return null to text
        return text.substring(0, end) to text.substring(end)
    }

    /** [argb] with its own alpha scaled by [opacity] (the bg opacity slider). */
    fun withOpacity(argb: Int, opacity: Float): Int {
        val a = ((argb ushr 24) and 0xFF) / 255f * opacity.coerceIn(0f, 1f)
        return ((a * 255f + 0.5f).toInt() shl 24) or (argb and 0x00FFFFFF)
    }

    /** smooth(x) = x^2 * (3 - 2x), with x clamped to 0..1. */
    private fun smoothstep(x: Float): Float {
        val t = min(1f, max(0f, x))
        return t * t * (3f - 2f * t)
    }
}
