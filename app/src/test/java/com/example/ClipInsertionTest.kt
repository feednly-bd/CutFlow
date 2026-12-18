package com.example

import com.example.model.*
import com.example.viewmodel.EditorTimelineHelpers
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipInsertionTest {
    private fun clip(id: String, ms: Long) =
        MediaClip(id = id, uri = "u", type = ClipMediaType.VIDEO, sourceDurationMs = ms, trimEndMs = ms)

    // Two clips: A = 0..4000, B = 4000..9000
    private val clips = listOf(clip("a", 4000), clip("b", 5000))

    @Test
    fun emptyTimelineInsertsAtFront() {
        assertEquals(0, EditorTimelineHelpers.insertionIndexForPlayhead(emptyList(), 1234))
    }

    @Test
    fun playheadAtStartInsertsAtFront() {
        assertEquals(0, EditorTimelineHelpers.insertionIndexForPlayhead(clips, 0))
    }

    @Test
    fun playheadAtEndInsertsAtBack() {
        assertEquals(2, EditorTimelineHelpers.insertionIndexForPlayhead(clips, 9000))
        assertEquals(2, EditorTimelineHelpers.insertionIndexForPlayhead(clips, 12000))
    }

    @Test
    fun playheadOnTheCutInsertsBetweenTheTwoClips() {
        assertEquals(1, EditorTimelineHelpers.insertionIndexForPlayhead(clips, 4000))
    }

    @Test
    fun playheadInsideAClipUsesTheNearestCut() {
        assertEquals(1, EditorTimelineHelpers.insertionIndexForPlayhead(clips, 3000)) // nearer the A|B cut
        assertEquals(0, EditorTimelineHelpers.insertionIndexForPlayhead(clips, 500))  // nearer the start
        assertEquals(2, EditorTimelineHelpers.insertionIndexForPlayhead(clips, 8500)) // nearer the end
    }
}
