package com.example.model

import kotlin.math.PI
import kotlin.math.sin

/**
 * Entrance / exit animation offsets of an overlay layer.
 * Shared by the live preview (PreviewCanvas) and the exporter (OverlayFrameRenderer)
 * so both always produce exactly the same motion.
 */
data class AnimTransform(
    val alpha: Float = 1f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    // --- Extras used only by the newer transitions (see TransitionFx). All neutral by default. ---
    /** Extra horizontal-only squeeze (1 = none). Page Fold closes / opens the picture like a hinged page. */
    val squeezeX: Float = 1f,
    /** White light over the picture, 0..1 (Soft Flash, Glare II). */
    val flash: Float = 0f,
    /** Black shade over the picture, 0..1 (Black Fade, Page Fold shading). */
    val dim: Float = 0f,
    /** Glare strength 0..1 (0 = no glare) and where its diagonal band sits across the picture (0..1). */
    val glare: Float = 0f,
    val glarePos: Float = 0f,
    /** Ghost trail step as a fraction of the picture width (0 = no echo). Echo Shift. */
    val echo: Float = 0f,
    /**
     * Mix transition: how much of the NEIGHBOUR's picture is laid over this clip, 0..0.5. [mixNext] = the next clip's
     * first frame (outgoing side), [mixPrev] = the previous clip's last frame (incoming side). Both sides reach 0.5 at
     * the cut, so the two pictures dissolve into each other without zoom and without ever dipping to black.
     */
    val mixNext: Float = 0f,
    val mixPrev: Float = 0f,
    /**
     * Vertical Blur II strength 0..1 (0 = sharp). The renderers turn it into a vertical
     * directional blur plus a downward smear (see TransitionFx.VERTICAL_BLUR_*), sampling
     * with the picture's top edge stretched into streaks so the frame stays filled.
     */
    val verticalBlur: Float = 0f
) {
    /** Both motions at once (the outgoing clip's exit with the neighbour's entrance, or an animation with a transition). */
    fun combineWith(b: AnimTransform) = AnimTransform(
        alpha = alpha * b.alpha,
        scale = scale * b.scale,
        rotation = rotation + b.rotation,
        offsetX = offsetX + b.offsetX,
        offsetY = offsetY + b.offsetY,
        squeezeX = squeezeX * b.squeezeX,
        flash = maxOf(flash, b.flash),
        dim = maxOf(dim, b.dim),
        glare = maxOf(glare, b.glare),
        glarePos = if (b.glare > glare) b.glarePos else glarePos,
        echo = echo + b.echo,
        mixNext = maxOf(mixNext, b.mixNext),
        mixPrev = maxOf(mixPrev, b.mixPrev),
        verticalBlur = maxOf(verticalBlur, b.verticalBlur)
    )
}

fun computeAnimationTransform(
    animation: AnimationParams,
    localMs: Long,
    clipDurationMs: Long
): AnimTransform {
    // Entrance and exit each run on their OWN setting (duration / delay /
    // intensity): adjusting one can never move the other.
    val inS = animation.inSetting
    val outS = animation.outSetting
    if (animation.inType != AnimationType.NONE && localMs < inS.delayMs + inS.durationMs) {
        val p = easeProgress(
            ((localMs - inS.delayMs).toFloat() / inS.durationMs).coerceIn(0f, 1f), inS.easing
        )
        return applyAnimType(animation.inType, p, isOut = false, intensity = inS.intensity)
    }
    if (animation.outType != AnimationType.NONE) {
        // The exit window is the last (delay + duration) of the layer: it waits
        // out its delay fully visible, then leaves over its duration.
        val windowStart = clipDurationMs - outS.delayMs - outS.durationMs
        if (localMs > windowStart) {
            val elapsed = localMs - windowStart - outS.delayMs
            val raw = (elapsed.toFloat() / outS.durationMs).coerceIn(0f, 1f)
            val p = 1f - easeProgress(raw, outS.easing)
            return applyAnimType(animation.outType, p, isOut = true, intensity = outS.intensity)
        }
    }
    return AnimTransform()
}

/**
 * One animation at [progress] 0..1 — EXACTLY the motion the Animations gallery tile
 * shows (OptionGrid.demoMotion): slides travel the full frame, Bounce drops in from
 * above, Spin turns a full circle while growing from nothing, zooms start/end at the
 * gallery's scale. The gallery, the live preview and the exporter all read this one
 * function, so what the gallery shows is what the text (or clip / overlay) does.
 *
 * [isOut] needs no separate maths: an exit is the entrance played backwards (the
 * gallery's Out tab does the same), and computeAnimationTransform already feeds the
 * remaining fraction as [progress], so the layer leaves the way it came in.
 */
fun applyAnimType(
    type: AnimationType,
    progress: Float,
    isOut: Boolean,
    intensity: Float = 1f
): AnimTransform {
    val p = progress.coerceIn(0f, 1f)
    val left = 1f - p
    // Intensity 1 is the gallery motion exactly; 0 removes the travel, 2 doubles it.
    val k = intensity.coerceIn(0f, 2f)
    val fadeAlpha = (1f - left * k).coerceIn(0f, 1f)
    return when (type) {
        AnimationType.NONE -> AnimTransform()
        AnimationType.FADE -> AnimTransform(alpha = fadeAlpha)
        AnimationType.SLIDE_LEFT -> AnimTransform(offsetX = left * k)
        AnimationType.SLIDE_RIGHT -> AnimTransform(offsetX = -left * k)
        AnimationType.SLIDE_UP -> AnimTransform(offsetY = left * k)
        AnimationType.SLIDE_DOWN -> AnimTransform(offsetY = -left * k)
        AnimationType.ZOOM_IN -> AnimTransform(scale = 1f - 0.7f * left * k, alpha = fadeAlpha)
        AnimationType.ZOOM_OUT -> AnimTransform(scale = 1f + 0.7f * left * k, alpha = fadeAlpha)
        AnimationType.SPIN -> AnimTransform(
            rotation = 360f * left * k,
            scale = (1f - left * k).coerceAtLeast(0f)
        )
        AnimationType.BOUNCE -> AnimTransform(
            offsetY = -left * k * kotlin.math.abs(kotlin.math.cos(p * 9.4f))
        )
        // Identity: the bar, separator and clipped text move inside the text
        // renderer (CinematicBarReveal), never the whole layer. Typewriter
        // likewise reveals letters inside the text renderer.
        AnimationType.BAR_REVEAL, AnimationType.TYPEWRITER -> AnimTransform()
    }
}

/**
 * In-animation progress (0..1) when [animation]'s entrance is BAR_REVEAL, else
 * null. 1 = finished (the normal look, held). Preview and export both feed
 * this to CinematicBarReveal.stateAtProgress, so the staging cannot drift.
 * BAR_REVEAL as an OUT animation is the identity transform above (the
 * reference has no out animation); only the entrance is staged.
 */
fun barRevealProgress(animation: AnimationParams, localMs: Long): Float? {
    if (animation.inType != AnimationType.BAR_REVEAL) return null
    val s = animation.inSetting
    return easeProgress(
        ((localMs - s.delayMs).toFloat() / s.durationMs).coerceIn(0f, 1f), s.easing
    )
}

/** [progress] 0..1 shaped by an easing name (unknown = linear). */
fun easeProgress(progress: Float, easing: String): Float {
    val p = progress.coerceIn(0f, 1f)
    return when (easing) {
        "EASE_IN" -> p * p
        "EASE_OUT" -> 1f - (1f - p) * (1f - p)
        "EASE_IN_OUT" -> p * p * (3f - 2f * p)
        else -> p
    }
}

/**
 * Visible-letter fraction 0..1 when [animation] is TYPEWRITER (entrance
 * reveals, exit hides), else null. Preview and export both read this, so the
 * same letters show in both. 1 = the whole text, held.
 */
fun typewriterProgress(
    animation: AnimationParams,
    localMs: Long,
    clipDurationMs: Long
): Float? {
    if (animation.inType == AnimationType.TYPEWRITER) {
        val s = animation.inSetting
        if (localMs < s.delayMs + s.durationMs) {
            return easeProgress(
                ((localMs - s.delayMs).toFloat() / s.durationMs).coerceIn(0f, 1f), s.easing
            )
        }
    }
    if (animation.outType == AnimationType.TYPEWRITER) {
        val s = animation.outSetting
        val windowStart = clipDurationMs - s.delayMs - s.durationMs
        if (localMs > windowStart) {
            val raw = ((localMs - windowStart - s.delayMs).toFloat() / s.durationMs)
                .coerceIn(0f, 1f)
            return 1f - easeProgress(raw, s.easing)
        }
    }
    return if (animation.inType == AnimationType.TYPEWRITER ||
        animation.outType == AnimationType.TYPEWRITER
    ) 1f else null
}

/** Letters visible at typewriter [progress] of a [length]-letter text (preview = export). */
fun typewriterVisibleChars(progress: Float, length: Int): Int {
    if (length <= 0) return 0
    val p = progress.coerceIn(0f, 1f)
    return kotlin.math.ceil(p * length).toInt().coerceIn(0, length)
}
