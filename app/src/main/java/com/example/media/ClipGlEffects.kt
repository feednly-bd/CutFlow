package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import com.example.data.PresetCatalog
import com.example.model.AnimTransform
import com.example.model.BackgroundConfig
import com.example.model.BackgroundMode
import com.example.model.ClipTransition
import com.example.model.EditorProject
import com.example.model.MaskParams
import com.example.model.MaskShape
import com.example.model.computeAnimationTransform
import com.example.model.resolvedTransform
import com.example.model.withAnimated

private const val VERTEX = """
attribute vec4 aPos;
varying vec2 vUv;
void main() {
    gl_Position = aPos;
    vUv = aPos.xy * 0.5 + 0.5;
}
"""

private const val PRECISION = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
"""

private fun uploadTexture(texId: Int, bmp: Bitmap) {
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
}

private fun newTexture(bmp: Bitmap): Int {
    val ids = IntArray(1)
    GLES20.glGenTextures(1, ids, 0)
    uploadTexture(ids[0], bmp)
    return ids[0]
}

/**
 * The part of a clip (clip-local microseconds, same clock as the look effects) in which a timeline Filter / Adjust item
 * runs. Outside it the effect passes the picture through untouched.
 */
class LookWindow(val fromUs: Long, val toUs: Long, val clock: () -> ((Long) -> Long)) {
    fun contains(localUs: Long): Boolean = localUs >= fromUs && localUs < toUs
}

/** The preset Filter, with the SAME colour matrix the editor uses. (Adjust is its own pass: [AdjustGlEffect].) */
@UnstableApi
class ColorGradeEffect(private val matrix: FloatArray, private val window: LookWindow? = null) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = object : BaseGlShaderProgram(useHdr, 1) {
        private val program = GlProgram(VERTEX, FRAGMENT)
        private val clock = window?.clock?.invoke()
        private val identity = FloatArray(20) { if (it % 6 == 0) 1f else 0f }
        private var w = 1
        private var h = 1

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            w = inputWidth
            h = inputHeight
            return Size(w, h)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            program.use()
            program.setSamplerTexIdUniform("uTex", inputTexId, 0)
            // Android colour matrix (4 rows x 5, offsets in 0..255) -> GL column-major mat4 + offset.
            // A timeline Filter item only colours the part of the clip inside its own window.
            val m = if (window == null || clock == null || window.contains(clock(presentationTimeUs))) matrix else identity
            program.setFloatsUniform("uMat", FloatArray(16) { i -> m[(i % 4) * 5 + i / 4] })
            program.setFloatsUniform("uOff", FloatArray(4) { r -> m[r * 5 + 4] / 255f })
            program.setBufferAttribute("aPos", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun release() {
            super.release()
            program.delete()
        }
    }

    companion object {
        fun of(clip: com.example.model.MediaClip): ColorGradeEffect? {
            val m = PresetCatalog.buildComposeColorMatrix(clip.filter, clip.filterIntensity).values.copyOf()
            val identity = m.indices.all { kotlin.math.abs(m[it] - if (it % 6 == 0) 1f else 0f) < 0.002f }
            return if (identity) null else ColorGradeEffect(m)
        }

        private const val FRAGMENT = PRECISION + """
uniform sampler2D uTex;
uniform mat4 uMat;
uniform vec4 uOff;
varying vec2 vUv;
void main() {
    vec4 c = texture2D(uTex, vUv);
    vec4 o = clamp(uMat * c + uOff, 0.0, 1.0);
    gl_FragColor = vec4(o.rgb, c.a);
}
"""
    }
}

/** Id of the black clip the exporter appends when other timelines run past the main one. */
internal const val BLANK_TAIL_ID = "cutflow-blank-tail"

/**
 * Puts one main clip on the canvas exactly like the editor does: Fit / Fill, position, zoom, turn, flip, stabilizer
 * zoom, opacity, mask (moving with the picture), in / out animation, transition, and the background behind it.
 * The output always has the export size.
 */
@UnstableApi
class ClipComposeEffect(
    private val project: EditorProject,
    private val index: Int,
    private val timeline: ExportTimeline,
    private val targetW: Int,
    private val targetH: Int,
    /**
     * The look effects of this clip. They run on the CLIP picture only (before it is placed on the canvas); the
     * background (blurred copy of the video) is always made from the untouched frame, like in the preview. Before,
     * the effects ran earlier in the chain and the blurred background was built from the effect output, so every
     * effect (flash, ripple, glow, black borders ...) leaked into the empty parts of the canvas.
     */
    private val looks: List<LookSpec> = emptyList()
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = object : BaseGlShaderProgram(useHdr, 1) {
        private val clip = project.clips[index]
        private val durations = project.clips.map { it.timelineDurationMs }
        private val bg: BackgroundConfig =
            // The empty part after the main track stays black: it never gets the project background.
            if (clip.id == BLANK_TAIL_ID) BackgroundConfig()
            else if (clip.background.mode != BackgroundMode.NONE) clip.background else project.globalBackground
        private val clock = timeline.clipClock(index)
        private val program = GlProgram(VERTEX, FRAGMENT)
        private var inW = 1
        private var inH = 1
        private var maskTex = 0
        private var bgTex = 0
        private var uploaded: MaskParams? = null
        // Mix transition: the next clip's first frame / the previous clip's last frame, as textures (0 = none).
        private var mixNextTex = 0
        private var mixPrevTex = 0
        private var mixNextRatio = 1f
        private var mixPrevRatio = 1f
        private var mixLoaded = false
        private val passes = looks.map { LookPass(it) }
        // Two scratch pictures for chaining several effects (each one reads the result of the one before).
        private val fxTex = IntArray(2)
        private val fxFbo = IntArray(2)
        private var fxW = 0
        private var fxH = 0

        private fun releaseScratch() {
            for (i in 0..1) {
                if (fxFbo[i] != 0) GlUtil.deleteFbo(fxFbo[i])
                if (fxTex[i] != 0) GlUtil.deleteTexture(fxTex[i])
                fxFbo[i] = 0; fxTex[i] = 0
            }
            fxW = 0; fxH = 0
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            inW = inputWidth.coerceAtLeast(1)
            inH = inputHeight.coerceAtLeast(1)
            if (passes.isNotEmpty() && (fxW != inW || fxH != inH)) {
                releaseScratch()
                for (i in 0..1) {
                    fxTex[i] = GlUtil.createTexture(inW, inH, useHdr)
                    fxFbo[i] = GlUtil.createFboForTexture(fxTex[i])
                }
                fxW = inW; fxH = inH
            }
            if (maskTex == 0) {
                val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
                maskTex = newTexture(blank)
                val picture = backgroundPicture(context)
                bgTex = newTexture(picture ?: blank)
                picture?.recycle()
                blank.recycle()
            }
            if (!mixLoaded) {
                mixLoaded = true
                if (clip.transition.type == com.example.model.TransitionType.MIX) {
                    project.clips.getOrNull(index + 1)?.let { n ->
                        MixFrames.load(context, n, atEnd = false)?.let { b ->
                            mixNextTex = newTexture(b); mixNextRatio = b.width.toFloat() / b.height
                        }
                    }
                }
                val prev = project.clips.getOrNull(index - 1)
                if (prev != null && prev.transition.type == com.example.model.TransitionType.MIX) {
                    MixFrames.load(context, prev, atEnd = true)?.let { b ->
                        mixPrevTex = newTexture(b); mixPrevRatio = b.width.toFloat() / b.height
                    }
                }
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }
            uploaded = null
            return Size(targetW, targetH)
        }

        /** Photo background (chosen image, or the blurred photo / freeze frame), centre-cropped to the canvas. */
        private fun backgroundPicture(context: Context): Bitmap? {
            val still = clip.type == com.example.model.ClipMediaType.IMAGE || clip.isFreezeFrame
            val uri = when {
                bg.mode == BackgroundMode.IMAGE -> bg.imageUri
                bg.mode == BackgroundMode.BLUR && still -> clip.activeUri
                else -> null
            }
            if (uri.isNullOrBlank()) return null
            var src = MediaUtils.decodeScaledBitmap(context, Uri.parse(uri), targetW, targetH) ?: return null
            // No Blur (smallSide null) keeps the still background sharp; Light Blur
            // shrinks half as much as level 1, levels 1..4 exactly as before.
            val small = if (bg.mode == BackgroundMode.BLUR)
                com.example.model.BackgroundBlur.smallSide(bg.blurLevel) else null
            if (small != null) {
                for (side in intArrayOf(small * 2, small, small * 3, 384)) {
                    val k = side.toFloat() / maxOf(src.width, src.height)
                    src = Bitmap.createScaledBitmap(
                        src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true
                    )
                }
            }
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val s = maxOf(targetW.toFloat() / src.width, targetH.toFloat() / src.height)
            val cw = (targetW / s).toInt().coerceIn(1, src.width)
            val ch = (targetH / s).toInt().coerceIn(1, src.height)
            val from = Rect((src.width - cw) / 2, (src.height - ch) / 2, (src.width + cw) / 2, (src.height + ch) / 2)
            Canvas(out).drawBitmap(src, from, Rect(0, 0, targetW, targetH), Paint(Paint.FILTER_BITMAP_FLAG))
            return out
        }

        private fun uploadMask(m: MaskParams) {
            if (m == uploaded) return
            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(Color.BLACK)
            MaskGeometry.apply(c, m, targetW.toFloat(), targetH.toFloat(), cornerPx = 24f)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            uploadTexture(maskTex, bmp)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            bmp.recycle()
            uploaded = m
        }

        private fun rgb(argb: Long) = floatArrayOf(
            ((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f
        )

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val localUs = clock(presentationTimeUs)
            val local = (localUs / 1000L).coerceIn(0L, clip.timelineDurationMs)
            val anim: AnimTransform = computeAnimationTransform(clip.animation, local, clip.timelineDurationMs)
            val cut = ClipTransition.forClip(project.clips, index, local, durations)
            val kf = clip.resolvedTransform(local)
            val mask = clip.mask.withAnimated(kf.mask)
            val masked = mask.shape != MaskShape.NONE
            if (masked) uploadMask(mask)

            // Same box as the editor: the clip's own shape fitted into (or covering) the canvas, then its crop.
            val crop = clip.cropRect
            val ratio = (inW.toFloat() / inH) * crop.height / crop.width
            val widthLimited =
                if (project.fitModeFill) ratio < targetW.toFloat() / targetH else ratio > targetW.toFloat() / targetH
            val boxW = if (widthLimited) targetW.toFloat() else targetH * ratio
            val boxH = if (widthLimited) targetW / ratio else targetH.toFloat()
            val s = if (project.fitModeFill) maxOf(1f / crop.width, 1f / crop.height)
            else minOf(1f / crop.width, 1f / crop.height)

            val scale = (kf.scale * clip.stabilizer.zoomMargin * anim.scale * cut.scale).coerceAtLeast(0.0001f)
            // Page Fold: extra horizontal-only squeeze (1 = none); the vertical scale stays [scale].
            val scaleX = (scale * anim.squeezeX * cut.squeezeX).coerceAtLeast(0.0001f)
            val angle = Math.toRadians((kf.rotationZ + anim.rotation + cut.rotation).toDouble())

            // Look effects: clip picture only, every running effect in turn (oldest first).
            var clipTex = inputTexId
            val running = if (fxFbo[0] == 0) emptyList() else passes.filter { it.isActive(localUs) }
            if (running.isNotEmpty()) {
                val prevFbo = IntArray(1)
                val prevViewport = IntArray(4)
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFbo, 0)
                GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, prevViewport, 0)
                var from = inputTexId
                running.forEachIndexed { i, pass ->
                    val to = i % 2
                    GlUtil.focusFramebufferUsingCurrentContext(fxFbo[to], inW, inH)
                    pass.draw(from, inW, inH, localUs)
                    from = fxTex[to]
                }
                clipTex = from
                // Back to the framebuffer Media3 prepared for this frame.
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFbo[0])
                GLES20.glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3])
            }

            program.use()
            program.setSamplerTexIdUniform("uTex", clipTex, 0)
            program.setSamplerTexIdUniform("uMask", maskTex, 1)
            program.setSamplerTexIdUniform("uBgTex", bgTex, 2)
            // The untouched frame: the blurred background is made from this one, never from the effect output.
            program.setSamplerTexIdUniform("uClean", inputTexId, 3)
            program.setFloatsUniform("uRes", floatArrayOf(targetW.toFloat(), targetH.toFloat()))
            program.setFloatsUniform("uSize", floatArrayOf(boxW * crop.width * s, boxH * crop.height * s))
            program.setFloatsUniform(
                "uMove", floatArrayOf(
                    (kf.offsetX + anim.offsetX + cut.offsetX) * targetW,
                    (kf.offsetY + anim.offsetY + cut.offsetY) * targetH
                )
            )
            program.setFloatsUniform(
                "uScale", floatArrayOf(if (clip.flipH) -scaleX else scaleX, if (clip.flipV) -scale else scale)
            )
            program.setFloatsUniform("uTurn", floatArrayOf(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()))
            program.setFloatUniform("uAlpha", (kf.opacity * anim.alpha * cut.alpha).coerceIn(0f, 1f))
            program.setFloatUniform("uMasked", if (masked) 1f else 0f)
            // Light of the newer transitions (Soft Flash, Black Fade, Glare II, Page Fold shading) and the Echo Shift trail.
            val picW = boxW * crop.width * s
            program.setFloatUniform("uFlash", cut.flash.coerceIn(0f, 1f))
            program.setFloatUniform("uDim", cut.dim.coerceIn(0f, 1f))
            program.setFloatsUniform("uGlare", floatArrayOf(cut.glarePos, cut.glare.coerceIn(0f, 1f)))
            program.setFloatUniform("uVBlur", cut.verticalBlur.coerceIn(0f, 1f))
            program.setFloatUniform("uEchoStep", cut.echo * picW)
            program.setFloatUniform("uEchoAmt", (cut.echo / com.example.model.TransitionFx.ECHO_MAX).coerceIn(0f, 1f))
            // Mix: the neighbour's picture dissolves over this one, placed in the canvas like that clip itself.
            val mixW = if (cut.mixNext > 0f && mixNextTex != 0) cut.mixNext else if (cut.mixPrev > 0f && mixPrevTex != 0) cut.mixPrev else 0f
            if (mixW > 0f) {
                val useNext = cut.mixNext > 0f && mixNextTex != 0
                val mRatio = if (useNext) mixNextRatio else mixPrevRatio
                val mWide = if (project.fitModeFill) mRatio < targetW.toFloat() / targetH else mRatio > targetW.toFloat() / targetH
                val mW = if (mWide) targetW.toFloat() else targetH * mRatio
                val mH = if (mWide) targetW / mRatio else targetH.toFloat()
                program.setSamplerTexIdUniform("uMix", if (useNext) mixNextTex else mixPrevTex, 4)
                program.setFloatsUniform("uMixSize", floatArrayOf(mW, mH))
            } else {
                // Keep the sampler bound to something valid even when it is not used.
                program.setSamplerTexIdUniform("uMix", maskTex, 4)
                program.setFloatsUniform("uMixSize", floatArrayOf(1f, 1f))
            }
            program.setFloatUniform("uMixW", mixW.coerceIn(0f, 1f))
            program.setFloatUniform(
                "uRadius", MaskGeometry.cornerRadiusPx(mask.cornerRadius, boxW * crop.width * s, boxH * crop.height * s)
            )

            val picture = bg.mode == BackgroundMode.IMAGE && !bg.imageUri.isNullOrBlank()
            val still = clip.type == com.example.model.ClipMediaType.IMAGE || clip.isFreezeFrame
            val mode = when {
                bg.mode == BackgroundMode.COLOR -> 1f
                bg.mode == BackgroundMode.GRADIENT -> 2f
                picture -> 3f
                bg.mode == BackgroundMode.BLUR && still -> 4f
                bg.mode == BackgroundMode.BLUR -> 5f
                else -> 0f
            }
            program.setFloatUniform("uBgMode", mode)
            program.setFloatsUniform("uColorA", rgb(if (mode == 2f) bg.gradientStartArgb else bg.solidColorArgb))
            program.setFloatsUniform("uColorB", rgb(bg.gradientEndArgb))
            program.setFloatUniform("uSigma", com.example.model.BackgroundBlur.sigma(bg.blurLevel) / 240f)
            program.setBufferAttribute("aPos", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun release() {
            super.release()
            program.delete()
            passes.forEach { it.release() }
            releaseScratch()
            if (maskTex != 0) GLES20.glDeleteTextures(2, intArrayOf(maskTex, bgTex), 0)
            maskTex = 0
            if (mixNextTex != 0) GLES20.glDeleteTextures(1, intArrayOf(mixNextTex), 0)
            if (mixPrevTex != 0) GLES20.glDeleteTextures(1, intArrayOf(mixPrevTex), 0)
            mixNextTex = 0; mixPrevTex = 0; mixLoaded = false
        }
    }

    private companion object {
        // p and q are canvas pixels with y pointing DOWN (as on screen). Frames are stored bottom-up in GL,
        // bitmaps top-down.
        const val FRAGMENT = PRECISION + """
uniform sampler2D uTex;
uniform sampler2D uMask;
uniform sampler2D uBgTex;
uniform sampler2D uClean;
uniform sampler2D uMix;
uniform vec2 uMixSize;
uniform float uMixW;
uniform vec2 uRes;
uniform vec2 uSize;
uniform vec2 uMove;
uniform vec2 uScale;
uniform vec2 uTurn;
uniform float uAlpha;
uniform float uMasked;
uniform float uRadius;
uniform float uFlash;
uniform float uDim;
uniform vec2 uGlare;
uniform float uVBlur;
uniform float uEchoStep;
uniform float uEchoAmt;
uniform float uBgMode;
uniform float uSigma;
uniform vec3 uColorA;
uniform vec3 uColorB;
varying vec2 vUv;

vec3 blurred(vec2 p) {
    vec2 src = vec2(uSize.x / uSize.y, 1.0);
    float k = max(uRes.x / src.x, uRes.y / src.y);
    vec2 uv = (p - uRes * 0.5) / (src * k) + 0.5;
    vec2 stepUv = vec2(uSigma * 0.6 * src.y / src.x, uSigma * 0.6);
    vec3 sum = vec3(0.0);
    float total = 0.0;
    for (int x = -4; x <= 4; x++) {
        for (int y = -4; y <= 4; y++) {
            vec2 o = vec2(float(x), float(y));
            float w = exp(-dot(o, o) * 0.18);
            vec2 t = clamp(uv + o * stepUv, 0.0, 1.0);
            sum += texture2D(uClean, vec2(t.x, 1.0 - t.y)).rgb * w;
            total += w;
        }
    }
    return sum / total;
}

vec3 background(vec2 p) {
    if (uBgMode < 0.5) return vec3(0.0);
    if (uBgMode < 1.5) return uColorA;
    if (uBgMode < 2.5) return mix(uColorA, uColorB, clamp(dot(p, uRes) / dot(uRes, uRes), 0.0, 1.0));
    if (uBgMode < 3.5) return texture2D(uBgTex, p / uRes).rgb;
    // No Blur (sigma 0) shows the normal background at full strength, not dimmed.
    if (uBgMode < 4.5) return texture2D(uBgTex, p / uRes).rgb * (uSigma <= 0.0 ? 1.0 : 0.85);
    return blurred(p) * (uSigma <= 0.0 ? 1.0 : 0.85);
}

// Vertical Blur II: vertical directional blur + downward smear. Sigma is 4.5 % of the
// picture height and the shift 27 % at full strength (TransitionFx.VERTICAL_BLUR_*);
// sample y is clamped so the top edge stretches into streaks and the frame stays filled.
// Same 17 taps and Gaussian weights as the preview (TransitionPreview.verticalBlurSmear).
vec4 verticalBlurSample(vec2 uv) {
    float sigma = 0.045 * uVBlur;
    float shift = 0.27 * uVBlur * sqrt(uVBlur);
    if (sigma < 0.0005) {
        return texture2D(uTex, vec2(uv.x, 1.0 - clamp(uv.y - shift, 0.0, 1.0)));
    }
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int i = -8; i <= 8; i++) {
        float o = float(i) * 0.3125 * sigma;
        float w = exp(-0.5 * (o / sigma) * (o / sigma));
        float y = clamp(uv.y - shift + o, 0.0, 1.0);
        sum += texture2D(uTex, vec2(uv.x, 1.0 - y)) * w;
        total += w;
    }
    return sum / total;
}

// Transition light over the picture: glare band, then white flash, then black shade (same order as the preview).
vec3 light(vec3 c, vec2 uv) {
    float s = (uv.x + 0.35 * uv.y) / 1.35;
    float band = 1.0 - smoothstep(0.0, 0.16, abs(s - uGlare.x));
    c = mix(c, vec3(1.0), band * uGlare.y * 0.8);
    c = mix(c, vec3(1.0), uFlash);
    return mix(c, vec3(0.0), uDim);
}

bool inside(vec2 uv) {
    return uv.x >= 0.0 && uv.x <= 1.0 && uv.y >= 0.0 && uv.y <= 1.0;
}

void main() {
    vec2 p = vec2(vUv.x, 1.0 - vUv.y) * uRes;
    vec2 d = p - uRes * 0.5 - uMove;
    vec2 r = vec2(uTurn.x * d.x + uTurn.y * d.y, -uTurn.y * d.x + uTurn.x * d.y);
    vec2 q = r / uScale;
    vec2 uv = q / uSize + 0.5;
    vec2 box = q / uRes + 0.5;
    float a = 0.0;
    vec3 c = vec3(0.0);
    float g1 = 0.0;
    float g2 = 0.0;
    vec3 cg1 = vec3(0.0);
    vec3 cg2 = vec3(0.0);
    if (inside(uv) && inside(box)) {
        vec4 t = texture2D(uTex, vec2(uv.x, 1.0 - uv.y));
        if (uVBlur > 0.0) t = verticalBlurSample(uv);
        float m = uMasked > 0.5 ? texture2D(uMask, box).a : 1.0;
        float k = m * uAlpha;
        if (uRadius > 0.0) {
            // Rounded corners of the picture itself (q = picture pixels, centred); soft over about one output pixel.
            vec2 e = abs(q) - uSize * 0.5 + vec2(uRadius);
            float dist = length(max(e, 0.0)) - uRadius;
            k *= clamp(0.5 - dist * abs(uScale.x), 0.0, 1.0);
        }
        c = light(t.rgb, uv);
        a = t.a * k;
        // Echo Shift: two fading ghost copies trail behind the picture, inside the picture's own frame.
        if (uEchoAmt > 0.0) {
            vec2 uvA = (q - vec2(uEchoStep, 0.0)) / uSize + 0.5;
            vec2 uvB = (q - vec2(2.0 * uEchoStep, 0.0)) / uSize + 0.5;
            if (inside(uvA)) {
                vec4 ta = texture2D(uTex, vec2(uvA.x, 1.0 - uvA.y));
                cg1 = light(ta.rgb, uv);
                g1 = ta.a * k * 0.45 * uEchoAmt;
            }
            if (inside(uvB)) {
                vec4 tb = texture2D(uTex, vec2(uvB.x, 1.0 - uvB.y));
                cg2 = light(tb.rgb, uv);
                g2 = tb.a * k * 0.25 * uEchoAmt;
            }
        }
    }
    vec3 under = a < 0.999 ? background(p) : vec3(0.0);
    under = mix(under, cg2, g2);
    under = mix(under, cg1, g1);
    vec3 outc = mix(under, c, a);
    // Mix transition: the neighbour clip's picture melts in over this one (bitmap rows are top-down).
    if (uMixW > 0.0) {
        vec2 mq = (p - uRes * 0.5) / uMixSize + 0.5;
        if (inside(mq)) outc = mix(outc, texture2D(uMix, mq).rgb, uMixW);
    }
    gl_FragColor = vec4(outc, 1.0);
}
"""
    }
}
