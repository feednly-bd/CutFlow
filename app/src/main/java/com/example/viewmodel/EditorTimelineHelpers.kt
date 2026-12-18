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

    /** A cut closer than this to a clip edge is ignored (it would leave a sliver). */
    private const val MIN_SPLIT_EDGE_MS = 250L
    /** Shortest source span a half may keep (matches MediaClip.rawSpanMs). */
    private const val MIN_SEGMENT_RAW_MS = 200L

    /**
     * Snaps a source timestamp to the nearest frame boundary of a [fps] video. Unknown fps (0) keeps millisecond
     * precision instead of guessing a frame rate.
     */
    fun snapToFrame(rawMs: Long, fps: Float): Long {
        if (fps < 1f) return rawMs
        val frameMs = 1000.0 / fps
        return (Math.round(rawMs / frameMs) * frameMs).toLong()
    }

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
                val localMs = (playheadMs - win.startMs).coerceIn(0L, clip.timelineDurationMs)
                if (localMs < MIN_SPLIT_EDGE_MS || (clip.timelineDurationMs - localMs) < MIN_SPLIT_EDGE_MS) return project

                // 2) Clip position -> source-media timestamp, snapped to a whole frame of the source.
                val isStill = clip.type == com.example.model.ClipMediaType.IMAGE || clip.isFreezeFrame
                val rawAtPlayhead = clip.trimStartMs + if (isStill) localMs else (localMs * clip.speed).toLong()
                val lo = clip.trimStartMs + MIN_SEGMENT_RAW_MS
                val hi = clip.trimEndMs - MIN_SEGMENT_RAW_MS
                if (lo > hi) return project
                val splitRaw = if (isStill) rawAtPlayhead else snapToFrame(rawAtPlayhead, clip.sourceFps).coerceIn(lo, hi)
                if (splitRaw - clip.trimStartMs < MIN_SEGMENT_RAW_MS || clip.trimEndMs - splitRaw < MIN_SEGMENT_RAW_MS) return project
                val splitLocalMs = if (isStill) splitRaw - clip.trimStartMs
                else ((splitRaw - clip.trimStartMs) / clip.speed.coerceIn(0.25f, 4.0f)).toLong()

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
                if (localMs < MIN_SPLIT_EDGE_MS || (layer.timelineDurationMs - localMs) < MIN_SPLIT_EDGE_MS) return project
                val rawAtPlayhead = layer.trimStartMs + KeyframeEngine.mediaOffsetMs(layer.baseTransform(), layer.keyframes, layer.loopedLocalMs(localMs))
                val splitRaw = if (layer.isVideo) snapToFrame(rawAtPlayhead, layer.sourceFps) else rawAtPlayhead
                if (splitRaw - layer.trimStartMs < MIN_SEGMENT_RAW_MS || layer.trimEndMs - splitRaw < MIN_SEGMENT_RAW_MS) return project
                val firstDurMs = if (layer.isVideo) ((splitRaw - layer.trimStartMs) / layer.speed.coerceIn(0.25f, 4.0f)).toLong()
                else splitRaw - layer.trimStartMs
                val (kfA, kfB) = KeyframeEngine.split(layer.baseTransform(), layer.keyframes, firstDurMs)
                val first = layer.copy(id = UUID.randomUUID().toString(), trimEndMs = splitRaw, keyframes = kfA, loopedDurationMs = 0L)
                val second = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = layer.startTimeMs + firstDurMs, // contiguous with the first half
                    trimStartMs = splitRaw,
                    keyframes = kfB,
                    loopedDurationMs = 0L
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
                if (localMs < 250L || (layer.timelineDurationMs - localMs) < 250L) return project
                val splitRaw = layer.trimStartMs + KeyframeEngine.mediaOffsetMs(layer.baseTransform(), layer.keyframes, localMs)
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
                if (localMs < 250L || (layer.durationMs - localMs) < 250L) return project
                val (kfA, kfB) = KeyframeEngine.split(layer.baseTransform(), layer.keyframes, localMs)
                val first = layer.copy(id = UUID.randomUUID().toString(), durationMs = localMs, keyframes = kfA)
                val second = layer.copy(
                    id = UUID.randomUUID().toString(),
                    startTimeMs = playheadMs,
                    durationMs = layer.durationMs - localMs,
                    keyframes = kfB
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
                if (localMs < 250L || (layer.durationMs - localMs) < 250L) return project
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
