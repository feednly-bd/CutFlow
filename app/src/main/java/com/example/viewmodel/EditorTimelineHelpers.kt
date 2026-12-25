package com.example.viewmodel

import com.example.model.effectRange
import com.example.model.EditorProject
import com.example.model.KeyframeEngine
import com.example.model.baseTransform
import com.example.model.MediaClip
import com.example.model.SelectionTarget
import java.util.UUID

data class ClipTimelineWindow(
    val clip: MediaClip,
    val index: Int,
    val startMs: Long,
    val endMs: Long
)

object EditorTimelineHelpers {

    /**
     * Where a new main clip goes, decided by the playhead: at the very start -> 0 (front), at / past the very end ->
     * clips.size (back), otherwise the cut between two clips that is NEAREST to the playhead (a clip is never split).
     */
    fun insertionIndexForPlayhead(clips: List<MediaClip>, playheadMs: Long): Int {
        if (clips.isEmpty()) return 0
        var cursor = 0L
        var bestIndex = 0
        var bestDist = Long.MAX_VALUE
        // Cut i sits before clip i; cut clips.size is the very end.
        for (i in 0..clips.size) {
            val dist = kotlin.math.abs(playheadMs - cursor)
            if (dist < bestDist) { bestDist = dist; bestIndex = i }
            if (i < clips.size) cursor += clips[i].timelineDurationMs
        }
        return bestIndex
    }

    /**
     * Shortest segment a split may leave, on EVERY timeline: 1 ms. A cut is
     * allowed at any position strictly inside the clip, down to 1 ms from
     * either edge, and the cut lands exactly on the playhead millisecond -
     * no frame-grid snapping, no rounding to 100/250/400 ms.
     */
    const val MIN_SPLIT_EDGE_MS = 1L
    /** Shortest source span a half may keep (matches MediaClip.rawSpanMs). */
    private const val MIN_SEGMENT_RAW_MS = 1L

    /** True when [localMs] is a legal split point inside a [durationMs] clip (>= 1 ms from both edges). */
    fun canSplitAt(localMs: Long, durationMs: Long): Boolean =
        localMs >= MIN_SPLIT_EDGE_MS && durationMs - localMs >= MIN_SPLIT_EDGE_MS

    fun computeClipWindows(clips: List<MediaClip>): List<ClipTimelineWindow> {
        var cursor = 0L
        return clips.mapIndexed { index, clip ->
            val dur = clip.timelineDurationMs
            val win = ClipTimelineWindow(clip, index, cursor, cursor + dur)
            cursor += dur
            win
        }
    }

    fun findActiveClipAt(clips: List<MediaClip>, playheadMs: Long): ClipTimelineWindow? {
        val windows = computeClipWindows(clips)
        if (windows.isEmpty()) return null
        return windows.firstOrNull { playheadMs in it.startMs until it.endMs } ?: windows.last()
    }

    fun splitClipAt(project: EditorProject, target: SelectionTarget, playheadMs: Long): EditorProject {
        return when (target) {
            is SelectionTarget.MainClip -> {
                val windows = computeClipWindows(project.clips)
                val win = windows.firstOrNull { it.clip.id == target.clipId } ?: return project
                val clip = win.clip
                // 1) Playhead -> position inside this clip (exact, straight from the timeline's time state).
                val localMs = playheadMs - win.startMs
                if (!canSplitAt(localMs, clip.timelineDurationMs)) return project

                // 2) Clip position -> source-media timestamp, exactly on the playhead
                //    millisecond (rounded only to whole source ms, the model's unit).
                val isStill = clip.type == com.example.model.ClipMediaType.IMAGE || clip.isFreezeFrame
                val lo = clip.trimStartMs + MIN_SEGMENT_RAW_MS
                val hi = clip.trimEndMs - MIN_SEGMENT_RAW_MS
                if (lo > hi) return project
                val rawAtPlayhead = clip.trimStartMs +
                    if (isStill) localMs
                    else if (clip.keyframes.isEmpty()) Math.round(localMs * clip.speed.coerceIn(0.25f, 4.0f).toDouble())
                    else KeyframeEngine.mediaOffsetMs(clip.baseTransform(), clip.keyframes, localMs)
                val splitRaw = rawAtPlayhead.coerceIn(lo, hi)
                val splitLocalMs = localMs

                // 3) Only the clip structure changes: both halves keep the same media reference (original + proxy),
                //    source in/out points, transform, crop, filters... The first half keeps its id (selection stays
                //    valid, nothing keyed on it resets); the cut between the halves has no transition.
                val first = clip.copy(
                    trimEndMs = splitRaw,
                    transition = com.example.model.TransitionParams()
                )
                var second = clip.copy(id = UUID.randomUUID().toString(), trimStartMs = splitRaw)
                if (clip.effectOnClip) {
                    // An effect sitting on the clip stays on BOTH halves and carries on exactly where it was:
                    // the second half starts with the effect time the first half had reached (no restart at the cut).
                    second = second.copy(effectLeadMs = clip.effectLeadMs + splitLocalMs)
                } else if (clip.effectDurationMs >= 0L) {
                    // A hand-set effect window stays with the first half (it already runs on over the second).
                    second = second.copy(
                        effect = com.example.model.VideoEffectPreset.NONE, effectOffsetMs = 0L, effectDurationMs = -1L)
                }
                val (kfA, kfB) = KeyframeEngine.split(clip.baseTransform(), clip.keyframes, splitLocalMs)
                val updated = project.clips.toMutableList()
                updated[win.index] = first.copy(keyframes = kfA)
                updated.add(win.index + 1, second.copy(keyframes = kfB))
                project.copy(clips = updated)
            }
            is SelectionTarget.Pip -> {
                val layer = project.pipLayers.firstOrNull { it.id == target.layerId } ?: return project
                val localMs = playheadMs - layer.startTimeMs
                if (!canSplitAt(localMs, layer.timelineDurationMs)) return project
                val rawAtPlayhead = layer.trimStartMs + KeyframeEngine.mediaOffsetMs(layer.baseTransform(), layer.keyframes, layer.loopedLocalMs(localMs))
                val lo = layer.trimStartMs + MIN_SEGMENT_RAW_MS
                val hi = layer.trimEndMs - MIN_SEGMENT_RAW_MS
                if (lo > hi) return project
                val splitRaw = rawAtPlayhead.coerceIn(lo, hi)
                val firstDurMs = localMs
                val (kfA, kfB) = KeyframeEngine.split(layer.baseTransform(), layer.keyframes, firstDurMs)
                // The first half keeps the layer's id, exactly like a main-clip split: the lane is
                // keyed by id, so the first half's filmstrip composition (its stored-frame map,
                // decoded ratio, visible-tile window) survives the split untouched and its frames
                // never disappear/reappear. Only the second half is a new item, and it draws the
                // same stored source frames synchronously from the memory cache. (Both halves used
                // to get fresh ids, remounting both strips: empty frame map, ratio reset to 16:9,
                // placeholder flash while stored frames re-loaded - the overlay flicker.)
                val first = layer.copy(trimEndMs = splitRaw, keyframes = kfA)
                val second = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = layer.startTimeMs + firstDurMs, // contiguous with the first half
                    trimStartMs = splitRaw,
                    keyframes = kfB
                )
                // Each half keeps only its own part of the effect window.
                val fx = layer.effectRange()
                fun part(l: com.example.model.PipLayer): com.example.model.PipLayer {
                    if (layer.effectOnClip) {
                        // On-clip effect: stays on both halves; the second half continues the effect's clock.
                        return if (l.startTimeMs == layer.startTimeMs) l
                        else l.copy(effectLeadMs = layer.effectLeadMs + firstDurMs)
                    }
                    val from = maxOf(fx.startMs, l.startTimeMs)
                    val to = minOf(fx.endMs, l.endTimeMs)
                    return if (to > from) l.copy(effectOffsetMs = from - l.startTimeMs, effectDurationMs = to - from)
                    else l.copy(effect = com.example.model.VideoEffectPreset.NONE, effectOffsetMs = 0L, effectDurationMs = -1L)
                }
                project.copy(
                    pipLayers = project.pipLayers.flatMap {
                        if (it.id == layer.id) listOf(part(first), part(second)) else listOf(it)
                    }
                )
            }
            is SelectionTarget.Audio -> {
                val layer = project.audioLayers.firstOrNull { it.id == target.layerId } ?: return project
                val localMs = playheadMs - layer.startTimeMs
                if (!canSplitAt(localMs, layer.timelineDurationMs)) return project
                val lo = layer.trimStartMs + MIN_SEGMENT_RAW_MS
                val hi = layer.trimEndMs - MIN_SEGMENT_RAW_MS
                if (lo > hi) return project
                val splitRaw = (layer.trimStartMs +
                    KeyframeEngine.mediaOffsetMs(layer.baseTransform(), layer.keyframes, localMs)).coerceIn(lo, hi)
                val (kfA, kfB) = KeyframeEngine.split(layer.baseTransform(), layer.keyframes, localMs)
                val first = layer.copy(id = UUID.randomUUID().toString(), trimEndMs = splitRaw, keyframes = kfA)
                val second = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = playheadMs,
                    trimStartMs = splitRaw,
                    keyframes = kfB
                )
                project.copy(
                    audioLayers = project.audioLayers.flatMap {
                        if (it.id == layer.id) listOf(first, second) else listOf(it)
                    }
                )
            }
            is SelectionTarget.Text -> {
                val layer = project.textLayers.firstOrNull { it.id == target.layerId } ?: return project
                val localMs = playheadMs - layer.startTimeMs
                if (!canSplitAt(localMs, layer.durationMs)) return project
                val (kfA, kfB) = KeyframeEngine.split(layer.baseTransform(), layer.keyframes, localMs)
                val first = layer.copy(
                    id = UUID.randomUUID().toString(), durationMs = localMs, keyframes = kfA,
                    trackPoints = layer.trackPoints.filter { it.timeMs <= localMs }
                )
                val second = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = playheadMs,
                    durationMs = layer.durationMs - localMs,
                    keyframes = kfB,
                    trackPoints = layer.trackPoints.filter { it.timeMs >= localMs }
                        .map { it.copy(timeMs = it.timeMs - localMs) }
                )
                project.copy(
                    textLayers = project.textLayers.flatMap {
                        if (it.id == layer.id) listOf(first, second) else listOf(it)
                    }
                )
            }
            is SelectionTarget.Sticker -> {
                val layer = project.stickerLayers.firstOrNull { it.id == target.layerId } ?: return project
                val localMs = playheadMs - layer.startTimeMs
                if (!canSplitAt(localMs, layer.durationMs)) return project
                val (kfA, kfB) = KeyframeEngine.split(layer.baseTransform(), layer.keyframes, localMs)
                val first = layer.copy(id = UUID.randomUUID().toString(), durationMs = localMs, keyframes = kfA)
                val second = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = playheadMs,
                    durationMs = layer.durationMs - localMs,
                    keyframes = kfB
                )
                project.copy(
                    stickerLayers = project.stickerLayers.flatMap {
                        if (it.id == layer.id) listOf(first, second) else listOf(it)
                    }
                )
            }
            SelectionTarget.None -> project
        }
    }

    /** The later of the two items a split of [target] created, or null when nothing was cut. */
    fun rightHalfOf(before: EditorProject, after: EditorProject, target: SelectionTarget): SelectionTarget? {
        fun <T> added(old: List<T>, new: List<T>, id: (T) -> String): List<T> {
            val known = old.mapTo(HashSet()) { id(it) }
            return new.filter { id(it) !in known }
        }
        return when (target) {
            is SelectionTarget.MainClip -> added(before.clips, after.clips) { it.id }
                .lastOrNull()?.let { target.copy(clipId = it.id) }
            is SelectionTarget.Pip -> added(before.pipLayers, after.pipLayers) { it.id }
                .maxByOrNull { it.startTimeMs }?.let { target.copy(layerId = it.id) }
            is SelectionTarget.Audio -> added(before.audioLayers, after.audioLayers) { it.id }
                .maxByOrNull { it.startTimeMs }?.let { target.copy(layerId = it.id) }
            is SelectionTarget.Text -> added(before.textLayers, after.textLayers) { it.id }
                .maxByOrNull { it.startTimeMs }?.let { target.copy(layerId = it.id) }
            is SelectionTarget.Sticker -> added(before.stickerLayers, after.stickerLayers) { it.id }
                .maxByOrNull { it.startTimeMs }?.let { target.copy(layerId = it.id) }
            SelectionTarget.None -> null
        }
    }

    /** Where [target] sits on the timeline (end exclusive), or null when it does not exist. */
    fun timeRangeOf(project: EditorProject, target: SelectionTarget): LongRange? = when (target) {
        is SelectionTarget.MainClip -> computeClipWindows(project.clips)
            .firstOrNull { it.clip.id == target.clipId }
            ?.let { it.startMs until it.startMs + it.clip.timelineDurationMs }
        is SelectionTarget.Pip -> project.pipLayers.firstOrNull { it.id == target.layerId }
            ?.let { it.startTimeMs until it.endTimeMs }
        is SelectionTarget.Audio -> project.audioLayers.firstOrNull { it.id == target.layerId }
            ?.let { it.startTimeMs until it.endTimeMs }
        is SelectionTarget.Text -> project.textLayers.firstOrNull { it.id == target.layerId }
            ?.let { it.startTimeMs until it.endTimeMs }
        is SelectionTarget.Sticker -> project.stickerLayers.firstOrNull { it.id == target.layerId }
            ?.let { it.startTimeMs until it.endTimeMs }
        SelectionTarget.None -> null
    }

    /** Where the playhead must go to be on [startMs, endMs), or null when it is already there. */
    fun playheadOnto(playheadMs: Long, startMs: Long, endMs: Long): Long? = when {
        endMs <= startMs -> null
        playheadMs < startMs -> startMs
        playheadMs >= endMs -> endMs - 1
        else -> null
    }

    fun duplicateTarget(project: EditorProject, target: SelectionTarget): EditorProject {
        return when (target) {
            is SelectionTarget.MainClip -> {
                val idx = project.clips.indexOfFirst { it.id == target.clipId }
                if (idx < 0) return project
                val clone = project.clips[idx].copy(id = UUID.randomUUID().toString())
                val list = project.clips.toMutableList().apply { add(idx + 1, clone) }
                project.copy(clips = list)
            }
            is SelectionTarget.Pip -> {
                val layer = project.pipLayers.firstOrNull { it.id == target.layerId } ?: return project
                val clone = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = layer.endTimeMs,
                    trackIndex = -1
                )
                project.copy(pipLayers = project.pipLayers + clone)
            }
            is SelectionTarget.Audio -> {
                val layer = project.audioLayers.firstOrNull { it.id == target.layerId } ?: return project
                val clone = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = layer.endTimeMs
                )
                project.copy(audioLayers = project.audioLayers + clone)
            }
            is SelectionTarget.Text -> {
                val layer = project.textLayers.firstOrNull { it.id == target.layerId } ?: return project
                val clone = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = layer.endTimeMs
                )
                project.copy(textLayers = project.textLayers + clone)
            }
            is SelectionTarget.Sticker -> {
                val layer = project.stickerLayers.firstOrNull { it.id == target.layerId } ?: return project
                val clone = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = layer.endTimeMs
                )
                project.copy(stickerLayers = project.stickerLayers + clone)
            }
            SelectionTarget.None -> project
        }
    }

    fun deleteTarget(project: EditorProject, target: SelectionTarget): EditorProject {
        return when (target) {
            is SelectionTarget.MainClip -> project.copy(
                clips = project.clips.filterNot { it.id == target.clipId }
            )
            is SelectionTarget.Pip -> project.copy(
                pipLayers = project.pipLayers.filterNot { it.id == target.layerId },
                effectLayers = project.effectLayers.filterNot { it.pipId == target.layerId }.mapNotNull { l ->
                    val left = l.objects?.minus(target.layerId)
                    if (left != null && left.isEmpty()) null else l.copy(objects = left)
                }
            )
            is SelectionTarget.Audio -> project.copy(
                audioLayers = project.audioLayers.filterNot { it.id == target.layerId }
            )
            is SelectionTarget.Text -> project.copy(
                textLayers = project.textLayers.filterNot { it.id == target.layerId }
            )
            is SelectionTarget.Sticker -> project.copy(
                stickerLayers = project.stickerLayers.filterNot { it.id == target.layerId }
            )
            SelectionTarget.None -> project
        }
    }
}
