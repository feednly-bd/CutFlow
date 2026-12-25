package com.example

import com.example.model.*
import org.junit.Assert.*
import org.junit.Test

/**
 * The cover slice keeps EVERYTHING visible at the chosen moment — text, overlay,
 * sticker, effect, detail — shifted so the moment is t=0 with local progress kept.
 */
class CoverSliceTest {

    private fun project(): EditorProject {
        val clip1 = MediaClip(uri = "a.mp4", type = ClipMediaType.VIDEO, trimStartMs = 0, trimEndMs = 10_000)
        val clip2 = MediaClip(uri = "b.mp4", type = ClipMediaType.VIDEO, trimStartMs = 2_000, trimEndMs = 12_000)
        return EditorProject(
            clips = listOf(clip1, clip2),
            pipLayers = listOf(
                PipLayer(uri = "o.mp4", isVideo = true, startTimeMs = 12_000, trimStartMs = 0, trimEndMs = 4_000),
                PipLayer(uri = "far.mp4", isVideo = true, startTimeMs = 100, trimStartMs = 0, trimEndMs = 1_000)
            ),
            textLayers = listOf(TextLayer(text = "Hi", startTimeMs = 13_000, durationMs = 3_000)),
            stickerLayers = listOf(
                StickerLayer(stickerId = "s", glyph = "★", label = "Star", startTimeMs = 14_000, durationMs = 2_000)
            ),
            effectLayers = listOf(EffectLayer(startMs = 11_000, endMs = 18_000)),
            details = listOf(DetailRegion(startMs = 12_500, endMs = 16_000)),
            audioLayers = listOf(AudioLayer(uri = "m.mp3", title = "Music", startTimeMs = 0))
        )
    }

    @Test
    fun sliceKeepsEverythingVisibleAtTheMoment() {
        val slice = project().sliceForCoverAt(14_500L)!!
        // Second clip, trimmed to the moment (10s + 4.5s in, source trim 2s).
        assertEquals(1, slice.clips.size)
        assertEquals(2_000L + 4_500L, slice.clips[0].trimStartMs)
        // Everything visible at 14.5s is kept, shifted to t=0.
        assertEquals(1, slice.pipLayers.size)
        assertEquals(12_000L - 14_500L, slice.pipLayers[0].startTimeMs)
        assertEquals(1, slice.textLayers.size)
        assertEquals(13_000L - 14_500L, slice.textLayers[0].startTimeMs)
        assertEquals(1, slice.stickerLayers.size)
        assertEquals(1, slice.effectLayers.size)
        assertEquals(11_000L - 14_500L, slice.effectLayers[0].startMs)
        assertEquals(1, slice.details.size)
        // Sound never belongs in a still frame.
        assertTrue(slice.audioLayers.isEmpty())
        // The old cover never overlays the new cover render.
        assertNull(slice.coverUri)
        assertFalse(slice.coverLocked)
    }

    @Test
    fun sliceAtStartKeepsFirstClip() {
        val slice = project().sliceForCoverAt(0L)!!
        assertEquals(0L, slice.clips[0].trimStartMs)
        assertEquals(1, slice.pipLayers.size) // the early overlay, not the later one
    }
}
