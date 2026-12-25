package com.example

import com.example.model.AdjustParams
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.EffectLayer
import com.example.model.FilterPreset
import com.example.model.LookKind
import com.example.model.MediaClip
import com.example.model.VideoEffectPreset
import com.example.model.laneMainEffects
import com.example.model.mainColorLook
import com.example.model.mainColorPieces
import com.example.model.mergeAdjust
import com.example.model.pipColorLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Filter / Adjust are timed items of the timeline: they colour only their own window, and only what they aim at. */
class ColorItemTest {
    private fun clip(id: String, ms: Long) = MediaClip(
        id = id, uri = "file://$id", type = ClipMediaType.IMAGE, sourceDurationMs = ms, trimStartMs = 0L, trimEndMs = ms
    )

    private val filter = FilterPreset.entries.first { it != FilterPreset.NONE }
    private val base = EditorProject(clips = listOf(clip("a", 5000L), clip("b", 5000L)))

    private fun filterItem(id: String, s: Long, e: Long, pipId: String? = null) =
        EffectLayer(id = id, kind = LookKind.FILTER, filter = filter, startMs = s, endMs = e, pipId = pipId)

    private fun adjustItem(id: String, s: Long, e: Long, exposure: Float) =
        EffectLayer(id = id, kind = LookKind.ADJUST, adjust = AdjustParams(exposure = exposure), startMs = s, endMs = e)

    @Test fun filterItemColoursOnlyItsWindow() {
        val p = base.copy(effectLayers = listOf(filterItem("f", 1000L, 4000L)))
        assertTrue(p.mainColorLook(500L).isEmpty)
        assertEquals(1, p.mainColorLook(1000L).filters.size)
        assertEquals(1, p.mainColorLook(3999L).filters.size)
        assertTrue(p.mainColorLook(4000L).isEmpty)
    }

    @Test fun itemOverOneClipLeavesTheOtherAlone() {
        // Created with the first clip selected: exactly that clip's span.
        val p = base.copy(effectLayers = listOf(filterItem("f", 0L, 5000L)))
        assertEquals(1, p.mainColorLook(2000L).filters.size)
        assertTrue(p.mainColorLook(6000L).isEmpty)
    }

    @Test fun colourItemsAreNotLookEffects() {
        val p = base.copy(effectLayers = listOf(filterItem("f", 0L, 3000L), adjustItem("a", 0L, 3000L, 30f)))
        assertTrue(p.laneMainEffects().isEmpty())
        assertEquals(VideoEffectPreset.NONE, p.effectLayers[0].effect)
    }

    @Test fun adjustItemsAddUp() {
        val sum = mergeAdjust(listOf(AdjustParams(exposure = 30f), AdjustParams(exposure = 50f, contrast = 20f)))!!
        assertEquals(80f, sum.exposure, 0.01f)
        assertEquals(20f, sum.contrast, 0.01f)
        assertNull(mergeAdjust(listOf(AdjustParams())))
        // Clamped to the slider range.
        assertEquals(100f, mergeAdjust(listOf(AdjustParams(exposure = 80f), AdjustParams(exposure = 80f)))!!.exposure, 0.01f)
    }

    @Test fun piecesAreCutWhereAnItemStartsOrEnds() {
        val p = base.copy(effectLayers = listOf(adjustItem("a", 2000L, 7000L, 40f)))
        // Over the first clip only the part from 2 s on is coloured; over the second one up to 7 s.
        val first = p.mainColorPieces(0L, 5000L)
        assertEquals(1, first.size)
        assertEquals(2000L, first[0].startMs)
        assertEquals(5000L, first[0].endMs)
        val second = p.mainColorPieces(5000L, 10000L)
        assertEquals(1, second.size)
        assertEquals(5000L, second[0].startMs)
        assertEquals(7000L, second[0].endMs)
    }

    @Test fun overlayItemsAimedAtAnOverlayDoNotTouchMain() {
        val p = base.copy(effectLayers = listOf(filterItem("f", 0L, 3000L, pipId = "pip1")))
        assertTrue(p.mainColorLook(1000L).isEmpty)
        assertEquals(1, p.pipColorLook("pip1", 1000L).filters.size)
        assertTrue(p.pipColorLook("other", 1000L).isEmpty)
    }
}
