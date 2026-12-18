package com.example

import com.example.model.AudioFade
import com.example.model.AudioLayer
import com.example.model.EditorTool
import com.example.model.LayerType
import com.example.model.fadeGainAt
import com.example.model.withFades
import com.example.model.withTrim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFadeTest {
    private fun layer(src: Long = 8000L) = AudioLayer(
        uri = "file:///a.m4a", sourceDurationMs = src, trimStartMs = 0L, trimEndMs = src
    )

    @Test
    fun editToolIsFirstOnAnAudioLayer() {
        assertEquals(EditorTool.EDIT_AUDIO, EditorTool.toolsFor(LayerType.AUDIO).first())
        assertEquals("Edit", EditorTool.EDIT_AUDIO.label)
        assertTrue(EditorTool.EDIT_AUDIO !in EditorTool.toolsFor(LayerType.VIDEO))
    }

    @Test
    fun newLayersStartWithoutFades() {
        val l = layer()
        assertEquals(0L, l.fadeInMs)
        assertEquals(0L, l.fadeOutMs)
        assertEquals(1f, l.fadeGainAt(0L), 0.0001f)
    }

    @Test
    fun gainRampsLinearlyInAndOut() {
        assertEquals(0f, AudioFade.gain(0, 8000, 4000, 4000), 0.001f)
        assertEquals(0.5f, AudioFade.gain(2000, 8000, 4000, 4000), 0.001f)
        assertEquals(1f, AudioFade.gain(4000, 8000, 4000, 4000), 0.001f)
        assertEquals(0.5f, AudioFade.gain(6000, 8000, 4000, 4000), 0.001f)
        assertEquals(0f, AudioFade.gain(8000, 8000, 4000, 4000), 0.001f)
        assertEquals(1f, AudioFade.gain(1000, 8000, 0, 0), 0.001f)
    }

    @Test
    fun fadesNeverPassFourSecondsOrTheClipLength() {
        assertEquals(4000L to 0L, AudioFade.clamp(9000L, 0L, 20000L))
        // 6 s clip: raising fade in to 4 s leaves 2 s for fade out
        assertEquals(4000L to 2000L, AudioFade.clamp(4000L, 4000L, 6000L, changedIn = true))
        // raising fade out instead shrinks fade in
        assertEquals(2000L to 4000L, AudioFade.clamp(4000L, 4000L, 6000L, changedIn = false))
        assertEquals(1000L to 0L, layer(1000L).withFades(5000L, 3000L, true).let { it.fadeInMs to it.fadeOutMs })
    }

    @Test
    fun trimmingKeepsTheRangeValidAndShrinksFades() {
        val l = layer().withFades(4000L, 4000L, true)
        val t = l.withTrim(0L, 3000L)
        assertEquals(3000L, t.timelineDurationMs)
        assertTrue(t.fadeInMs + t.fadeOutMs <= 3000L)
        // never shorter than 300 ms, never outside the file
        val tiny = l.withTrim(7900L, 7950L)
        assertEquals(AudioFade.MIN_TRIM_MS, tiny.trimEndMs - tiny.trimStartMs)
        assertTrue(tiny.trimEndMs <= 8000L)
        val over = l.withTrim(-500L, 99999L)
        assertEquals(0L, over.trimStartMs)
        assertEquals(8000L, over.trimEndMs)
    }

    @Test
    fun clockFormat() {
        assertEquals("0:01.3", AudioFade.clock(1300L))
        assertEquals("0:08.0", AudioFade.clock(8000L))
        assertEquals("1:05.5", AudioFade.clock(65500L))
        assertEquals("0:00.0", AudioFade.clock(-20L))
    }
}
