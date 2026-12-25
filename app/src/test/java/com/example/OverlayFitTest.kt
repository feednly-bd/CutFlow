package com.example

import com.example.model.CanvasSpec
import com.example.model.EditorTool
import com.example.model.LayerTransform
import com.example.model.LayerType
import com.example.model.NormalizedRect
import com.example.model.OverlayFit
import com.example.model.OverlayFitMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayFitTest {
    private val portrait = CanvasSpec(1080, 1920)       // 270 x 480 units
    private val full = NormalizedRect()

    @Test fun toolIsOnBothOverlayToolbars() {
        assertTrue(EditorTool.FIT_FILL in EditorTool.toolsFor(LayerType.PIP_VIDEO))
        assertTrue(EditorTool.FIT_FILL in EditorTool.toolsFor(LayerType.PIP_IMAGE))
        assertTrue(EditorTool.FIT_FILL !in EditorTool.toolsFor(LayerType.TEXT))
    }

    @Test fun landscapePictureInPortraitCanvas() {
        // 4:3 box = 220 x 165. Fit: width limited (270/220), Fill: height limited (480/165).
        val ratio = 4f / 3f
        assertEquals(270f / 220f, OverlayFit.scaleFor(OverlayFitMode.FIT, portrait, ratio, full), 0.001f)
        assertEquals(480f / 165f, OverlayFit.scaleFor(OverlayFitMode.FILL, portrait, ratio, full), 0.001f)
    }

    @Test fun fillCoversAndFitContains() {
        for (ratio in listOf(0.5f, 0.75f, 1f, 1.33f, 1.78f, 2.4f)) {
            val (cw, ch) = OverlayFit.canvasUnits(portrait)
            val (vw, vh) = OverlayFit.visibleUnits(ratio, full)
            val fit = OverlayFit.scaleFor(OverlayFitMode.FIT, portrait, ratio, full)
            val fill = OverlayFit.scaleFor(OverlayFitMode.FILL, portrait, ratio, full)
            assertTrue(vw * fit <= cw + 0.01f && vh * fit <= ch + 0.01f)
            assertTrue(vw * fill >= cw - 0.01f && vh * fill >= ch - 0.01f)
            assertTrue(fill >= fit)
        }
    }

    @Test fun croppedOverlayUsesTheVisiblePart() {
        // Square picture cropped to its left half (tall 1:2 part): visible = 110 x 220 units at scale 1.
        val (w, h) = OverlayFit.visibleUnits(1f, NormalizedRect(0f, 0f, 0.5f, 1f))
        assertEquals(110f, w, 0.01f)
        assertEquals(220f, h, 0.01f)
    }

    @Test fun togglesBetweenTheTwoModes() {
        val ratio = 16f / 9f
        val fit = OverlayFit.scaleFor(OverlayFitMode.FIT, portrait, ratio, full)
        val fill = OverlayFit.scaleFor(OverlayFitMode.FILL, portrait, ratio, full)
        assertNull(OverlayFit.currentMode(LayerTransform(scale = 0.45f), portrait, ratio, full))
        assertEquals(OverlayFitMode.FIT, OverlayFit.next(null))
        assertEquals(OverlayFitMode.FIT, OverlayFit.currentMode(LayerTransform(scale = fit), portrait, ratio, full))
        assertEquals(OverlayFitMode.FILL, OverlayFit.next(OverlayFitMode.FIT))
        assertEquals(OverlayFitMode.FILL, OverlayFit.currentMode(LayerTransform(scale = fill), portrait, ratio, full))
        assertEquals(OverlayFitMode.FIT, OverlayFit.next(OverlayFitMode.FILL))
        // moved away from the centre = free placement again
        assertNull(OverlayFit.currentMode(LayerTransform(scale = fit, offsetX = 0.2f), portrait, ratio, full))
    }

    @Test fun newOverlayTakesSeventyFivePercentOfTheCanvas() {
        for (ratio in listOf(0.5f, 0.75f, 1f, 1.33f, 1.78f, 2.4f)) {
            val (cw, ch) = OverlayFit.canvasUnits(portrait)
            val (vw, vh) = OverlayFit.visibleUnits(ratio, full)
            val s = OverlayFit.defaultScale(portrait, ratio)
            val shareW = vw * s / cw
            val shareH = vh * s / ch
            // never bigger than 75% on either axis, and exactly 75% on the limiting one
            assertTrue(shareW <= 0.7501f && shareH <= 0.7501f)
            assertEquals(0.75f, maxOf(shareW, shareH), 0.001f)
        }
        // landscape canvas works the same way
        val land = CanvasSpec(1920, 1080)
        val (cw, ch) = OverlayFit.canvasUnits(land)
        val (vw, vh) = OverlayFit.visibleUnits(0.5f, full)
        val s = OverlayFit.defaultScale(land, 0.5f)
        assertEquals(0.75f, maxOf(vw * s / cw, vh * s / ch), 0.001f)
        // unknown ratio falls back to a square picture, still 75%
        assertTrue(OverlayFit.defaultScale(portrait, 0f) > 0.45f)
    }
}
