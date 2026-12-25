package com.example.model

/** Plain numbers measured from a picture (all 0..1), so the Auto rules are testable without any bitmap. */
data class AdjustStats(
    val meanLuma: Float,
    val p2: Float,          // darkest 2 % luma
    val p98: Float,         // brightest 2 % luma
    val shadowFraction: Float,   // share of pixels darker than 0.15
    val highlightFraction: Float, // share of pixels brighter than 0.92
    val meanChroma: Float,  // mean (max - min) of RGB
    val meanR: Float, val meanG: Float, val meanB: Float
)

/** Auto Adjust: looks at exposure, brightness, contrast, highlights, shadows and colour, and picks the values. */
object AdjustAuto {

    /** The values Auto would set at 100 % (returned as a normal [AdjustParams]; Auto's own fields are untouched). */
    fun compute(s: AdjustStats): AdjustParams {
        fun lim(v: Float, lo: Float, hi: Float) = v.coerceIn(lo, hi)
        val range = s.p98 - s.p2

        // Exposure moves the average towards a pleasant middle; Brightness only helps a little on top.
        val exposure = lim((0.46f - s.meanLuma) * 110f, -55f, 55f)
        val brightness = lim((0.46f - s.meanLuma) * 25f, -12f, 12f)

        // Black point: lifted blacks (haze) are deepened.
        val blackPoint = lim((s.p2 - 0.03f) * 250f, 0f, 35f)

        // Clipped / very bright areas are pulled back, crushed dark areas are opened up.
        val highlights = -lim(s.highlightFraction * 260f, 0f, 45f)
        val shadows = lim(s.shadowFraction * 75f, 0f, 45f)

        // Flat pictures get contrast, a very wide range gets none.
        val contrast = lim((0.8f - range) * 90f, 0f, 30f)
        val brilliance = if (range < 0.85f) lim((0.5f - s.meanLuma) * 40f, -20f, 20f) else 0f

        // Colour richness.
        val lowChroma = (0.18f - s.meanChroma).coerceAtLeast(0f)
        val highChroma = (s.meanChroma - 0.45f).coerceAtLeast(0f)
        val vibrance = lim(lowChroma * 300f, 0f, 40f)
        val saturation = lim(lowChroma * 50f - highChroma * 100f, -15f, 10f)

        // Gray-world white balance, applied at half strength (a warm sunset must stay warm).
        val warmth = lim((s.meanB - s.meanR) * 75f, -20f, 20f)
        val tint = lim((s.meanG - (s.meanR + s.meanB) / 2f) * 75f, -15f, 15f)

        return AdjustParams(
            exposure = exposure, brilliance = brilliance, highlights = highlights, shadows = shadows,
            contrast = contrast, brightness = brightness, blackPoint = blackPoint,
            saturation = saturation, vibrance = vibrance, warmth = warmth, tint = tint
        )
    }

    /** Measures a list of RGB pixels (0xRRGGBB, alpha ignored). */
    fun statsOf(pixels: IntArray): AdjustStats? {
        if (pixels.isEmpty()) return null
        val hist = IntArray(256)
        var sumL = 0.0; var sumC = 0.0; var sumR = 0.0; var sumG = 0.0; var sumB = 0.0
        var dark = 0; var bright = 0
        for (px in pixels) {
            val r = (px shr 16 and 0xFF) / 255f
            val g = (px shr 8 and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
            hist[(l * 255f).toInt().coerceIn(0, 255)]++
            sumL += l; sumR += r; sumG += g; sumB += b
            sumC += maxOf(r, g, b) - minOf(r, g, b)
            if (l < 0.15f) dark++
            if (l > 0.92f) bright++
        }
        val n = pixels.size.toFloat()
        fun percentile(q: Float): Float {
            val target = (n * q).toInt()
            var acc = 0
            for (i in 0..255) { acc += hist[i]; if (acc >= target) return i / 255f }
            return 1f
        }
        return AdjustStats(
            meanLuma = (sumL / n).toFloat(), p2 = percentile(0.02f), p98 = percentile(0.98f),
            shadowFraction = dark / n, highlightFraction = bright / n, meanChroma = (sumC / n).toFloat(),
            meanR = (sumR / n).toFloat(), meanG = (sumG / n).toFloat(), meanB = (sumB / n).toFloat()
        )
    }
}
