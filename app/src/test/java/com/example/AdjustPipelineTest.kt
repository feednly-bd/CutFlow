package com.example

import com.example.model.AdjustAuto
import com.example.model.AdjustOption
import com.example.model.AdjustParams
import com.example.model.AdjustShader
import com.example.model.AdjustStats
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdjustPipelineTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test fun neutralParamsNeedNoShaderPass() {
        assertTrue(AdjustParams().isNeutral)
        assertFalse(AdjustParams().with(AdjustOption.EXPOSURE, 10f).isNeutral)
    }

    @Test fun uniformsCarryEveryOptionInItsOwnSlot() {
        var p = AdjustParams()
        val order = listOf(
            AdjustOption.EXPOSURE, AdjustOption.BRILLIANCE, AdjustOption.HIGHLIGHTS, AdjustOption.SHADOWS,
            AdjustOption.CONTRAST, AdjustOption.BRIGHTNESS, AdjustOption.BLACK_POINT, AdjustOption.SATURATION,
            AdjustOption.VIBRANCE, AdjustOption.WARMTH, AdjustOption.TINT, AdjustOption.VIGNETTE,
            AdjustOption.SHARPNESS, AdjustOption.DEFINITION, AdjustOption.NOISE_REDUCTION
        )
        order.forEachIndexed { i, o -> p = p.with(o, 10f + i) }
        val u = AdjustShader.uniforms(p)
        assertEquals(16, u.size)
        order.forEachIndexed { i, _ -> assertEquals((10f + i) / 100f, u[i], 1e-6f) }
        assertEquals(0f, u[15], 0f)
    }

    @Test fun autoIsAddedOnTopOfTheManualValuesAndScaledByIntensity() {
        val auto = AdjustParams(exposure = 30f, contrast = 10f)
        val p = AdjustParams().with(AdjustOption.EXPOSURE, 20f).withAuto(auto, 50f)
        val e = p.effective()
        assertEquals(35f, e.exposure, 1e-4f)   // 20 manual + 30 * 0.5
        assertEquals(5f, e.contrast, 1e-4f)
        // the manual value itself is untouched, so the user can keep editing it
        assertEquals(20f, p.exposure, 0f)
        assertEquals(35f / 100f, AdjustShader.uniforms(p)[0], 1e-6f)
    }

    @Test fun autoOffMeansNoAutoContribution() {
        val p = AdjustParams().withAuto(AdjustParams(exposure = 30f), 0f)
        assertEquals(0f, p.effective().exposure, 0f)
        assertTrue(p.isNeutral)
        assertTrue(p.hasAutoValues)
    }

    @Test fun resetAutoClearsItsValuesAndResetAllClearsEverything() {
        val p = AdjustParams().with(AdjustOption.TINT, 5f + 20f).withAuto(AdjustParams(exposure = 30f))
        val r = p.reset(AdjustOption.AUTO)
        assertFalse(r.hasAutoValues)
        assertEquals(0f, r.autoIntensity, 0f)
        assertEquals(25f, r.tint, 0f)
        assertEquals(AdjustParams(), AdjustParams())
    }

    @Test fun valuesSurviveSaveAndReopen() {
        val p = AdjustParams().with(AdjustOption.WARMTH, -35f).with(AdjustOption.VIGNETTE, -20f)
            .with(AdjustOption.NOISE_REDUCTION, 60f).withAuto(AdjustParams(shadows = 22f), 80f)
        val back = json.decodeFromString<AdjustParams>(json.encodeToString(p))
        assertEquals(p, back)
    }

    @Test fun oldProjectsWithoutAdjustOpenWithNeutralAdjust() {
        val back = json.decodeFromString<AdjustParams>("{}")
        assertTrue(back.isNeutral)
    }

    @Test fun previewAndExportShadersShareOneBody() {
        val gl = AdjustShader.glFragment("uTex", "vUv")
        val agsl = AdjustShader.AGSL
        listOf(
            "adjustPixel", "exp(-dot", "exp2(ex * 1.5)", "smoothstep(0.45, 1.0", "(c - 0.5) * (1.0 + ct * 0.85)",
            "1.0 + wa * 0.16", "adjBlur(p, 6.0 * sc)", "adjBlur(p, 1.0 * sc)", "length(q) / 1.4142"
        ).forEach { frag ->
            assertTrue("GLSL misses: $frag", gl.contains(frag))
            val agslFrag = frag.replace("vec", "float")
            assertTrue("AGSL misses: $frag", agsl.contains(agslFrag))
        }
        assertFalse(agsl.contains("vec3"))
        assertFalse(agsl.contains("texture2D"))
        assertTrue(agsl.contains("half4 main(float2 fragCoord)"))
        assertTrue(gl.contains("void main()"))
    }

    @Test fun processingOrderIsFixed() {
        val gl = AdjustShader.glFragment("uTex", "vUv")
        val marks = listOf(
            "// 1. Noise reduction", "// 2. Light", "// 3. Colour", "// 4. Detail", "// 5. Vignette"
        ).map { gl.indexOf(it) }
        assertTrue(marks.all { it >= 0 })
        assertEquals(marks.sorted(), marks)
    }

    @Test fun fallbackMatrixIsIdentityWhenNothingIsAdjustedAndStaysValid() {
        val id = AdjustShader.fallbackMatrix(AdjustParams())
        listOf(0, 6, 12, 18).forEach { assertEquals(1f, id[it], 1e-4f) }
        listOf(4, 9, 14).forEach { assertEquals(0f, id[it], 1e-3f) }
        val all = AdjustParams().let { p -> AdjustOption.entries.fold(p) { a, o -> a.with(o, o.max) } }
        assertTrue(AdjustShader.fallbackMatrix(all).none { it.isNaN() || it.isInfinite() })
    }

    // ---- Auto rules
    private fun stats(
        mean: Float = 0.46f, p2: Float = 0.02f, p98: Float = 0.9f, dark: Float = 0.05f, bright: Float = 0.02f,
        chroma: Float = 0.3f, r: Float = 0.4f, g: Float = 0.4f, b: Float = 0.4f
    ) = AdjustStats(mean, p2, p98, dark, bright, chroma, r, g, b)

    @Test fun autoBrightensADarkPictureAndOpensItsShadows() {
        val a = AdjustAuto.compute(stats(mean = 0.18f, dark = 0.7f))
        assertTrue(a.exposure > 20f)
        assertTrue(a.shadows > 20f)
    }

    @Test fun autoDarkensABlownOutPictureAndRecoversHighlights() {
        val a = AdjustAuto.compute(stats(mean = 0.8f, p98 = 1f, bright = 0.3f))
        assertTrue(a.exposure < -20f)
        assertTrue(a.highlights < -20f)
    }

    @Test fun autoAddsContrastToAFlatPictureAndDeepensHazyBlacks() {
        val a = AdjustAuto.compute(stats(p2 = 0.2f, p98 = 0.7f))
        assertTrue(a.contrast > 15f)
        assertTrue(a.blackPoint > 20f)
    }

    @Test fun autoCorrectsAColourCast() {
        val blueish = AdjustAuto.compute(stats(r = 0.3f, b = 0.55f))
        assertTrue(blueish.warmth > 5f)
        val greenish = AdjustAuto.compute(stats(r = 0.35f, g = 0.55f, b = 0.35f))
        assertTrue(greenish.tint > 5f)
    }

    @Test fun autoLeavesAGoodPictureAlmostAlone() {
        val a = AdjustAuto.compute(stats())
        AdjustOption.entries.filter { it != AdjustOption.AUTO }.forEach {
            assertTrue("${it.name} = ${a.valueOf(it)}", kotlin.math.abs(a.valueOf(it)) < 8f)
        }
    }

    @Test fun statsOfMeasuresPixels() {
        val white = IntArray(100) { 0xFFFFFF }
        val s = AdjustAuto.statsOf(white)!!
        assertEquals(1f, s.meanLuma, 0.01f)
        assertEquals(0f, s.meanChroma, 0.001f)
        val red = IntArray(100) { 0xFF0000 }
        assertEquals(1f, AdjustAuto.statsOf(red)!!.meanChroma, 0.001f)
        assertNotEquals(null, AdjustAuto.statsOf(IntArray(4)))
    }
}
