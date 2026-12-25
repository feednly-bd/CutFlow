package com.example.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.pow

/** Speed-curve presets of the Speed > Curve panel. */
@Serializable
enum class CurvePreset(val label: String) {
    NONE("None"), CUSTOM("Custom"), MONTAGE("Montage"), HERO("Hero"), BULLET("Bullet"), JUMP_CUT("Jump Cut")
}

/** One beat of the curve: [x] = position inside the clip's ORIGINAL media (0..1), [speed] = 0.1x..10x. */
@Serializable
data class CurvePoint(val x: Float, val speed: Float)

/**
 * A speed curve over the clip's source. The editor stores it for re-editing; the playback / timeline / export engines
 * read the speed keyframes that [SpeedCurves.apply] derives from it (so preview, timeline length and the exported
 * video always agree). [spanMs] = the clip's trimmed source length the curve was built for (a trim / split makes it stale).
 */
@Serializable
data class SpeedCurve(
    val preset: CurvePreset = CurvePreset.CUSTOM,
    val points: List<CurvePoint> = SpeedCurves.flatPoints(),
    val smooth: Boolean = false,
    val spanMs: Long = 0L
)

object SpeedCurves {
    const val MIN_SPEED = 0.1f
    const val MAX_SPEED = 10f
    /** Keyframes carrying the curve are recognised by this id prefix (the user's own keyframes are never touched). */
    const val ID_PREFIX = "spdcurve-"

    fun isCurveKeyframe(k: Keyframe) = k.id.startsWith(ID_PREFIX)

    fun flatPoints() = listOf(0f, 0.25f, 0.5f, 0.75f, 1f).map { CurvePoint(it, 1f) }

    fun presetPoints(p: CurvePreset): List<CurvePoint> = when (p) {
        CurvePreset.MONTAGE -> listOf(0f to 1f, 0.18f to 3f, 0.4f to 0.25f, 0.62f to 1.3f, 0.82f to 1f, 1f to 1f)
        CurvePreset.HERO -> listOf(0f to 1f, 0.2f to 3f, 0.4f to 0.3f, 0.6f to 0.3f, 0.8f to 3f, 1f to 1f)
        CurvePreset.BULLET -> listOf(0f to 2f, 0.3f to 2f, 0.42f to 0.15f, 0.58f to 0.15f, 0.7f to 2f, 1f to 2f)
        CurvePreset.JUMP_CUT -> listOf(0f to 1f, 0.38f to 1f, 0.5f to 8f, 0.62f to 1f, 1f to 1f)
        else -> return flatPoints()
    }.map { CurvePoint(it.first, it.second) }

    fun preset(p: CurvePreset, spanMs: Long) = SpeedCurve(p, presetPoints(p), false, spanMs)

    fun isFlat(c: SpeedCurve) = c.points.all { abs(it.speed - 1f) < 0.001f }

    // log10(speed) mapped so that 0.1x -> 0 and 10x -> 1 (1x sits in the middle, like the editor graph)
    fun speedToFrac(s: Float): Float = ((kotlin.math.log10(s.coerceIn(MIN_SPEED, MAX_SPEED)) + 1f) / 2f)
    fun fracToSpeed(f: Float): Float = 10f.pow(f.coerceIn(0f, 1f) * 2f - 1f).coerceIn(MIN_SPEED, MAX_SPEED)

    /** Speed at source position [x] (0..1): points are joined by smooth ease curves in log-speed (never overshoots 0.1..10). */
    fun speedAt(points: List<CurvePoint>, x: Float): Float {
        if (points.isEmpty()) return 1f
        val pts = points.sortedBy { it.x }
        if (x <= pts.first().x) return pts.first().speed.coerceIn(MIN_SPEED, MAX_SPEED)
        if (x >= pts.last().x) return pts.last().speed.coerceIn(MIN_SPEED, MAX_SPEED)
        for (i in 0 until pts.lastIndex) {
            val a = pts[i]; val b = pts[i + 1]
            if (x in a.x..b.x) {
                val p = ((x - a.x) / (b.x - a.x).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
                val e = p * p * (3f - 2f * p)
                val la = ln(a.speed.coerceIn(MIN_SPEED, MAX_SPEED).toDouble())
                val lb = ln(b.speed.coerceIn(MIN_SPEED, MAX_SPEED).toDouble())
                return exp(la + (lb - la) * e).toFloat().coerceIn(MIN_SPEED, MAX_SPEED)
            }
        }
        return pts.last().speed
    }

    /**
     * The keyframe beats of [c]: exactly its points. A curve used to be baked into 81 / 161 sampled
     * keyframes - dozens of useless keyframes that slowed every resolve / save and made the keyframe
     * button useless. Now the timeline shows one keyframe per beat, like a manual keyframe, and
     * nothing else is added. ([SpeedCurve.smooth] is kept only so old projects still load; the
     * Smooth slow-mo option is gone and the flag is ignored.)
     */
    fun beats(c: SpeedCurve): List<CurvePoint> {
        val pts = c.points.sortedBy { it.x }
            .map { CurvePoint(it.x.coerceIn(0f, 1f), it.speed.coerceIn(MIN_SPEED, MAX_SPEED)) }
            .fold(mutableListOf<CurvePoint>()) { acc, p ->
                if (acc.isNotEmpty() && p.x - acc.last().x < 0.001f) acc[acc.lastIndex] = p else acc += p
                acc
            }
        if (pts.isEmpty()) return flatPoints()
        val full = mutableListOf<CurvePoint>()
        if (pts.first().x > 0f) full += CurvePoint(0f, pts.first().speed)
        full += pts
        if (pts.last().x < 1f) full += CurvePoint(1f, pts.last().speed)
        return full
    }

    /** Timeline ms at each beat: every segment uses (source length) / (mean speed), exactly what
     *  the keyframe engine integrates between two keyframes. */
    private fun beatTimes(c: SpeedCurve, spanMs: Long): Pair<List<CurvePoint>, DoubleArray> {
        val pts = beats(c)
        val t = DoubleArray(pts.size)
        for (i in 0 until pts.lastIndex) {
            val src = (pts[i + 1].x - pts[i].x) * spanMs
            val mean = (pts[i].speed + pts[i + 1].speed) / 2.0
            t[i + 1] = t[i] + src / mean.coerceAtLeast(MIN_SPEED.toDouble())
        }
        return pts to t
    }

    /** Length on the timeline of [spanMs] of source played along [c]. */
    fun durationMs(c: SpeedCurve, spanMs: Long): Long =
        beatTimes(c, spanMs).second.last().toLong().coerceAtLeast(1L)

    /** Timeline ms (from the clip start) at which the source position [x] (0..1) is reached. */
    fun timelineAtX(c: SpeedCurve, spanMs: Long, x: Float): Long {
        val (pts, t) = beatTimes(c, spanMs)
        val xx = x.coerceIn(0f, 1f)
        for (i in 0 until pts.lastIndex) {
            if (xx <= pts[i + 1].x || i == pts.lastIndex - 1) {
                // Source offset inside this segment; speed ramps linearly (in timeline time)
                // between the beats, so solve the quadratic the keyframe engine integrates.
                val srcIn = ((xx - pts[i].x) * spanMs).coerceAtLeast(0f).toDouble()
                val segT = (t[i + 1] - t[i]).coerceAtLeast(1.0)
                val s0 = pts[i].speed.toDouble()
                val slope = (pts[i + 1].speed - pts[i].speed) / segT
                val dt = if (abs(slope) < 1e-12) srcIn / s0
                    else (-s0 + kotlin.math.sqrt((s0 * s0 + 2.0 * slope * srcIn).coerceAtLeast(0.0))) / slope
                return (t[i] + dt.coerceIn(0.0, segT)).toLong()
            }
        }
        return t.last().toLong()
    }

    /** The curve currently driving [clip], or null (a trim / split since it was made makes it stale). */
    fun active(clip: MediaClip): SpeedCurve? {
        val c = clip.speedCurve ?: return null
        if (c.preset == CurvePreset.NONE) return null
        if (c.spanMs != clip.rawSpanMs) return null
        if (clip.keyframes.none { isCurveKeyframe(it) }) return null
        return c
    }

    /** Source position (0..1) shown at timeline [localMs] of the clip. */
    fun sourceFracAt(clip: MediaClip, localMs: Long): Float =
        (KeyframeEngine.mediaOffsetMs(clip.baseTransform(), clip.keyframes, localMs).toFloat() / clip.rawSpanMs.coerceAtLeast(1L))
            .coerceIn(0f, 1f)

    /**
     * Returns [clip] with [curve] applied (null / flat = no curve). The curve becomes speed keyframes of the clip, so the
     * preview, the timeline length, the filmstrip and the export all follow it. The user's own keyframes stay (their
     * speed is taken from the curve while it is active and goes back to "not stored" when it is removed).
     */
    fun apply(clip: MediaClip, curve: SpeedCurve?): MediaClip {
        if (clip.type != ClipMediaType.VIDEO || clip.isFreezeFrame) return clip
        val hadCurve = clip.speedCurve != null || clip.keyframes.any { isCurveKeyframe(it) }
        val user = clip.keyframes.filter { !isCurveKeyframe(it) }
        if (curve == null || curve.preset == CurvePreset.NONE || isFlat(curve)) {
            if (!hadCurve) return clip
            return clip.copy(
                speedCurve = null,
                keyframes = user.map { it.copy(transform = it.transform.copy(speed = 0f)) }
            )
        }
        val span = clip.rawSpanMs
        val pts = curve.points.sortedBy { it.x }.map { CurvePoint(it.x.coerceIn(0f, 1f), it.speed.coerceIn(MIN_SPEED, MAX_SPEED)) }
        val c = curve.copy(points = pts, smooth = false, spanMs = span)
        // One keyframe per beat (the points the user sees on the graph) - never a sampled stream.
        val (beatPts, beatT) = beatTimes(c, span)
        val base = clip.copy(keyframes = user).baseTransform()
        var lastT = -1L
        val curveKfs = beatPts.mapIndexed { i, p ->
            var ms = beatT[i].toLong()
            if (ms <= lastT) ms = lastT + 1 // strictly increasing times
            lastT = ms
            val look = KeyframeEngine.resolve(base, user, ms)
            Keyframe(id = ID_PREFIX + i, timeMs = ms, transform = look.copy(speed = p.speed))
        }
        // user keyframes follow the curve's speed at their time
        val userKfs = user.map { k ->
            val s = KeyframeEngine.resolve(base, curveKfs, k.timeMs).speed
            k.copy(transform = k.transform.copy(speed = s))
        }
        return clip.copy(speedCurve = c, keyframes = (userKfs + curveKfs).sortedBy { it.timeMs })
    }

    /** Timeline ms (from the clip start) of source offset [srcMs], found on the clip's own keyframes. */
    fun localTimelineForSourceMs(clip: MediaClip, srcMs: Long): Long {
        var lo = 0L
        var hi = clip.timelineDurationMs
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (KeyframeEngine.mediaOffsetMs(clip.baseTransform(), clip.keyframes, mid) < srcMs) lo = mid + 1 else hi = mid
        }
        return lo
    }
}
