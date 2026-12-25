package com.example

import com.example.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyframeMaskTest {
    private fun clip(mask: MaskParams) = MediaClip(
        id = "c", uri = "x", type = ClipMediaType.VIDEO, sourceDurationMs = 10_000L, trimEndMs = 10_000L, mask = mask
    )

    private val circle = MaskParams(shape = MaskShape.CIRCLE)

    @Test
    fun withoutKeyframesTheMaskIsEditedDirectly() {
        val c = clip(circle).withMaskEdit(circle.copy(centerX = 0.2f), 1000L)
        assertEquals(0.2f, c.mask.centerX, 0f)
        assertTrue(c.keyframes.isEmpty())
    }

    @Test
    fun maskMovesAndTurnsBetweenKeyframes() {
        var c = clip(circle)
        c = c.copy(keyframes = KeyframeEngine.upsert(c.keyframes, 0L, c.resolvedTransform(0L)))
        c = c.withMaskEdit(c.resolvedMask(4000L).copy(centerX = 0.9f, rotation = 90f), 4000L)
        assertEquals(2, c.keyframes.size)
        assertEquals(0.5f, c.resolvedMask(0L).centerX, 1e-4f)
        assertEquals(0.9f, c.resolvedMask(4000L).centerX, 1e-4f)
        assertEquals(0.7f, c.resolvedMask(2000L).centerX, 1e-4f)
        assertEquals(45f, c.resolvedMask(2000L).rotation, 1e-3f)
        assertEquals(MaskShape.CIRCLE, c.resolvedMask(2000L).shape)
    }

    @Test
    fun changingOnlyHideInsideDoesNotAddAKeyframe() {
        var c = clip(circle)
        c = c.copy(keyframes = KeyframeEngine.upsert(c.keyframes, 0L, c.resolvedTransform(0L)))
        c = c.withMaskEdit(c.resolvedMask(3000L).copy(inverted = true), 3000L)
        assertEquals(1, c.keyframes.size)
        assertTrue(c.mask.inverted)
    }
}
