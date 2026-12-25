package com.example

import com.example.model.GuideRect
import com.example.model.SmartGuides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The photo editor's alignment + center guides (snapBox) ported to the video editor. */
class SmartGuidesTest {
    private val cw = 1000f
    private val ch = 2000f

    private fun box(cx: Float, cy: Float, w: Float = 200f, h: Float = 200f) =
        GuideRect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)

    @Test
    fun snapsToCanvasCentreAndShowsBothCentreGuides() {
        val r = SmartGuides.compute(box(cw / 2 + 4f, ch / 2 - 5f), cw, ch, emptyList(), threshold = 8f)
        assertEquals(-4f, r.dx, 0.001f)
        assertEquals(5f, r.dy, 0.001f)
        assertTrue(r.lines.any { it.vertical && it.pos == cw / 2 })
        assertTrue(r.lines.any { !it.vertical && it.pos == ch / 2 })
    }

    @Test
    fun guidesRunAcrossTheWholeCanvas() {
        val r = SmartGuides.compute(box(cw / 2 + 2f, 700f), cw, ch, emptyList(), threshold = 8f)
        val v = r.lines.single { it.vertical }
        assertEquals(0f, v.from, 0f)
        assertEquals(ch, v.to, 0f)
    }

    @Test
    fun doesNotSnapOutsideThresholdAndShowsNoGuide() {
        val r = SmartGuides.compute(box(cw / 2 + 40f, ch / 2 + 40f), cw, ch, emptyList(), threshold = 8f)
        assertEquals(0f, r.dx, 0.001f)
        assertEquals(0f, r.dy, 0.001f)
        assertTrue(r.lines.isEmpty())
    }

    @Test
    fun snapsLayerEdgeToCanvasEdge() {
        val r = SmartGuides.compute(GuideRect(6f, 300f, 206f, 500f), cw, ch, emptyList(), threshold = 8f)
        assertEquals(-6f, r.dx, 0.001f)
        assertTrue(r.lines.any { it.vertical && it.pos == 0f })
    }

    @Test
    fun layerCentreSnapsToAnEdgeOfTheCanvasCentreToo() {
        // right edge near the canvas centre line: any of left / centre / right matches any target
        val r = SmartGuides.compute(GuideRect(296f, 300f, 496f, 500f), cw, ch, emptyList(), threshold = 8f)
        assertEquals(4f, r.dx, 0.001f)
        assertTrue(r.lines.any { it.vertical && it.pos == cw / 2 })
    }

    @Test
    fun alignsWithAnotherLayer() {
        val other = box(300f, 400f)
        val r = SmartGuides.compute(box(303f, 1200f), cw, ch, listOf(other), threshold = 8f)
        assertEquals(-3f, r.dx, 0.001f)
        assertTrue(r.lines.any { it.vertical && it.pos == 300f })
    }

    @Test
    fun closestTargetWins() {
        val other = box(305f, 400f)
        val r = SmartGuides.compute(box(303f, 1200f), cw, ch, listOf(other), threshold = 8f)
        assertEquals(2f, r.dx, 0.001f)
    }

    @Test
    fun guidesOnlyModeNeverMovesTheLayer() {
        val r = SmartGuides.compute(box(cw / 2 + 3f, ch / 2), cw, ch, emptyList(), threshold = 8f, snap = false)
        assertEquals(0f, r.dx, 0f)
        assertEquals(0f, r.dy, 0f)
    }

    @Test
    fun rotatedBoundsGrowToTheirAxisAlignedBox() {
        val r = GuideRect.ofRotated(500f, 500f, 200f, 100f, 90f)
        assertEquals(100f, r.width, 0.01f)
        assertEquals(200f, r.height, 0.01f)
    }
}
