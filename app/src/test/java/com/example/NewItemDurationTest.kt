package com.example

import com.example.model.NewItemDuration
import org.junit.Assert.assertEquals
import org.junit.Test

class NewItemDurationTest {
    @Test fun defaultIsThreeSeconds() {
        assertEquals(3000L, NewItemDuration.DEFAULT_MS)
        assertEquals(3000L, NewItemDuration.stillSourceMs())
    }

    @Test fun laneItemIsThreeSecondsEvenNearTheEnd() {
        // playhead in the middle
        assertEquals(2000L to 5000L, NewItemDuration.laneWindow(2000L, 10_000L, 300L))
        // playhead 1 s before the end: the item starts earlier instead of getting shorter
        assertEquals(7000L to 10_000L, NewItemDuration.laneWindow(9000L, 10_000L, 300L))
        // playhead past the end
        assertEquals(7000L to 10_000L, NewItemDuration.laneWindow(12_000L, 10_000L, 300L))
        // exactly 3 s layer
        assertEquals(0L to 3000L, NewItemDuration.laneWindow(1500L, 3000L, 300L))
    }

    @Test fun layerShorterThanThreeSecondsGivesWholeLayer() {
        assertEquals(0L to 2000L, NewItemDuration.laneWindow(0L, 2000L, 300L))
    }
}
