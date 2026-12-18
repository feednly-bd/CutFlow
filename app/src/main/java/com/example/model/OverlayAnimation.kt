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
    val offsetY: Float = 0f
)

fun computeAnimationTransform(
    animation: AnimationParams,
    localMs: Long,
    clipDurationMs: Long
): AnimTransform {
    val dur = animation.durationMs.coerceAtLeast(100L)
    var res = AnimTransform()
    if (animation.inType != AnimationType.NONE && localMs < dur) {
        val p = (localMs.toFloat() / dur).coerceIn(0f, 1f)
        res = applyAnimType(animation.inType, p, isOut = false)
    } else if (animation.outType != AnimationType.NONE && localMs > (clipDurationMs - dur)) {
        val rem = (clipDurationMs - localMs).coerceAtLeast(0L)
        val p = (rem.toFloat() / dur).coerceIn(0f, 1f)
        res = applyAnimType(animation.outType, p, isOut = true)
    }
    return res
}

fun applyAnimType(type: AnimationType, progress: Float, isOut: Boolean): AnimTransform {
    val inv = 1f - progress
    return when (type) {
        AnimationType.NONE -> AnimTransform()
        AnimationType.FADE -> AnimTransform(alpha = progress)
        AnimationType.SLIDE_UP -> AnimTransform(offsetY = if (isOut) -inv * 0.5f else inv * 0.5f, alpha = progress)
        AnimationType.SLIDE_DOWN -> AnimTransform(offsetY = if (isOut) inv * 0.5f else -inv * 0.5f, alpha = progress)
        AnimationType.SLIDE_LEFT -> AnimTransform(offsetX = if (isOut) -inv * 0.6f else inv * 0.6f, alpha = progress)
        AnimationType.SLIDE_RIGHT -> AnimTransform(offsetX = if (isOut) inv * 0.6f else -inv * 0.6f, alpha = progress)
        AnimationType.ZOOM_IN -> AnimTransform(scale = 0.4f + 0.6f * progress, alpha = progress)
        AnimationType.ZOOM_OUT -> AnimTransform(scale = 1.6f - 0.6f * progress, alpha = progress)
        AnimationType.SPIN -> AnimTransform(rotation = -360f * inv, scale = 0.5f + 0.5f * progress, alpha = progress)
        AnimationType.BOUNCE -> {
            val bounce = 1f + 0.18f * sin(progress * PI).toFloat()
            AnimTransform(scale = progress * bounce, alpha = progress)
        }
    }
}
