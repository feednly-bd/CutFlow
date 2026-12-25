package com.example.media

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.Size
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.model.EffectShader
import com.example.model.VideoEffectPreset

/**
 * Export side of the GPU look effects (Monochrome Pop, Ripple, Astral, Glitchy Digits, Shiny Billboard,
 * Into Stardust, Strange World, Cyber Tracking). Runs the same shader body as the live preview
 * ([EffectShader.CORE]) with the clip-local presentation time, so the file matches what the editor showed.
 */
@UnstableApi
class LookEffect(
    private val effect: VideoEffectPreset,
    private val power: Float,
    private val fromUs: Long = 0L,
    private val toUs: Long = Long.MAX_VALUE,
    /** Added to the clip-local presentation time so the effect's clock is the TIMELINE's (continuous over cuts). */
    private val timeOffsetUs: Long = 0L,
    private val speed: Float = 1f,
    private val size: Float = 1f,
    private val blend: Float = 1f,
    /** Makes the clock that turns a frame time into clip-local timeline time. */
    private val clock: (() -> (Long) -> Long)? = null,
    /** Catalog id of the downloaded effect when [effect] is CUSTOM. */
    private val ref: String = "",
    private val musicSync: Boolean = false,
    private val vizSensitivity: Float = 1f,
    private val vizHue: Float = 0f,
    private val vizPosX: Float = 0f,
    private val vizPosY: Float = 0f,
    private val musicReaction: com.example.model.MusicReaction = com.example.model.MusicReaction.ALL,
    /** Music frame at a timeline moment (export analysis), for music-synced effects. */
    private val musicFrameAt: ((Long) -> com.example.model.MusicFrame)? = null
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        LookShaderProgram(if (effect == VideoEffectPreset.CUSTOM && !com.example.model.CustomEffects.has(ref)) 0f else EffectShader.modeOf(effect).toFloat(), power.coerceIn(0.1f, 1f), useHdr, fromUs, toUs, timeOffsetUs, speed, size, blend, clock?.invoke() ?: { it }, ref, musicSync, vizSensitivity, vizHue, vizPosX, vizPosY, musicReaction, musicFrameAt)
}

@UnstableApi
private class LookShaderProgram(
    private val mode: Float,
    private val power: Float,
    useHdr: Boolean,
    private val fromUs: Long,
    private val toUs: Long,
    private val timeOffsetUs: Long,
    private val speed: Float,
    private val size: Float,
    private val blend: Float,
    private val localUs: (Long) -> Long,
    ref: String = "",
    private val musicSync: Boolean = false,
    private val vizSensitivity: Float = 1f,
    private val vizHue: Float = 0f,
    private val vizPosX: Float = 0f,
    private val vizPosY: Float = 0f,
    private val musicReaction: com.example.model.MusicReaction = com.example.model.MusicReaction.ALL,
    private val musicFrameAt: ((Long) -> com.example.model.MusicFrame)? = null
) : BaseGlShaderProgram(useHdr, /* texturePoolCapacity = */ 1) {

    private val glProgram: GlProgram = run {
        // A downloaded effect runs its OWN shader code; if that code is missing or refuses to compile, the picture is
        // passed through untouched (mode stays a no-op) rather than showing some other effect.
        val own = if (ref.isEmpty()) null else com.example.model.CustomEffects.glFragment(ref)
        if (own != null) {
            try { GlProgram(EffectShader.GL_VERTEX, own) } catch (e: Exception) {
                android.util.Log.w("LookEffect", "Custom effect shader did not compile: $ref", e)
                GlProgram(EffectShader.GL_VERTEX, EffectShader.GL_FRAGMENT)
            }
        } else GlProgram(EffectShader.GL_VERTEX, EffectShader.GL_FRAGMENT)
    }
    private var width = 1
    private var height = 1

    init {
        glProgram.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth
        height = inputHeight
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val localTimeUs = localUs(presentationTimeUs)
        glProgram.use()
        glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex = */ 0)
        glProgram.setFloatsUniform("uRes", floatArrayOf(width.toFloat(), height.toFloat()))
        // Effect time = time since the effect started on the timeline, not since this clip started.
        glProgram.setFloatUniform("uTime", (localTimeUs + timeOffsetUs).coerceAtLeast(0L) / 1_000_000f)
        glProgram.setFloatUniform("uPower", power)
        glProgram.setFloatUniform("uSpeed", speed.coerceIn(0.25f, 3f))
        glProgram.setFloatUniform("uSize", size.coerceIn(0.5f, 2f))
        glProgram.setFloatUniform("uBlend", blend.coerceIn(0f, 1f))
        // Mode 0 is pass-through outside the effect's window.
        glProgram.setFloatUniform("uMode", if (localTimeUs >= fromUs && localTimeUs < toUs) mode else 0f)
        setMusicUniforms(glProgram, musicSync, musicFrameAt?.invoke(localTimeUs / 1000L), vizSensitivity, vizHue, vizPosX, vizPosY, musicReaction)
        glProgram.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /* first = */ 0, /* count = */ 4)
        GlUtil.checkGlError()
    }

    override fun release() {
        super.release()
        glProgram.delete()
    }
}


/** One look effect of a clip: what to run and in which clip-local window (microseconds). */
class LookSpec(
    val effect: VideoEffectPreset,
    val power: Float,
    val fromUs: Long,
    val toUs: Long,
    /** Added to the clip-local time so the effect's clock is the TIMELINE's (continuous over cuts). */
    val timeOffsetUs: Long,
    val speed: Float,
    val size: Float,
    val blend: Float,
    /** Catalog id of the downloaded effect when [effect] is CUSTOM. */
    val ref: String = "",
    val musicSync: Boolean = false,
    val vizSensitivity: Float = 1f,
    val vizHue: Float = 0f,
    val vizPosX: Float = 0f,
    val vizPosY: Float = 0f,
    val musicReaction: com.example.model.MusicReaction = com.example.model.MusicReaction.ALL,
    /** Timeline time this clip starts at, so the music frame matches the timeline. */
    val timelineStartMs: Long = 0L,
    val musicFrameAt: ((Long) -> com.example.model.MusicFrame)? = null
)

/**
 * One look effect drawn into whatever framebuffer is bound, with the same shader and uniforms as [LookEffect]. It is
 * used by [ClipComposeEffect], which runs the looks on the CLIP picture only and keeps the untouched frame for the
 * blurred background - exactly like the preview, where an effect never touches the background behind the clip.
 */
@UnstableApi
internal class LookPass(private val spec: LookSpec) {
    private val mode: Float =
        if (spec.effect == VideoEffectPreset.CUSTOM && !com.example.model.CustomEffects.has(spec.ref)) 0f
        else EffectShader.modeOf(spec.effect).toFloat()

    private val program: GlProgram = run {
        val own = if (spec.ref.isEmpty()) null else com.example.model.CustomEffects.glFragment(spec.ref)
        if (own != null) {
            try { GlProgram(EffectShader.GL_VERTEX, own) } catch (e: Exception) {
                android.util.Log.w("LookEffect", "Custom effect shader did not compile: ${spec.ref}", e)
                GlProgram(EffectShader.GL_VERTEX, EffectShader.GL_FRAGMENT)
            }
        } else GlProgram(EffectShader.GL_VERTEX, EffectShader.GL_FRAGMENT)
    }.also {
        it.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
    }

    /** True while this effect runs at clip-local time [localUs]; outside its window the picture is left alone. */
    fun isActive(localUs: Long): Boolean = mode != 0f && localUs >= spec.fromUs && localUs < spec.toUs

    fun draw(inputTexId: Int, width: Int, height: Int, localUs: Long) {
        program.use()
        program.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex = */ 0)
        program.setFloatsUniform("uRes", floatArrayOf(width.toFloat(), height.toFloat()))
        program.setFloatUniform("uTime", (localUs + spec.timeOffsetUs).coerceAtLeast(0L) / 1_000_000f)
        program.setFloatUniform("uPower", spec.power.coerceIn(0.1f, 1f))
        program.setFloatUniform("uSpeed", spec.speed.coerceIn(0.25f, 3f))
        program.setFloatUniform("uSize", spec.size.coerceIn(0.5f, 2f))
        program.setFloatUniform("uBlend", spec.blend.coerceIn(0f, 1f))
        program.setFloatUniform("uMode", mode)
        setMusicUniforms(
            program, spec.musicSync,
            spec.musicFrameAt?.invoke(spec.timelineStartMs + localUs / 1000L),
            spec.vizSensitivity, spec.vizHue, spec.vizPosX, spec.vizPosY, spec.musicReaction
        )
        program.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /* first = */ 0, /* count = */ 4)
        GlUtil.checkGlError()
    }

    fun release() = program.delete()
}


/** Music uniforms for one effect pass (silent when the effect does not follow the music). */
@UnstableApi
internal fun setMusicUniforms(
    program: GlProgram, musicSync: Boolean, frame: com.example.model.MusicFrame?,
    vizSensitivity: Float = 1f, vizHue: Float = 0f, vizPosX: Float = 0f, vizPosY: Float = 0f,
    musicReaction: com.example.model.MusicReaction = com.example.model.MusicReaction.ALL
) {
    val mf = if (musicSync && frame != null) frame else com.example.model.MusicFrame.SILENT
    val sens = vizSensitivity.coerceIn(0.2f, 2.5f)
    runCatching { program.setFloatUniform("uMusicSync", if (musicSync) 1f else 0f) }
    runCatching { program.setFloatUniform("uBeat", (mf.beat * sens).coerceAtMost(1.5f)) }
    runCatching { program.setFloatUniform("uBass", (mf.bass * sens).coerceAtMost(1.5f)) }
    runCatching { program.setFloatUniform("uMid", (mf.mid * sens).coerceAtMost(1.5f)) }
    runCatching { program.setFloatUniform("uTreble", (mf.treble * sens).coerceAtMost(1.5f)) }
    runCatching { program.setFloatUniform("uLevel", (mf.level * sens).coerceAtMost(1.5f)) }
    for (g in 0 until 8) {
        val b = FloatArray(4) { (mf.bands.getOrElse(g * 4 + it) { 0f } * sens).coerceAtMost(1.5f) }
        runCatching { program.setFloatsUniform("uB$g", b) }
    }
    runCatching { program.setFloatUniform("uVizHue", vizHue) }
    runCatching { program.setFloatsUniform("uVizPos", floatArrayOf(vizPosX, vizPosY)) }
    runCatching {
        program.setFloatUniform(
            "uReact",
            if (musicReaction == com.example.model.MusicReaction.ALL) 5f else (musicReaction.ordinal - 1).toFloat()
        )
    }
}
