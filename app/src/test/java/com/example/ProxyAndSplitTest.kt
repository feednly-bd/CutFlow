package com.example

import com.example.media.InspectedMedia
import com.example.media.ProxyMediaManager
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.MediaClip
import com.example.model.PipLayer
import com.example.model.ProxyLink
import com.example.model.SelectionTarget
import com.example.viewmodel.EditorTimelineHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProxyAndSplitTest {

    private fun media(w: Int, h: Int, bitrate: Int = 0, durationMs: Long = 10_000L, fps: Float = 30f) =
        InspectedMedia("v", durationMs, w, h, frameRate = fps, bitrate = bitrate)

    @Test
    fun proxyOnlyForHeavySources() {
        assertTrue(ProxyMediaManager.needsProxy(media(3840, 2160)))   // 4K 16:9
        assertTrue(ProxyMediaManager.needsProxy(media(2160, 3840)))   // 4K 9:16
        assertTrue(ProxyMediaManager.needsProxy(media(2880, 2880)))   // big 1:1
        assertTrue(ProxyMediaManager.needsProxy(media(1920, 1080, bitrate = 80_000_000)))
        assertFalse(ProxyMediaManager.needsProxy(media(1920, 1080)))
        assertFalse(ProxyMediaManager.needsProxy(media(1080, 1920)))
        assertFalse(ProxyMediaManager.needsProxy(media(1280, 720)))
        assertFalse(ProxyMediaManager.needsProxy(media(0, 0)))        // unknown size never triggers a proxy
        assertFalse(ProxyMediaManager.needsProxy(media(0, 0, durationMs = 600_000L)))
    }

    @Test
    fun longOrHighFrameRateSourcesGetAProxy() {
        // long files (keyframes seconds apart) are slow to scrub at any resolution
        assertTrue(ProxyMediaManager.needsProxy(media(720, 1600, durationMs = 132_000L)))
        assertTrue(ProxyMediaManager.needsProxy(media(1920, 1080, durationMs = 120_000L)))
        assertFalse(ProxyMediaManager.needsProxy(media(720, 1600, durationMs = 30_000L)))
        // 60 fps above 720p
        assertTrue(ProxyMediaManager.needsProxy(media(1920, 1080, fps = 60f)))
        assertFalse(ProxyMediaManager.needsProxy(media(1280, 720, fps = 60f)))
        // 25 Mbps 1080p
        assertTrue(ProxyMediaManager.needsProxy(media(1920, 1080, bitrate = 25_000_000)))
    }

    @Test
    fun proxySizeKeepsAspectRatioAndIsEven() {
        for ((w, h) in listOf(3840 to 2160, 2160 to 3840, 2880 to 2880, 4000 to 3000)) {
            val (pw, ph) = ProxyMediaManager.proxySize(w, h)
            assertEquals(0, pw % 2); assertEquals(0, ph % 2)
            assertEquals(w.toFloat() / h, pw.toFloat() / ph, 0.02f)
            assertEquals(720, minOf(pw, ph))
        }
        // never upscaled
        assertEquals(640 to 480, ProxyMediaManager.proxySize(640, 480))
    }

    @Test
    fun missingProxyFileFallsBackToOriginal() {
        val clip = MediaClip(uri = "file:///orig.mp4", type = ClipMediaType.VIDEO, proxyUri = "file:///does/not/exist.mp4")
        assertEquals("file:///orig.mp4", clip.playbackUri)
        val real = File.createTempFile("proxy", ".mp4").apply { writeBytes(byteArrayOf(1, 2, 3)); deleteOnExit() }
        val withProxy = clip.copy(proxyUri = "file://" + real.absolutePath)
        assertEquals("file://" + real.absolutePath, withProxy.playbackUri)
        // export source is always the original
        assertEquals("file:///orig.mp4", withProxy.activeUri)
        assertEquals("file:///orig.mp4", ProxyLink.resolve("file:///orig.mp4", null))
    }

    @Test
    fun splitIsFrameAccurateAndKeepsReferences() {
        val real = File.createTempFile("proxy", ".mp4").apply { writeBytes(byteArrayOf(1)); deleteOnExit() }
        val clip = MediaClip(
            id = "c1", uri = "file:///orig.mp4", type = ClipMediaType.VIDEO,
            sourceDurationMs = 10_000L, trimStartMs = 1000L, trimEndMs = 9000L,
            sourceFps = 24f, scale = 1.7f, offsetX = 0.2f, proxyUri = "file://" + real.absolutePath
        )
        val out = EditorTimelineHelpers.splitClipAt(
            EditorProject(clips = listOf(clip)), SelectionTarget.MainClip("c1", true), playheadMs = 3010L
        )
        assertEquals(2, out.clips.size)
        val (a, b) = out.clips
        // boundary lies on a 24 fps frame (multiple of 41.666 ms) and both halves share it
        assertEquals(a.trimEndMs, b.trimStartMs)
        val frames = a.trimEndMs / (1000.0 / 24.0)
        assertEquals(Math.round(frames).toDouble(), frames, 0.01)
        assertEquals(1000L, a.trimStartMs); assertEquals(9000L, b.trimEndMs)
        // total duration unchanged, media + proxy + transform preserved, first half keeps its id
        assertEquals(clip.timelineDurationMs, a.timelineDurationMs + b.timelineDurationMs)
        assertEquals("c1", a.id); assertNotEquals(a.id, b.id)
        listOf(a, b).forEach {
            assertEquals(clip.uri, it.uri); assertEquals(clip.proxyUri, it.proxyUri)
            assertEquals(1.7f, it.scale, 0f); assertEquals(0.2f, it.offsetX, 0f)
        }
    }

    @Test
    fun splitWithUnknownFpsIsMillisecondExact() {
        val clip = MediaClip(id = "c", uri = "file:///o.mp4", type = ClipMediaType.VIDEO, sourceDurationMs = 6000L, trimEndMs = 6000L)
        val out = EditorTimelineHelpers.splitClipAt(
            EditorProject(clips = listOf(clip)), SelectionTarget.MainClip("c", true), playheadMs = 2517L
        )
        assertEquals(2517L, out.clips[0].trimEndMs)
    }

    @Test
    fun pipSplitStaysContiguous() {
        val pip = PipLayer(id = "p", uri = "file:///o.mp4", isVideo = true, startTimeMs = 1000L, sourceDurationMs = 8000L,
            trimEndMs = 8000L, sourceFps = 30f)
        val out = EditorTimelineHelpers.splitClipAt(
            EditorProject(pipLayers = listOf(pip)), SelectionTarget.Pip("p", true), playheadMs = 4000L
        )
        val (a, b) = out.pipLayers
        assertEquals(a.endTimeMs, b.startTimeMs)
        assertEquals(pip.timelineDurationMs, a.timelineDurationMs + b.timelineDurationMs)
    }
}
