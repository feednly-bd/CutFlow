package com.example.model

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Animatable visual state of an overlay layer (PIP image/video, Text, Sticker).
 * Every property here can be keyframed on the timeline.
 */
@Serializable
data class LayerTransform(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val rotationZ: Float = 0f,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val opacity: Float = 1f,
    /** Volume 0..2. Negative = "not stored" (not set): the layer's own volume is used. */
    val volume: Float = -1f,
    /** Playback speed 0.25..4. 0 = "not stored" (not set): the layer's own speed is used. */
    val speed: Float = 0f,
    /**
     * Mask look at this moment (position, turn, size, feather, 3D). Only those animated fields are read from it; the
     * shape and hide inside / outside stay the layer's own. null = "not stored": the layer's own mask is used.
     */
    val mask: MaskParams? = null
)

/** The animated part of a mask: where it is, how it is turned / sized and how soft its edge is. */
fun MaskParams.withAnimated(from: MaskParams?): MaskParams =
    if (from == null) this else copy(
        centerX = from.centerX, centerY = from.centerY, scale = from.scale, rotation = from.rotation,
        featherAmount = from.featherAmount, tiltX = from.tiltX, tiltY = from.tiltY
    )

/** True when both masks sit, turn, size and soften identically (shape / invert are not animated). */
fun MaskParams.sameMotion(o: MaskParams): Boolean =
    centerX == o.centerX && centerY == o.centerY && scale == o.scale && rotation == o.rotation &&
        featherAmount == o.featherAmount && tiltX == o.tiltX && tiltY == o.tiltY

/**
 * A snapshot of [LayerTransform] at [timeMs] measured from the START of the layer
 * (so keyframes move together with the layer when it is dragged on the timeline).
 */
@Serializable
data class Keyframe(
    val id: String = UUID.randomUUID().toString(),
    val timeMs: Long,
    val transform: LayerTransform
)

/**
 * Zoom (scale) range of every layer: 0 (fully zoomed out) up to 50x = 5000 % (fully zoomed in).
 * [apply] multiplies the current scale by a pinch / handle factor. A layer that sits at (almost) 0 can still be
 * zoomed back in, because a pure multiplication would stay at 0 forever.
 */
object ZoomRange {
    const val MIN = 0f
    const val MAX = 50f
    private const val RECOVERY_BASE = 0.02f
    private const val SNAP_TO_ZERO = 0.005f

    fun apply(current: Float, factor: Float): Float {
        val next = (maxOf(current, RECOVERY_BASE) * factor).coerceIn(MIN, MAX)
        return if (next < SNAP_TO_ZERO) MIN else next
    }
}

object KeyframeEngine {
    const val MATCH_TOLERANCE_MS = 40L

    private fun lerp(a: Float, b: Float, p: Float) = a + (b - a) * p

    fun lerp(a: LayerTransform, b: LayerTransform, p: Float): LayerTransform = LayerTransform(
        offsetX = lerp(a.offsetX, b.offsetX, p),
        offsetY = lerp(a.offsetY, b.offsetY, p),
        scale = lerp(a.scale, b.scale, p),
        rotationZ = lerp(a.rotationZ, b.rotationZ, p),
        rotationX = lerp(a.rotationX, b.rotationX, p),
        rotationY = lerp(a.rotationY, b.rotationY, p),
        opacity = lerp(a.opacity, b.opacity, p),
        volume = lerp(a.volume, b.volume, p),
        speed = lerp(a.speed, b.speed, p),
        mask = lerpMask(a.mask, b.mask, p)
    )

    private fun lerpMask(a: MaskParams?, b: MaskParams?, p: Float): MaskParams? {
        if (a == null || b == null) return a ?: b
        return a.copy(
            centerX = lerp(a.centerX, b.centerX, p),
            centerY = lerp(a.centerY, b.centerY, p),
            scale = lerp(a.scale, b.scale, p),
            rotation = lerp(a.rotation, b.rotation, p),
            featherAmount = lerp(a.featherAmount, b.featherAmount, p),
            tiltX = lerp(a.tiltX, b.tiltX, p),
            tiltY = lerp(a.tiltY, b.tiltY, p)
        )
    }

    /** Fills the volume / speed of a keyframe that does not set them from the layer's static values. */
    fun LayerTransform.filled(base: LayerTransform): LayerTransform = copy(
        volume = if (volume < 0f) base.volume else volume,
        speed = if (speed <= 0f) base.speed else speed,
        mask = mask ?: base.mask
    )

    /** Value of the layer at [localMs]. Without keyframes the static [base] is returned. */
    /** Keyframes are kept sorted everywhere they are written; only sort when they are not. */
    private fun sortedOf(keyframes: List<Keyframe>): List<Keyframe> {
        for (i in 1 until keyframes.size) {
            if (keyframes[i].timeMs < keyframes[i - 1].timeMs) return keyframes.sortedBy { it.timeMs }
        }
        return keyframes
    }

    fun resolve(base: LayerTransform, keyframes: List<Keyframe>, localMs: Long): LayerTransform {
        if (keyframes.isEmpty()) return base
        val sorted = sortedOf(keyframes)
        if (localMs <= sorted.first().timeMs) return sorted.first().transform.filled(base)
        if (localMs >= sorted.last().timeMs) return sorted.last().transform.filled(base)
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (localMs in a.timeMs..b.timeMs) {
                val span = (b.timeMs - a.timeMs).coerceAtLeast(1L)
                val p = ((localMs - a.timeMs).toFloat() / span).coerceIn(0f, 1f)
                return lerp(a.transform.filled(base), b.transform.filled(base), p)
            }
        }
        return sorted.last().transform.filled(base)
    }

    /**
     * Speed keyframes = a speed ramp. Position inside the media (ms of source) after [localMs] of timeline time:
     * the integral of the (piecewise linear) speed curve. Without keyframes this is simply localMs * speed.
     */
    fun mediaOffsetMs(base: LayerTransform, keyframes: List<Keyframe>, localMs: Long): Long {
        val t = localMs.coerceAtLeast(0L)
        if (keyframes.isEmpty()) return (t * base.speed).toLong()
        val sorted = sortedOf(keyframes)
        var acc = 0.0
        var prevT = 0L
        var prevS = sorted.first().transform.filled(base).speed.toDouble()
        for (k in sorted) {
            val ks = k.transform.filled(base).speed.toDouble()
            val segEnd = minOf(k.timeMs, t)
            if (segEnd > prevT) {
                val span = (k.timeMs - prevT).coerceAtLeast(1L).toDouble()
                val sAtEnd = prevS + (ks - prevS) * ((segEnd - prevT) / span)
                acc += (prevS + sAtEnd) / 2.0 * (segEnd - prevT)
            }
            prevT = maxOf(prevT, k.timeMs)
            prevS = ks
            if (k.timeMs >= t) return acc.toLong()
        }
        acc += prevS * (t - prevT)
        return acc.toLong()
    }

    /** Timeline length needed to play [spanMs] of source when the speed follows the keyframes. */
    fun durationForSpanMs(base: LayerTransform, keyframes: List<Keyframe>, spanMs: Long): Long {
        if (keyframes.isEmpty()) return (spanMs / base.speed.coerceIn(0.1f, 10f)).toLong()
        val sorted = sortedOf(keyframes)
        var acc = 0.0
        var prevT = 0L
        var prevS = sorted.first().transform.filled(base).speed.toDouble().coerceIn(0.1, 10.0)
        for (k in sorted) {
            val ks = k.transform.filled(base).speed.toDouble().coerceIn(0.1, 10.0)
            if (k.timeMs > prevT) {
                val seg = (prevS + ks) / 2.0 * (k.timeMs - prevT)
                if (acc + seg >= spanMs) {
                    // The span ends inside this segment: solve the (linear-speed) quadratic for the time.
                    val remaining = spanMs - acc
                    val len = (k.timeMs - prevT).toDouble()
                    val slope = (ks - prevS) / len
                    val dt = if (kotlin.math.abs(slope) < 1e-9) remaining / prevS
                    else (-prevS + kotlin.math.sqrt((prevS * prevS + 2.0 * slope * remaining).coerceAtLeast(0.0))) / slope
                    return (prevT + dt).toLong()
                }
                acc += seg
            }
            prevT = maxOf(prevT, k.timeMs)
            prevS = ks
        }
        return (prevT + (spanMs - acc) / prevS).toLong()
    }

    /** True when the speed is not one constant value over the whole layer (curve or speed keyframes). */
    fun variesSpeed(base: LayerTransform, keyframes: List<Keyframe>): Boolean =
        keyframes.size > 1 && keyframes.any {
            kotlin.math.abs(it.transform.filled(base).speed - keyframes[0].transform.filled(base).speed) > 0.001f
        }

    /** Adds a keyframe at [timeMs], or overwrites the one that already sits within tolerance. */
    fun upsert(
        list: List<Keyframe>,
        timeMs: Long,
        transform: LayerTransform,
        match: (Keyframe) -> Boolean = { true }
    ): List<Keyframe> {
        val t = timeMs.coerceAtLeast(0L)
        val existing = list.firstOrNull { match(it) && kotlin.math.abs(it.timeMs - t) <= MATCH_TOLERANCE_MS }
        val next = if (existing != null) {
            list.map { if (it.id == existing.id) it.copy(transform = transform) else it }
        } else {
            list + Keyframe(timeMs = t, transform = transform)
        }
        return next.sortedBy { it.timeMs }
    }

    /**
     * Splits a keyframe list at [localMs] into (first half, second half).
     * Boundary keyframes keep the animation continuous across the cut and the
     * second half is re-based so its time 0 is the new layer start.
     */
    fun split(
        base: LayerTransform,
        keyframes: List<Keyframe>,
        localMs: Long
    ): Pair<List<Keyframe>, List<Keyframe>> {
        if (keyframes.isEmpty()) return emptyList<Keyframe>() to emptyList()
        val atCut = resolve(base, keyframes, localMs)
        val first = keyframes.filter { it.timeMs < localMs } + Keyframe(timeMs = localMs, transform = atCut)
        val second = listOf(Keyframe(timeMs = 0L, transform = atCut)) +
            keyframes.filter { it.timeMs > localMs }.map { it.copy(timeMs = it.timeMs - localMs) }
        return first.sortedBy { it.timeMs } to second.sortedBy { it.timeMs }
    }
}

// --- Per-layer adapters -------------------------------------------------------------

fun PipLayer.baseTransform() =
    LayerTransform(offsetX, offsetY, scale, rotationDegrees, rotationX, rotationY, opacity, volume, speed, mask)

fun PipLayer.withBase(t: LayerTransform) = copy(
    offsetX = t.offsetX, offsetY = t.offsetY, scale = t.scale,
    rotationDegrees = t.rotationZ, rotationX = t.rotationX, rotationY = t.rotationY, opacity = t.opacity,
    volume = if (t.volume >= 0f) t.volume else volume,
    speed = if (t.speed > 0f) t.speed else speed,
    mask = mask.withAnimated(t.mask)
)

fun PipLayer.resolvedTransform(localMs: Long) = KeyframeEngine.resolve(baseTransform(), keyframes, localMs)

/** The mask as it looks [localMs] after the layer's start (keyframes applied). */
fun PipLayer.resolvedMask(localMs: Long): MaskParams = mask.withAnimated(resolvedTransform(localMs).mask)

/**
 * The mask edited to [m] at [localMs]. Without keyframes the mask itself changes; with keyframes the move / turn /
 * size / feather is stored as a keyframe at that moment (auto-key) and only shape / invert / corner radius change on the layer.
 */
fun PipLayer.withMaskEdit(m: MaskParams, localMs: Long): PipLayer {
    if (keyframes.isEmpty()) return copy(mask = m)
    val static = mask.copy(shape = m.shape, inverted = m.inverted, cornerRadius = m.cornerRadius)
    val now = resolvedMask(localMs)
    if (m.sameMotion(now)) return copy(mask = static)
    return copy(
        mask = static,
        keyframes = KeyframeEngine.upsert(keyframes, localMs, resolvedTransform(localMs).copy(mask = m))
    )
}

fun TextLayer.baseTransform() =
    LayerTransform(offsetX, offsetY, scale, rotationDegrees, rotationX, rotationY, opacity, 1f, 1f)

fun TextLayer.withBase(t: LayerTransform) = copy(
    offsetX = t.offsetX, offsetY = t.offsetY, scale = t.scale,
    rotationDegrees = t.rotationZ, rotationX = t.rotationX, rotationY = t.rotationY, opacity = t.opacity
)

fun TextLayer.resolvedTransform(localMs: Long): LayerTransform {
    val base = KeyframeEngine.resolve(baseTransform(), keyframes, localMs)
    if (trackPoints.isEmpty()) return base
    // Motion tracking: the centre follows the tracked object, interpolated between samples.
    val pts = trackPoints
    val point = when {
        localMs <= pts.first().timeMs -> pts.first()
        localMs >= pts.last().timeMs -> pts.last()
        else -> {
            val next = pts.first { it.timeMs >= localMs }
            val prev = pts.last { it.timeMs <= localMs }
            if (next.timeMs == prev.timeMs) prev else {
                val f = (localMs - prev.timeMs).toFloat() / (next.timeMs - prev.timeMs)
                TextTrackPoint(
                    localMs,
                    prev.offsetX + (next.offsetX - prev.offsetX) * f,
                    prev.offsetY + (next.offsetY - prev.offsetY) * f
                )
            }
        }
    }
    return base.copy(offsetX = point.offsetX, offsetY = point.offsetY)
}

fun StickerLayer.baseTransform() =
    LayerTransform(offsetX, offsetY, scale, rotationDegrees, rotationX, rotationY, opacity, 1f, 1f)

fun StickerLayer.withBase(t: LayerTransform) = copy(
    offsetX = t.offsetX, offsetY = t.offsetY, scale = t.scale,
    rotationDegrees = t.rotationZ, rotationX = t.rotationX, rotationY = t.rotationY, opacity = t.opacity
)

fun StickerLayer.resolvedTransform(localMs: Long) = KeyframeEngine.resolve(baseTransform(), keyframes, localMs)

// --- Keyframe helpers used by the toolbar / timeline -------------------------------------

/** Keyframes and start time (ms) of the selected image / video / text / sticker overlay, or null. */
fun EditorProject.overlayKeyframeInfo(target: SelectionTarget): Pair<List<Keyframe>, Long>? = when (target) {
    // Manual keyframes only: curve beats are shown on the timeline but the keyframe button
    // must never treat one as the user's keyframe (or remove it).
    is SelectionTarget.MainClip -> clips.firstOrNull { it.id == target.clipId }
        ?.let { it.keyframes.filter { k -> !SpeedCurves.isCurveKeyframe(k) } to mainClipStartMs(it.id) }
    is SelectionTarget.Pip -> pipLayers.firstOrNull { it.id == target.layerId }?.let { it.keyframes to it.startTimeMs }
    is SelectionTarget.Text -> textLayers.firstOrNull { it.id == target.layerId }?.let { it.keyframes to it.startTimeMs }
    is SelectionTarget.Sticker -> stickerLayers.firstOrNull { it.id == target.layerId }?.let { it.keyframes to it.startTimeMs }
    is SelectionTarget.Audio -> audioLayers.firstOrNull { it.id == target.layerId }?.let { it.keyframes to it.startTimeMs }
    else -> null
}

/** The keyframe sitting at the playhead (= the "selected" keyframe), if any. */
fun KeyframeEngine.keyframeAt(list: List<Keyframe>, localMs: Long): Keyframe? =
    list.minByOrNull { kotlin.math.abs(it.timeMs - localMs) }
        ?.takeIf { kotlin.math.abs(it.timeMs - localMs) <= MATCH_TOLERANCE_MS }

fun MediaClip.baseTransform() =
    LayerTransform(offsetX, offsetY, scale, rotationDegrees, 0f, 0f, opacity, volume, speed, mask)

fun MediaClip.withBase(t: LayerTransform) = copy(
    offsetX = t.offsetX, offsetY = t.offsetY, scale = t.scale,
    rotationDegrees = t.rotationZ, opacity = t.opacity,
    volume = if (t.volume >= 0f) t.volume else volume,
    speed = if (t.speed > 0f) t.speed else speed,
    mask = mask.withAnimated(t.mask)
)

/** The mask as it looks [localMs] after the clip's start (keyframes applied). */
fun MediaClip.resolvedMask(localMs: Long): MaskParams = mask.withAnimated(resolvedTransform(localMs).mask)

/** See [PipLayer.withMaskEdit]. */
fun MediaClip.withMaskEdit(m: MaskParams, localMs: Long): MediaClip {
    if (keyframes.isEmpty()) return copy(mask = m)
    val static = mask.copy(shape = m.shape, inverted = m.inverted, cornerRadius = m.cornerRadius)
    val now = resolvedMask(localMs)
    if (m.sameMotion(now)) return copy(mask = static)
    return copy(
        mask = static,
        keyframes = KeyframeEngine.upsert(keyframes, localMs, resolvedTransform(localMs).copy(mask = m))
    )
}

// Audio layers: volume (the audio opacity) and speed are keyframeable; the snapshot
// carries the volume as its opacity too, so every keyframe is tied to Opacity.
fun AudioLayer.baseTransform() = LayerTransform(opacity = volume.coerceIn(0f, 1f), volume = volume, speed = speed)

fun AudioLayer.withBase(t: LayerTransform) = copy(
    volume = if (t.volume >= 0f) t.volume else volume,
    speed = if (t.speed > 0f) t.speed else speed
)

fun AudioLayer.resolvedTransform(localMs: Long) = KeyframeEngine.resolve(baseTransform(), keyframes, localMs)

fun MediaClip.resolvedTransform(localMs: Long) = KeyframeEngine.resolve(baseTransform(), keyframes, localMs)

/** Start of a main clip on the timeline. */
fun EditorProject.mainClipStartMs(clipId: String): Long =
    clips.takeWhile { it.id != clipId }.sumOf { it.timelineDurationMs }
