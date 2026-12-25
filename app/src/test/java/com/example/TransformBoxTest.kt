package com.example

import com.example.model.Pt
import com.example.model.TransformBox
import com.example.model.TransformHandle
import com.example.model.resizeBox
import com.example.model.textBoxDrag
import com.example.model.rotationFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/** The photo editor's handle maths (transform_geometry.dart) ported to Kotlin. */
class TransformBoxTest {
    private val box = TransformBox(100f, 100f, 80f, 40f, 0f)

    @Test fun handlePoints() {
        assertEquals(140f, box.pointOf(TransformHandle.RIGHT).x, 1e-4f)
        assertEquals(120f, box.pointOf(TransformHandle.BOTTOM).y, 1e-4f)
        assertEquals(140f, box.pointOf(TransformHandle.BOTTOM_RIGHT).x, 1e-4f)
        assertEquals(150f, box.rotateHandlePoint(30f).y, 1e-4f)
    }

    @Test fun onlyBottomRightCornerHasAHandle() {
        assertEquals(
            setOf(TransformHandle.TOP, TransformHandle.BOTTOM, TransformHandle.LEFT, TransformHandle.RIGHT,
                TransformHandle.BOTTOM_RIGHT, TransformHandle.ROTATE),
            TransformHandle.values().toSet()
        )
    }

    @Test fun cornerResizeKeepsTheRatioAndTheOppositeCorner() {
        val n = resizeBox(box, TransformHandle.BOTTOM_RIGHT, Pt(220f, 120f))
        assertEquals(2f, n.w / n.h, 1e-4f)
        val tl = n.pointAt(-1f, -1f)
        assertEquals(60f, tl.x, 1e-3f)
        assertEquals(80f, tl.y, 1e-3f)
    }

    @Test fun sideResizeGrowsFromTheOppositeSideAndStaysCentredOnTheOtherAxis() {
        val n = resizeBox(box, TransformHandle.RIGHT, Pt(220f, 100f))
        assertEquals(160f, n.w, 1e-3f)
        assertEquals(80f, n.h, 1e-3f)
        assertEquals(60f, n.pointOf(TransformHandle.LEFT).x, 1e-3f)
        assertEquals(100f, n.cy, 1e-3f)
        val t = resizeBox(box, TransformHandle.TOP, Pt(100f, 40f))
        assertEquals(120f, t.pointOf(TransformHandle.BOTTOM).y, 1e-3f)
        assertEquals(100f, t.cx, 1e-3f)
    }

    @Test fun resizeFactorLimits() {
        val small = resizeBox(box, TransformHandle.BOTTOM_RIGHT, Pt(61f, 81f), minFactor = 0.5f)
        assertEquals(40f, small.w, 1e-3f)
        val big = resizeBox(box, TransformHandle.BOTTOM_RIGHT, Pt(2000f, 2000f), maxFactor = 3f)
        assertEquals(240f, big.w, 1e-3f)
    }

    @Test fun rotationPointsTheKnobAtTheFingerAndSnapsTo45() {
        // finger straight below the centre = upright
        assertEquals(0f, rotationFor(box, Pt(100f, 300f)), 1e-4f)
        // finger to the left of the centre: the knob (below the box) points left = 90 degrees clockwise
        assertEquals((PI / 2).toFloat(), rotationFor(box, Pt(0f, 100f)), 1e-4f)
        // 2 degrees off 45 snaps to exactly 45
        val a = Math.toRadians(47.0)
        val p = Pt(100f + (kotlin.math.sin(a) * -200).toFloat(), 100f + (kotlin.math.cos(a) * 200).toFloat())
        assertEquals((PI / 4).toFloat(), rotationFor(box, p), 1e-3f)
        // 10 degrees off does not
        val b = Math.toRadians(55.0)
        val q = Pt(100f + (kotlin.math.sin(b) * -200).toFloat(), 100f + (kotlin.math.cos(b) * 200).toFloat())
        assertTrue(kotlin.math.abs(rotationFor(box, q) - (PI / 4).toFloat()) > 0.1f)
    }

    @Test fun textSideHandleChangesOnlyTheBoxWidth() {
        // Dragging the right handle out widens the box; the left edge stays put, height untouched
        // (the text reflows, the layer is not scaled).
        val wide = textBoxDrag(box, TransformHandle.RIGHT, Pt(220f, 100f), 20f, 400f)!!
        assertEquals(160f, wide.widthPx, 1e-3f)
        assertEquals(40f, wide.centerShift.x, 1e-3f) // centre moves half the growth, left edge fixed
        assertEquals(0f, wide.centerShift.y, 1e-3f)
        // Dragging the left handle in narrows it; the right edge stays put.
        val narrow = textBoxDrag(box, TransformHandle.LEFT, Pt(100f, 100f), 20f, 400f)!!
        assertEquals(40f, narrow.widthPx, 1e-3f)
        assertEquals(20f, narrow.centerShift.x, 1e-3f)
        // Width limits, and other handles do not do this at all.
        assertEquals(20f, textBoxDrag(box, TransformHandle.RIGHT, Pt(0f, 100f), 20f, 400f)!!.widthPx, 1e-3f)
        assertEquals(400f, textBoxDrag(box, TransformHandle.RIGHT, Pt(900f, 100f), 20f, 400f)!!.widthPx, 1e-3f)
        assertEquals(null, textBoxDrag(box, TransformHandle.TOP, Pt(100f, 0f), 20f, 400f))
        assertEquals(null, textBoxDrag(box, TransformHandle.BOTTOM_RIGHT, Pt(220f, 120f), 20f, 400f))
    }

    @Test fun touchRadiusShrinksOnTinyBoxes() {
        assertEquals(24f, TransformBox(0f, 0f, 400f, 400f, 0f).touchRadiusPx(1f), 1e-4f)
        assertEquals(12f, TransformBox(0f, 0f, 20f, 20f, 0f).touchRadiusPx(1f), 1e-4f)
        assertEquals(24f, TransformBox(0f, 0f, 400f, 400f, 0f).touchRadiusPx(2f) / 2f, 1e-4f)
    }
}
