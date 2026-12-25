package com.example

import com.example.model.AdjustParams
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.EffectLayer
import com.example.model.FilterPreset
import com.example.model.LookKind
import com.example.model.MediaClip
import com.example.model.VideoEffectPreset
import com.example.model.colorLabel
import com.example.model.mainColorLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** An uploaded filter is a normal Filter timeline item: matrix, adjust values and its own name. */
class UploadedFilterItemTest {
    private val base = EditorProject(
        clips = listOf(
            MediaClip(
                id = "a", uri = "file://a", type = ClipMediaType.IMAGE,
                sourceDurationMs = 5000L, trimStartMs = 0L, trimEndMs = 5000L
            )
        )
    )
    private val matrix = listOf(
        1.2f, 0f, 0f, 0f, 10f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 0.8f, 0f, -5f,
        0f, 0f, 0f, 1f, 0f
    )

    @Test fun uploadedMatrixFilterColoursItsWindow() {
        val item = EffectLayer(
            id = "u", kind = LookKind.FILTER, filter = FilterPreset.NONE, filterIntensity = 0.8f,
            filterRef = "up-123", filterTitle = "My LUT", filterMatrix = matrix,
            startMs = 1000L, endMs = 4000L
        )
        val p = base.copy(effectLayers = listOf(item))
        assertTrue(p.mainColorLook(500L).isEmpty)
        val look = p.mainColorLook(2000L)
        assertEquals(1, look.filters.size)
        assertEquals(matrix, look.filters[0].matrix)
        assertEquals(0.8f, look.filters[0].intensity, 0.001f)
        assertEquals("Filter · My LUT", item.colorLabel())
    }

    @Test fun uploadedAdjustFilterContributesAdjust() {
        val item = EffectLayer(
            id = "u", kind = LookKind.FILTER, filterRef = "up-9", filterTitle = "Warm JSON",
            adjust = AdjustParams(warmth = 40f, contrast = 10f),
            startMs = 0L, endMs = 5000L
        )
        val look = base.copy(effectLayers = listOf(item)).mainColorLook(100L)
        assertEquals(40f, look.adjust!!.warmth, 0.01f)
        assertEquals(VideoEffectPreset.NONE, item.effect)
    }
}
