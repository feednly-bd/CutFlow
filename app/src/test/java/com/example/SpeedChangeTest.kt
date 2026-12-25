package com.example

import com.example.model.*
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedChangeTest {
    private val clip = MediaClip(
        id = "a", uri = "file://a", type = ClipMediaType.VIDEO,
        sourceDurationMs = 10_000L, trimStartMs = 0L, trimEndMs = 10_000L,
        keyframes = listOf(
            Keyframe(timeMs = 2_000L, transform = LayerTransform(speed = 1f)),
            Keyframe(timeMs = 6_000L, transform = LayerTransform(scale = 2f, speed = 1f))
        )
    )

    @Test fun speedNeverAddsKeyframesAndKeepsThemOnTheirFrames() {
        var c = clip
        for (s in listOf(1.25f, 4f, 2f)) c = SpeedChange.apply(c, s)
        assertEquals(2, c.keyframes.size)
        assertEquals(listOf(1_000L, 3_000L), c.keyframes.map { it.timeMs })
        assertEquals(5_000L, c.timelineDurationMs)
    }
}
