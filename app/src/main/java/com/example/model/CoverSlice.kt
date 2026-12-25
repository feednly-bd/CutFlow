package com.example.model

/**
 * A short slice of the project starting exactly at [timeMs], for rendering ONE
 * cover frame with everything the preview shows at that moment — main clip,
 * overlays, text, stickers, effects, filters, details, background — through the
 * same composition the export uses. Nothing visible at that moment is dropped:
 * every layer overlapping the slice is kept, shifted so the moment is t=0 while
 * each layer's local progress (keyframes, animations, effect clock) is preserved.
 */
fun EditorProject.sliceForCoverAt(timeMs: Long, durationMs: Long = 400L): EditorProject? {
    if (clips.isEmpty()) return null
    var clipStart = 0L
    var index = -1
    var offsetMs = 0L
    for ((i, clip) in clips.withIndex()) {
        val end = clipStart + clip.timelineDurationMs
        if (timeMs < end || i == clips.lastIndex) {
            index = i
            offsetMs = (timeMs - clipStart).coerceIn(0L, clip.timelineDurationMs)
            break
        }
        clipStart = end
    }
    if (index < 0) return null
    val clip = clips[index]
    val sliceStartMs = clipStart + offsetMs

    val slicedClip = if (clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame) {
        clip.copy(
            trimStartMs = 0L,
            trimEndMs = durationMs,
            keyframes = clip.keyframes.map { it.copy(timeMs = it.timeMs - offsetMs) },
            effectOffsetMs = clip.effectOffsetMs - offsetMs,
            effectLeadMs = clip.effectLeadMs + offsetMs,
            animation = AnimationParams(),
            transition = TransitionParams()
        )
    } else {
        val mediaOffset = KeyframeEngine.mediaOffsetMs(clip.baseTransform(), clip.keyframes, offsetMs)
        val newTrimStart = (clip.trimStartMs + mediaOffset)
            .coerceIn(clip.trimStartMs, (clip.trimEndMs - 1L).coerceAtLeast(clip.trimStartMs))
        val span = (durationMs * clip.speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(100L)
        clip.copy(
            trimStartMs = newTrimStart,
            trimEndMs = minOf(clip.trimEndMs, newTrimStart + span)
                .coerceAtLeast(newTrimStart + 1L),
            // Local clocks shift with the slice, so the frame at t=0 is exactly
            // the frame the preview shows at the chosen moment.
            keyframes = clip.keyframes.map { it.copy(timeMs = it.timeMs - offsetMs) },
            effectOffsetMs = clip.effectOffsetMs - offsetMs,
            effectLeadMs = clip.effectLeadMs + offsetMs,
            // In/out animation and the cut transition already played by this
            // moment (or have not started): never replay them on the cover.
            animation = AnimationParams(),
            transition = TransitionParams()
        )
    }

    fun overlaps(start: Long, end: Long): Boolean =
        end > sliceStartMs && start < sliceStartMs + durationMs

    return copy(
        coverUri = null,
        coverLocked = false,
        clips = listOf(slicedClip),
        pipLayers = pipLayers
            .filter { overlaps(it.startTimeMs, it.endTimeMs) }
            .map { it.copy(startTimeMs = it.startTimeMs - sliceStartMs) },
        audioLayers = emptyList(),
        textLayers = textLayers
            .filter { overlaps(it.startTimeMs, it.endTimeMs) }
            .map { it.copy(startTimeMs = it.startTimeMs - sliceStartMs) },
        stickerLayers = stickerLayers
            .filter { overlaps(it.startTimeMs, it.endTimeMs) }
            .map { it.copy(startTimeMs = it.startTimeMs - sliceStartMs) },
        details = details
            .filter { it.visibleAt(sliceStartMs) || overlaps(it.startMs, if (it.endMs == 0L) Long.MAX_VALUE else it.endMs) }
            .map {
                it.copy(
                    startMs = it.startMs - sliceStartMs,
                    endMs = if (it.endMs == 0L) 0L else it.endMs - sliceStartMs
                )
            },
        effectLayers = effectLayers
            .filter { overlaps(it.startMs, if (it.endMs == 0L) Long.MAX_VALUE else it.endMs) }
            .map {
                it.copy(
                    startMs = it.startMs - sliceStartMs,
                    endMs = if (it.endMs == 0L) 0L else it.endMs - sliceStartMs
                )
            }
    )
}
