package com.example

import com.example.model.BackgroundRemoval
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Manual brush Background Eraser: only where brushed is erased, soft edge. */
class BackgroundRemovalTest {

    @Test fun stampErasesOnlyInsideBrush() {
        val w = 100
        val h = 80
        val alpha = FloatArray(w * h) { 1f }
        val dirty = BackgroundRemoval.stamp(alpha, w, h, 50f, 40f, radiusPx = 15f)
        assertTrue(dirty != null)
        assertEquals(0f, alpha[40 * w + 50], 0.001f) // centre fully erased
        assertEquals(1f, alpha[40 * w + 10], 0.001f) // far away untouched
        assertEquals(1f, alpha[5 * w + 50], 0.001f)
        // Feather ring: partly kept, never a hard step from 0 to 1.
        val edge = alpha[40 * w + 63]
        assertTrue("feathered edge partly kept: $edge", edge in 0.01f..0.99f)
    }

    @Test fun fastSegmentHasNoGaps() {
        val w = 200
        val h = 60
        val alpha = FloatArray(w * h) { 1f }
        BackgroundRemoval.eraseSegment(alpha, w, h, 10f, 30f, 190f, 30f, radiusPx = 8f)
        for (x in 12..188 step 4) {
            assertEquals("gap at x=$x", 0f, alpha[30 * w + x], 0.001f)
        }
        assertEquals(1f, alpha[5 * w + 100], 0.001f) // above the stroke untouched
    }

    @Test fun stampOutsidePictureMisses() {
        val alpha = FloatArray(50 * 50) { 1f }
        assertNull(BackgroundRemoval.stamp(alpha, 50, 50, -100f, -100f, radiusPx = 10f))
        assertTrue(alpha.all { it == 1f })
    }

    @Test fun initialAlphaKeepsSourceTransparency() {
        val pixels = intArrayOf(
            (0xFF shl 24) or 0x112233,
            0x00112233,
            (0x80 shl 24) or 0x112233
        )
        val alpha = BackgroundRemoval.initialAlpha(pixels)
        assertEquals(1f, alpha[0], 0.001f)
        assertEquals(0f, alpha[1], 0.001f)
        assertEquals(0x80 / 255f, alpha[2], 0.001f)
    }
}
