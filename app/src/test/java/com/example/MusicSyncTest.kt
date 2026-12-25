package com.example

import com.example.model.AudioLayer
import com.example.model.BuiltinVisualizers
import com.example.model.ClipMediaType
import com.example.model.CustomEffects
import com.example.model.EffectShader
import com.example.model.VisualizerReactions
import com.example.model.EditorProject
import com.example.model.MediaClip
import com.example.model.musicSourceAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSyncTest {

    @Test fun builtinVisualizersAreSafeShaders() {
        BuiltinVisualizers.all.forEach { viz ->
            assertTrue(viz.title, CustomEffects.isSafe(viz.glsl, viz.entry))
        }
        assertTrue(BuiltinVisualizers.all.size >= 4)
    }

    @Test fun visualizerReactionButtonsAreInSerialOrder() {
        assertEquals(
            listOf("BEAT", "BASS", "LEVEL", "MID", "TREBLE"),
            VisualizerReactions.map { it.label }
        )
    }

    @Test fun musicSyncTurnsTheDefaultAnimationCompletelyOff() {
        // Preview (AGSL) and export (GLSL) run the same core: with Music Sync on the
        // clock must not advance with uTime, and silence must gate the effect out.
        listOf(EffectShader.AGSL, EffectShader.GL_FRAGMENT).forEach { shader ->
            assertTrue(shader.contains("t = rv * 1.5 * uSpeed;"))
            assertTrue(shader.contains("musicGate = clamp(max(rv * 1.6, uLevel * 1.2), 0.0, 1.0);"))
            assertTrue(shader.contains("clamp(uBlend, 0.0, 1.0) * musicGate"))
            assertFalse(shader.contains("t += rv"))
        }
    }

    @Test fun musicLayerWinsOverClipSound() {
        val project = EditorProject(
            clips = listOf(
                MediaClip(uri = "file:///video.mp4", type = ClipMediaType.VIDEO, trimEndMs = 10_000)
            ),
            audioLayers = listOf(
                AudioLayer(uri = "file:///song.mp3", startTimeMs = 2_000, trimStartMs = 5_000, trimEndMs = 13_000)
            )
        )
        val atMusic = project.musicSourceAt(4_000)!!
        assertEquals("file:///song.mp3", atMusic.uri)
        assertEquals(7_000L, atMusic.sourceMsAt(4_000))
        val atClip = project.musicSourceAt(1_000)!!
        assertEquals("file:///video.mp4", atClip.uri)
    }
}
