package com.example.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Colour maths for the Eyedropper and the Color Wheel: HSV <-> ARGB and the
 * Hex / RGB readouts. Pure functions, shared by every colour-supported tool
 * (Text, Shape, Brush, Sticker, Background, ...), so a picked colour is the
 * same value wherever it is applied.
 */
object ColorMath {

    /** Hue 0..360, saturation 0..1, brightness (value) 0..1 -> opaque ARGB. */
    fun hsvToArgb(hue: Float, saturation: Float, brightness: Float): Long {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val v = brightness.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = v - c
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return argb(
            ((r + m) * 255f).roundToInt(),
            ((g + m) * 255f).roundToInt(),
            ((b + m) * 255f).roundToInt()
        )
    }

    /** Opaque ARGB -> (hue 0..360, saturation 0..1, brightness 0..1). */
    fun argbToHsv(argb: Long): Triple<Float, Float, Float> {
        val r = red(argb) / 255f
        val g = green(argb) / 255f
        val b = blue(argb) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val hue = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }
        val saturation = if (maxC == 0f) 0f else delta / maxC
        return Triple(((hue % 360f) + 360f) % 360f, saturation, maxC)
    }

    fun argb(red: Int, green: Int, blue: Int): Long =
        0xFF000000L or
            (red.coerceIn(0, 255).toLong() shl 16) or
            (green.coerceIn(0, 255).toLong() shl 8) or
            blue.coerceIn(0, 255).toLong()

    fun red(argb: Long): Int = ((argb shr 16) and 0xFF).toInt()
    fun green(argb: Long): Int = ((argb shr 8) and 0xFF).toInt()
    fun blue(argb: Long): Int = (argb and 0xFF).toInt()

    /** "#RRGGBB" of a colour. */
    fun hex(argb: Long): String =
        "#%02X%02X%02X".format(red(argb), green(argb), blue(argb))

    /** "RGB(r, g, b)" of a colour. */
    fun rgb(argb: Long): String = "RGB(${red(argb)}, ${green(argb)}, ${blue(argb)})"
}
