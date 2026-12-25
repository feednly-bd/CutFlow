package com.example.model

/**
 * Up / down placement of items on the Audio, Text, Sticker and Effect lines of the timeline.
 *
 * It is the same system the Overlay (PIP) lane uses ([OverlayTracks]): every item sits on a line (row 0 = top line),
 * two items that overlap in time never share a line, and an item can be dragged to another line, to a new line above
 * everything (slot -1) or to a new line under everything (slot = line count).
 *
 * The chosen line of each item is stored by item id in [EditorProject.laneRows]; items without a stored line (new items,
 * projects saved before this existed) join at the very bottom line: on the bottom line when they fit there, otherwise
 * on a new line under everything.
 */
object LaneTracks {

    /** One item of a lane, in timeline milliseconds. */
    data class Span(val id: String, val startMs: Long, val durationMs: Long) {
        val endMs: Long get() = startMs + durationMs
    }

    private fun overlaps(a: Span, b: Span) = a.startMs < b.endMs && a.endMs > b.startMs

    /**
     * Line of every item (id -> row): compact (no empty line) and without two overlapping items on one line.
     * Items that have a stored line keep it (pushed one line down if they would clash); the others go onto the first
     * line where they fit.
     */
    fun resolve(spans: List<Span>, stored: Map<String, Int>): Map<String, Int> {
        val rows = HashMap<String, Int>()
        val placed = ArrayList<Span>()
        fun clashes(span: Span, row: Int) = placed.any { rows[it.id] == row && overlaps(it, span) }

        spans.filter { (stored[it.id] ?: -1) >= 0 }
            .sortedBy { stored.getValue(it.id) }   // stable: equal lines keep their list order
            .forEach { s ->
                var r = stored.getValue(s.id)
                while (clashes(s, r)) r++
                rows[s.id] = r
                placed += s
            }
        // New items join at the very bottom line (never on top): the bottom line when
        // they fit there, otherwise a new line under everything.
        spans.filter { (stored[it.id] ?: -1) < 0 }.forEach { s ->
            var r = rows.values.maxOrNull() ?: 0
            while (clashes(s, r)) r++
            rows[s.id] = r
            placed += s
        }
        return compact(rows)
    }

    private fun compact(rows: Map<String, Int>): Map<String, Int> {
        val used = rows.values.distinct().sorted()
        val map = used.withIndex().associate { (i, r) -> r to i }
        return rows.mapValues { map.getValue(it.value) }
    }

    /** Number of lines in use (at least 1, so an empty lane still shows its one line). */
    fun rowCount(rows: Map<String, Int>): Int = ((rows.values.maxOrNull() ?: -1) + 1).coerceAtLeast(1)

    /**
     * Moves item [id] to timeline slot [targetSlot] (0 until line count: that line; -1: a new line on top; line count:
     * a new line at the bottom). When it overlaps something on the target line, a new line is opened for it right there
     * (above the line when it came from below, under it when it came from above).
     *
     * Returns the new [stored] map (the lines of every item in [spans] written into it), or [stored] when nothing moved.
     */
    fun moveToSlot(spans: List<Span>, stored: Map<String, Int>, id: String, targetSlot: Int): Map<String, Int> {
        val count = rowCount(resolve(spans, stored))
        val slot = targetSlot.coerceIn(-1, count)
        val pos = when {
            slot < 0 -> 0
            slot >= count -> count * 2
            else -> slot * 2 + 1
        }
        return moveToPos(spans, stored, id, pos)
    }

    /**
     * Half-step version of [moveToSlot]: line r sits at position 2r + 1 and the gap in front of line g (a NEW line
     * between line g - 1 and line g) at the even position 2g; 0 = a new line on top, 2 x line count = a new line at
     * the bottom. Dropping on an even position ALWAYS gives the item a line of its own, even when it would fit into
     * a free gap of another line; dropping on an odd position joins that line (or opens a line next to it when the
     * item overlaps something there).
     */
    fun moveToPos(spans: List<Span>, stored: Map<String, Int>, id: String, targetPos: Int): Map<String, Int> {
        val moving = spans.firstOrNull { it.id == id } ?: return stored
        val base = resolve(spans, stored)
        val count = rowCount(base)
        val from = base[id] ?: 0
        val target = targetPos.coerceIn(0, count * 2)

        // Half steps: line r sits at 2r + 1, the gaps between the lines at the even numbers.
        val pos = HashMap<String, Int>()
        spans.forEach { pos[it.id] = (base[it.id] ?: 0) * 2 + 1 }
        val others = spans.filter { it.id != id }
        val newPos = if (target % 2 == 0) target else {
            val slot = (target - 1) / 2
            val clash = others.any { pos[it.id] == target && overlaps(it, moving) }
            when {
                !clash -> target
                slot < from -> slot * 2
                else -> slot * 2 + 2
            }
        }
        pos[id] = newPos
        val used = pos.values.distinct().sorted()
        val renumber = used.withIndex().associate { (i, p) -> p to i }
        val next = HashMap(stored)
        pos.forEach { (k, p) -> next[k] = renumber.getValue(p) }
        // An unchanged picture is not a change (no empty undo step).
        return if (resolve(spans, next) == base) stored else next
    }
}

/**
 * Main timeline workspace display rule (display only - nothing is deleted, merged or
 * changed): in the main workspace each option (Overlay / Audio / Text / Sticker /
 * Effect / Visualizer) occupies ONE line, filled with no empty space. The latest
 * added timeline covers its own span; wherever it does not reach, the older
 * timelines show through, so the line always shows the newest timeline that covers
 * each moment (a 3-minute timeline with a newer one starting 5s in shows the old one
 * for the first 5s, the new one from 5s, and whichever is longer at the end).
 * Timelines that start at the very same place: the older ones are hidden under the
 * newest there and are shown as a thin thread line above it instead.
 * The single-lane editing view of a section is not collapsed and keeps showing every
 * item on its own line, exactly as before.
 */
object MainWorkspaceDisplay {

    /** One visible piece of the item at [index] (added order, oldest first) on the one line. */
    data class Piece(val index: Int, val startMs: Long, val endMs: Long)

    /**
     * The visible pieces of [spans] (in added order, oldest first) when they are laid
     * on one line, newest on top: each item shows wherever no newer item covers it.
     */
    fun visiblePieces(spans: List<LaneTracks.Span>): List<Piece> {
        val out = ArrayList<Piece>()
        spans.forEachIndexed { i, span ->
            var pieces = listOf(span.startMs to span.endMs)
            for (j in i + 1 until spans.size) {
                val newer = spans[j]
                pieces = pieces.flatMap { (start, end) ->
                    when {
                        newer.endMs <= start || newer.startMs >= end -> listOf(start to end)
                        newer.startMs <= start && newer.endMs >= end -> emptyList()
                        newer.startMs <= start -> listOf(newer.endMs to end)
                        newer.endMs >= end -> listOf(start to newer.startMs)
                        else -> listOf(start to newer.startMs, newer.endMs to end)
                    }
                }
                if (pieces.isEmpty()) break
            }
            pieces.filter { it.second > it.first }.forEach { out += Piece(i, it.first, it.second) }
        }
        return out.sortedBy { it.startMs }
    }

    /**
     * Thread-line pieces (startMs to endMs): where several timelines start at the very
     * same place, the part of the older ones hidden under the newer ones starting
     * there, drawn as a thin thread above the line.
     */
    fun threadPieces(spans: List<LaneTracks.Span>): List<Pair<Long, Long>> {
        val hidden = ArrayList<Pair<Long, Long>>()
        spans.groupBy { it.startMs }.values.filter { it.size > 1 }.forEach { sameStart ->
            // sameStart keeps added order: every item but the last is older than the next.
            sameStart.forEachIndexed { i, older ->
                for (j in i + 1 until sameStart.size) {
                    val newer = sameStart[j]
                    val start = maxOf(older.startMs, newer.startMs)
                    val end = minOf(older.endMs, newer.endMs)
                    if (end > start) hidden += start to end
                }
            }
        }
        // Merge overlapping / touching pieces into single thread stretches.
        val merged = ArrayList<Pair<Long, Long>>()
        hidden.sortedBy { it.first }.forEach { piece ->
            val last = merged.lastOrNull()
            if (last != null && piece.first <= last.second) {
                merged[merged.lastIndex] = last.first to maxOf(last.second, piece.second)
            } else merged += piece
        }
        return merged
    }
}
