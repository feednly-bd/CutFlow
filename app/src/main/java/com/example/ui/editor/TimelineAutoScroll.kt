package com.example.ui.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect

/**
 * How fast the timeline must scroll by itself while a layer is dragged, in px per second
 * (negative = towards the start, 0 = stay).
 *
 * It scrolls when the finger, or the layer's leading edge, comes within [zone] of a side of the timeline,
 * and only in the direction the layer is being dragged. A layer edge that was already there (or off screen)
 * when the drag began does not count, so a long layer does not start scrolling by itself.
 */
fun edgeAutoScrollSpeed(
    fingerX: Float,
    startFingerX: Float,
    grabOffset: Float,
    itemWidth: Float,
    viewLeft: Float,
    viewRight: Float,
    zone: Float,
    slop: Float,
    maxSpeed: Float
): Float {
    if (zone <= 0f || viewRight <= viewLeft) return 0f
    val moved = fingerX - startFingerX
    // Faster the deeper it goes; never so slow that it looks stuck.
    fun speed(depth: Float) = maxSpeed * (depth / zone).coerceIn(0.2f, 1f)
    if (moved > slop) {
        val limit = viewRight - zone
        val edgeCounts = startFingerX - grabOffset + itemWidth < limit
        val probe = if (edgeCounts) maxOf(fingerX, fingerX - grabOffset + itemWidth) else fingerX
        if (probe > limit) return speed(probe - limit)
    } else if (moved < -slop) {
        val limit = viewLeft + zone
        val edgeCounts = startFingerX - grabOffset > limit
        val probe = if (edgeCounts) minOf(fingerX, fingerX - grabOffset) else fingerX
        if (probe < limit) return -speed(limit - probe)
    }
    return 0f
}

/** The layer drag in progress, shared between the dragged item and the timeline that scrolls for it. */
internal class LayerDragScroll {
    class Drag(
        val startFingerX: Float,
        val grabOffset: Float,
        val itemWidth: Float,
        /** True for a clip dragged in the reorder strip, which scrolls on its own. */
        val reorder: Boolean = false,
        /** Asked before each automatic step (argument: its direction). False once the drag cannot follow. */
        val canScroll: Drag.(Float) -> Boolean = { true },
        /** Puts the layer where the finger plus the automatic scrolling say it is. */
        val move: Drag.() -> Unit
    ) {
        var fingerX = startFingerX
        /** Distance the timeline has scrolled by itself during this drag. */
        var scrolled = 0f
    }

    var drag by mutableStateOf<Drag?>(null)

    /** Visible area of the timeline, in root coordinates. */
    var viewport = Rect.Zero

    /** Visible area of the clip reorder strip, in root coordinates. */
    var reorderViewport = Rect.Zero
}
