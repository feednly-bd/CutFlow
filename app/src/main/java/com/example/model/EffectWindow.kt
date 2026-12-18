package com.example.model

import kotlinx.serialization.Serializable

/**
 * Effects have their own time window. Changing it only writes effectOffsetMs / effectDurationMs, never a clip's
 * trim, so no timeline ever gets longer. A main-track effect may run over later clips but never past the video end.
 *
 * Two kinds of effect exist:
 *  - lane effect (effectOnClip = false): lives in the Effect lane, has its own window (offset / duration).
 *  - on-clip effect (effectOnClip = true): added while a clip was selected; it sits on that clip and covers exactly
 *    the clip's span.
 *
 * CONTINUITY: an effect's clock is the TIMELINE, never the clip under the playhead. [MainEffect.timeAt] gives the
 * time since the effect started (plus [MainEffect.leadMs] for the later half of a split on-clip effect), so a cut
 * to the next clip neither restarts, resets nor changes the running effect.
 */
data class EffectRange(val startMs: Long, val endMs: Long)

data class MainEffect(val owner: MediaClip, val range: EffectRange) {
    val onClip: Boolean get() = owner.effectOnClip
    /** Effect time already elapsed when the effect's range starts (non-zero only for split on-clip effects). */
    val leadMs: Long get() = if (owner.effectOnClip) owner.effectLeadMs else 0L

    /** Effect-local time at timeline position [timelineMs]: continuous across clip changes. */
    fun timeAt(timelineMs: Long): Long = (timelineMs - range.startMs + leadMs).coerceAtLeast(0L)
}

const val MIN_EFFECT_MS = 300L

private fun window(base: Long, offset: Long, duration: Long, ownEnd: Long, limitStart: Long, limitEnd: Long): EffectRange {
    val start = (base + offset).coerceIn(limitStart, (limitEnd - MIN_EFFECT_MS).coerceAtLeast(limitStart))
    val end = if (duration < 0L) ownEnd else start + duration
    return EffectRange(start, end.coerceIn(start, limitEnd))
}

/**
 * One effect of the Effect lane. Every effect added with no effect selected becomes its own item, so any number
 * of effects can sit on the timeline (a new one never replaces an old one). [startMs] / [endMs] are timeline times.
 */
@Serializable
data class EffectLayer(
    val id: String = java.util.UUID.randomUUID().toString(),
    val effect: VideoEffectPreset = VideoEffectPreset.NONE,
    val intensity: Float = 0.7f,
    val speed: Float = 1f,
    val size: Float = 1f,
    val blend: Float = 1f,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    /** Set: the effect runs on that PIP overlay only (inside its own time window); null: on the main canvas. */
    val pipId: String? = null,
    /** Object picker choice for several objects: [FX_ALL], or any of [FX_MAIN] and overlay ids. Null = use [pipId]. */
    val objects: List<String>? = null,
    /** Catalog id of the downloaded effect when [effect] is CUSTOM. */
    val ref: String = ""
)

const val FX_ALL = "all"
const val FX_MAIN = "main"

/** What the layer is aimed at, as object-picker keys. */
val EffectLayer.objectKeys: List<String> get() = objects ?: listOf(pipId ?: FX_MAIN)
fun EffectLayer.hitsMain(): Boolean = objectKeys.any { it == FX_ALL || it == FX_MAIN }
fun EffectLayer.hitsPip(id: String): Boolean = objectKeys.any { it == FX_ALL || it == id }

/** Picker tap: "All videos" is exclusive, the others toggle. At least one object always stays selected. */
fun toggleFxObject(current: List<String>, key: String): List<String> {
    if (key == FX_ALL) return listOf(FX_ALL)
    val base = current - FX_ALL
    val next = if (key in base) base - key else base + key
    return next.ifEmpty { current }
}

/** The layer aimed at [keys]. One object is stored the classic way (a single overlay limits it to that overlay). */
fun EffectLayer.withObjects(keys: List<String>, pips: List<PipLayer>): EffectLayer {
    if (keys == listOf(FX_MAIN)) return copy(pipId = null, objects = null)
    val pip = keys.singleOrNull()?.let { k -> pips.firstOrNull { it.id == k } }
        ?: return copy(pipId = null, objects = keys)
    val s = maxOf(startMs, pip.startTimeMs)
    val e = minOf(endMs, pip.endTimeMs)
    return if (e - s >= MIN_EFFECT_MS) copy(pipId = pip.id, objects = null, startMs = s, endMs = e)
    else copy(pipId = pip.id, objects = null, startMs = pip.startTimeMs, endMs = pip.endTimeMs)
}

/** The layer as the "owner" every effect consumer (preview, export, timeline) already understands. */
fun EffectLayer.asOwner(): MediaClip = MediaClip(
    id = id, uri = "", type = ClipMediaType.IMAGE, title = "Effect",
    effect = effect, effectIntensity = intensity, effectSpeed = speed, effectSize = size, effectBlend = blend,
    effectRef = ref, effectOnClip = false
)

/** Timeline window of a Detail (endMs = 0 means "to the end of the video"). */
fun DetailRegion.timelineRange(totalMs: Long): EffectRange {
    val s = startMs.coerceIn(0L, totalMs)
    val e = if (endMs <= 0L) totalMs else endMs.coerceIn(s, totalMs)
    return EffectRange(s, e)
}

fun EditorProject.mainEffects(): List<MainEffect> {
    val total = mainTrackDurationMs
    var cursor = 0L
    val fromClips = clips.mapNotNull { c ->
        val at = cursor
        cursor += c.timelineDurationMs
        when {
            c.effect == VideoEffectPreset.NONE -> null
            // On-clip effect: exactly the clip's own span, whatever offset / duration are stored.
            c.effectOnClip -> MainEffect(c, EffectRange(at, cursor))
            else -> MainEffect(c, window(at, c.effectOffsetMs, c.effectDurationMs, cursor, 0L, total))
        }
    }
    val fromLayers = effectLayers.filter { it.effect != VideoEffectPreset.NONE && it.hitsMain() }.map { l ->
        val s = l.startMs.coerceIn(0L, total)
        MainEffect(l.asOwner(), EffectRange(s, l.endMs.coerceIn(s, total)))
    }
    return fromClips + fromLayers
}

/** [pip] as it must be drawn at [timeMs]: an Effect-lane item of this overlay that is running wins over its own effect. */
fun EditorProject.pipWithActiveEffect(pip: PipLayer, timeMs: Long): PipLayer {
    val l = effectLayers
        .filter { it.hitsPip(pip.id) && it.effect != VideoEffectPreset.NONE && timeMs >= it.startMs && timeMs < it.endMs }
        .fold(null as EffectLayer?) { best, e -> if (best == null || e.startMs >= best.startMs) e else best }
        ?: return pip
    return pip.copy(
        effect = l.effect, effectIntensity = l.intensity, effectSpeed = l.speed, effectSize = l.size, effectBlend = l.blend,
        effectRef = l.ref, effectOnClip = false, effectOffsetMs = l.startMs - pip.startTimeMs, effectDurationMs = l.endMs - l.startMs,
        effectLeadMs = 0L
    )
}

/** Effects that live in the Effect lane (added with nothing selected). */
fun EditorProject.laneMainEffects(): List<MainEffect> = mainEffects().filter { !it.onClip }

fun PipLayer.effectRange(): EffectRange =
    if (effectOnClip) EffectRange(startTimeMs, endTimeMs)
    else window(startTimeMs, effectOffsetMs, effectDurationMs, endTimeMs, startTimeMs, endTimeMs)

/** Effect-local time of this overlay at [timelineMs] (continuous: measured from where the effect starts). */
fun PipLayer.effectTimeAt(timelineMs: Long): Long =
    (timelineMs - effectRange().startMs + (if (effectOnClip) effectLeadMs else 0L)).coerceAtLeast(0L)

/** The one effect shown at [timeMs]: where two overlap, the one that started last wins. */
fun List<MainEffect>.activeAt(timeMs: Long): MainEffect? =
    filter { timeMs >= it.range.startMs && timeMs < it.range.endMs }
        .fold(null as MainEffect?) { best, e -> if (best == null || e.range.startMs >= best.range.startMs) e else best }

fun List<MainEffect>.at(timeMs: Long): MediaClip? = activeAt(timeMs)?.owner

/** One effect that is running right now, with everything a renderer needs (clock = effect-local time in ms). */
data class ActiveFx(
    val effect: VideoEffectPreset,
    val intensity: Float,
    val speed: Float,
    val size: Float,
    val blend: Float,
    val timeMs: Long,
    val ref: String = ""
)

/**
 * EVERY effect running at [timeMs], oldest first (so the newest ends up on top). Effects stack: adding a second
 * effect never switches the first one off - they are all applied, one after another, to the same picture.
 */
fun List<MainEffect>.allActiveAt(timeMs: Long): List<MainEffect> =
    filter { timeMs >= it.range.startMs && timeMs < it.range.endMs }.sortedBy { it.range.startMs }

/** All main-canvas effects running at [timeMs] (clamped into the video), as render-ready specs. */
fun EditorProject.activeMainFx(timeMs: Long): List<ActiveFx> {
    val t = timeMs.coerceIn(0L, (mainTrackDurationMs - 1).coerceAtLeast(0L))
    return mainEffects().allActiveAt(t).map {
        ActiveFx(it.owner.effect, it.owner.effectIntensity, it.owner.effectSpeed, it.owner.effectSize, it.owner.effectBlend, it.timeAt(t), it.owner.effectRef)
    }.filter { EffectShader.isShaderEffect(it.effect) }
}

/** All effects running on overlay [pip] at [timeMs]: its own effect plus every Effect-lane item aimed at it. */
fun EditorProject.activePipFx(pip: PipLayer, timeMs: Long): List<ActiveFx> {
    val out = ArrayList<Pair<Long, ActiveFx>>()
    if (pip.effect != VideoEffectPreset.NONE) {
        val r = pip.effectRange()
        if (timeMs >= r.startMs && timeMs < r.endMs) {
            out += r.startMs to ActiveFx(pip.effect, pip.effectIntensity, pip.effectSpeed, pip.effectSize, pip.effectBlend, pip.effectTimeAt(timeMs), pip.effectRef)
        }
    }
    effectLayers
        .filter { it.hitsPip(pip.id) && it.effect != VideoEffectPreset.NONE && timeMs >= it.startMs && timeMs < it.endMs }
        .forEach { l ->
            out += l.startMs to ActiveFx(l.effect, l.intensity, l.speed, l.size, l.blend, (timeMs - l.startMs).coerceAtLeast(0L), l.ref)
        }
    return out.sortedBy { it.first }.map { it.second }.filter { EffectShader.isShaderEffect(it.effect) }
}

/** The main-track effect running at [timeMs] (clamped into the video), or null. */
fun EditorProject.activeMainEffect(timeMs: Long): MainEffect? =
    mainEffects().activeAt(timeMs.coerceIn(0L, (mainTrackDurationMs - 1).coerceAtLeast(0L)))

/** [clip] as it must be drawn at [timeMs] (which may carry an effect that started on an earlier clip). */
fun EditorProject.withActiveEffect(clip: MediaClip, timeMs: Long): MediaClip {
    val fx = activeMainEffect(timeMs)
    return clip.copy(
        effect = fx?.effect ?: VideoEffectPreset.NONE,
        effectIntensity = fx?.effectIntensity ?: clip.effectIntensity,
        effectSpeed = fx?.owner?.effectSpeed ?: clip.effectSpeed,
        effectSize = fx?.owner?.effectSize ?: clip.effectSize,
        effectBlend = fx?.owner?.effectBlend ?: clip.effectBlend,
        effectRef = fx?.owner?.effectRef ?: ""
    )
}

val MainEffect.effect: VideoEffectPreset get() = owner.effect
val MainEffect.effectIntensity: Float get() = owner.effectIntensity

/** The item with its effect removed (also resets where it sat and how far it had played). */
fun MediaClip.withoutEffect(): MediaClip = copy(
    effect = VideoEffectPreset.NONE, effectOffsetMs = 0L, effectDurationMs = -1L, effectOnClip = false, effectLeadMs = 0L,
    effectSpeed = 1f, effectSize = 1f, effectBlend = 1f, effectRef = ""
)

fun PipLayer.withoutEffect(): PipLayer = copy(
    effect = VideoEffectPreset.NONE, effectOffsetMs = 0L, effectDurationMs = -1L, effectOnClip = false, effectLeadMs = 0L,
    effectSpeed = 1f, effectSize = 1f, effectBlend = 1f, effectRef = ""
)
