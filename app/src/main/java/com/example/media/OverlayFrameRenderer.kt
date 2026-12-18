package com.example.media

import com.example.model.EffectShader
import com.example.model.activePipFx
import com.example.model.effectRange
import com.example.model.effectTimeAt
import com.example.model.pipWithActiveEffect
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import com.example.R
import com.example.data.PresetCatalog
import com.example.model.AnimTransform
import com.example.model.CanvasSpec
import com.example.model.EditorProject
import com.example.model.KeyframeEngine
import com.example.model.baseTransform
import com.example.model.LayerTransform
import com.example.model.MaskParams
import com.example.model.MaskShape
import com.example.model.PipLayer
import com.example.model.StickerLayer
import com.example.model.TextBgStyle
import com.example.model.TextLayer
import com.example.model.computeAnimationTransform
import com.example.model.resolvedTransform
import com.example.model.withAnimated
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Size / density of the live preview stage when the user pressed Export.
 * The stage reports its NORMALISED density (short side = CanvasSpec.REF_SHORT_SIDE_DP units, fontScale 1), so the
 * exporter only needs it to convert raw preview pixels (e.g. shadow blur) to export pixels.
 */
data class PreviewStageInfo(
    val widthPx: Float,
    val heightPx: Float,
    val density: Float,
    val fontScale: Float = 1f
) {
    val widthDp: Float get() = widthPx / density.coerceAtLeast(0.1f)

    companion object {
        val DEFAULT = PreviewStageInfo(widthPx = 360f, heightPx = 640f, density = 1f, fontScale = 1f)
    }
}

/**
 * Renders every Text / Sticker / PIP-image / PIP-video layer of a project, for ANY timeline time,
 * into a transparent full-frame bitmap.
 *
 * It uses the very same functions as the preview (KeyframeEngine via `resolvedTransform`,
 * `computeAnimationTransform`) and the same transform order as Compose's `graphicsLayer`:
 *   scale -> 3D rotation (rotationX / rotationY / rotationZ with camera distance) -> translate.
 *
 * Thread model: [prepare] runs on a background thread, [bitmapAt] on Media3's GL thread.
 */
class OverlayFrameRenderer(
    private val context: Context,
    private val project: EditorProject,
    private val width: Int,
    private val height: Int,
    private val stage: PreviewStageInfo,
    private val fps: Int
) {
    // --- unit conversion preview -> export frame -------------------------------------------
    /**
     * Export pixels per layout unit. The preview lays the canvas out so that its SHORT side is always
     * CanvasSpec.REF_SHORT_SIDE_DP (see PreviewCanvas), whatever the screen, orientation or window is, so the same
     * unit here reproduces text / sticker / PIP proportions exactly and independently of the device that exports.
     */
    private val dp: Float = min(width, height) / CanvasSpec.REF_SHORT_SIDE_DP
    /** export pixels per preview sp */
    private val sp: Float = dp * stage.fontScale
    /** export pixels per physical preview pixel (for values the preview gives in raw px, e.g. Shadow) */
    private val previewPx: Float = dp / stage.density.coerceAtLeast(0.1f)
    /**
     * Preview uses `cameraDistance = 12f * density`. In Android's 3D camera that means a camera
     * 12 * 72 dp in front of the layer, so in export pixels the Camera.setLocation value is 12 * dp.
     */
    private val cameraZ: Float = -12f * dp

    private val emptyBitmap: Bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
    private val pool: Array<Bitmap> = arrayOf(
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888),
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    )
    private var nextPool = 0
    private var lastOut: Bitmap? = null
    private var lastSignature: List<Any>? = null

    @Volatile private var released = false

    private val camera = Camera()
    private val cameraMatrix = Matrix()
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    // --- prepared, per-layer assets --------------------------------------------------------
    private interface Content {
        val w: Float
        val h: Float
        /** How far drawing may reach outside w x h (text shadows). */
        val overhang: Float get() = 0f
        fun draw(canvas: Canvas)
    }

    private val look = LookBitmapRenderer()
    private val pipSources = HashMap<String, PipSource>()
    private val textContents = HashMap<String, Content>()
    private val stickerContents = HashMap<String, Content>()

    /** Heavy work: decode images, open video retrievers, measure text. Call off the main thread. */
    fun prepare() {
        project.pipLayers.forEach { pip ->
            pipSources[pip.id] = PipSource(pip).also { it.open() }
        }
        project.textLayers.forEach { textContents[it.id] = buildTextContent(it) }
        project.stickerLayers.forEach { stickerContents[it.id] = buildStickerContent(it) }
    }

    @Synchronized
    fun release() {
        released = true
        pipSources.values.forEach { it.close() }
        pipSources.clear()
        look.release()
    }

    // --- per-frame entry point (called by BitmapOverlay) -----------------------------------

    private data class ActiveLayer(
        val kind: Int, // 0 = pip, 1 = text, 2 = sticker
        val id: String,
        val transform: LayerTransform,
        val anim: AnimTransform,
        val frameKey: Long,
        val fx: List<com.example.model.ActiveFx> = emptyList() // every effect running on this overlay now (stacked)
    )

    @Synchronized
    fun bitmapAt(timelineMs: Long): Bitmap {
        if (released) return emptyBitmap
        val active = collectActive(timelineMs)
        if (active.isEmpty()) return emptyBitmap
        val last = lastOut
        if (last != null && active == lastSignature) return last

        val out = pool[nextPool]
        nextPool = 1 - nextPool
        out.eraseColor(Color.TRANSPARENT)
        drawActive(Canvas(out), active, timelineMs)
        lastOut = out
        lastSignature = active
        return out
    }

    /**
     * Export of a PIP overlay that has a blend mode: just that overlay on a transparent frame (null when it is not on
     * screen at [timelineMs]). [PipBlendGlEffect] mixes it into the video; the normal frame leaves it out.
     */
    @Synchronized
    fun pipBlendBitmapAt(pipId: String, timelineMs: Long): Bitmap? {
        if (released) return null
        val active = collectActive(timelineMs, onlyPipId = pipId)
        if (active.isEmpty()) return null
        blendFrame.eraseColor(Color.TRANSPARENT)
        drawActive(Canvas(blendFrame), active, timelineMs)
        return blendFrame
    }

    private val blendFrame: Bitmap by lazy { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }

    private fun drawActive(canvas: Canvas, active: List<ActiveLayer>, timelineMs: Long) {
        active.forEach { layer ->
            when (layer.kind) {
                0 -> pipSources[layer.id]?.let { src ->
                    val pip = src.layer
                    src.fxList = layer.fx
                    drawLayer(canvas, src, layer.transform, layer.anim, pip.flipH, pip.flipV, layer.frameKey)
                }
                1 -> {
                    val tl = project.textLayers.firstOrNull { it.id == layer.id }
                    val c = textContents[layer.id]
                    if (tl != null && c != null) {
                        drawLayer(canvas, c, layer.transform, layer.anim, tl.flipH, tl.flipV, 0L)
                    }
                }
                else -> {
                    val sl = project.stickerLayers.firstOrNull { it.id == layer.id }
                    val c = stickerContents[layer.id]
                    if (sl != null && c != null) {
                        drawLayer(canvas, c, layer.transform, layer.anim, sl.flipH, sl.flipV, 0L)
                    }
                }
            }
        }
    }

    private fun collectActive(ms: Long, onlyPipId: String? = null): List<ActiveLayer> {
        val list = ArrayList<ActiveLayer>()
        // Same z-order as PreviewCanvas: PIP (bottom timeline line first), then Text, then Sticker.
        com.example.model.OverlayTracks.drawOrder(project.pipLayers).forEach { pip ->
            // A blended overlay is drawn by its own pass ([pipBlendBitmapAt]); the normal frame skips it.
            if (onlyPipId != null && pip.id != onlyPipId) return@forEach
            if (onlyPipId == null && pip.blendMode != com.example.model.PipBlend.NORMAL) return@forEach
            if (ms >= pip.startTimeMs && ms < pip.endTimeMs) {
                val local = ms - pip.startTimeMs
                val src = pipSources[pip.id]
                list += ActiveLayer(
                    kind = 0,
                    id = pip.id,
                    transform = pip.resolvedTransform(local),
                    anim = computeAnimationTransform(pip.animation, local, pip.timelineDurationMs),
                    frameKey = if (pip.isVideo && src != null) src.frameKeyFor(local) else 0L,
                    fx = project.activePipFx(pip, ms)
                )
            }
        }
        project.textLayers.forEach { t ->
            if (onlyPipId != null) return@forEach
            if (ms >= t.startTimeMs && ms < t.endTimeMs) {
                val local = ms - t.startTimeMs
                list += ActiveLayer(
                    1, t.id, t.resolvedTransform(local),
                    computeAnimationTransform(t.animation, local, t.durationMs), 0L
                )
            }
        }
        project.stickerLayers.forEach { s ->
            if (onlyPipId != null) return@forEach
            if (ms >= s.startTimeMs && ms < s.endTimeMs) {
                val local = ms - s.startTimeMs
                list += ActiveLayer(
                    2, s.id, s.resolvedTransform(local),
                    computeAnimationTransform(s.animation, local, s.durationMs), 0L
                )
            }
        }
        return list
    }

    // --- transform pipeline (mirrors OverlayLayerHost in PreviewCanvas) --------------------

    private fun drawLayer(
        canvas: Canvas,
        content: Content,
        t: LayerTransform,
        a: AnimTransform,
        flipH: Boolean,
        flipV: Boolean,
        frameKey: Long
    ) {
        val alpha = (t.opacity * a.alpha).coerceIn(0f, 1f)
        if (alpha <= 0.002f) return
        if (content is PipSource) {
            content.prepareFrame(frameKey)
            // Keyframed mask: where it sits / how it is turned and softened at this moment.
            content.maskNow = content.layer.mask.withAnimated(t.mask)
        }

        val cx = width / 2f + (t.offsetX + a.offsetX) * width
        val cy = height / 2f + (t.offsetY + a.offsetY) * height
        val sx = (if (flipH) -1f else 1f) * t.scale * a.scale
        val sy = (if (flipV) -1f else 1f) * t.scale * a.scale
        val rz = t.rotationZ + a.rotation

        canvas.save()
        canvas.translate(cx, cy)
        if (t.rotationX != 0f || t.rotationY != 0f) {
            camera.save()
            camera.setLocation(0f, 0f, cameraZ)
            camera.rotateX(t.rotationX)
            camera.rotateY(t.rotationY)
            camera.rotateZ(-rz)
            camera.getMatrix(cameraMatrix)
            camera.restore()
            canvas.concat(cameraMatrix)
        } else {
            canvas.rotate(rz)
        }
        canvas.scale(sx, sy)

        val pad = max(16f * dp, content.overhang)
        val bounds = RectF(-content.w / 2f - pad, -content.h / 2f - pad, content.w / 2f + pad, content.h / 2f + pad)
        val layerPaint = Paint().apply { this.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255) }
        canvas.saveLayer(bounds, layerPaint)
        content.draw(canvas)
        canvas.restore()

        canvas.restore()
    }

    // --- TEXT ---------------------------------------------------------------------------------

    private fun typefaceFor(key: String): Typeface? {
        com.example.data.CustomFonts.typefaceFor(context, key)?.let { return it }
        val res = when (key) {
            "space" -> R.font.space_grotesk
            "bebas" -> R.font.bebas_neue
            "playfair" -> R.font.playfair_display
            "pacifico" -> R.font.pacifico
            "mono" -> R.font.jetbrains_mono
            else -> R.font.plus_jakarta_sans
        }
        return runCatching { ResourcesCompat.getFont(context, res) }.getOrNull()
    }

    /** Baseline so that a glyph box is centred in a line of fixed height [lineH] (like Compose lineHeight). */
    private fun baselineInLine(paint: Paint, lineTop: Float, lineH: Float): Float {
        val fm = paint.fontMetrics
        return lineTop + (lineH - (fm.descent - fm.ascent)) / 2f - fm.ascent
    }

    /** One laid-out line; [paragraphEnd] = last line of its paragraph (Justify leaves those ragged, like the preview). */
    private class TextLine(val text: String, val paragraphEnd: Boolean)

    private fun wrapLines(text: String, paint: Paint, maxWidth: Float): List<TextLine> {
        val out = ArrayList<TextLine>()
        text.split("\n").forEach { raw ->
            val lines = wrapParagraph(raw, paint, maxWidth)
            lines.forEachIndexed { i, l -> out += TextLine(l, i == lines.lastIndex) }
        }
        return out
    }

    private fun wrapParagraph(raw: String, paint: Paint, maxWidth: Float): List<String> {
        val result = ArrayList<String>()
        run {
            if (paint.measureText(raw) <= maxWidth || raw.isBlank()) {
                result += raw
                return@run
            }
            val words = raw.split(" ")
            var cur = ""
            words.forEach { word ->
                val candidate = if (cur.isEmpty()) word else "$cur $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    cur = candidate
                } else {
                    if (cur.isNotEmpty()) result += cur
                    cur = word
                    // a single very long word: break by characters
                    while (paint.measureText(cur) > maxWidth && cur.length > 1) {
                        var n = cur.length
                        while (n > 1 && paint.measureText(cur.substring(0, n)) > maxWidth) n--
                        result += cur.substring(0, n)
                        cur = cur.substring(n)
                    }
                }
            }
            result += cur
        }
        return result
    }

    private fun buildTextContent(layer: TextLayer): Content {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = typefaceFor(layer.fontKey)
            isFakeBoldText = layer.boldEnabled // preview synthesizes FontWeight.Bold on single-weight fonts
            if (layer.isItalic) textSkewX = -0.25f // same slant as the preview's synthesized italic
            textSize = layer.fontSizeSp * sp
            color = layer.colorArgb.toInt()
            if (layer.shadowEnabled) setShadowLayer(
                (layer.shadowBlur * dp).coerceAtLeast(0.1f), // 0 would switch the shadow off
                layer.shadowOffsetX * dp, layer.shadowOffsetY * dp, layer.shadowArgb
            )
        }
        val padH = (10f + layer.bgExtra) * dp
        val padV = (4f + layer.bgExtra * 0.5f) * dp
        val lineH = 26f * sp // headlineSmall.lineHeight in the preview
        val maxTextW = (width - 2f * padH).coerceAtLeast(10f)
        val lines = wrapLines(layer.text, textPaint, maxTextW)
        // Like the preview's Text: as wide as the longest paragraph, capped at the available width. Lines are
        // aligned inside this width (so Center / Right / Justify behave identically in preview and export).
        val textW = min(
            maxTextW,
            layer.text.split("\n").maxOfOrNull { textPaint.measureText(it) } ?: 0f
        )
        val align = layer.textAlign
        val boxW = textW + 2f * padH
        val boxH = lines.size * lineH + 2f * padV
        val bgStyle = layer.bgStyle
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = layer.backgroundArgb }
        val radius = layer.bgCorner * dp

        /** Left edge (from the box's text origin) and width of a line, as it is drawn. */
        fun span(line: TextLine): Pair<Float, Float> {
            val lineW = textPaint.measureText(line.text)
            val justified = align == com.example.model.TextAlignMode.JUSTIFY && !line.paragraphEnd &&
                line.text.contains(' ') && lineW < textW
            return when {
                justified -> 0f to textW
                align == com.example.model.TextAlignMode.CENTER -> (textW - lineW) / 2f to lineW
                align == com.example.model.TextAlignMode.RIGHT -> (textW - lineW) to lineW
                else -> 0f to lineW
            }
        }

        return object : Content {
            override val w = boxW
            override val h = boxH
            override val overhang = if (!layer.shadowEnabled) 0f else
                (layer.shadowBlur * 2f + max(kotlin.math.abs(layer.shadowOffsetX), kotlin.math.abs(layer.shadowOffsetY))) * dp

            private fun drawBackground(canvas: Canvas) {
                val box = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
                when (bgStyle) {
                    TextBgStyle.NONE -> Unit
                    TextBgStyle.BOX -> canvas.drawRoundRect(box, radius, radius, bgPaint)
                    TextBgStyle.SQUARE -> canvas.drawRect(box, bgPaint)
                    TextBgStyle.PILL -> canvas.drawRoundRect(box, h / 2f, h / 2f, bgPaint)
                    TextBgStyle.OUTLINE -> {
                        val stroke = 2f * dp
                        bgPaint.style = Paint.Style.STROKE
                        bgPaint.strokeWidth = stroke
                        box.inset(stroke / 2f, stroke / 2f)
                        canvas.drawRoundRect(box, radius, radius, bgPaint)
                    }
                    TextBgStyle.HIGHLIGHT -> {
                        // One path, so touching lines never double up a see-through colour.
                        val path = Path()
                        val hx = (6f + layer.bgExtra) * dp
                        val vy = layer.bgExtra * 0.5f * dp
                        var top = -h / 2f + padV
                        lines.forEach { line ->
                            val (x, width) = span(line)
                            if (width > 0f) {
                                val left = -w / 2f + padH + x
                                path.addRoundRect(
                                    RectF(left - hx, top - vy, left + width + hx, top + lineH + vy),
                                    radius, radius, Path.Direction.CW
                                )
                            }
                            top += lineH
                        }
                        canvas.drawPath(path, bgPaint)
                    }
                }
            }

            override fun draw(canvas: Canvas) {
                drawBackground(canvas)
                var top = -h / 2f + padV
                val left = -w / 2f + padH
                lines.forEach { line ->
                    val base = baselineInLine(textPaint, top, lineH)
                    val lineW = textPaint.measureText(line.text)
                    val gaps = line.text.count { it == ' ' }
                    if (align == com.example.model.TextAlignMode.JUSTIFY && !line.paragraphEnd && gaps > 0 && lineW < textW) {
                        // Spread the spare width evenly over the gaps between words.
                        val extra = (textW - lineW) / gaps
                        var x = left
                        val spaceW = textPaint.measureText(" ")
                        line.text.split(" ").forEachIndexed { i, word ->
                            if (i > 0) x += spaceW + extra
                            canvas.drawText(word, x, base, textPaint)
                            x += textPaint.measureText(word)
                        }
                    } else {
                        val x = when (align) {
                            com.example.model.TextAlignMode.CENTER -> left + (textW - lineW) / 2f
                            com.example.model.TextAlignMode.RIGHT -> left + (textW - lineW)
                            else -> left
                        }
                        canvas.drawText(line.text, x, base, textPaint)
                    }
                    if (layer.isUnderline) {
                        // Drawn as one bar so justified lines have no gaps between words.
                        val (ux, uw) = span(line)
                        val y = base + textPaint.textSize / 9f
                        canvas.drawRect(left + ux, y, left + ux + uw, y + textPaint.textSize / 18f, textPaint)
                    }
                    top += lineH
                }
            }
        }
    }

    // --- STICKER ------------------------------------------------------------------------------

    private fun buildStickerContent(sticker: StickerLayer): Content {
        val outerPad = 6f * dp
        // Picture sticker from the catalog: same box as the preview (56 units + the 6 unit padding). A missing or
        // unreadable file falls back to the glyph below, exactly like the preview does.
        val pic = sticker.imagePath?.let { File(it) }?.takeIf { it.isFile }
        if (pic != null) {
            val side = com.example.model.StickerPicture.SIZE_DP * dp
            val bmp = decodeStickerPicture(pic, (side * 2f).toInt().coerceAtLeast(64))
            if (bmp != null) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val fit = min(side / bmp.width, side / bmp.height)
                val dw = bmp.width * fit
                val dh = bmp.height * fit
                val boxSide = side + 2f * outerPad
                return object : Content {
                    override val w = boxSide
                    override val h = boxSide
                    override fun draw(canvas: Canvas) {
                        canvas.drawBitmap(bmp, null, RectF(-dw / 2f, -dh / 2f, dw / 2f, dh / 2f), paint)
                    }
                }
            }
        }
        val isBadge = sticker.stickerId in setOf("rec", "live", "hd", "sub")
        if (isBadge) {
            val bgColor = if (sticker.stickerId == "rec" || sticker.stickerId == "live") 0xFFE53935.toInt() else 0xFF1BE3DA.toInt()
            val fg = if (sticker.stickerId == "hd" || sticker.stickerId == "sub") 0xFF0A0B0E.toInt() else Color.WHITE
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.DEFAULT_BOLD
                isFakeBoldText = true
                textSize = 16f * sp
                color = fg
            }
            val lineH = 24f * sp // M3 bodyLarge line height used by the preview's Text
            val tw = tp.measureText(sticker.glyph)
            val surfaceW = tw + 20f * dp
            val surfaceH = lineH + 8f * dp
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
            val boxW = surfaceW + 2f * outerPad
            val boxH = surfaceH + 2f * outerPad
            return object : Content {
                override val w = boxW
                override val h = boxH
                override fun draw(canvas: Canvas) {
                    val r = RectF(-surfaceW / 2f, -surfaceH / 2f, surfaceW / 2f, surfaceH / 2f)
                    canvas.drawRoundRect(r, 8f * dp, 8f * dp, bgPaint)
                    val top = r.top + 4f * dp
                    canvas.drawText(sticker.glyph, r.left + 10f * dp, baselineInLine(tp, top, lineH), tp)
                }
            }
        }
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 38f * sp
            color = Color.WHITE
        }
        val lineH = 24f * sp
        val tw = tp.measureText(sticker.glyph)
        val boxW = tw + 2f * outerPad
        val boxH = lineH + 2f * outerPad
        return object : Content {
            override val w = boxW
            override val h = boxH
            override fun draw(canvas: Canvas) {
                canvas.drawText(sticker.glyph, -w / 2f + outerPad, baselineInLine(tp, -h / 2f + outerPad, lineH), tp)
            }
        }
    }

    /** Decodes a downloaded sticker picture no larger than about [targetPx] on its long side. */
    private fun decodeStickerPicture(file: File, targetPx: Int): Bitmap? = try {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= targetPx) sample *= 2
        android.graphics.BitmapFactory.decodeFile(file.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Exception) { null }

    // --- PIP (image or video) -----------------------------------------------------------------

    private inner class PipSource(val layer: PipLayer) : Content {
        /** The layer's mask at the frame being drawn (keyframes applied); set by [drawLayer]. */
        var maskNow: MaskParams = layer.mask

        private val box = OverlayBox.sizeDp(OverlayBox.sourceRatio(context, layer.uri, layer.isVideo))
        override val w: Float = box.first * dp
        override val h: Float = box.second * dp

        private var image: Bitmap? = null
        private var retriever: MediaMetadataRetriever? = null
        private var currentFrame: Bitmap? = null
        private var currentFrameKey: Long = Long.MIN_VALUE
        private var videoW = 0
        private var videoH = 0
        private var rotation = 0
        private var reader: SequentialFrameReader? = null

        private val squarePath: Path = Path().apply { addRect(RectF(0f, 0f, w, h), Path.Direction.CW) }

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
            val cm = PresetCatalog.buildComposeColorMatrix(layer.filter, layer.filterIntensity, layer.enhance)
            colorFilter = ColorMatrixColorFilter(ColorMatrix(cm.values))
        }

        /** Every effect running on this overlay now (its own and Effect-lane items), oldest first. */
        var fxList: List<com.example.model.ActiveFx> = emptyList()

        fun open() {
            // Burned-in PIP video frames come from the ORIGINAL file (layer.uri), never the editing proxy.
            val uri = Uri.parse(layer.uri)
            if (!layer.isVideo) {
                val target = (max(w, h) * layer.scale.coerceIn(0.5f, com.example.model.ZoomRange.MAX)).coerceAtMost(4096f)
                val bmp = MediaUtils.decodeScaledBitmap(context, uri, target.toInt(), target.toInt())
                image = bmp?.let { applyExifRotation(it, uri) }
            } else {
                runCatching {
                    val r = MediaMetadataRetriever()
                    if (uri.scheme == "file" && uri.path != null) r.setDataSource(uri.path) else r.setDataSource(context, uri)
                    retriever = r
                    var vw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    var vh = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (rot == 90 || rot == 270) { val t = vw; vw = vh; vh = t }
                    videoW = vw
                    videoH = vh
                    rotation = rot
                }
                reader = runCatching { SequentialFrameReader(context, uri, rotation, frameLimit().toInt()) }.getOrNull()
            }
        }

        /** Longest side a decoded frame needs. */
        private fun frameLimit(): Float =
            (max(w, h) * layer.scale.coerceIn(0.5f, com.example.model.ZoomRange.MAX)).coerceAtMost(4096f)

        fun close() {
            reader?.close()
            reader = null
            runCatching { retriever?.release() }
            retriever = null
            image?.recycle(); image = null
            currentFrame?.recycle(); currentFrame = null
        }

        private fun frameIntervalMs(): Long = (1000L / fps.coerceAtLeast(1)).coerceAtLeast(1L)

        /** Quantised source-frame index, so identical frames are not decoded / redrawn twice. */
        fun frameKeyFor(localMs: Long): Long = sourceMs(localMs) / frameIntervalMs()

        private fun sourceMs(localMs: Long): Long {
            return (layer.trimStartMs + KeyframeEngine.mediaOffsetMs(
                layer.baseTransform(), layer.keyframes, layer.loopedLocalMs(localMs)
            )).coerceIn(layer.trimStartMs, max(layer.trimStartMs, layer.trimEndMs - 1))
        }

        /** Decodes the video frame for [frameKey] (no-op for images or when already current). */
        fun prepareFrame(frameKey: Long) {
            val r = retriever ?: return
            if (!layer.isVideo || frameKey == currentFrameKey) return
            val timeUs = frameKey * frameIntervalMs() * 1000L
            val fast = reader?.let { fr ->
                runCatching { fr.frameAt(timeUs) }.getOrElse {
                    android.util.Log.w("CutFlowExport", "Fast overlay decoding failed, using the slow path", it)
                    fr.close()
                    reader = null
                    null
                }
            }
            val frame = fast ?: runCatching {
                if (Build.VERSION.SDK_INT >= 27 && videoW > 0 && videoH > 0) {
                    val limit = frameLimit()
                    val k = min(1f, limit / max(videoW, videoH))
                    r.getScaledFrameAtTime(
                        timeUs, MediaMetadataRetriever.OPTION_CLOSEST,
                        max(2, (videoW * k).toInt()), max(2, (videoH * k).toInt())
                    )
                } else {
                    r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                }
            }.getOrNull()
            if (frame != null) {
                val old = currentFrame
                currentFrame = frame
                if (old != null && old !== frame) old.recycle()
            }
            currentFrameKey = frameKey
        }

        override fun draw(canvas: Canvas) {
            val bmp = if (layer.isVideo) currentFrame else image
            if (bmp == null || bmp.isRecycled) return
            val half = RectF(-w / 2f, -h / 2f, w / 2f, h / 2f)
            val layerId = canvas.saveLayer(half, null)

            if (fxList.isEmpty() || !drawWithEffect(canvas, bmp, half)) drawPicture(canvas, bmp, half)

            // Mask (or the preview's default 8dp rounded corners), anti-aliased via DST_IN.
            canvas.save()
            canvas.translate(-w / 2f, -h / 2f)
            if (layer.mask.shape == MaskShape.NONE) {
                canvas.drawPath(squarePath, maskPaint.also { it.color = Color.BLACK })
            } else {
                MaskGeometry.apply(canvas, maskNow, w, h, 24f * previewPx)
            }
            canvas.restore()
            canvas.restoreToCount(layerId)
        }

        private fun drawPicture(canvas: Canvas, bmp: Bitmap, half: RectF) {
            // Whole source in the box; a user crop is shown fitted inside it (same as the preview).
            val c = layer.cropRect
            val k = min(1f / c.width, 1f / c.height)
            canvas.save()
            canvas.scale(k, k)
            canvas.translate(-((c.left + c.right) / 2f - 0.5f) * w, -((c.top + c.bottom) / 2f - 0.5f) * h)
            canvas.clipRect(-w / 2f + c.left * w, -h / 2f + c.top * h, -w / 2f + c.right * w, -h / 2f + c.bottom * h)
            canvas.drawBitmap(bmp, null, half, paint)
            canvas.restore()
        }

        /** Same order as the preview: picture first, then the look effect, then the mask. */
        private fun drawWithEffect(canvas: Canvas, bmp: Bitmap, half: RectF): Boolean {
            val res = layer.scale.coerceIn(1f, 4f).coerceAtMost(2048f / max(w, h)).coerceAtLeast(0.1f)
            val src = Bitmap.createBitmap(max(1, (w * res).toInt()), max(1, (h * res).toInt()), Bitmap.Config.ARGB_8888)
            Canvas(src).apply {
                scale(src.width / w, src.height / h)
                translate(w / 2f, h / 2f)
                drawPicture(this, bmp, half)
            }
            // Every effect in turn: the output of one is the input of the next, so they all show together.
            val flip = Matrix().apply { preScale(1f, -1f) }
            var cur: Bitmap = src
            var out: Bitmap? = null
            for ((i, f) in fxList.withIndex()) {
                val r = look.render(
                    cur, EffectShader.modeOf(f.effect), f.intensity, f.timeMs, w, h, f.speed, f.size, f.blend, f.ref
                )
                if (cur !== src) cur.recycle()
                if (r == null) { out = null; break }
                if (i == fxList.lastIndex) { out = r }
                else {
                    // render() returns the bottom row first; turn it upright before it feeds the next effect.
                    cur = Bitmap.createBitmap(r, 0, 0, r.width, r.height, flip, false)
                    if (cur !== r) r.recycle()
                }
            }
            if (out != null) {
                canvas.save()
                canvas.scale(1f, -1f)
                canvas.drawBitmap(out, null, half, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restore()
                canvas.drawBitmap(src, null, half, maskPaint) // keep transparent areas transparent
                out.recycle()
            }
            src.recycle()
            return out != null
        }
    }

    private fun applyExifRotation(src: Bitmap, uri: Uri): Bitmap {
        val orientation = runCatching {
            val stream = if (uri.scheme == "file" && uri.path != null) File(uri.path!!).inputStream()
            else context.contentResolver.openInputStream(uri)
            stream?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return src
        }
        return runCatching {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also { if (it !== src) src.recycle() }
        }.getOrDefault(src)
    }
}

/**
 * Media3 overlay that asks [OverlayFrameRenderer] for a fresh bitmap on EVERY video frame,
 * using the frame's presentation time -> keyframes, animations and 3D tilt move exactly like in the preview.
 */
@UnstableApi
class KeyframedFrameOverlay(private val renderer: OverlayFrameRenderer) : BitmapOverlay() {
    override fun getBitmap(presentationTimeUs: Long): Bitmap =
        renderer.bitmapAt(presentationTimeUs / 1000L)
}
