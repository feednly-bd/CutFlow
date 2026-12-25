package com.example.model

import kotlin.math.roundToLong

/**
 * The Speed slider sets ONE speed for the whole layer. It never creates a keyframe: the existing
 * keyframes are kept, moved so that each stays on the same source frame, and their stored speed is
 * cleared so the layer's speed applies.
 */
object SpeedChange {
    fun keyframes(base: LayerTransform, keyframes: List<Keyframe>, speed: Float): List<Keyframe> =
        keyframes.filterNot { SpeedCurves.isCurveKeyframe(it) }.map {
            it.copy(
                timeMs = (KeyframeEngine.mediaOffsetMs(base, keyframes, it.timeMs) / speed.toDouble()).roundToLong(),
                transform = it.transform.copy(speed = 0f)
            )
        }

    fun apply(clip: MediaClip, speed: Float) = clip.copy(
        speed = speed, speedCurve = null, keyframes = keyframes(clip.baseTransform(), clip.keyframes, speed)
    )

    fun apply(layer: PipLayer, speed: Float) =
        layer.copy(speed = speed, keyframes = keyframes(layer.baseTransform(), layer.keyframes, speed))

    fun apply(layer: AudioLayer, speed: Float) =
        layer.copy(speed = speed, keyframes = keyframes(layer.baseTransform(), layer.keyframes, speed))

    /** Where the source frame at [localMs] (old timing) sits after the layer plays at [speed]. */
    fun localMs(base: LayerTransform, keyframes: List<Keyframe>, localMs: Long, speed: Float): Long =
        (KeyframeEngine.mediaOffsetMs(base, keyframes, localMs) / speed.toDouble()).roundToLong()
}
