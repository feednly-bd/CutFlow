package com.example

import com.example.model.ClipMediaType
import com.example.model.CurvePreset
import com.example.model.KeyframeEngine
import com.example.model.MediaClip
import com.example.model.SpeedCurves
import com.example.model.TimelineSection
import com.example.model.ToolbarSection
import com.example.model.TrackLane
import com.example.model.baseTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Speed / Curve changes keep the same source frame under the playhead (the playhead is remapped,
 * the player is never seeked), and Filter / Adjust items are shown on the lane they live on.
 */
class SpeedPreviewTest {
    private fun clip(speed: Float = 1f) = MediaClip(
        id = "a", uri = "file://a", type = ClipMediaType.VIDEO,
        sourceDurationMs = 10_000L, trimStartMs = 0L, trimEndMs = 10_000L, speed = speed
    )

    @Test fun speedChangeKeepsTheSameSourceFrame() {
        val before = clip(speed = 1f)
        val srcMs = KeyframeEngine.mediaOffsetMs(before.baseTransform(), before.keyframes, 4_000L)
        assertEquals(4_000L, srcMs)
        // Twice as fast: the same frame now sits at 2000 ms on the timeline.
        val after = clip(speed = 2f)
        val local = SpeedCurves.localTimelineForSourceMs(after, srcMs)
        assertEquals(2_000L, local)
        assertEquals(srcMs, KeyframeEngine.mediaOffsetMs(after.baseTransform(), after.keyframes, local))
        // Half as fast: the same frame sits at 8000 ms.
        val slow = clip(speed = 0.5f)
        assertEquals(8_000L, SpeedCurves.localTimelineForSourceMs(slow, srcMs))
    }

    @Test fun curveChangeKeepsTheSameSourceFrame() {
        val before = clip()
        val srcMs = KeyframeEngine.mediaOffsetMs(before.baseTransform(), before.keyframes, 5_000L)
        val curved = SpeedCurves.apply(before, SpeedCurves.preset(CurvePreset.HERO, before.rawSpanMs))
        val local = SpeedCurves.localTimelineForSourceMs(curved, srcMs)
        val back = KeyframeEngine.mediaOffsetMs(curved.baseTransform(), curved.keyframes, local)
        // Within a frame or two: the remapped playhead shows (essentially) the same picture.
        assertTrue("src=$srcMs back=$back local=$local", kotlin.math.abs(back - srcMs) <= 50L)
    }

    @Test fun curveAddsOnlyItsBeatKeyframes() {
        // One keyframe per graph point - never the old 81 / 161 sampled stream.
        val hero = SpeedCurves.preset(CurvePreset.HERO, 10_000L)
        val curved = SpeedCurves.apply(clip(), hero)
        assertEquals(hero.points.size, curved.keyframes.size)
        assertTrue(curved.keyframes.all { SpeedCurves.isCurveKeyframe(it) })
        // Beat times are the graph points mapped onto the timeline, in order.
        hero.points.forEachIndexed { i, p ->
            assertEquals(
                SpeedCurves.timelineAtX(hero, 10_000L, p.x),
                curved.keyframes[i].timeMs
            )
            assertEquals(p.speed, curved.keyframes[i].transform.speed, 0.001f)
        }
        // Panel duration, clip timeline length and the keyframe engine all agree.
        assertTrue(
            kotlin.math.abs(SpeedCurves.durationMs(hero, 10_000L) - curved.timelineDurationMs) <= 2L
        )
        assertTrue(
            kotlin.math.abs(
                KeyframeEngine.mediaOffsetMs(
                    curved.baseTransform(), curved.keyframes, curved.timelineDurationMs
                ) - 10_000L
            ) <= 5L
        )
        // Smooth slow-mo is removed: a legacy curve saved with it on applies exactly like the
        // plain curve - one keyframe per beat, no added midpoints, flag stored off.
        val smooth = SpeedCurves.apply(clip(), hero.copy(smooth = true))
        assertEquals(hero.points.size, smooth.keyframes.size)
        assertEquals(false, smooth.speedCurve?.smooth)
        // Removing the curve removes its keyframes and nothing else.
        val removed = SpeedCurves.apply(curved, null)
        assertTrue(removed.keyframes.isEmpty())
        assertEquals(null, removed.speedCurve)
    }

    @Test fun filtersSectionShowsTheLaneItsItemsLiveOn() {
        // Filter / Adjust items are timed items of the Effect lane; the Filters section must show
        // that lane, otherwise an applied Filter / Adjust is never seen on the timeline.
        assertEquals(TimelineSection.FILTER, ToolbarSection.FILTER.timeline)
        assertEquals(TrackLane.EFFECT, TimelineSection.FILTER.lane)
    }
}
