package com.example.model

import com.example.media.OverlayBox
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** How an overlay (PIP) is sized against the canvas by the "Fit / Fill" tool. */
enum class OverlayFitMode(val label: String) { FIT("Fit"), FILL("Fill") }

/**
 * Pure maths of the PIP "Fit / Fill" tool, shared by the toolbar action and the tests.
 *
 * Everything is in the same layout units as the preview / export: the canvas is laid out with its SHORT side
 * = [CanvasSpec.REF_SHORT_SIDE_DP], and an overlay's box is its source ratio with the longest side
 * [OverlayBox.MAX_DP] (see [OverlayBox.sizeDp]). A layer's `scale` multiplies that box.
 *
 * - FIT : the whole picture is visible, as large as possible (touches the canvas on one axis).
 * - FILL: the picture covers the whole canvas (the parts beyond the canvas are cut off by the canvas).
 * The picture's own proportions are never changed and it is always centred (offset 0, rotation 0).
 */
object OverlayFit {
    private const val EPS = 0.02f

    /** A newly added overlay takes this share of the canvas (on the axis that limits it), centred. */
    const val DEFAULT_CANVAS_SHARE = 0.75f

    /**
     * The layer scale a NEW overlay starts with: the whole picture visible ("Fit") and then [DEFAULT_CANVAS_SHARE]
     * of that, so it covers 75% of the canvas width or height (whichever the picture touches first) whatever its
     * own ratio or resolution is. [sourceRatio] = width / height (0 = unknown -> square box).
     */
    fun defaultScale(canvas: CanvasSpec, sourceRatio: Float, crop: NormalizedRect = NormalizedRect()): Float =
        (scaleFor(OverlayFitMode.FIT, canvas, sourceRatio, crop) * DEFAULT_CANVAS_SHARE)
            .coerceIn(0.01f, ZoomRange.MAX)

    /** Canvas size in layout units. */
    fun canvasUnits(canvas: CanvasSpec): Pair<Float, Float> {
        val k = CanvasSpec.REF_SHORT_SIDE_DP / canvas.shortSide
        return canvas.width * k to canvas.height * k
    }

    /**
     * Size, in layout units at scale 1, of what is actually SEEN of the overlay: its box with the crop applied
     * (the preview scales the cropped part uniformly up to the box, so the visible size is the cropped part fitted
     * into the box).
     */
    fun visibleUnits(sourceRatio: Float, crop: NormalizedRect): Pair<Float, Float> {
        val (bw, bh) = OverlayBox.sizeDp(sourceRatio)
        val cw = (crop.width).coerceIn(0.01f, 1f) * bw
        val ch = (crop.height).coerceIn(0.01f, 1f) * bh
        val k = min(bw / cw, bh / ch)
        return cw * k to ch * k
    }

    /** The layer scale that makes the overlay [mode] the canvas. */
    fun scaleFor(mode: OverlayFitMode, canvas: CanvasSpec, sourceRatio: Float, crop: NormalizedRect): Float {
        val (cw, ch) = canvasUnits(canvas)
        val (vw, vh) = visibleUnits(sourceRatio, crop)
        val sx = cw / vw
        val sy = ch / vh
        val s = if (mode == OverlayFitMode.FIT) min(sx, sy) else max(sx, sy)
        return s.coerceIn(0.01f, ZoomRange.MAX)
    }

    /** The mode the overlay is in right now, or null when it is sized / placed freely. */
    fun currentMode(t: LayerTransform, canvas: CanvasSpec, sourceRatio: Float, crop: NormalizedRect): OverlayFitMode? {
        if (abs(t.offsetX) > EPS || abs(t.offsetY) > EPS) return null
        // A quarter turn swaps width / height: only the upright (or half-turn) case is recognised.
        val rot = ((t.rotationZ % 180f) + 180f) % 180f
        if (rot > 1f && rot < 179f) return null
        val fit = scaleFor(OverlayFitMode.FIT, canvas, sourceRatio, crop)
        val fill = scaleFor(OverlayFitMode.FILL, canvas, sourceRatio, crop)
        fun near(a: Float, b: Float) = abs(a - b) <= EPS * max(1f, b)
        // When the overlay and the canvas share a ratio both are the same: call that Fill (it is both).
        return when {
            near(t.scale, fill) -> OverlayFitMode.FILL
            near(t.scale, fit) -> OverlayFitMode.FIT
            else -> null
        }
    }

    /** Tap behaviour: Fit -> Fill, anything else (Fill or free placement) -> Fit. */
    fun next(current: OverlayFitMode?): OverlayFitMode =
        if (current == OverlayFitMode.FIT) OverlayFitMode.FILL else OverlayFitMode.FIT
}
