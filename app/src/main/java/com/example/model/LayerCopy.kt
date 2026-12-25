package com.example.model

import java.util.UUID

/**
 * The "Copy" tool: the same item again, at the same time and with the same place / look on the canvas, on a new
 * timeline line directly under the original. (Duplicate puts its clone after the original in time instead.)
 */
object LayerCopy {

    fun newId(): String = UUID.randomUUID().toString()

    /** Copies the selected overlay / audio / text / sticker as [id]. Returns [p] unchanged for anything else. */
    fun copy(p: EditorProject, target: SelectionTarget, id: String): EditorProject = when (target) {
        is SelectionTarget.Pip -> {
            val layers = OverlayTracks.normalized(p.pipLayers)
            val src = layers.firstOrNull { it.id == target.layerId }
            if (src == null) p else {
                // Every line under the original moves down by one to open the new line.
                val moved = layers.map { if (it.trackIndex > src.trackIndex) it.copy(trackIndex = it.trackIndex + 1) else it }
                p.copy(pipLayers = moved + src.copy(id = id, trackIndex = src.trackIndex + 1))
            }
        }
        is SelectionTarget.Audio -> {
            val src = p.audioLayers.firstOrNull { it.id == target.layerId }
            if (src == null) p else p.copy(
                audioLayers = p.audioLayers + src.copy(id = id),
                laneRows = rowsBelow(p, p.audioLayers.map { LaneTracks.Span(it.id, it.startTimeMs, it.timelineDurationMs) }, src.id, id)
            )
        }
        is SelectionTarget.Text -> {
            val src = p.textLayers.firstOrNull { it.id == target.layerId }
            if (src == null) p else p.copy(
                textLayers = p.textLayers + src.copy(id = id),
                laneRows = rowsBelow(p, p.textLayers.map { LaneTracks.Span(it.id, it.startTimeMs, it.durationMs) }, src.id, id)
            )
        }
        is SelectionTarget.Sticker -> {
            val src = p.stickerLayers.firstOrNull { it.id == target.layerId }
            if (src == null) p else p.copy(
                stickerLayers = p.stickerLayers + src.copy(id = id),
                laneRows = rowsBelow(p, stickerLane(p), src.id, id)
            )
        }
        else -> p
    }

    /** Copies a selected Detail or Effect-lane item as [id]. */
    fun copyEffect(p: EditorProject, sourceId: String, id: String): EditorProject {
        val detail = p.details.firstOrNull { it.id == sourceId }
        if (detail != null) return p.copy(
            details = p.details + detail.copy(id = id),
            laneRows = rowsBelow(p, stickerLane(p), sourceId, id)
        )
        val fx = p.effectLayers.firstOrNull { it.id == sourceId } ?: return p
        // The same items the Effect lane shows: effects on the main canvas, then the overlay-only ones.
        val lane = p.laneMainEffects().map { (owner, r) -> LaneTracks.Span(owner.id, r.startMs, r.endMs - r.startMs) } +
            p.effectLayers.filter { it.isColorItem || (!it.hitsMain() && it.effect != VideoEffectPreset.NONE) }
                .map { LaneTracks.Span(it.id, it.startMs, it.endMs - it.startMs) }
        return p.copy(effectLayers = p.effectLayers + fx.copy(id = id), laneRows = rowsBelow(p, lane, sourceId, id))
    }

    /** The Sticker timeline: stickers and Details share it. */
    private fun stickerLane(p: EditorProject) =
        p.stickerLayers.map { LaneTracks.Span(it.id, it.startTimeMs, it.durationMs) } +
            p.details.map {
                val r = it.timelineRange(p.mainTrackDurationMs)
                LaneTracks.Span(it.id, r.startMs, r.endMs - r.startMs)
            }

    private fun rowsBelow(p: EditorProject, spans: List<LaneTracks.Span>, sourceId: String, newId: String): Map<String, Int> {
        val rows = LaneTracks.resolve(spans, p.laneRows)
        val row = rows[sourceId] ?: 0
        return p.laneRows + rows.mapValues { if (it.value > row) it.value + 1 else it.value } + (newId to row + 1)
    }
}
