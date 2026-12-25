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

data class MainEffect(val owner: MediaClip, val range: EffectRange, val canvas: Boolean = false, val layer: EffectLayer? = null) {
    val onClip: Boolean get() = owner.effectOnClip
    /** Effect time already elapsed when the effect's range starts (non-zero only for split on-clip effects). */
    val leadMs: Long get() = if (owner.effectOnClip) owner.effectLeadMs else 0L

    /** Effect-local time at timeline position [timelineMs]: continuous across clip changes. */
    fun timeAt(timelineMs: Long): Long = (timelineMs - range.startMs + leadMs).coerceAtLeast(0L)
}

/** Shortest window a NEW effect/detail item is created with (creation only - split/trim go to [MIN_SEGMENT_MS]). */
const val MIN_EFFECT_MS = 300L

/** Shortest segment split/trim may leave on any timeline: 1 ms. */
const val MIN_SEGMENT_MS = 1L

private fun window(base: Long, offset: Long, duration: Long, ownEnd: Long, limitStart: Long, limitEnd: Long): EffectRange {
    val start = (base + offset).coerceIn(limitStart, (limitEnd - MIN_SEGMENT_MS).coerceAtLeast(limitStart))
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
    val ref: String = "",
    /** What this timeline item is: a look effect (default), a colour Filter or an Adjust. Filter / Adjust items keep [effect] = NONE. */
    val kind: LookKind = LookKind.EFFECT,
    /** Filter items: the preset and how strong it is. */
    val filter: FilterPreset = FilterPreset.NONE,
    val filterIntensity: Float = 1f,
    /** Uploaded Filter items: which uploaded filter, its name, and its colour matrix (20 values, empty = none). */
    val filterRef: String = "",
    val filterTitle: String = "",
    val filterMatrix: List<Float> = emptyList(),
    /** Adjust items: the values (including Auto's stored result). */
    val adjust: AdjustParams = AdjustParams(),
    /** The effect moves ONLY with the music: its default animation is off and its phase/gate come from the chosen reaction. Visualizers start with this on. */
    val musicSync: Boolean = false,
    /** A Visualizer item: lives on the Visualizer timeline lane, edited from the Visualizer panel. */
    val isVisualizer: Boolean = false,
    /** Visualizer settings: how strongly it reacts to the music (0.2..2.5). */
    val vizSensitivity: Float = 1f,
    /** Visualizer colour shift in degrees (-180..180). */
    val vizHue: Float = 0f,
    /** Visualizer position offset (-0.5..0.5 of the picture). */
    val vizPosX: Float = 0f,
    val vizPosY: Float = 0f,
    /** Which part of the music drives this item when Music Sync is on (Visualizer / RGB Split reaction buttons). */
    val musicReaction: MusicReaction = MusicReaction.ALL,
    /** Keyframes of this item's settings, local time from [startMs]. */
    val keyframes: List<EffectKeyframe> = emptyList()
)

/** The part of the music an effect reacts to. */
@Serializable
enum class MusicReaction(val label: String) {
    ALL("All"), BEAT("BEAT"), BASS("BASS"), LEVEL("LEVEL"), MID("MID"), TREBLE("TREBLE")
}

/** The Visualizer edit panel's reaction buttons, in the exact order they are shown. */
val VisualizerReactions: List<MusicReaction> = listOf(
    MusicReaction.BEAT, MusicReaction.BASS, MusicReaction.LEVEL,
    MusicReaction.MID, MusicReaction.TREBLE
)

/** One keyframed moment of an Effect / Filter / Adjust / Visualizer item: all of its settings. */
@Serializable
data class EffectKeyframe(
    val id: String = java.util.UUID.randomUUID().toString(),
    val timeMs: Long,
    val intensity: Float = 0.7f,
    val speed: Float = 1f,
    val size: Float = 1f,
    val blend: Float = 1f,
    val filterIntensity: Float = 1f,
    val adjust: AdjustParams = AdjustParams(),
    val vizSensitivity: Float = 1f,
    val vizHue: Float = 0f,
    val vizPosX: Float = 0f,
    val vizPosY: Float = 0f,
    val musicReaction: MusicReaction = MusicReaction.ALL
)

/** This item's settings as a keyframe at [localMs]. */
fun EffectLayer.snapshotAt(localMs: Long): EffectKeyframe = EffectKeyframe(
    timeMs = localMs, intensity = intensity, speed = speed, size = size, blend = blend,
    filterIntensity = filterIntensity, adjust = adjust,
    vizSensitivity = vizSensitivity, vizHue = vizHue, vizPosX = vizPosX, vizPosY = vizPosY
)

private fun lerpF(a: Float, b: Float, p: Float) = a + (b - a) * p

/** The item with its keyframed settings resolved at timeline [timeMs] (itself when no keyframes). */
fun EffectLayer.resolvedAt(timeMs: Long): EffectLayer {
    if (keyframes.isEmpty()) return this
    val local = (timeMs - startMs).coerceAtLeast(0L)
    val sorted = keyframes.sortedBy { it.timeMs }
    val a = sorted.lastOrNull { it.timeMs <= local } ?: sorted.first()
    val b = sorted.firstOrNull { it.timeMs >= local } ?: sorted.last()
    val p = if (b.timeMs > a.timeMs) ((local - a.timeMs).toFloat() / (b.timeMs - a.timeMs)).coerceIn(0f, 1f) else 0f
    return copy(
        intensity = lerpF(a.intensity, b.intensity, p),
        speed = lerpF(a.speed, b.speed, p),
        size = lerpF(a.size, b.size, p),
        blend = lerpF(a.blend, b.blend, p),
        filterIntensity = lerpF(a.filterIntensity, b.filterIntensity, p),
        adjust = a.adjust.lerpTo(b.adjust, p),
        vizSensitivity = lerpF(a.vizSensitivity, b.vizSensitivity, p),
        vizHue = lerpF(a.vizHue, b.vizHue, p),
        vizPosX = lerpF(a.vizPosX, b.vizPosX, p),
        vizPosY = lerpF(a.vizPosY, b.vizPosY, p)
    )
}

/** Keyframe at [localMs] within tolerance, if any. */
fun EffectLayer.keyframeAtLocal(localMs: Long): EffectKeyframe? =
    keyframes.firstOrNull { kotlin.math.abs(it.timeMs - localMs) <= 40L }

/**
 * Effect knobs resolved from opacity keyframes at effect-local [localMs]: the keyframed
 * intensity / speed / size / blend (blend is the effect's Opacity), interpolated
 * between keyframes. Without keyframes the static knobs are returned unchanged.
 */
fun List<EffectKeyframe>.resolvedKnobs(
    localMs: Long, intensity: Float, speed: Float, size: Float, blend: Float
): EffectKeyframe {
    if (isEmpty()) return EffectKeyframe(timeMs = localMs, intensity = intensity, speed = speed, size = size, blend = blend)
    val sorted = sortedBy { it.timeMs }
    val a = sorted.lastOrNull { it.timeMs <= localMs } ?: sorted.first()
    val b = sorted.firstOrNull { it.timeMs >= localMs } ?: sorted.last()
    val p = if (b.timeMs > a.timeMs) ((localMs - a.timeMs).toFloat() / (b.timeMs - a.timeMs)).coerceIn(0f, 1f) else 0f
    return EffectKeyframe(
        timeMs = localMs,
        intensity = lerpF(a.intensity, b.intensity, p),
        speed = lerpF(a.speed, b.speed, p),
        size = lerpF(a.size, b.size, p),
        blend = lerpF(a.blend, b.blend, p)
    )
}

/** This clip with its on-item effect knobs resolved from its opacity keyframes at effect-local [localMs]. */
fun MediaClip.effectResolvedAt(localMs: Long): MediaClip {
    if (effectKeyframes.isEmpty()) return this
    val k = effectKeyframes.resolvedKnobs(localMs, effectIntensity, effectSpeed, effectSize, effectBlend)
    return copy(effectIntensity = k.intensity, effectSpeed = k.speed, effectSize = k.size, effectBlend = k.blend)
}

/** This overlay with its on-item effect knobs resolved from its opacity keyframes at effect-local [localMs]. */
fun PipLayer.effectResolvedAt(localMs: Long): PipLayer {
    if (effectKeyframes.isEmpty()) return this
    val k = effectKeyframes.resolvedKnobs(localMs, effectIntensity, effectSpeed, effectSize, effectBlend)
    return copy(effectIntensity = k.intensity, effectSpeed = k.speed, effectSize = k.size, effectBlend = k.blend)
}

/** Visualizer timeline item (a built-in visualizer ref counts too). */
val EffectLayer.isVisualizerItem: Boolean
    get() = isVisualizer || ref.startsWith("viz-")

/** The three kinds of item that live in the Effect lane. */
@Serializable
enum class LookKind { EFFECT, FILTER, ADJUST }

val EffectLayer.isFilter: Boolean get() = kind == LookKind.FILTER
val EffectLayer.isAdjust: Boolean get() = kind == LookKind.ADJUST
/** A Filter / Adjust item (it never runs through the look-effect shader code). */
val EffectLayer.isColorItem: Boolean get() = kind != LookKind.EFFECT

/** Timeline label of a Filter / Adjust item, e.g. "Filter · Warm" / "Adjust". */
fun EffectLayer.colorLabel(): String = when (kind) {
    LookKind.FILTER -> "Filter · " + filterTitle.ifBlank { filter.label }
    LookKind.ADJUST -> "Adjust"
    LookKind.EFFECT -> effect.label
}

const val FX_ALL = "all"
const val FX_MAIN = "main"

/** What the layer is aimed at, as object-picker keys. */
val EffectLayer.objectKeys: List<String> get() = objects ?: listOf(pipId ?: FX_MAIN)
fun EffectLayer.hitsMain(): Boolean = objectKeys.any { it == FX_ALL || it == FX_MAIN }
fun EffectLayer.hitsPip(id: String): Boolean = objectKeys.any { it == FX_ALL || it == id }

/** "All videos": the effect covers the WHOLE canvas (background, video, overlays) as one pass, not each object. */
fun EffectLayer.isCanvas(): Boolean = objectKeys.contains(FX_ALL)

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
    return if (e - s >= MIN_SEGMENT_MS) copy(pipId = pip.id, objects = null, startMs = s, endMs = e)
    else copy(pipId = pip.id, objects = null, startMs = pip.startTimeMs, endMs = pip.endTimeMs)
}

/** The layer as the "owner" every effect consumer (preview, export, timeline) already understands. */
fun EffectLayer.asOwner(): MediaClip = MediaClip(
    id = id, uri = "", type = ClipMediaType.IMAGE, title = "Effect",
    effect = effect, effectIntensity = intensity, effectSpeed = speed, effectSize = size, effectBlend = blend,
    effectRef = ref, effectOnClip = false, effectMusicSync = musicSync,
    effectVizSensitivity = vizSensitivity, effectVizHue = vizHue,
    effectVizPosX = vizPosX, effectVizPosY = vizPosY, effectMusicReaction = musicReaction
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
        MainEffect(l.asOwner(), EffectRange(s, l.endMs.coerceIn(s, total)), canvas = l.isCanvas(), layer = l)
    }
    return fromClips + fromLayers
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
    val ref: String = "",
    val musicSync: Boolean = false,
    val vizSensitivity: Float = 1f,
    val vizHue: Float = 0f,
    val vizPosX: Float = 0f,
    val vizPosY: Float = 0f,
    val musicReaction: MusicReaction = MusicReaction.ALL
)

/**
 * EVERY effect running at [timeMs], oldest first (so the newest ends up on top). Effects stack: adding a second
 * effect never switches the first one off - they are all applied, one after another, to the same picture.
 */
fun List<MainEffect>.allActiveAt(timeMs: Long): List<MainEffect> =
    filter { timeMs >= it.range.startMs && timeMs < it.range.endMs }.sortedBy { it.range.startMs }

/** All main-canvas effects running at [timeMs] (clamped into the video), as render-ready specs. */
fun MainEffect.ownerAt(timeMs: Long): MediaClip = layer?.resolvedAt(timeMs)?.asOwner() ?: owner.effectResolvedAt(timeAt(timeMs))

fun EditorProject.activeMainFx(timeMs: Long): List<ActiveFx> {
    val t = timeMs.coerceIn(0L, (mainTrackDurationMs - 1).coerceAtLeast(0L))
    return mainEffects().filter { !it.canvas }.allActiveAt(t).map {
        val o = it.ownerAt(t)
        ActiveFx(o.effect, o.effectIntensity, o.effectSpeed, o.effectSize, o.effectBlend, it.timeAt(t), o.effectRef, o.effectMusicSync, o.effectVizSensitivity, o.effectVizHue, o.effectVizPosX, o.effectVizPosY, o.effectMusicReaction)
    }.filter { EffectShader.isShaderEffect(it.effect) }
}

/** Canvas-wide effects ("All videos") running at [timeMs], clock = time since each one started. */
fun EditorProject.canvasFxAt(timeMs: Long): List<ActiveFx> =
    mainEffects().filter { it.canvas }.allActiveAt(timeMs).map {
        val o = it.ownerAt(timeMs)
        ActiveFx(o.effect, o.effectIntensity, o.effectSpeed, o.effectSize, o.effectBlend, it.timeAt(timeMs), o.effectRef, o.effectMusicSync, o.effectVizSensitivity, o.effectVizHue, o.effectVizPosX, o.effectVizPosY, o.effectMusicReaction)
    }.filter { EffectShader.isShaderEffect(it.effect) }

/** All effects running on overlay [pip] at [timeMs]: its own effect plus every Effect-lane item aimed at it. */
fun EditorProject.activePipFx(pip: PipLayer, timeMs: Long): List<ActiveFx> {
    val out = ArrayList<Pair<Long, ActiveFx>>()
    if (pip.effect != VideoEffectPreset.NONE) {
        val r = pip.effectRange()
        if (timeMs >= r.startMs && timeMs < r.endMs) {
            val rp = pip.effectResolvedAt(pip.effectTimeAt(timeMs))
            out += r.startMs to ActiveFx(rp.effect, rp.effectIntensity, rp.effectSpeed, rp.effectSize, rp.effectBlend, pip.effectTimeAt(timeMs), rp.effectRef, rp.effectMusicSync, rp.effectVizSensitivity, rp.effectVizHue, rp.effectVizPosX, rp.effectVizPosY, rp.effectMusicReaction)
        }
    }
    effectLayers
        .filter { it.hitsPip(pip.id) && !it.isCanvas() && it.effect != VideoEffectPreset.NONE && timeMs >= it.startMs && timeMs < it.endMs }
        .forEach { l ->
            out += l.startMs to ActiveFx(l.resolvedAt(timeMs).effect, l.resolvedAt(timeMs).intensity, l.resolvedAt(timeMs).speed, l.resolvedAt(timeMs).size, l.resolvedAt(timeMs).blend, (timeMs - l.startMs).coerceAtLeast(0L), l.ref, l.musicSync, l.resolvedAt(timeMs).vizSensitivity, l.resolvedAt(timeMs).vizHue, l.resolvedAt(timeMs).vizPosX, l.resolvedAt(timeMs).vizPosY, l.musicReaction)
        }
    return out.sortedBy { it.first }.map { it.second }.filter { EffectShader.isShaderEffect(it.effect) }
}

/** The main-track effect running at [timeMs] (clamped into the video), or null. */
fun EditorProject.activeMainEffect(timeMs: Long): MainEffect? =
    mainEffects().activeAt(timeMs.coerceIn(0L, (mainTrackDurationMs - 1).coerceAtLeast(0L)))

/** [clip] as it must be drawn at [timeMs] (which may carry an effect that started on an earlier clip). */
fun EditorProject.withActiveEffect(clip: MediaClip, timeMs: Long): MediaClip {
    val fx = activeMainEffect(timeMs)
    val owner = fx?.ownerAt(timeMs)
    return clip.copy(
        effect = fx?.effect ?: VideoEffectPreset.NONE,
        effectIntensity = owner?.effectIntensity ?: clip.effectIntensity,
        effectSpeed = owner?.effectSpeed ?: clip.effectSpeed,
        effectSize = owner?.effectSize ?: clip.effectSize,
        effectBlend = owner?.effectBlend ?: clip.effectBlend,
        effectRef = fx?.owner?.effectRef ?: "",
        effectMusicSync = fx?.owner?.effectMusicSync ?: clip.effectMusicSync,
        effectVizSensitivity = fx?.owner?.effectVizSensitivity ?: clip.effectVizSensitivity,
        effectVizHue = fx?.owner?.effectVizHue ?: clip.effectVizHue,
        effectVizPosX = fx?.owner?.effectVizPosX ?: clip.effectVizPosX,
        effectVizPosY = fx?.owner?.effectVizPosY ?: clip.effectVizPosY
    )
}

val MainEffect.effect: VideoEffectPreset get() = owner.effect
val MainEffect.effectIntensity: Float get() = owner.effectIntensity

/** The item with its effect removed (also resets where it sat and how far it had played). */
fun MediaClip.withoutEffect(): MediaClip = copy(
    effect = VideoEffectPreset.NONE, effectOffsetMs = 0L, effectDurationMs = -1L, effectOnClip = false, effectLeadMs = 0L,
    effectSpeed = 1f, effectSize = 1f, effectBlend = 1f, effectKeyframes = emptyList(), effectRef = "", effectMusicSync = false
)

fun PipLayer.withoutEffect(): PipLayer = copy(
    effect = VideoEffectPreset.NONE, effectOffsetMs = 0L, effectDurationMs = -1L, effectOnClip = false, effectLeadMs = 0L,
    effectSpeed = 1f, effectSize = 1f, effectBlend = 1f, effectKeyframes = emptyList(), effectRef = "", effectMusicSync = false
)


// ---------------------------------------------------------------------------------------------------------------
// Filter / Adjust items on the timeline. They are timed items of the Effect lane (selectable, movable, trimmable,
// deletable, editable again) and are drawn by the preview and the exporter from the SAME functions below, so what
// is seen is what is exported. With a clip / overlay selected the item is created exactly over that clip / overlay;
// with nothing selected it is created at the playhead.
// ---------------------------------------------------------------------------------------------------------------

/** What the Filter / Adjust items add to ONE picture at one moment (null fields = nothing to apply). */
data class FilterLook(val preset: FilterPreset, val intensity: Float, val matrix: List<Float> = emptyList())

data class ColorLook(val filters: List<FilterLook>, val adjust: AdjustParams?) {
    val isEmpty: Boolean get() = filters.isEmpty() && adjust == null
}

/** Sum of several Adjust values (each one with its Auto share included), clamped to the slider ranges. */
fun mergeAdjust(list: List<AdjustParams>): AdjustParams? {
    val items = list.map { it.effective() }.filter { !it.isNeutral }
    if (items.isEmpty()) return null
    if (items.size == 1) return items[0].copy(autoIntensity = 0f)
    fun sum(f: (AdjustParams) -> Float, lo: Float, hi: Float) = items.sumOf { f(it).toDouble() }.toFloat().coerceIn(lo, hi)
    return AdjustParams(
        exposure = sum({ it.exposure }, -100f, 100f), brilliance = sum({ it.brilliance }, -100f, 100f),
        highlights = sum({ it.highlights }, -100f, 100f), shadows = sum({ it.shadows }, -100f, 100f),
        contrast = sum({ it.contrast }, -100f, 100f), brightness = sum({ it.brightness }, -100f, 100f),
        blackPoint = sum({ it.blackPoint }, -100f, 100f), saturation = sum({ it.saturation }, -100f, 100f),
        vibrance = sum({ it.vibrance }, -100f, 100f), warmth = sum({ it.warmth }, -100f, 100f),
        tint = sum({ it.tint }, -100f, 100f), sharpness = sum({ it.sharpness }, 0f, 100f),
        definition = sum({ it.definition }, 0f, 100f), noiseReduction = sum({ it.noiseReduction }, 0f, 100f),
        vignette = sum({ it.vignette }, 0f, 100f)
    )
}

/** Adjust values at [k] strength (an uploaded filter's Intensity slider). */
fun AdjustParams.scaledBy(k: Float): AdjustParams {
    val t = k.coerceIn(0f, 1f)
    if (t >= 0.999f) return this
    return copy(
        autoIntensity = autoIntensity * t, exposure = exposure * t, brilliance = brilliance * t,
        highlights = highlights * t, shadows = shadows * t, contrast = contrast * t,
        brightness = brightness * t, blackPoint = blackPoint * t, saturation = saturation * t,
        vibrance = vibrance * t, warmth = warmth * t, tint = tint * t,
        sharpness = sharpness * t, definition = definition * t,
        noiseReduction = noiseReduction * t, vignette = vignette * t
    )
}

private fun EditorProject.colorLookOf(layers: List<EffectLayer>, timeMs: Long = 0L): ColorLook {
    val layers = layers.map { it.resolvedAt(timeMs) }
    val sorted = layers.sortedBy { it.startMs }
    return ColorLook(
        sorted.filter {
            it.isFilter && it.filterIntensity > 0.01f &&
                (it.filter != FilterPreset.NONE || it.filterMatrix.size == 20)
        }.map { FilterLook(it.filter, it.filterIntensity, it.filterMatrix) },
        // Adjust items, plus uploaded filters that carry Adjust values (scaled by their Intensity).
        mergeAdjust(sorted.filter { it.isAdjust || it.isFilter }.map {
            if (it.isFilter) it.adjust.scaledBy(it.filterIntensity) else it.adjust
        })
    )
}

/** Filter / Adjust items that colour the main picture at [timeMs]. */
fun EditorProject.mainColorLook(timeMs: Long): ColorLook = colorLookOf(effectLayers.filter { it.isColorItem && it.hitsMain() && timeMs >= it.startMs && timeMs < it.endMs }, timeMs)

/** Filter / Adjust items that colour overlay [pipId] at [timeMs]. */
fun EditorProject.pipColorLook(pipId: String, timeMs: Long): ColorLook = colorLookOf(effectLayers.filter { it.isColorItem && it.hitsPip(pipId) && timeMs >= it.startMs && timeMs < it.endMs }, timeMs)

/** One piece of main-track time [startMs, endMs) with the same Filter / Adjust items running all along. */
data class ColorPiece(val startMs: Long, val endMs: Long, val look: ColorLook)

/** The Filter / Adjust pieces that fall inside [fromMs, toMs) of the main track (cut where an item starts or ends). */
fun EditorProject.mainColorPieces(fromMs: Long, toMs: Long): List<ColorPiece> {
    val items = effectLayers.filter { it.isColorItem && it.hitsMain() && it.endMs > fromMs && it.startMs < toMs }
    if (items.isEmpty()) return emptyList()
    val kfCuts = items.flatMap { l -> l.keyframes.map { l.startMs + it.timeMs } }
    val baseCuts = (items.flatMap { listOf(it.startMs, it.endMs) } + kfCuts + fromMs + toMs)
        .filter { it in fromMs..toMs }.distinct().sorted()
    // Keyframed values change continuously: export in 100 ms steps so they move smoothly.
    val cuts = if (items.none { it.keyframes.isNotEmpty() }) baseCuts else baseCuts.zipWithNext()
        .flatMap { (a, b) -> generateSequence(a) { it + 100L }.takeWhile { it < b }.toList() } + toMs
    return cuts.distinct().sorted().zipWithNext().mapNotNull { (a, b) ->
        val look = colorLookOf(items.filter { a >= it.startMs && a < it.endMs }, (a + b) / 2)
        if (look.isEmpty) null else ColorPiece(a, b, look)
    }
}
