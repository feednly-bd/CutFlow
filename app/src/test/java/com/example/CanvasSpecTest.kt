package com.example

import com.example.model.AspectRatioPreset
import com.example.model.CanvasSpec
import com.example.model.EditorProject
import com.example.model.ExportResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CanvasSpecTest {

    private fun assertFitsAndKeepsRatio(spec: CanvasSpec, availW: Float, availH: Float) {
        val fit = spec.fitInto(availW, availH)
        assertTrue("overflow width ${spec.width}x${spec.height} in $availW x $availH", fit.widthPx <= availW + 0.001f)
        assertTrue("overflow height ${spec.width}x${spec.height} in $availW x $availH", fit.heightPx <= availH + 0.001f)
        // aspect ratio preserved (floor() may lose < 1px)
        assertEquals(spec.aspectRatio, fit.widthPx / fit.heightPx, spec.aspectRatio * 2f / fit.heightPx.coerceAtLeast(1f) + 0.01f)
        // the fit touches at least one workspace edge (largest possible, never stretched to fill both)
        assertTrue(fit.widthPx >= availW - 1.5f || fit.heightPx >= availH - 1.5f)
    }

    @Test
    fun everyKindOfMediaFitsEveryWorkspaceWithoutOverflow() {
        val canvases = listOf(
            CanvasSpec(1080, 1920), // 9:16 video
            CanvasSpec(1920, 1080), // 16:9 video
            CanvasSpec(1080, 1080), // 1:1 image
            CanvasSpec(1080, 1350), // 4:5 image
            CanvasSpec(1440, 1080), // 4:3
            CanvasSpec(5000, 500),  // very wide
            CanvasSpec(500, 5000)   // very tall
        )
        val workspaces = listOf(
            360f to 330f, 411f to 520f, 800f to 600f, 1200f to 700f, // phones / tablet
            700f to 300f, 300f to 700f                                // rotation / collapsed timeline
        )
        canvases.forEach { c -> workspaces.forEach { (w, h) -> assertFitsAndKeepsRatio(c, w, h) } }
    }

    @Test
    fun wideCanvasThatUsedToOverflowNowFitsTheWidth() {
        // Old height-first sizing: 16:9 in a 360 x 330 workspace -> 587 px wide (overflow).
        val fit = CanvasSpec(1920, 1080).fitInto(360f, 330f)
        assertEquals(360f, fit.widthPx, 0.5f)
        assertEquals(202f, fit.heightPx, 1f)
        assertEquals(360f / 1920f, fit.scale, 0.0001f)
    }

    @Test
    fun previewScaleNeverChangesTheOriginalResolution() {
        val spec = CanvasSpec(1920, 1080)
        spec.fitInto(720f, 405f)
        spec.fitInto(300f, 900f)
        assertEquals(1920, spec.width)
        assertEquals(1080, spec.height)
        val fit = spec.fitInto(720f, 405f)
        assertEquals(720f, fit.widthPx, 0.5f)
        assertEquals(405f, fit.heightPx, 0.5f)
    }

    @Test
    fun emptyOrZeroWorkspaceGivesEmptyFitNotACrash() {
        assertTrue(CanvasSpec(1080, 1920).fitInto(0f, 500f).isEmpty)
        assertTrue(CanvasSpec(1080, 1920).fitInto(500f, 0f).isEmpty)
        assertNull(CanvasSpec.orNull(0, 1080))
        assertNull(CanvasSpec.orNull(1080, -1))
    }

    @Test
    fun exportKeepsCanvasAspectRatioAndUsesEvenSizes() {
        val canvases = listOf(
            CanvasSpec(1080, 1920), CanvasSpec(1920, 1080), CanvasSpec(1080, 1080), CanvasSpec(1080, 1350),
            CanvasSpec(1440, 1080), CanvasSpec(1083, 2311), CanvasSpec(2520, 1080), CanvasSpec(5000, 500), CanvasSpec(500, 5000)
        )
        ExportResolution.entries.forEach { res ->
            canvases.forEach { c ->
                val out = c.exportSize(res.targetShortSide.coerceAtMost(1080))
                assertEquals(0, out.width % 2)
                assertEquals(0, out.height % 2)
                // within one even-rounding step of the exact canvas ratio
                val tolerance = 2f / minOf(out.width, out.height) * c.aspectRatio + 0.005f
                assertTrue("${c.width}x${c.height} -> ${out.width}x${out.height}", abs(out.aspectRatio - c.aspectRatio) <= tolerance)
                assertTrue(out.width <= CanvasSpec.MAX_EXPORT_LONG_SIDE && out.height <= CanvasSpec.MAX_EXPORT_LONG_SIDE)
            }
        }
        val land = CanvasSpec(1920, 1080).exportSize(1080)
        assertEquals(1920, land.width); assertEquals(1080, land.height)
        val port = CanvasSpec(1080, 1920).exportSize(720)
        assertEquals(720, port.width); assertEquals(1280, port.height)
    }

    @Test
    fun exportResolutionChangesQualityNotAspectRatio() {
        val spec = CanvasSpec(1440, 1080)
        val hd = spec.exportSize(720)
        val fhd = spec.exportSize(1080)
        assertEquals(hd.aspectRatio, fhd.aspectRatio, 0.002f)
        assertTrue(fhd.width > hd.width)
    }

    @Test
    fun projectsWithoutStoredSizeUseAValidPresetCanvas() {
        // Older saved projects only have the preset (customCanvasW/H = 0).
        AspectRatioPreset.entries.forEach { p ->
            val spec = EditorProject(aspectRatio = p).canvasSpec
            assertTrue(spec.width > 0 && spec.height > 0)
            assertEquals(p.ratioW / p.ratioH, spec.aspectRatio, 0.002f)
        }
        val p = EditorProject(customCanvasW = 1440, customCanvasH = 1080)
        assertEquals(1440, p.canvasSpec.width)
        assertEquals(1080, p.canvasSpec.height)
        assertEquals(4f / 3f, p.canvasRatio, 0.0001f)
        assertEquals("4:3", p.canvasSpec.label)
    }

    @Test
    fun overlayUnitScaleIsTheSameForPreviewAndExport() {
        val spec = CanvasSpec(1080, 1920)
        // preview 225 x 400 px-ish stage and a 720 x 1280 export both resolve a unit relative to the SHORT side
        val exportUnit = spec.unitScaleFor(720, 1280)
        assertEquals(720f / CanvasSpec.REF_SHORT_SIDE_DP, exportUnit, 0.0001f)
        assertEquals(spec.unitScaleFor(720, 1280) / spec.unitScaleFor(360, 640), 2f, 0.0001f)
    }
}
