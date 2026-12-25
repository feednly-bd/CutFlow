package com.example

import com.example.model.*
import org.junit.Assert.*
import org.junit.Test

class EffectControlsTest {
    @Test
    fun noEffectHasNoSliders() {
        assertTrue(effectControls(VideoEffectPreset.NONE).isEmpty())
    }

    @Test
    fun everyShaderEffectHasPowerSpeedBlend() {
        VideoEffectPreset.entries.filter { EffectShader.isShaderEffect(it) }.forEach { fx ->
            val knobs = effectControls(fx).map { it.knob }
            assertTrue("$fx", knobs.containsAll(listOf(EffectKnob.POWER, EffectKnob.SPEED, EffectKnob.BLEND)))
        }
    }

    @Test
    fun effectsGetTheirOwnNamedKnob() {
        assertEquals("Block Size", effectControls(VideoEffectPreset.PIXELATE).first { it.knob == EffectKnob.SIZE }.label)
        assertEquals("Segments", effectControls(VideoEffectPreset.KALEIDOSCOPE).first { it.knob == EffectKnob.SIZE }.label)
        assertEquals("Flake Size", effectControls(VideoEffectPreset.SNOWFALL).first { it.knob == EffectKnob.SIZE }.label)
        // Shiny Billboard is a fixed scene: no size knob.
        assertTrue(effectControls(VideoEffectPreset.SHINY_BILLBOARD).none { it.knob == EffectKnob.SIZE })
    }

    @Test
    fun shaderDeclaresNewUniformsForBothBackends() {
        listOf(EffectShader.AGSL, EffectShader.GL_FRAGMENT).forEach {
            assertTrue(it.contains("uniform float uSpeed;"))
            assertTrue(it.contains("uniform float uSize;"))
            assertTrue(it.contains("uniform float uBlend;"))
        }
    }

    @Test
    fun effectKeepsTheLayersOwnAlpha() {
        // Empty / transparent parts must stay empty (background shows through), never become an opaque fill.
        listOf(EffectShader.AGSL, EffectShader.GL_FRAGMENT).forEach {
            assertTrue(it.contains("return vec4(min(outc, vec3(fxSa)), fxSa);"))
            assertFalse(it.contains("0.0, 1.0), 1.0);"))
        }
    }

    @Test
    fun removingEffectResetsKnobs() {
        val c = MediaClip(uri = "u", type = ClipMediaType.IMAGE, trimEndMs = 1000,
            effect = VideoEffectPreset.RIPPLE, effectSpeed = 2f, effectSize = 1.5f, effectBlend = 0.3f).withoutEffect()
        assertEquals(1f, c.effectSpeed, 0f); assertEquals(1f, c.effectSize, 0f); assertEquals(1f, c.effectBlend, 0f)
    }
}
