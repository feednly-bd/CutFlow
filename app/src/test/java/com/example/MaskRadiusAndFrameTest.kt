package com.example

import com.example.media.MaskGeometry
import com.example.model.*
import com.example.ui.editor.MaskEditFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaskRadiusAndFrameTest {
    private val circle = MaskParams(shape = MaskShape.CIRCLE)

    @Test fun radiusIsAShareOfHalfTheShorterSide() {
        assertEquals(0f, MaskGeometry.cornerRadiusPx(0f, 200f, 100f), 1e-4f)
        assertEquals(25f, MaskGeometry.cornerRadiusPx(0.5f, 200f, 100f), 1e-4f)
        assertEquals(50f, MaskGeometry.cornerRadiusPx(1f, 200f, 100f), 1e-4f)
        // out of range values are clamped
        assertEquals(50f, MaskGeometry.cornerRadiusPx(3f, 200f, 100f), 1e-4f)
        assertEquals(0f, MaskGeometry.cornerRadiusPx(-1f, 200f, 100f), 1e-4f)
    }

    @Test fun radiusWorksWithoutAnyMaskShape() {
        val m = MaskParams(cornerRadius = 0.4f)
        assertEquals(MaskShape.NONE, m.shape)
        assertEquals(0.4f, m.cornerRadius, 0f)
        assertEquals(0f, MaskParams().cornerRadius, 0f)
    }

    @Test fun radiusIsKeptOnTheLayerEvenWithKeyframes() {
        var c = MediaClip(
            id = "c", uri = "x", type = ClipMediaType.VIDEO, sourceDurationMs = 10_000L, trimEndMs = 10_000L, mask = circle
        )
        c = c.copy(keyframes = KeyframeEngine.upsert(c.keyframes, 0L, c.resolvedTransform(0L)))
        c = c.withMaskEdit(c.resolvedMask(0L).copy(cornerRadius = 0.6f), 0L)
        assertEquals(0.6f, c.mask.cornerRadius, 0f)
        assertEquals(0.6f, c.resolvedMask(5000L).cornerRadius, 0f)

        var p = PipLayer(uri = "x", isVideo = false, mask = circle)
        p = p.copy(keyframes = KeyframeEngine.upsert(p.keyframes, 0L, p.resolvedTransform(0L)))
        p = p.withMaskEdit(p.resolvedMask(0L).copy(cornerRadius = 0.3f), 0L)
        assertEquals(0.3f, p.resolvedMask(0L).cornerRadius, 0f)
    }

    @Test fun frameMappingRoundTripsWithTurnAndFlip() {
        val f = MaskEditFrame(
            mask = circle, boxW = 220f, boxH = 124f, centerX = 300f, centerY = 410f,
            scaleX = -0.8f, scaleY = 0.8f, rotationDeg = 33f
        )
        for ((x, y) in listOf(0f to 0f, 220f to 124f, 110f to 62f, 15f to 99f)) {
            val st = f.toStage(x, y)
            val back = f.toBox(st.x, st.y)
            assertNotNull(back)
            assertEquals(x, back!!.x, 1e-2f)
            assertEquals(y, back.y, 1e-2f)
        }
        // the box centre always lands on the layer centre
        val c = f.toStage(110f, 62f)
        assertEquals(300f, c.x, 1e-3f)
        assertEquals(410f, c.y, 1e-3f)
    }

    @Test fun handlesKeepTheirScreenSizeWhenTheLayerIsZoomed() {
        val small = MaskEditFrame(circle, 100f, 100f, 0f, 0f, 0.5f, 0.5f, 0f)
        val big = MaskEditFrame(circle, 100f, 100f, 0f, 0f, 2f, 2f, 0f)
        assertTrue(small.boxPxPerStagePx > big.boxPxPerStagePx)
        assertEquals(2f, small.boxPxPerStagePx, 1e-4f)
        assertEquals(0.5f, big.boxPxPerStagePx, 1e-4f)
    }

    @Test fun layerScaledToNothingCannotBeHit() {
        val f = MaskEditFrame(circle, 100f, 100f, 0f, 0f, 0f, 1f, 0f)
        assertTrue(f.toBox(10f, 10f) == null)
    }
}
