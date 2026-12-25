package com.example

import com.example.viewmodel.EditorTimelineHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionPlayheadTest {
    @Test
    fun playheadMovesOnlyWhenOutsideTheItem() {
        assertEquals(1000L, EditorTimelineHelpers.playheadOnto(200L, 1000L, 3000L))
        assertEquals(2999L, EditorTimelineHelpers.playheadOnto(5000L, 1000L, 3000L))
        assertEquals(2999L, EditorTimelineHelpers.playheadOnto(3000L, 1000L, 3000L))
        assertNull(EditorTimelineHelpers.playheadOnto(1000L, 1000L, 3000L))
        assertNull(EditorTimelineHelpers.playheadOnto(2000L, 1000L, 3000L))
    }
}
