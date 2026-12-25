package com.example.model

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** How a doodle stroke looks. */
@Serializable
enum class DoodleBrush(val label: String) {
    PEN("Pen"), MARKER("Marker"), HIGHLIGHTER("Highlighter"), NEON("Neon"),
    DASHED("Dashed"), DOTTED("Dotted"), RAINBOW("Rainbow"), SPRAY("Spray")
}

/** What a doodle stroke draws: the finger's own path, or a clean shape between the first and the last touch point. */
@Serializable
enum class DoodleShape(val label: String) {
    FREE("Free"), LINE("Line"), ARROW("Arrow"), RECT("Box"), OVAL("Circle")
}

/**
 * One stroke. [pts] = x0, y0, x1, y1 ... in layout units (dp of the canvas, the same unit the preview and the
 * export share). [widthDp] is the brush size before the brush's own multiplier.
 */
@Serializable
data class DoodleStroke(
    val brush: DoodleBrush = DoodleBrush.PEN,
    val shape: DoodleShape = DoodleShape.FREE,
    val color: Long = 0xFFFFFFFF,
    val widthDp: Float = 6f,
    val opacity: Float = 1f,
    val pts: List<Float> = emptyList()
)

/** A finished doodle: the drawing's own box (layout units) and its strokes, relative to the box's top-left corner. */
@Serializable
data class DoodleData(
    val widthDp: Float,
    val heightDp: Float,
    val strokes: List<DoodleStroke>
)

/**
 * Drawing code shared by the live preview, the finished layer and the export, so all three look identical.
 * Everything is drawn with plain android.graphics (works from API 24, no shaders, no blur filters).
 */
object DoodleDraw {

    const val MIN_WIDTH = 2f
    const val MAX_WIDTH = 40f

    /** Largest half-width a stroke of [widthDp] can reach on any brush (glow, highlighter), with a little room. */
    private fun reach(widthDp: Float) = widthDp * 1.6f + 3f

    // --- geometry -------------------------------------------------------------------------------

    /** The stroke as a polyline (x, y pairs): the touch path itself, or the outline of the chosen shape. */
    fun outline(s: DoodleStroke): List<Float> {
        val p = s.pts
        if (p.size < 4 || s.shape == DoodleShape.FREE) return p
        val x0 = p[0]; val y0 = p[1]; val x1 = p[p.size - 2]; val y1 = p[p.size - 1]
        return when (s.shape) {
            DoodleShape.LINE -> listOf(x0, y0, x1, y1)
            DoodleShape.ARROW -> {
                val (a, b) = arrowHead(x0, y0, x1, y1, s.widthDp)
                listOf(x0, y0, x1, y1, a.first, a.second, x1, y1, b.first, b.second)
            }
            DoodleShape.RECT -> listOf(x0, y0, x1, y0, x1, y1, x0, y1, x0, y0)
            DoodleShape.OVAL -> {
                val cx = (x0 + x1) / 2f; val cy = (y0 + y1) / 2f
                val rx = abs(x1 - x0) / 2f; val ry = abs(y1 - y0) / 2f
                val out = ArrayList<Float>(2 * 49)
                for (i in 0..48) {
                    val t = (i / 48f) * (2f * Math.PI.toFloat())
                    out += cx + rx * cos(t); out += cy + ry * sin(t)
                }
                out
            }
            DoodleShape.FREE -> p
        }
    }

    private fun arrowHead(x0: Float, y0: Float, x1: Float, y1: Float, w: Float): Pair<Pair<Float, Float>, Pair<Float, Float>> {
        val ang = atan2(y1 - y0, x1 - x0)
        val len = max(14f, w * 4.5f)
        val spread = 0.5f
        val a = (x1 - len * cos(ang - spread)) to (y1 - len * sin(ang - spread))
        val b = (x1 - len * cos(ang + spread)) to (y1 - len * sin(ang + spread))
        return a to b
    }

    /** Box around every stroke (left, top, right, bottom), brush reach included. Null when there is nothing. */
    fun bounds(strokes: List<DoodleStroke>): FloatArray? {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var any = false
        for (s in strokes) {
            val o = outline(s)
            val m = reach(s.widthDp)
            var i = 0
            while (i + 1 < o.size) {
                any = true
                l = min(l, o[i] - m); r = max(r, o[i] + m)
                t = min(t, o[i + 1] - m); b = max(b, o[i + 1] + m)
                i += 2
            }
        }
        return if (any) floatArrayOf(l, t, r, b) else null
    }

    /** Distance from (px, py) to the stroke's line, for the eraser. */
    fun distanceTo(s: DoodleStroke, px: Float, py: Float): Float {
        val o = outline(s)
        if (o.size < 2) return Float.MAX_VALUE
        if (o.size == 2) return hypot(px - o[0], py - o[1])
        var best = Float.MAX_VALUE
        var i = 0
        while (i + 3 < o.size) {
            best = min(best, segmentDistance(px, py, o[i], o[i + 1], o[i + 2], o[i + 3]))
            i += 2
        }
        return best
    }

    private fun segmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 < 1e-6f) 0f else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    /** Eraser: strokes that the eraser circle at (x, y) touches. */
    fun hit(strokes: List<DoodleStroke>, x: Float, y: Float, radius: Float): List<Int> =
        strokes.indices.filter { distanceTo(strokes[it], x, y) <= radius + strokes[it].widthDp * 0.5f }

    // --- drawing --------------------------------------------------------------------------------

    private fun freePath(p: List<Float>): Path {
        val path = Path()
        if (p.size < 2) return path
        path.moveTo(p[0], p[1])
        if (p.size == 2) { path.lineTo(p[0] + 0.01f, p[1]); return path }
        // Smooth curve through the touch points (quadratic through the midpoints).
        var i = 2
        var px = p[0]; var py = p[1]
        while (i + 1 < p.size) {
            val cx = p[i]; val cy = p[i + 1]
            path.quadTo(px, py, (px + cx) / 2f, (py + cy) / 2f)
            px = cx; py = cy
            i += 2
        }
        path.lineTo(px, py)
        return path
    }

    private fun polyPath(o: List<Float>, closeShape: Boolean = false): Path {
        val path = Path()
        if (o.size < 2) return path
        path.moveTo(o[0], o[1])
        var i = 2
        while (i + 1 < o.size) { path.lineTo(o[i], o[i + 1]); i += 2 }
        if (closeShape) path.close()
        return path
    }

    private fun strokePath(s: DoodleStroke): Path = when (s.shape) {
        DoodleShape.FREE -> freePath(s.pts)
        else -> polyPath(outline(s))
    }

    private fun argb(color: Long, opacity: Float, extra: Float = 1f): Int {
        val a = (((color shr 24) and 255) * (opacity * extra).coerceIn(0f, 1f) + 0.5f).toInt().coerceIn(0, 255)
        return (a shl 24) or (color.toInt() and 0x00FFFFFF)
    }

    private fun basePaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** Draws [strokes] on [canvas]; coordinates are used as they are (the caller scales / translates). */
    fun draw(canvas: Canvas, strokes: List<DoodleStroke>) {
        for (s in strokes) drawStroke(canvas, s)
    }

    fun drawStroke(canvas: Canvas, s: DoodleStroke) {
        if (s.pts.size < 2) return
        val w = s.widthDp.coerceIn(MIN_WIDTH, MAX_WIDTH)
        when (s.brush) {
            DoodleBrush.PEN -> {
                val p = basePaint().apply { strokeWidth = w; color = argb(s.color, s.opacity) }
                drawBody(canvas, s, p)
            }
            DoodleBrush.MARKER -> {
                val p = basePaint().apply {
                    strokeWidth = w * 1.6f; strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.BEVEL
                    color = argb(s.color, s.opacity)
                }
                drawBody(canvas, s, p)
            }
            DoodleBrush.HIGHLIGHTER -> {
                // One path in one paint: overlaps inside the same stroke do not get darker.
                val p = basePaint().apply {
                    strokeWidth = w * 2.6f; strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.BEVEL
                    color = argb(s.color, s.opacity, 0.4f)
                }
                drawBody(canvas, s, p)
            }
            DoodleBrush.NEON -> {
                // Glow = wide, faint passes under the bright line; the core is a lighter tint of the colour.
                val glow = floatArrayOf(3.4f, 2.4f, 1.6f)
                val alpha = floatArrayOf(0.10f, 0.18f, 0.32f)
                for (i in glow.indices) {
                    val p = basePaint().apply { strokeWidth = w * glow[i]; color = argb(s.color, s.opacity, alpha[i]) }
                    drawBody(canvas, s, p)
                }
                val line = basePaint().apply { strokeWidth = w; color = argb(s.color, s.opacity) }
                drawBody(canvas, s, line)
                val core = basePaint().apply { strokeWidth = max(1f, w * 0.4f); color = argb(0xFFFFFFFF, s.opacity, 0.85f) }
                drawBody(canvas, s, core)
            }
            DoodleBrush.DASHED -> {
                val p = basePaint().apply {
                    strokeWidth = w; color = argb(s.color, s.opacity)
                    pathEffect = DashPathEffect(floatArrayOf(w * 2.4f, w * 1.8f), 0f)
                }
                drawBody(canvas, s, p)
            }
            DoodleBrush.DOTTED -> {
                val p = basePaint().apply {
                    strokeWidth = w; color = argb(s.color, s.opacity)
                    pathEffect = DashPathEffect(floatArrayOf(0.01f, w * 2.2f), 0f)
                }
                drawBody(canvas, s, p)
            }
            DoodleBrush.RAINBOW -> drawRainbow(canvas, s, w)
            DoodleBrush.SPRAY -> drawSpray(canvas, s, w)
        }
    }

    /** The stroke's line with [p]; a single touch makes a dot. */
    private fun drawBody(canvas: Canvas, s: DoodleStroke, p: Paint) {
        if (s.pts.size == 2 || (s.shape != DoodleShape.FREE && outline(s).let { it.size < 4 || (it[0] == it[2] && it[1] == it[3]) })) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = p.color }
            canvas.drawCircle(s.pts[0], s.pts[1], p.strokeWidth / 2f, fill)
            return
        }
        canvas.drawPath(strokePath(s), p)
    }

    private fun drawRainbow(canvas: Canvas, s: DoodleStroke, w: Float) {
        if (s.pts.size == 2) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = hue(0f, s.opacity) }
            canvas.drawCircle(s.pts[0], s.pts[1], w / 2f, fill)
            return
        }
        val pm = PathMeasure(strokePath(s), false)
        val seg = Path()
        val step = max(2f, w * 0.6f)
        val p = basePaint().apply { strokeWidth = w; strokeCap = Paint.Cap.ROUND }
        var travelled = 0f
        do {
            val len = pm.length
            var d = 0f
            while (d < len) {
                val end = min(len, d + step)
                seg.reset()
                pm.getSegment(d, min(len, end + 0.5f), seg, true)
                p.color = hue(((travelled + d) * 1.4f) % 360f, s.opacity)
                canvas.drawPath(seg, p)
                d = end
            }
            travelled += len
        } while (pm.nextContour())
    }

    private fun hue(h: Float, opacity: Float): Int {
        val rgb = android.graphics.Color.HSVToColor(floatArrayOf(h, 0.85f, 1f))
        val a = (opacity.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (a shl 24) or (rgb and 0x00FFFFFF)
    }

    private fun drawSpray(canvas: Canvas, s: DoodleStroke, w: Float) {
        // The same dots every time (seeded from the stroke), so the picture never "boils" between frames or in export.
        val rnd = java.util.Random(s.pts.size * 31L + s.pts[0].toBits() * 17L + s.pts[1].toBits())
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val radius = w * 1.3f
        val pm = PathMeasure(strokePath(s), false)
        val pos = FloatArray(2)
        val gap = max(1.5f, w * 0.3f)
        val perStep = (w * 0.9f).toInt().coerceIn(4, 14)
        do {
            val len = pm.length
            var d = 0f
            while (true) {
                pm.getPosTan(min(d, len), pos, null)
                for (i in 0 until perStep) {
                    val a = rnd.nextFloat() * 2f * Math.PI.toFloat()
                    val r = radius * Math.sqrt(rnd.nextFloat().toDouble()).toFloat()
                    dot.color = argb(s.color, s.opacity, 0.35f + 0.65f * rnd.nextFloat())
                    canvas.drawCircle(pos[0] + r * cos(a), pos[1] + r * sin(a), max(0.6f, w * 0.12f), dot)
                }
                if (d >= len) break
                d += gap
            }
        } while (pm.nextContour())
    }
}
