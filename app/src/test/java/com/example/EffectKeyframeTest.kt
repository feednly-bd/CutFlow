package com.example

import com.example.model.EffectKeyframe
import com.example.model.EffectLayer
import com.example.model.MusicReaction
import com.example.model.DetailKeyframe
import com.example.model.DetailRegion
import com.example.model.ClipMediaType
import com.example.model.MediaClip
import com.example.model.effectResolvedAt
import com.example.model.resolvedAt
import org.junit.Assert.assertEquals
import org.junit.Test

class EffectKeyframeTest {
    @Test
    fun keyframesInterpolateSettings() {
        val layer = EffectLayer(
            startMs = 1000, endMs = 5000, intensity = 0.2f,
            keyframes = listOf(
                EffectKeyframe(timeMs = 0, intensity = 0.2f, vizPosX = -0.4f),
                EffectKeyframe(timeMs = 2000, intensity = 1f, vizPosX = 0.4f)
            )
        )
        val mid = layer.resolvedAt(2000)
        assertEquals(0.6f, mid.intensity, 0.001f)
        assertEquals(0f, mid.vizPosX, 0.001f)
        assertEquals(0.2f, layer.resolvedAt(1000).intensity, 0.001f)
        assertEquals(1f, layer.resolvedAt(4999).intensity, 0.001f)
    }

    @Test
    fun noKeyframesKeepsSettings() {
        val layer = EffectLayer(startMs = 0, endMs = 3000, intensity = 0.5f)
        assertEquals(0.5f, layer.resolvedAt(1500).intensity, 0.001f)
    }

    @Test
    fun onClipEffectOpacityKeyframesInterpolateBlend() {
        val clip = MediaClip(
            uri = "u", type = ClipMediaType.VIDEO, effectBlend = 1f,
            effectKeyframes = listOf(
                EffectKeyframe(timeMs = 0, blend = 0f),
                EffectKeyframe(timeMs = 2000, blend = 1f)
            )
        )
        assertEquals(0f, clip.effectResolvedAt(0).effectBlend, 0.001f)
        assertEquals(0.5f, clip.effectResolvedAt(1000).effectBlend, 0.001f)
        assertEquals(1f, clip.effectResolvedAt(3000).effectBlend, 0.001f)
        // No keyframes: the static opacity is kept.
        assertEquals(1f, MediaClip(uri = "u", type = ClipMediaType.VIDEO).effectResolvedAt(1000).effectBlend, 0.001f)
    }

    @Test
    fun detailOpacityKeyframesInterpolateAndAutoKey() {
        val detail = DetailRegion(
            startMs = 1000, endMs = 5000, opacity = 1f,
            keyframes = listOf(
                DetailKeyframe(timeMs = 0, opacity = 0f),
                DetailKeyframe(timeMs = 2000, opacity = 1f)
            )
        )
        assertEquals(0f, detail.opacityAt(1000), 0.001f)
        assertEquals(0.5f, detail.opacityAt(2000), 0.001f)
        assertEquals(1f, detail.opacityAt(4000), 0.001f)
        // Editing opacity on a keyframe writes that keyframe.
        val edited = detail.withOpacityEdit(0.25f, playheadMs = 1000)
        assertEquals(0.25f, edited.opacityAt(1000), 0.001f)
        assertEquals(2, edited.keyframes.size)
        // Editing between keyframes adds one there (auto-key).
        val added = detail.withOpacityEdit(0.75f, playheadMs = 2000)
        assertEquals(3, added.keyframes.size)
        assertEquals(0.75f, added.opacityAt(2000), 0.001f)
    }

    @Test
    fun reactionLabels() {
        assertEquals(
            listOf("All", "BEAT", "BASS", "LEVEL", "MID", "TREBLE"),
            MusicReaction.entries.map { it.label }
        )
    }
}
