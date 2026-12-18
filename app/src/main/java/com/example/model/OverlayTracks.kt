package com.example.model

/**
 * Overlay (PIP) timeline rows = layer order.
 *
 * Row 0 is the top line of the overlay timeline. An overlay on a higher line (smaller row number) is drawn ABOVE
 * the overlays on the lines under it, in the preview and in the export. Dragging an overlay up or down in the
 * timeline therefore moves the layer up or down on the canvas.
 */
object OverlayTracks {

    private fun overlaps(a: PipLayer, b: PipLayer) =
        a.startTimeMs < b.endTimeMs && a.endTimeMs > b.startTimeMs

    /**
     * Row of every overlay (id -> row), compact (no empty rows) and without two overlapping overlays on one row.
     * Overlays that have no row yet are put on the top row (newest on top, as before); when the top row is taken
     * at that time, the existing rows move down by one.
     */
    fun resolveRows(layers: List<PipLayer>): Map<String, Int> {
        val rows = HashMap<String, Int>()
        // 1) Overlays that already have a row keep it (kept apart if two of them clash).
        val placed = ArrayList<PipLayer>()
        layers.filter { it.trackIndex >= 0 }
            .sortedBy { it.trackIndex }
            .forEach { l ->
                var r = l.trackIndex
                while (placed.any { rows[it.id] == r && overlaps(it, l) }) r++
                rows[l.id] = r
                placed += l
            }
        // 2) New overlays go to the top.
        layers.filter { it.trackIndex < 0 }.forEach { l ->
            val topTaken = placed.any { rows[it.id] == 0 && overlaps(it, l) }
            if (topTaken) placed.forEach { rows[it.id] = (rows[it.id] ?: 0) + 1 }
            rows[l.id] = 0
            placed += l
        }
        return compact(rows)
    }

    /** Renumbers the used rows to 0, 1, 2 ... so there are no empty lines. */
    private fun compact(rows: Map<String, Int>): Map<String, Int> {
        val used = rows.values.distinct().sorted()
        val map = used.withIndex().associate { (i, r) -> r to i }
        return rows.mapValues { map.getValue(it.value) }
    }

    fun rowCount(rows: Map<String, Int>): Int = (rows.values.maxOrNull() ?: -1) + 1

    /** All overlays with their row written into [PipLayer.trackIndex]. */
    fun normalized(layers: List<PipLayer>): List<PipLayer> {
        val rows = resolveRows(layers)
        return layers.map { it.copy(trackIndex = rows[it.id] ?: 0) }
    }

    /** Overlays in drawing order: the bottom line first, the top line last (= on top). */
    fun drawOrder(layers: List<PipLayer>): List<PipLayer> {
        if (layers.size < 2) return layers
        val rows = resolveRows(layers)
        return layers.sortedByDescending { rows[it.id] ?: 0 } // stable: equal rows keep their list order
    }

    /**
     * Moves overlay [id] to timeline slot [targetSlot]:
     *  - 0 until rowCount: that existing line,
     *  - -1: a new line above everything, rowCount: a new line under everything.
     * When the overlay overlaps something on the target line, a new line is opened for it right there (above the
     * line when it came from below, under it when it came from above), so nothing ever ends up on the same line.
     */
    fun moveToSlot(layers: List<PipLayer>, id: String, targetSlot: Int): List<PipLayer> {
        val base = normalized(layers)
        val count = rowCount(base.associate { it.id to it.trackIndex })
        val slot = targetSlot.coerceIn(-1, count)
        val pos = when {
            slot < 0 -> 0
            slot >= count -> count * 2
            else -> slot * 2 + 1
        }
        return moveToPos(layers, id, pos)
    }

    /**
     * Half-step version of [moveToSlot]: line r sits at 2r + 1, the gap in front of line g (a NEW line there) at the
     * even position 2g (0 = new top line, 2 x line count = new bottom line). An even position ALWAYS gives the overlay
     * a line of its own, even when it would fit into a free gap of another line.
     */
    fun moveToPos(layers: List<PipLayer>, id: String, targetPos: Int): List<PipLayer> {
        val base = normalized(layers)
        val moving = base.firstOrNull { it.id == id } ?: return layers
        val count = rowCount(base.associate { it.id to it.trackIndex })
        val from = moving.trackIndex
        val target = targetPos.coerceIn(0, count * 2)

        val pos = HashMap<String, Int>()
        base.forEach { pos[it.id] = it.trackIndex * 2 + 1 }
        val others = base.filter { it.id != id }
        val newPos: Int = if (target % 2 == 0) target else {
            val slot = (target - 1) / 2
            val clash = others.any { pos[it.id] == target && overlaps(it, moving) }
            when {
                !clash -> target
                slot < from -> slot * 2      // gap above the line
                else -> slot * 2 + 2         // gap under the line
            }
        }
        pos[id] = newPos
        val order = base.map { it.id }.distinct()
        val used = order.map { pos.getValue(it) }.distinct().sorted()
        val renumber = used.withIndex().associate { (i, p) -> p to i }
        return layers.map { l ->
            val p = pos[l.id]
            if (p == null) l else l.copy(trackIndex = renumber.getValue(p))
        }
    }
}
