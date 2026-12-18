package com.example

import com.example.catalog.CatalogItem
import com.example.catalog.KIND_EFFECT
import com.example.model.*
import org.junit.Assert.*
import org.junit.Test

/** Effects that bring their own shader (the uploaded effect file) run as themselves: no built-in look replaces them. */
class CustomEffectsTest {
    private val heartbeat = """
vec3 fxHeartEcho(vec2 uv, float t, float pw) {
    float ph = fract(t * uSize * 2.0);
    vec2 d = uv - vec2(0.5);
    return mix(src(vec2(0.5) + d / 1.2).rgb, src(vec2(0.5) + d / (1.0 + 3.75 * ph)).rgb, 0.4);
}
""".trim()

    private fun def(ref: String = "fx-heartbeat-echo") = CustomEffectDef(ref, "Heartbeat Echo", heartbeat, "fxHeartEcho", "Beat Rate")

    @Test
    fun customEffectIsItsOwnShaderMode() {
        assertEquals(27, EffectShader.modeOf(VideoEffectPreset.CUSTOM))
        assertTrue(EffectShader.isShaderEffect(VideoEffectPreset.CUSTOM))
    }

    @Test
    fun theCreatorsCodeIsPluggedIntoBothBackends() {
        assertTrue(CustomEffects.register(def()))
        listOf(CustomEffects.agsl("fx-heartbeat-echo"), CustomEffects.glFragment("fx-heartbeat-echo")).forEach { src ->
            assertNotNull(src)
            assertTrue(src!!.contains("vec3 fxHeartEcho(vec2 uv, float t, float pw)"))
            assertTrue(src.contains("return fxHeartEcho(uv, t, pw);"))
            assertTrue(src.contains("else { c = fxCustom(uv, t, pw); }"))
        }
    }

    @Test
    fun withoutCodeTheCustomHookLeavesThePictureAlone() {
        // the shared program (no custom code) never turns a custom effect into another built-in look
        assertTrue(EffectShader.GL_FRAGMENT.contains("vec3 fxCustom(vec2 uv, float t, float pw) { return src(uv).rgb; }"))
        assertTrue(EffectShader.AGSL.contains("vec3 fxCustom(vec2 uv, float t, float pw) { return src(uv).rgb; }"))
        // and mode 27 is no longer swallowed by Rainbow (mode 26)
        assertTrue(EffectShader.GL_FRAGMENT.contains("else if (m < 26.5) { c = fxRainbow(uv, t, pw); }"))
    }

    @Test
    fun onlyPlainDrawingCodeIsAccepted() {
        assertFalse(CustomEffects.register(def("fx-a").copy(glsl = "uniform float a;\n$heartbeat")))
        assertFalse(CustomEffects.register(def("fx-b").copy(glsl = heartbeat.replace("fxHeartEcho", "fxOther"))))
        assertFalse(CustomEffects.register(def("fx-c").copy(glsl = "vec3 fxX(vec2 uv, float t, float pw) { discard; }", entry = "fxX")))
        assertFalse(CustomEffects.register(def("fx-d").copy(glsl = "x".repeat(CustomEffects.MAX_GLSL + 1))))
    }

    @Test
    fun sliderGetsTheNameTheCreatorGave() {
        CustomEffects.register(def())
        val size = effectControls(VideoEffectPreset.CUSTOM, "fx-heartbeat-echo").first { it.knob == EffectKnob.SIZE }
        assertEquals("Beat Rate", size.label)
        assertEquals("Heartbeat Echo", effectLabel(VideoEffectPreset.CUSTOM, "fx-heartbeat-echo"))
    }

    @Test
    fun catalogItemWithOwnShaderIsNotABuiltInPreset() {
        val item = CatalogItem(id = "fx-heartbeat-echo", kind = KIND_EFFECT, title = "Heartbeat Echo", baseEffect = "CUSTOM",
            shader = heartbeat, entry = "fxHeartEcho", sizeLabel = "Beat Rate")
        assertNull(item.basePreset)
        assertTrue(item.isCustom && item.usable)
        assertEquals(VideoEffectPreset.CUSTOM, item.renderPreset)
        assertNotNull(item.customDef())
        // a custom item without usable code cannot be applied
        assertNull(item.copy(shader = "").customDef())
    }

    @Test
    fun theReferenceTravelsWithTheEffectAndIsClearedWithIt() {
        val c = MediaClip(uri = "u", type = ClipMediaType.IMAGE, trimEndMs = 1000,
            effect = VideoEffectPreset.CUSTOM, effectRef = "fx-heartbeat-echo")
        assertEquals("fx-heartbeat-echo", EffectLayer(effect = VideoEffectPreset.CUSTOM, ref = c.effectRef).asOwner().effectRef)
        assertEquals("", c.withoutEffect().effectRef)
    }
}
