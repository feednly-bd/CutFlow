package com.example.model

/**
 * The newer transitions: Mix, Soft Flash, Black Fade, Glare II, Zoom Swipe, Pull Out, Echo Shift, Page Fold,
 * Vertical Blur II.
 *
 * Same contract as the older ones (see [ClipTransition]): the cut is the centre of the transition, the last half of
 * the outgoing clip plays the "out" side, the first half of the next clip the "in" side. [progress] is 1 at the
 * far end of the window (clip fully normal) and 0 at the cut. Both sides of a cut reach the SAME look at the cut
 * (white for Soft Flash, black for Black Fade, ...), so the switch between the two pictures is hidden.
 *
 * Preview (PreviewCanvas) and exporter (ClipComposeEffect) both read the resulting [AnimTransform], so they match.
 */
object TransitionFx {
    private val NEW = setOf(
        TransitionType.MIX, TransitionType.SOFT_FLASH, TransitionType.BLACK_FADE, TransitionType.GLARE_II,
        TransitionType.ZOOM_SWIPE, TransitionType.PULL_OUT, TransitionType.ECHO_SHIFT, TransitionType.PAGE_FOLD,
        TransitionType.VERTICAL_BLUR_II
    )

    fun handles(type: TransitionType) = type in NEW

    /** Widest ghost trail step (fraction of picture width) Echo Shift uses. */
    const val ECHO_MAX = 0.10f

    /**
     * Vertical Blur II, measured frame by frame from the reference video (720x900, 30 fps):
     * the transition runs about 1500 ms centred on the cut (750 ms each side). The vertical
     * blur grows with inv^2 to a Gaussian sigma of 4.5 % of the picture height at the cut,
     * while the picture smears downward by up to 27 % of its height (shift = 0.27 * inv^3,
     * i.e. 0.27 * amount^1.5 since amount = inv^2). Both sides reach the same blur and the
     * same shift at the cut, then the incoming picture rises back and sharpens. Preview
     * (TransitionPreview.verticalBlurSmear) and exporter (ClipGlEffects) use these exact
     * numbers, the same 17 Gaussian taps and the same top-edge clamping.
     */
    const val VERTICAL_BLUR_MAX_SIGMA = 0.045f
    const val VERTICAL_BLUR_MAX_SHIFT = 0.27f

    /** Downward smear (fraction of picture height) for a Vertical Blur II [amount] 0..1. */
    fun verticalBlurShift(amount: Float): Float {
        val a = amount.coerceIn(0f, 1f)
        return VERTICAL_BLUR_MAX_SHIFT * a * kotlin.math.sqrt(a)
    }

    private fun smooth(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    fun apply(type: TransitionType, progress: Float, isOut: Boolean): AnimTransform {
        val p = progress.coerceIn(0f, 1f)
        val inv = 1f - p                 // 0 far from the cut .. 1 at the cut
        val e = inv * inv                // eases: out speeds up towards the cut, in slows down away from it
        val dir = if (isOut) -1f else 1f
        return when (type) {
            // True cross-dissolve: no zoom, no dip to black. The clip itself stays solid while the neighbour's
            // picture (next clip's first frame / previous clip's last frame) is laid over it, 0 -> 50 % at the cut.
            // Both sides are 50 / 50 at the cut, so the old picture melts away while the new one comes in.
            TransitionType.MIX -> {
                val w = 0.5f * smooth(inv)
                if (isOut) AnimTransform(mixNext = w) else AnimTransform(mixPrev = w)
            }
            // White light swells to full white at the cut, then melts away into the next clip.
            TransitionType.SOFT_FLASH -> AnimTransform(flash = smooth(inv), scale = 1f + 0.03f * inv)
            // Dips to pure black at the cut (the picture itself stays solid, so the canvas background never shows).
            TransitionType.BLACK_FADE -> AnimTransform(dim = smooth(inv))
            // A bright diagonal band sweeps across the picture while the light builds at the cut.
            TransitionType.GLARE_II -> {
                val u = if (isOut) 0.5f * inv else 0.5f + 0.5f * p
                AnimTransform(
                    flash = 0.9f * e, scale = 1f + 0.04f * inv,
                    glare = 1f, glarePos = -0.3f + 1.6f * u
                )
            }
            // Zoom in while swiping off to the side; the next clip swipes in from the other side and settles.
            TransitionType.ZOOM_SWIPE -> AnimTransform(
                alpha = 1f - inv * inv * inv, scale = 1f + 0.45f * e, offsetX = dir * 0.6f * e
            )
            // The outgoing picture is pulled away: it shrinks, drops and tilts; the next one rises from behind.
            TransitionType.PULL_OUT ->
                if (isOut) AnimTransform(alpha = 1f - inv * inv, scale = 1f - 0.5f * e, offsetY = 0.35f * e, rotation = -8f * e)
                else AnimTransform(alpha = p, scale = 1f - 0.2f * e, offsetY = -0.08f * e)
            // A fast shift to the left that leaves fading ghost copies behind it.
            TransitionType.ECHO_SHIFT -> AnimTransform(
                alpha = 1f - inv * inv * inv, offsetX = dir * 0.35f * e, echo = ECHO_MAX * inv
            )
            // Hinged on the left edge: the page folds shut with a deepening shadow, then opens the same way.
            TransitionType.PAGE_FOLD -> {
                val sq = (1f - smooth(inv)).coerceAtLeast(0.001f)
                AnimTransform(squeezeX = sq, offsetX = (sq - 1f) / 2f, dim = 0.55f * smooth(inv))
            }
            // The picture smears downward into vertical streaks, hardest at the cut; the next
            // picture starts with the same streaks and the same downward shift, then rises
            // back into place as it sharpens. Alpha stays 1: the blur itself hides the cut.
            TransitionType.VERTICAL_BLUR_II -> AnimTransform(verticalBlur = inv * inv)
            else -> AnimTransform()
        }
    }
}
