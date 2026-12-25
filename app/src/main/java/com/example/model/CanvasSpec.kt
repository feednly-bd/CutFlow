package com.example.model

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * THE single source of truth for the project canvas.
 *
 * [width] x [height] is the ORIGINAL canvas resolution in pixels. It is stored with the project, it never
 * changes when the screen size, the device orientation or the export resolution changes, and everything that
 * needs canvas geometry derives it from here:
 *
 *  - the preview ([fitInto] -> [CanvasFit], a pure scale-down of this spec),
 *  - overlay / text / sticker sizing ([REF_SHORT_SIDE_DP] units, identical in preview and export),
 *  - the export engine ([exportSize], same aspect ratio, encoder-safe even sizes).
 *
 * Normalised transform values (offsetX / offsetY are fractions of the canvas) are therefore identical in
 * preview and export; only the pixel scale differs.
 */
data class CanvasSpec(val width: Int, val height: Int) {

    init {
        require(width > 0 && height > 0) { "Canvas must have a positive size, got ${width}x$height" }
    }

    val aspectRatio: Float get() = width.toFloat() / height.toFloat()

    val shortSide: Int get() = min(width, height)
    val longSide: Int get() = max(width, height)

    /** "16:9", "9:16", "4:5" ... the closest well-known ratio, otherwise the reduced "W:H" of the pixel size. */
    val label: String
        get() {
            val r = aspectRatio
            AspectRatioPreset.values().firstOrNull {
                kotlin.math.abs(it.ratioW / it.ratioH - r) < 0.01f
            }?.let { return it.label }
            val g = gcd(width, height).coerceAtLeast(1)
            val rw = width / g
            val rh = height / g
            // Odd pixel sizes (e.g. 1083x2311) reduce to huge numbers; show one decimal ratio instead.
            return if (rw <= 64 && rh <= 64) "$rw:$rh" else "${"%.2f".format(r)}:1"
        }

    /**
     * Largest rectangle with this canvas's aspect ratio that fits completely inside the available workspace.
     * Never stretches, never overflows, preserves the aspect ratio. The caller centres the result.
     *
     * @param availableWidthPx  workspace width (after padding) in px
     * @param availableHeightPx workspace height (after padding) in px
     */
    fun fitInto(availableWidthPx: Float, availableHeightPx: Float): CanvasFit {
        if (availableWidthPx < 1f || availableHeightPx < 1f) return CanvasFit.EMPTY
        val scale = min(availableWidthPx / width, availableHeightPx / height)
        // floor so rounding can never push the stage past the workspace
        val w = kotlin.math.floor(width * scale).coerceAtLeast(1f)
        val h = kotlin.math.floor(height * scale).coerceAtLeast(1f)
        return CanvasFit(widthPx = w, heightPx = h, scale = scale)
    }

    /**
     * Output frame size for an export whose SHORT side should be [targetShortSide] pixels.
     *
     * - The canvas aspect ratio is always preserved (both sides come from the same proportion).
     * - Both sides are even (H.264 / H.265 encoders require it).
     * - Extreme ratios are scaled down PROPORTIONALLY to respect [MAX_EXPORT_LONG_SIDE]; a minimum size is
     *   never applied to one side only. (Only a ratio beyond 256:1 can end up touching [MIN_EXPORT_SIDE].)
     */
    fun exportSize(targetShortSide: Int): CanvasExportSize {
        val short = targetShortSide.coerceAtLeast(MIN_EXPORT_SIDE).toFloat()
        val ratio = aspectRatio
        var w: Float
        var h: Float
        if (width >= height) { h = short; w = short * ratio } else { w = short; h = short / ratio }

        val long = max(w, h)
        if (long > MAX_EXPORT_LONG_SIDE) {
            val k = MAX_EXPORT_LONG_SIDE / long
            w *= k; h *= k
        }
        val ew = evenSize(w)
        val eh = evenSize(h)
        return CanvasExportSize(ew, eh)
    }

    /** Pixels of the exported frame per layout "unit" (dp in the preview). See [REF_SHORT_SIDE_DP]. */
    fun unitScaleFor(frameWidthPx: Int, frameHeightPx: Int): Float =
        min(frameWidthPx, frameHeightPx) / REF_SHORT_SIDE_DP

    private fun evenSize(v: Float): Int {
        val even = ((v / 2f).roundToInt() * 2)
        return even.coerceAtLeast(MIN_EXPORT_SIDE)
    }

    companion object {
        /**
         * The canvas is laid out as if its SHORT side were this many dp, on every device and in the export.
         * Text, stickers, PIP boxes and handles are specified in these units, so they keep the same proportion
         * of the canvas on a small phone, a tablet, after rotation and in the exported video.
         */
        const val REF_SHORT_SIDE_DP = 270f

        const val MIN_EXPORT_SIDE = 16
        /** Safe ceiling for hardware H.264 encoders. */
        const val MAX_EXPORT_LONG_SIDE = 4096f

        /** Short side used when the canvas comes from a preset ratio instead of real media. */
        const val PRESET_SHORT_SIDE = 1080

        fun fromRatio(ratioW: Float, ratioH: Float): CanvasSpec {
            val rw = if (ratioW > 0f) ratioW else 9f
            val rh = if (ratioH > 0f) ratioH else 16f
            val ratio = rw / rh
            val short = PRESET_SHORT_SIDE
            val long = ((short * max(ratio, 1f / ratio)) / 2f).roundToInt() * 2
            return if (ratio >= 1f) CanvasSpec(long, short) else CanvasSpec(short, long)
        }

        fun fromPreset(preset: AspectRatioPreset): CanvasSpec = fromRatio(preset.ratioW, preset.ratioH)

        /**
         * The "Fit" canvas for one media item: exactly the size of the part of the media that is
         * actually shown. With no crop that is the media's own pixel size; when the media is
         * already cropped it is the cropped size (source size x crop fraction, rounded to the
         * nearest pixel). Null when the media size is unknown, so Fit can never create a
         * zero-size canvas.
         */
        fun fitToMedia(sourceWidth: Int, sourceHeight: Int, crop: NormalizedRect = NormalizedRect()): CanvasSpec? {
            if (sourceWidth <= 0 || sourceHeight <= 0) return null
            val w = (sourceWidth * crop.width).roundToInt().coerceIn(1, sourceWidth)
            val h = (sourceHeight * crop.height).roundToInt().coerceIn(1, sourceHeight)
            return CanvasSpec(w, h)
        }

        /** A spec for real pixel dimensions, or null when they are unknown / invalid (never a zero-size canvas). */
        fun orNull(width: Int, height: Int): CanvasSpec? =
            if (width > 0 && height > 0) CanvasSpec(width, height) else null

        private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    }
}

/** Preview display rectangle of a canvas: the original canvas scaled by [scale] (preview px per canvas px). */
data class CanvasFit(val widthPx: Float, val heightPx: Float, val scale: Float) {
    val isEmpty: Boolean get() = widthPx < 1f || heightPx < 1f

    companion object {
        val EMPTY = CanvasFit(0f, 0f, 0f)
    }
}

data class CanvasExportSize(val width: Int, val height: Int) {
    val aspectRatio: Float get() = width.toFloat() / height.toFloat()
}
