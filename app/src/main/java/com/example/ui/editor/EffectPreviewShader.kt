package com.example.ui.editor

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import com.example.model.EffectShader
import com.example.model.VideoEffectPreset

/** True when this device can run the GPU look effects live in the preview (AGSL, Android 13+). */
fun lookEffectsSupportedInPreview(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * Applies a GPU look effect to everything drawn inside this node (video + image). [timeMs] is the clip-local
 * timeline time, so a paused frame stays frozen and scrubbing shows the matching effect frame - exactly the
 * value the exporter uses.
 */
fun Modifier.lookEffect(
    effect: VideoEffectPreset,
    power: Float,
    timeMs: Long,
    widthPx: Float,
    heightPx: Float,
    speed: Float = 1f,
    size: Float = 1f,
    blend: Float = 1f,
    /** Catalog id of the downloaded effect when [effect] is CUSTOM: its own shader code is what runs. */
    ref: String = ""
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    if (!EffectShader.isShaderEffect(effect) || widthPx < 2f || heightPx < 2f) return this
    // A custom effect whose code is not on this device yet draws nothing (never another effect's look).
    val program = if (effect == VideoEffectPreset.CUSTOM) (com.example.model.CustomEffects.agsl(ref) ?: return this) else EffectShader.AGSL
    return this.graphicsLayer {
        val shader = try { RuntimeShader(program) } catch (e: Exception) {
            android.util.Log.w("LookEffect", "Effect shader did not compile: $ref", e); return@graphicsLayer
        }
        shader.setFloatUniform("uRes", widthPx, heightPx)
        shader.setFloatUniform("uTime", timeMs / 1000f)
        shader.setFloatUniform("uPower", power.coerceIn(0.1f, 1f))
        shader.setFloatUniform("uMode", EffectShader.modeOf(effect).toFloat())
        shader.setFloatUniform("uSpeed", speed.coerceIn(0.25f, 3f))
        shader.setFloatUniform("uSize", size.coerceIn(0.5f, 2f))
        shader.setFloatUniform("uBlend", blend.coerceIn(0f, 1f))
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}

/**
 * Applies EVERY running effect, one after another (oldest first), to everything drawn inside this node. Each effect
 * gets its own render layer, so a second effect never replaces or hides the first.
 */
fun Modifier.lookEffects(
    effects: List<com.example.model.ActiveFx>,
    widthPx: Float,
    heightPx: Float
): Modifier = effects.fold(this) { m, fx ->
    m.lookEffect(
        effect = fx.effect, power = fx.intensity, timeMs = fx.timeMs,
        widthPx = widthPx, heightPx = heightPx,
        speed = fx.speed, size = fx.size, blend = fx.blend, ref = fx.ref
    )
}
