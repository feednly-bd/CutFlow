package com.example

import com.example.model.AudioLayer
import com.example.model.ClipMediaType
import com.example.model.DragCollision
import com.example.model.EditorProject
import com.example.model.LaneTracks
import com.example.model.MediaClip
import com.example.model.PipLayer
import com.example.model.SelectionTarget
import com.example.model.StickerLayer
import com.example.model.TextLayer
import com.example.viewmodel.EditorTimelineHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitDragTest {

    private fun mainClip() = MediaClip(
        id = "c", uri = "file:///o.mp4", type = ClipMediaType.VIDEO,
        sourceDurationMs = 10_000L, trimStartMs = 0L, trimEndMs = 10_000L, sourceFps = 30f
    )

    @Test
    fun splitAtOneMillisecondFromStart() {
        val out = EditorTimelineHelpers.splitClipAt(
            EditorProject(clips = listOf(mainClip())), SelectionTarget.MainClip("c", true), 1L
        )
        assertEquals(2, out.clips.size)
        assertEquals(1L, out.clips[0].timelineDurationMs)
        assertEquals(9_999L, out.clips[1].timelineDurationMs)
        assertEquals(out.clips[0].trimEndMs, out.clips[1].trimStartMs)
        assertEquals(10_000L, out.clips.sumOf { it.timelineDurationMs })
    }

    @Test
    fun splitAt399_400_401AndNearEnd() {
        for (at in listOf(399L, 400L, 401L, 9_999L)) {
            val out = EditorTimelineHelpers.splitClipAt(
                EditorProject(clips = listOf(mainClip())), SelectionTarget.MainClip("c", true), at
            )
            assertEquals("at=$at", 2, out.clips.size)
            assertEquals("at=$at", at, out.clips[0].timelineDurationMs)
            assertEquals("at=$at", 10_000L - at, out.clips[1].timelineDurationMs)
            assertEquals("at=$at", 10_000L, out.clips.sumOf { it.timelineDurationMs })
        }
        // Exactly on a boundary is not a split.
        for (at in listOf(0L, 10_000L)) {
            val out = EditorTimelineHelpers.splitClipAt(
                EditorProject(clips = listOf(mainClip())), SelectionTarget.MainClip("c", true), at
            )
            assertEquals("at=$at", 1, out.clips.size)
        }
    }

    @Test
    fun split400msSegmentIsExactly400msNotInflated() {
        val out = EditorTimelineHelpers.splitClipAt(
            EditorProject(clips = listOf(mainClip())), SelectionTarget.MainClip("c", true), 400L
        )
        assertEquals(400L, out.clips[0].timelineDurationMs)
        assertEquals(400L, out.clips[0].rawSpanMs)
    }

    @Test
    fun everyTimelineSplitsToOneMillisecond() {
        // Overlay
        val pip = PipLayer(
            id = "p", uri = "file:///o.mp4", isVideo = true, startTimeMs = 1000L,
            sourceDurationMs = 8000L, trimEndMs = 8000L, sourceFps = 30f
        )
        val pipOut = EditorTimelineHelpers.splitClipAt(
            EditorProject(pipLayers = listOf(pip)), SelectionTarget.Pip("p", true), 1001L
        )
        assertEquals(2, pipOut.pipLayers.size)
        assertEquals(1L, pipOut.pipLayers[0].timelineDurationMs)
        assertEquals(pipOut.pipLayers[0].endTimeMs, pipOut.pipLayers[1].startTimeMs)
        assertEquals(8000L, pipOut.pipLayers.sumOf { it.timelineDurationMs })

        // Audio
        val audio = AudioLayer(
            id = "a", uri = "file:///a.mp3", startTimeMs = 0L,
            sourceDurationMs = 8000L, trimEndMs = 8000L
        )
        val audioOut = EditorTimelineHelpers.splitClipAt(
            EditorProject(audioLayers = listOf(audio)), SelectionTarget.Audio("a"), 1L
        )
        assertEquals(2, audioOut.audioLayers.size)
        assertEquals(1L, audioOut.audioLayers[0].timelineDurationMs)
        assertEquals(1L, audioOut.audioLayers[1].startTimeMs)
        assertEquals(8000L, audioOut.audioLayers.sumOf { it.timelineDurationMs })

        // Text
        val text = TextLayer(id = "t", startTimeMs = 500L, durationMs = 3000L)
        val textOut = EditorTimelineHelpers.splitClipAt(
            EditorProject(textLayers = listOf(text)), SelectionTarget.Text("t"), 501L
        )
        assertEquals(2, textOut.textLayers.size)
        assertEquals(1L, textOut.textLayers[0].durationMs)
        assertEquals(2999L, textOut.textLayers[1].durationMs)

        // Sticker
        val sticker = StickerLayer(id = "s", stickerId = "x", glyph = "x", label = "x", startTimeMs = 0L, durationMs = 3000L)
        val stickerOut = EditorTimelineHelpers.splitClipAt(
            EditorProject(stickerLayers = listOf(sticker)), SelectionTarget.Sticker("s"), 2999L
        )
        assertEquals(2, stickerOut.stickerLayers.size)
        assertEquals(2999L, stickerOut.stickerLayers[0].durationMs)
        assertEquals(1L, stickerOut.stickerLayers[1].durationMs)
    }

    @Test
    fun overlaySplitKeepsFirstHalfIdAndSourceIdentity() {
        // The overlay lane is keyed by layer id: if both halves got fresh ids (the old
        // behaviour) both filmstrips remounted on split and their frames flashed away and
        // back. The first half must keep the id (like a main clip), and both halves must
        // keep the exact source identity (uri + source duration) the stored preview frames
        // are keyed by, so split is a pure re-slice with no regeneration.
        val pip = PipLayer(
            id = "p", uri = "file:///o.mp4", isVideo = true, startTimeMs = 1000L,
            sourceDurationMs = 8000L, trimStartMs = 500L, trimEndMs = 6500L, sourceFps = 30f,
            sourceWidth = 720, sourceHeight = 1280
        )
        val out = EditorTimelineHelpers.splitClipAt(
            EditorProject(pipLayers = listOf(pip)), SelectionTarget.Pip("p", true), 3000L
        )
        assertEquals(2, out.pipLayers.size)
        val (first, second) = out.pipLayers.sortedBy { it.startTimeMs }
        assertEquals("p", first.id)
        assertTrue(second.id != "p")
        assertEquals(first.uri, second.uri)
        assertEquals(8000L, first.sourceDurationMs)
        assertEquals(first.sourceDurationMs, second.sourceDurationMs)
        assertEquals(first.trimEndMs, second.trimStartMs)
        assertEquals(500L, first.trimStartMs)
        assertEquals(6500L, second.trimEndMs)
        assertEquals(first.endTimeMs, second.startTimeMs)
        assertEquals(720, second.sourceWidth)
        assertEquals(1280, second.sourceHeight)
    }

    @Test
    fun canSplitAtBoundaries() {
        assertFalse(EditorTimelineHelpers.canSplitAt(0L, 1000L))
        assertTrue(EditorTimelineHelpers.canSplitAt(1L, 1000L))
        assertTrue(EditorTimelineHelpers.canSplitAt(999L, 1000L))
        assertFalse(EditorTimelineHelpers.canSplitAt(1000L, 1000L))
        assertFalse(EditorTimelineHelpers.canSplitAt(1L, 1L))
    }

    // --- Drag collision ---

    private val spans = listOf(
        LaneTracks.Span("a", 0L, 4000L),
        LaneTracks.Span("b", 6000L, 4000L),
        LaneTracks.Span("c", 0L, 4000L)
    )
    private val rows = mapOf("a" to 0, "b" to 0, "c" to 1)

    @Test
    fun horizontalCollisionReturnsToOriginNeverChangesTrack() {
        // Drag a right into b on the same line, no vertical intent: return.
        val outcome = DragCollision.decideDrop(
            spans, rows, "a",
            originStartMs = 0L, originPos = 1,
            dropStartMs = 5000L, durationMs = 4000L,
            targetPos = 1, intentionalTrackChange = false
        )
        assertEquals(DragCollision.DropOutcome.RETURN_TO_ORIGIN, outcome)
        // Even if a target line were computed, no vertical intent = own line.
        val outcome2 = DragCollision.decideDrop(
            spans, rows, "a",
            originStartMs = 0L, originPos = 1,
            dropStartMs = 5000L, durationMs = 4000L,
            targetPos = 3, intentionalTrackChange = false
        )
        assertEquals(DragCollision.DropOutcome.RETURN_TO_ORIGIN, outcome2)
    }

    @Test
    fun dropIntoEnoughEmptySpaceSettles() {
        // a -> 10000..14000 on its own line: empty, settles.
        assertEquals(
            DragCollision.DropOutcome.SETTLE,
            DragCollision.decideDrop(
                spans, rows, "a", 0L, 1, 10_000L, 4000L, 1, false
            )
        )
        // Touching b's end exactly (10000) is not an overlap; 9999 is.
        assertTrue(DragCollision.fitsAt(spans, rows, "a", 10_000L, 4000L, 1))
        assertFalse(DragCollision.fitsAt(spans, rows, "a", 9_999L, 4000L, 1))
        // The 2000 ms gap between a and b cannot hold a 4000 ms clip.
        assertFalse(DragCollision.fitsAt(spans, rows, "a", 2000L, 4000L, 1))
    }

    @Test
    fun intentionalVerticalDragChangesTrackOnlyWhenItFits() {
        // Deliberately down to line 1 at 6000: c is 0..4000 there, so it fits.
        assertEquals(
            DragCollision.DropOutcome.SETTLE,
            DragCollision.decideDrop(
                spans, rows, "a", 0L, 1, 6000L, 4000L, 3, true
            )
        )
        // Deliberately down to line 1 at 1000: overlaps c, so return to origin.
        assertEquals(
            DragCollision.DropOutcome.RETURN_TO_ORIGIN,
            DragCollision.decideDrop(
                spans, rows, "a", 0L, 1, 1000L, 4000L, 3, true
            )
        )
        // Deliberately into a gap (new line of its own) always fits.
        assertEquals(
            DragCollision.DropOutcome.SETTLE,
            DragCollision.decideDrop(
                spans, rows, "a", 0L, 1, 1000L, 4000L, 4, true
            )
        )
    }

    @Test
    fun verticalIntentThresholdIgnoresWobble() {
        val step = 93f // (28 + 3) dp at density 3
        assertFalse(DragCollision.isIntentionalVertical(10f, step))
        assertFalse(DragCollision.isIntentionalVertical(-40f, step))
        assertTrue(DragCollision.isIntentionalVertical(47f, step))
        assertTrue(DragCollision.isIntentionalVertical(-93f, step))
    }

    @Test
    fun droppedBackAtOriginIsNoChange() {
        assertEquals(
            DragCollision.DropOutcome.RETURN_TO_ORIGIN,
            DragCollision.decideDrop(
                spans, rows, "a", 0L, 1, 0L, 4000L, 1, false
            )
        )
    }
}
