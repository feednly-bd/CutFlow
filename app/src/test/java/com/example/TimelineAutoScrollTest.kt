package com.example

import com.example.ui.editor.edgeAutoScrollSpeed
import org.junit.Assert.*
import org.junit.Test

class TimelineAutoScrollTest {
    // A 1000 px wide timeline with 100 px side zones.
    private fun speed(finger: Float, start: Float, grab: Float = 20f, width: Float = 100f) =
        edgeAutoScrollSpeed(finger, start, grab, width, 0f, 1000f, 100f, 10f, 500f)

    @Test
    fun scrollsTowardsTheSideTheLayerReaches() {
        assertTrue(speed(finger = 960f, start = 500f) > 0f)
        assertTrue(speed(finger = 40f, start = 500f) < 0f)
        assertEquals(0f, speed(finger = 600f, start = 500f), 0f)
    }

    @Test
    fun theLayersLeadingEdgeIsEnough() {
        // Finger at 850 is outside the zone, but the right edge (850 - 20 + 100) is inside it.
        assertTrue(speed(finger = 850f, start = 500f) > 0f)
    }

    @Test
    fun aLongLayerDoesNotScrollJustBecauseItOverflows() {
        assertEquals(0f, speed(finger = 520f, start = 500f, width = 2000f), 0f)
        assertEquals(0f, speed(finger = 480f, start = 500f, grab = 1500f, width = 2000f), 0f)
    }

    @Test
    fun holdingStillNearAnEdgeDoesNotScroll() {
        assertEquals(0f, speed(finger = 955f, start = 950f), 0f)
    }

    @Test
    fun deeperIntoTheZoneIsFaster() {
        assertTrue(speed(960f, 500f, width = 20f) > speed(920f, 500f, width = 20f))
    }
}
