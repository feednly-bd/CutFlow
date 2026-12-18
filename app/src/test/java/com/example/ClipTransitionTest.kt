package com.example

import com.example.model.*
import org.junit.Assert.*
import org.junit.Test

class ClipTransitionTest {
    private fun clip(ms: Long, type: TransitionType = TransitionType.NONE, dur: Long = 600L) = MediaClip(
        uri = "file://x", type = ClipMediaType.IMAGE, trimEndMs = ms,
        transition = TransitionParams(type, dur)
    )

    @Test
    fun transitionPlaysHalfOnEachSideOfTheCut() {
        val clips = listOf(clip(3000, TransitionType.FADE, 600), clip(3000))
        val d = clips.map { it.timelineDurationMs }
        // Middle of clip 0 untouched, last instant fully faded out
        assertEquals(1f, ClipTransition.forClip(clips, 0, 1000, d).alpha, 0.001f)
        assertEquals(0f, ClipTransition.forClip(clips, 0, 3000, d).alpha, 0.001f)
        assertTrue(ClipTransition.forClip(clips, 0, 2850, d).alpha < 1f)
        // First instant of clip 1 starts faded, after half (300ms) it is back to normal
        assertEquals(0f, ClipTransition.forClip(clips, 1, 0, d).alpha, 0.001f)
        assertEquals(1f, ClipTransition.forClip(clips, 1, 300, d).alpha, 0.001f)
    }

    @Test
    fun noTransitionOnLastClipOrWhenNone() {
        val clips = listOf(clip(3000), clip(3000, TransitionType.SLIDE_LEFT))
        val d = clips.map { it.timelineDurationMs }
        assertEquals(AnimTransform(), ClipTransition.forClip(clips, 1, 2990, d))
        assertEquals(AnimTransform(), ClipTransition.forClip(clips, 0, 2990, d))
    }

    @Test
    fun durationIsCappedForShortClips() {
        val half = ClipTransition.halfMs(TransitionParams(TransitionType.FADE, 2000), 1000, 1000)
        assertTrue(half <= 450)
    }

    @Test
    fun windowStartsHalfBeforeTheCut() {
        // clip 0 runs 0..3000, 600ms transition -> half 300 -> window 2700..3300
        val start = ClipTransition.windowStartMs(0, 3000, 300)
        assertEquals(2700L, start)
        assertEquals(0f, ClipTransition.windowProgress(start, 300, 2000), 0.001f)
        assertEquals(0.5f, ClipTransition.windowProgress(start, 300, 3000), 0.001f)
        assertEquals(1f, ClipTransition.windowProgress(start, 300, 3300), 0.001f)
        assertEquals(0f, ClipTransition.windowProgress(start, 300, 4000), 0.001f)
    }
}
