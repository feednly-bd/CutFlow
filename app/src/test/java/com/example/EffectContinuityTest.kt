package com.example

import com.example.model.*
import org.junit.Assert.*
import org.junit.Test

class EffectContinuityTest {
    private fun clip(id: String, ms: Long, fx: VideoEffectPreset = VideoEffectPreset.NONE, onClip: Boolean = false, lead: Long = 0L) =
        MediaClip(
            id = id, uri = "u", type = ClipMediaType.IMAGE, trimEndMs = ms,
            effect = fx, effectOnClip = onClip, effectLeadMs = lead
        )

    private val fx = VideoEffectPreset.values().first { it != VideoEffectPreset.NONE }

    @Test
    fun laneEffectClockKeepsRunningAcrossCuts() {
        // Lane effect starts on clip A (0..3000) and runs on over clip B (3000..6000).
        val a = clip("a", 3000, fx).copy(effectOffsetMs = 1000L, effectDurationMs = 4000L)
        val p = EditorProject(clips = listOf(a, clip("b", 3000)))
        val e = p.activeMainEffect(2900)!!
        // 2900ms and 3100ms are on different clips, yet the effect clock only moved by the 200ms between them.
        assertEquals(1900L, e.timeAt(2900))
        assertEquals(2100L, p.activeMainEffect(3100)!!.timeAt(3100))
        assertSame(e.owner, p.activeMainEffect(3100)!!.owner)
    }

    @Test
    fun onClipEffectCoversExactlyItsClip() {
        val p = EditorProject(clips = listOf(clip("a", 3000), clip("b", 3000, fx, onClip = true)))
        assertNull(p.activeMainEffect(1000))
        val e = p.activeMainEffect(4000)!!
        assertEquals(EffectRange(3000, 6000), e.range)
        assertEquals(1000L, e.timeAt(4000))
        assertTrue(p.laneMainEffects().isEmpty())
    }

    @Test
    fun splitHalfContinuesTheOnClipEffectClock() {
        // Second half of a split on-clip effect starts with the time the first half reached.
        val p = EditorProject(clips = listOf(clip("a", 2000, fx, onClip = true), clip("b", 2000, fx, onClip = true, lead = 2000L)))
        assertEquals(1999L, p.activeMainEffect(1999)!!.timeAt(1999))
        assertEquals(2000L, p.activeMainEffect(2000)!!.timeAt(2000))
        assertEquals(2500L, p.activeMainEffect(2500)!!.timeAt(2500))
    }

    @Test
    fun withoutEffectClearsEverything() {
        val c = clip("a", 1000, fx, onClip = true, lead = 500L).withoutEffect()
        assertEquals(VideoEffectPreset.NONE, c.effect)
        assertFalse(c.effectOnClip)
        assertEquals(0L, c.effectLeadMs)
    }
}
