package com.example.ui.editor

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import com.example.model.AdjustParams
import com.example.model.AdjustShader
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
    ref: String = "",
    /** The effect moves with the music at the playhead (visualizers always do). */
    musicSync: Boolean = false,
    /**
     * Chooser-tile demo only: feed the shader a synthetic music frame so a visualizer
     * tile still shows its music-driven motion while browsing. Never used on the
     * canvas or in export, where Music Sync means the real music only.
     */
    demoMusic: Boolean = false,
    vizSensitivity: Float = 1f,
    vizHue: Float = 0f,
    vizPosX: Float = 0f,
    vizPosY: Float = 0f,
    musicReaction: com.example.model.MusicReaction = com.example.model.MusicReaction.ALL,
    /**
     * Animated-tile time, read inside the graphics layer instead of in composition.
     * Reading the animation clock in composition recomposed every visible gallery tile on
     * every frame; reading it here only redraws the tile's layer. When set, it wins over
     * [timeMs] (pass 0 there). [widthPx]/[heightPx] may likewise be 0, meaning "this
     * layer's own size", so a tile needs no onSizeChanged state (and the extra
     * recomposition that state caused for every tile entering while scrolling).
     */
    timeMsProvider: (() -> Long)? = null
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    if (!EffectShader.isShaderEffect(effect)) return this
    // A custom effect whose code is not on this device yet draws nothing (never another effect's look).
    val program = if (effect == VideoEffectPreset.CUSTOM) (com.example.model.CustomEffects.agsl(ref) ?: return this) else EffectShader.AGSL
    return this.composed {
        // One RuntimeShader per node, remembered for the node's whole life. This used to be
        // created inside the graphicsLayer block, i.e. a brand-new shader (of the whole
        // all-effects AGSL program) for every tile on every animation frame — the main
        // cause of the Effect gallery's scroll lag, and needless work on the canvas too.
        // Each node keeps its own instance because the uniforms (mode, power, ...) differ
        // per tile; only the uniforms are rewritten per frame, as adjustEffect already did.
        val shader = remember(program) {
            try { RuntimeShader(program) } catch (e: Exception) {
                android.util.Log.w("LookEffect", "Effect shader did not compile: $ref", e); null
            }
        }
        Modifier.graphicsLayer {
            // The effect's output must stay inside its own picture. Without clip the render effect spreads past the layer
            // edge, and the shader then samples the clamped edge pixels there: the empty / background area around the
            // picture came out as smeared, blurred streaks in the preview (the export draws the effect on the frame only).
            clip = true
            if (shader == null) { renderEffect = null; return@graphicsLayer }
            // this.size is the layer's own size; plain `size` is the effect's Size knob above.
            val w = if (widthPx >= 2f) widthPx else this.size.width.toFloat()
            val h = if (heightPx >= 2f) heightPx else this.size.height.toFloat()
            if (w < 2f || h < 2f) { renderEffect = null; return@graphicsLayer }
            val tMs = timeMsProvider?.invoke() ?: timeMs
            shader.setFloatUniform("uRes", w, h)
            shader.setFloatUniform("uTime", tMs / 1000f)
            shader.setFloatUniform("uPower", power.coerceIn(0.1f, 1f))
            shader.setFloatUniform("uMode", EffectShader.modeOf(effect).toFloat())
            shader.setFloatUniform("uSpeed", speed.coerceIn(0.25f, 3f))
            shader.setFloatUniform("uSize", size.coerceIn(0.5f, 2f))
            shader.setFloatUniform("uBlend", blend.coerceIn(0f, 1f))
            val mf = when {
                demoMusic -> demoMusicFrame(tMs)
                musicSync -> com.example.media.MusicAnalyzer.currentFrame
                else -> com.example.model.MusicFrame.SILENT
            }
            val sens = vizSensitivity.coerceIn(0.2f, 2.5f)
            shader.setFloatUniform("uMusicSync", if (musicSync || demoMusic) 1f else 0f)
            shader.setFloatUniform("uBeat", (mf.beat * sens).coerceAtMost(1.5f))
            shader.setFloatUniform("uBass", (mf.bass * sens).coerceAtMost(1.5f))
            shader.setFloatUniform("uMid", (mf.mid * sens).coerceAtMost(1.5f))
            shader.setFloatUniform("uTreble", (mf.treble * sens).coerceAtMost(1.5f))
            shader.setFloatUniform("uLevel", (mf.level * sens).coerceAtMost(1.5f))
            for (g in 0 until 8) {
                val b = FloatArray(4) { (mf.bands.getOrElse(g * 4 + it) { 0f } * sens).coerceAtMost(1.5f) }
                runCatching { shader.setFloatUniform("uB$g", b[0], b[1], b[2], b[3]) }
            }
            shader.setFloatUniform("uVizHue", vizHue)
            shader.setFloatUniform("uVizPos", vizPosX, vizPosY)
            runCatching { shader.setFloatUniform("uReact", musicReaction.ordinal.toFloat().let { if (musicReaction == com.example.model.MusicReaction.ALL) 5f else it - 1f }) }
            renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
    }
}

/**
 * Warms the built-in Visualizer tile shaders off the main thread (call from IO
 * when the editor opens): builds each AGSL program string and compiles one
 * RuntimeShader per program, so the first Visualizer tap does not pay for
 * program building + shader compilation before the panel can appear. The
 * tiles still create their own RuntimeShader instances; the driver's program
 * cache is what this warms. Safe to call repeatedly; failures are ignored
 * (the tile then compiles on entry, as before).
 */
fun prewarmVisualizerTileShaders() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    com.example.model.BuiltinVisualizers.register()
    com.example.model.BuiltinVisualizers.all.forEach { viz ->
        runCatching {
            com.example.model.CustomEffects.agsl(viz.ref)?.let { RuntimeShader(it) }
        }
    }
}

/** Synthetic music frame for visualizer chooser tiles (see [lookEffect]'s demoMusic). */
private fun demoMusicFrame(timeMs: Long): com.example.model.MusicFrame {
    val t = timeMs / 1000f
    fun wave(phase: Float) = (0.5f + 0.5f * kotlin.math.sin(phase)).coerceIn(0f, 1f)
    val bands = FloatArray(com.example.model.MusicFrame.BANDS) { i ->
        (0.25f + 0.55f * wave(t * 3.1f + i * 0.65f) + 0.2f * wave(t * 7.3f - i * 0.4f)).coerceIn(0f, 1f)
    }
    val beat = wave(t * 9.42f).let { it * it }
    return com.example.model.MusicFrame(
        bands = bands, level = 0.65f + 0.3f * wave(t * 4.2f),
        bass = 0.35f + 0.6f * beat, mid = 0.3f + 0.55f * wave(t * 5.1f + 1.3f),
        treble = 0.3f + 0.55f * wave(t * 8.7f + 2.1f), beat = beat
    )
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
        speed = fx.speed, size = fx.size, blend = fx.blend, ref = fx.ref, musicSync = fx.musicSync,
        vizSensitivity = fx.vizSensitivity, vizHue = fx.vizHue, vizPosX = fx.vizPosX, vizPosY = fx.vizPosY, musicReaction = fx.musicReaction
    )
}


/**
 * Adjust, live in the preview: runs [AdjustShader.AGSL] (the same maths the export runs in GLSL) on everything drawn
 * inside this node. Android 13+. Older phones use [previewColorMatrix] for the colour / tone options instead.
 * Place it AFTER (inside of) [lookEffects] in the modifier chain so Adjust runs before the look effects, like the export.
 */
fun Modifier.adjustEffect(adjust: AdjustParams, widthPx: Float, heightPx: Float): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    if (adjust.isNeutral || widthPx < 2f || heightPx < 2f) return this
    return composed {
        val shader = remember {
            try { RuntimeShader(AdjustShader.AGSL) } catch (e: Exception) {
                android.util.Log.w("AdjustEffect", "Adjust shader did not compile", e); null
            }
        }
        val u = AdjustShader.uniforms(adjust)
        Modifier.graphicsLayer {
            if (shader == null) return@graphicsLayer
            clip = true
            shader.setFloatUniform("uA", u[0], u[1], u[2], u[3])
            shader.setFloatUniform("uB", u[4], u[5], u[6], u[7])
            shader.setFloatUniform("uC", u[8], u[9], u[10], u[11])
            shader.setFloatUniform("uD", u[12], u[13], u[14], u[15])
            shader.setFloatUniform("uRes", widthPx, heightPx)
            renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
    }
}

/**
 * Colour matrix for the preview: the preset Filter, and (only on Android 12 and older, where there is no live
 * shader) an approximation of Adjust's colour / tone options after it. [adjust] is ignored on Android 13+.
 */
fun previewColorMatrix(
    filter: com.example.model.FilterPreset, intensity: Float, adjust: AdjustParams,
    /** Filter items of the timeline running now: applied after the clip's own filter, in the order they started. */
    look: com.example.model.ColorLook? = null
): androidx.compose.ui.graphics.ColorMatrix {
    var f = com.example.data.PresetCatalog.buildComposeColorMatrix(filter, intensity)
    look?.filters?.forEach { fl ->
        val m = android.graphics.ColorMatrix(f.values.copyOf())
        m.postConcat(android.graphics.ColorMatrix(com.example.data.PresetCatalog.filterLookMatrix(fl).values.copyOf()))
        f = androidx.compose.ui.graphics.ColorMatrix(m.array.copyOf())
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || adjust.isNeutral) return f
    val m = android.graphics.ColorMatrix(f.values.copyOf())
    m.postConcat(android.graphics.ColorMatrix(AdjustShader.fallbackMatrix(adjust)))
    return androidx.compose.ui.graphics.ColorMatrix(m.array.copyOf())
}

/** Paint for a TextureView on Android 12 and older (null: nothing to adjust). [filterMatrix]: timeline Filter items (Android 11 and older). */
fun adjustLayerPaint(adjust: AdjustParams, filterMatrix: android.graphics.ColorMatrix? = null): android.graphics.Paint? {
    val adj = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && !adjust.isNeutral
    val flt = Build.VERSION.SDK_INT < Build.VERSION_CODES.S && filterMatrix != null
    if (!adj && !flt) return null
    val m = android.graphics.ColorMatrix()
    if (flt) m.postConcat(filterMatrix!!)
    if (adj) m.postConcat(android.graphics.ColorMatrix(AdjustShader.fallbackMatrix(adjust)))
    return android.graphics.Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(m) }
}

/** The colour matrix of the timeline Filter items alone (they run after the clip's own filter); null = none running. */
fun lookOnlyMatrix(look: com.example.model.ColorLook?): android.graphics.ColorMatrix? {
    val f = look?.filters?.takeIf { it.isNotEmpty() } ?: return null
    val m = android.graphics.ColorMatrix()
    f.forEach { fl ->
        m.postConcat(android.graphics.ColorMatrix(com.example.data.PresetCatalog.filterLookMatrix(fl).values.copyOf()))
    }
    return m
}

/** Applies [matrix] to everything drawn inside this node (a live video surface does not take a Compose colour filter). Android 12+. */
fun Modifier.filterEffect(matrix: android.graphics.ColorMatrix?): Modifier {
    if (matrix == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return this
    return graphicsLayer {
        renderEffect = RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(matrix)).asComposeRenderEffect()
        clip = true
    }
}

/** The clip's own Adjust plus the Adjust items of the timeline running now (the same sum the export uses). */
fun adjustWithLook(own: AdjustParams, look: com.example.model.ColorLook?): AdjustParams {
    val extra = look?.adjust ?: return own
    return com.example.model.mergeAdjust(listOf(own, extra)) ?: AdjustParams()
}
