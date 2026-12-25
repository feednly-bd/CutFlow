package com.example

import com.example.model.ClipMediaType
import com.example.model.DetailRegion
import com.example.model.EditorProject
import com.example.model.EffectLayer
import com.example.model.MediaClip
import com.example.model.VideoEffectPreset
import com.example.model.activeMainEffect
import com.example.model.activeMainFx
import com.example.model.laneMainEffects
import com.example.model.mainEffects
import com.example.model.timelineRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EffectLayerTest {
    private fun clip(id: String, ms: Long) = MediaClip(
        id = id, uri = "file://$id", type = ClipMediaType.IMAGE, sourceDurationMs = ms, trimStartMs = 0L, trimEndMs = ms
    )

    private val base = EditorProject(clips = listOf(clip("a", 5000L), clip("b", 5000L)))

    @Test fun twoEffectsStayTwoItems() {
        val p = base.copy(
            effectLayers = listOf(
                EffectLayer(id = "f1", effect = VideoEffectPreset.entries.first { it != VideoEffectPreset.NONE }, startMs = 0L, endMs = 3000L),
                EffectLayer(id = "f2", effect = VideoEffectPreset.entries.first { it != VideoEffectPreset.NONE }, startMs = 4000L, endMs = 8000L)
            )
        )
        assertEquals(2, p.laneMainEffects().size)
        assertEquals("f1", p.activeMainEffect(1000L)?.owner?.id)
        assertNull(p.activeMainEffect(3500L))
        // The second effect runs on over the cut between the two clips.
        assertEquals("f2", p.activeMainEffect(5500L)?.owner?.id)
    }

    @Test fun laterEffectWinsWhereTheyOverlap() {
        val fx = VideoEffectPreset.entries.first { it != VideoEffectPreset.NONE }
        val p = base.copy(effectLayers = listOf(
            EffectLayer(id = "old", effect = fx, startMs = 1000L, endMs = 6000L),
            EffectLayer(id = "new", effect = fx, startMs = 1000L, endMs = 6000L)
        ))
        assertEquals("new", p.activeMainEffect(2000L)?.owner?.id)
        assertEquals(2, p.mainEffects().size)
    }

    @Test fun overlappingEffectsAllRunTogether() {
        val all = VideoEffectPreset.entries.filter { it != VideoEffectPreset.NONE }
        val p = base.copy(effectLayers = listOf(
            EffectLayer(id = "e1", effect = all[0], startMs = 1000L, endMs = 6000L),
            EffectLayer(id = "e2", effect = all[1], startMs = 2000L, endMs = 7000L),
            EffectLayer(id = "e3", effect = all[2], startMs = 2500L, endMs = 4000L)
        ))
        // Oldest first; every running effect is present, none replaces another.
        assertEquals(listOf(all[0], all[1], all[2]), p.activeMainFx(3000L).map { it.effect })
        assertEquals(listOf(all[0], all[1]), p.activeMainFx(5000L).map { it.effect })
        assertEquals(listOf(all[1]), p.activeMainFx(6500L).map { it.effect })
        // Each effect keeps its own clock (time since it started).
        assertEquals(listOf(2000L, 1000L, 500L), p.activeMainFx(3000L).map { it.timeMs })
    }

    @Test fun detailRangeEndZeroMeansToTheEnd() {
        assertEquals(1000L, DetailRegion(startMs = 1000L, endMs = 0L).timelineRange(10000L).startMs)
        assertEquals(10000L, DetailRegion(startMs = 1000L, endMs = 0L).timelineRange(10000L).endMs)
        assertEquals(4000L, DetailRegion(startMs = 1000L, endMs = 4000L).timelineRange(10000L).endMs)
    }
}
