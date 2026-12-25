package com.example.ui.editor

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import com.example.model.AnimTransform
import com.example.model.TransitionFx
import kotlin.math.abs

/*
 * Live preview of the newer transitions' light and trail. The exporter (ClipComposeEffect) uses the same numbers and
 * the same formulas, so what plays here is what gets exported.
 */

private const val GLARE_HALF = 0.16f      // half width of the glare band (share of the picture's diagonal axis)
private const val GLARE_PEAK = 0.8f       // most white the band adds

/**
 * White glare band, white flash and black shade over the picture, in that order. Put it OUTSIDE the look effects /
 * Adjust modifiers, so the light is added on top of the finished picture exactly like the exporter does.
 */
fun Modifier.transitionLight(anim: AnimTransform): Modifier {
    if (anim.flash <= 0f && anim.dim <= 0f && anim.glare <= 0f) return this
    return transitionLight { anim }
}

/**
 * [transitionLight] with the transform read in the draw phase: gallery tiles feed their
 * animation clock through here, so the light animates without recomposing the tile.
 */
fun Modifier.transitionLight(animProvider: () -> AnimTransform): Modifier =
    this.drawWithContent {
        drawContent()
        val anim = animProvider()
        val flash = anim.flash.coerceIn(0f, 1f)
        val dim = anim.dim.coerceIn(0f, 1f)
        val glare = anim.glare.coerceIn(0f, 1f)
        if (flash <= 0f && dim <= 0f && glare <= 0f) return@drawWithContent
        val pos = anim.glarePos
        val w = size.width
        val h = size.height
        if (w < 1f || h < 1f) return@drawWithContent
        if (glare > 0f) {
            // The band runs along s = (x/W + 0.35*y/H) / 1.35, the same axis the exporter uses.
            fun alphaAt(t: Float): Float {
                val x = (abs(t - pos) / GLARE_HALF).coerceIn(0f, 1f)
                return glare * GLARE_PEAK * (1f - x * x * (3f - 2f * x))
            }
            val stops = ArrayList<Pair<Float, Color>>()
            stops += 0f to Color.White.copy(alpha = alphaAt(0f))
            for (k in -4..4) {
                val t = pos + k * GLARE_HALF / 4f
                if (t > stops.last().first + 0.0005f && t < 0.9995f) stops += t to Color.White.copy(alpha = alphaAt(t))
            }
            stops += 1f to Color.White.copy(alpha = alphaAt(1f))
            val gk = 1.35f / (1f / (w * w) + 0.1225f / (h * h))
            drawRect(
                brush = Brush.linearGradient(
                    colorStops = stops.toTypedArray(),
                    start = Offset.Zero,
                    end = Offset(gk / w, gk * 0.35f / h)
                )
            )
        }
        if (flash > 0f) drawRect(Color.White.copy(alpha = flash))
        if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
    }

private const val ECHO_AGSL = """
uniform shader content;
uniform float2 uRes;
uniform float2 uShift;
uniform float uAmt;
half4 at(float2 p) {
    if (p.x < 0.0 || p.y < 0.0 || p.x > uRes.x || p.y > uRes.y) return half4(0.0);
    return content.eval(p);
}
half4 main(float2 c) {
    half4 m = content.eval(c);
    half4 a = at(c - uShift);
    half4 b = at(c - uShift * 2.0);
    float w1 = 0.45 * uAmt;
    float w2 = 0.25 * uAmt;
    half4 res = half4(b * w2);
    res = half4(a * w1 + res * (1.0 - a.a * w1));
    return half4(m + res * (1.0 - m.a));
}
"""

/**
 * Echo Shift: two fading ghost copies of the picture trail behind it ([echo] = step as a share of the picture
 * width). GPU effect (Android 13+); older phones show the motion without the ghosts, the export always has them.
 */
fun Modifier.echoTrail(echo: Float, widthPx: Float, heightPx: Float): Modifier {
    if (echo <= 0f || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    return this.composed {
        // Remembered, not created inside the graphics layer: a new RuntimeShader on
        // every frame was the same scroll/playback lag cause as in lookEffect.
        val shader = remember {
            try { RuntimeShader(ECHO_AGSL) } catch (e: Exception) {
                android.util.Log.w("EchoTrail", "Echo shader did not compile", e); null
            }
        }
        Modifier.graphicsLayer {
            clip = true
            if (shader == null) { renderEffect = null; return@graphicsLayer }
            val w = if (widthPx >= 2f) widthPx else size.width.toFloat()
            val h = if (heightPx >= 2f) heightPx else size.height.toFloat()
            if (w < 2f || h < 2f) { renderEffect = null; return@graphicsLayer }
            shader.setFloatUniform("uRes", w, h)
            shader.setFloatUniform("uShift", echo * w, 0f)
            shader.setFloatUniform("uAmt", (echo / TransitionFx.ECHO_MAX).coerceIn(0f, 1f))
            renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
    }
}

private const val VERTICAL_BLUR_AGSL = """
uniform shader content;
uniform float2 uRes;
uniform float uSigma;
uniform float uShift;
half4 main(float2 c) {
    if (uSigma < 0.5) {
        return content.eval(float2(c.x, clamp(c.y - uShift, 0.0, uRes.y)));
    }
    half4 sum = half4(0.0);
    float total = 0.0;
    for (int i = -8; i <= 8; i++) {
        float o = float(i) * 0.3125 * uSigma;
        float w = exp(-0.5 * (o / uSigma) * (o / uSigma));
        float y = clamp(c.y - uShift + o, 0.0, uRes.y);
        sum += content.eval(float2(c.x, y)) * w;
        total += w;
    }
    return sum / total;
}
"""

/**
 * Vertical Blur II: vertical directional blur plus the downward smear, with the top edge
 * stretched into streaks (sample y is clamped, never discarded) so the frame stays filled
 * exactly like the reference. Same sigma, shift, 17 taps and weights as the exporter
 * (ClipGlEffects). GPU effect (Android 13+); older phones show the picture sharp in the
 * preview, the export always has the blur (same limit as Echo Shift). The amount is read
 * inside the graphics layer, so gallery tiles animate without recomposing.
 */
fun Modifier.verticalBlurSmear(amountProvider: () -> Float): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    return this.composed {
        val shader = remember {
            try { RuntimeShader(VERTICAL_BLUR_AGSL) } catch (e: Exception) {
                android.util.Log.w("VerticalBlur", "Vertical blur shader did not compile", e); null
            }
        }
        Modifier.graphicsLayer {
            clip = true
            val amount = amountProvider()
            if (shader == null || amount <= 0f) { renderEffect = null; return@graphicsLayer }
            val w = size.width.toFloat()
            val h = size.height.toFloat()
            if (w < 2f || h < 2f) { renderEffect = null; return@graphicsLayer }
            val a = amount.coerceIn(0f, 1f)
            shader.setFloatUniform("uRes", w, h)
            shader.setFloatUniform("uSigma", TransitionFx.VERTICAL_BLUR_MAX_SIGMA * a * h)
            shader.setFloatUniform("uShift", TransitionFx.verticalBlurShift(a) * h)
            renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
    }
}
