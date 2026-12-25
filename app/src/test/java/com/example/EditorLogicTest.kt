package com.example

import com.example.model.*
import com.example.viewmodel.EditorTimelineHelpers
import org.junit.Assert.*
import org.junit.Test

class EditorLogicTest {

    @Test
    fun mainClipToolbarKeepsRequestedOrder() {
        val requested = listOf(
            EditorTool.PRECUT,
            EditorTool.SPLIT, EditorTool.VOLUME, EditorTool.ANIMATION, EditorTool.EFFECT, EditorTool.DELETE,
            EditorTool.SPEED, EditorTool.CROP, EditorTool.DUPLICATE, EditorTool.REPLACE, EditorTool.PIP,
            EditorTool.ENHANCE, EditorTool.FILTER, EditorTool.OPACITY, EditorTool.TRANSFORM,
            EditorTool.AUTO_REFRAME, EditorTool.EXTRACT_AUDIO, EditorTool.ISOLATE_VOICE,
            EditorTool.REDUCE_NOISE, EditorTool.VOICE_EFFECT, EditorTool.VOICE_ENHANCE,
            EditorTool.FREEZE, EditorTool.REVERSE, EditorTool.MASK
        )
        assertEquals(requested, EditorTool.toolsFor(LayerType.VIDEO).take(requested.size))
        assertEquals(EditorTool.toolsFor(LayerType.VIDEO).size, EditorTool.toolsFor(LayerType.VIDEO).toSet().size)
    }

    @Test
    fun precutIsFirstAndOnlyOnceInVideoClipToolbar() {
        // Precut was removed from between Mute clip and Cover in the timeline's
        // left column; its only entry point is the first video-toolbar option.
        val videoTools = EditorTool.toolsFor(LayerType.VIDEO)
        assertEquals(EditorTool.PRECUT, videoTools.first())
        assertEquals(1, videoTools.count { it == EditorTool.PRECUT })
        // Cover stays out of the clip toolbar (it remains beside Mute clip).
        assertFalse(videoTools.contains(EditorTool.COVER))
    }

    @Test
    fun all29MandatoryToolsAreMappedAppropriatelyByLayer() {
        val allDisplayed = LayerType.entries.flatMap { EditorTool.toolsFor(it) }.toSet() +
            EditorTool.toolsFor(null).toSet()

        val mandatoryNames = listOf(
            EditorTool.CANVAS, EditorTool.AUDIO, EditorTool.STICKER, EditorTool.TEXT,
            EditorTool.EFFECT, EditorTool.FILTER, EditorTool.PIP, EditorTool.PRECUT,
            EditorTool.SPLIT, EditorTool.DELETE, EditorTool.VOLUME, EditorTool.BACKGROUND,
            EditorTool.SPEED, EditorTool.ANIMATION, EditorTool.VOICE_ENHANCE, EditorTool.CROP,
            EditorTool.SWITCH, EditorTool.ENHANCE, EditorTool.STABILIZER, EditorTool.CUTOUT,
            EditorTool.MASK, EditorTool.OPACITY, EditorTool.REPLACE, EditorTool.VOICE_EFFECT,
            EditorTool.DUPLICATE, EditorTool.ROTATE, EditorTool.FREEZE, EditorTool.CAPTURE,
            EditorTool.REVERSE, EditorTool.TRANSFORM, EditorTool.AUTO_REFRAME,
            EditorTool.EXTRACT_AUDIO, EditorTool.ISOLATE_VOICE, EditorTool.REDUCE_NOISE
        )
        assertTrue(allDisplayed.containsAll(mandatoryNames))

        // Verify Audio layer does NOT expose visual tools
        val audioTools = EditorTool.toolsFor(LayerType.AUDIO)
        assertFalse(audioTools.contains(EditorTool.CROP))
        assertFalse(audioTools.contains(EditorTool.FILTER))
        assertFalse(audioTools.contains(EditorTool.MASK))
        assertTrue(audioTools.contains(EditorTool.VOICE_ENHANCE))
        assertTrue(audioTools.contains(EditorTool.VOICE_EFFECT))

        // Verify Image layer does NOT expose video/audio-only tools
        val imageTools = EditorTool.toolsFor(LayerType.IMAGE)
        assertFalse(imageTools.contains(EditorTool.VOLUME))
        assertFalse(imageTools.contains(EditorTool.REVERSE))
        assertFalse(imageTools.contains(EditorTool.STABILIZER))
        assertFalse(imageTools.contains(EditorTool.FREEZE))

        // Verify Text layer only exposes text-relevant tools
        val textTools = EditorTool.toolsFor(LayerType.TEXT)
        assertFalse(textTools.contains(EditorTool.CROP))
        assertFalse(textTools.contains(EditorTool.STABILIZER))
        assertTrue(textTools.contains(EditorTool.EDIT_TEXT))
    }

    @Test
    fun splitDuplicateAndDeleteWorkAcrossLayers() {
        val clip = MediaClip(
            id = "c1",
            uri = "file:///sample.mp4",
            type = ClipMediaType.VIDEO,
            sourceDurationMs = 6000L,
            trimStartMs = 0L,
            trimEndMs = 6000L
        )
        val project = EditorProject(clips = listOf(clip))

        val splitProject = EditorTimelineHelpers.splitClipAt(
            project,
            SelectionTarget.MainClip("c1", true),
            playheadMs = 2500L
        )
        assertEquals(2, splitProject.clips.size)
        assertEquals(2500L, splitProject.clips[0].timelineDurationMs)
        assertEquals(3500L, splitProject.clips[1].timelineDurationMs)

        val dupProject = EditorTimelineHelpers.duplicateTarget(
            splitProject,
            SelectionTarget.MainClip(splitProject.clips[0].id, true)
        )
        assertEquals(3, dupProject.clips.size)

        val delProject = EditorTimelineHelpers.deleteTarget(
            dupProject,
            SelectionTarget.MainClip(dupProject.clips[0].id, true)
        )
        assertEquals(2, delProject.clips.size)
    }
}

class KeyframeAndTrackTest {

    @Test
    fun keyframesInterpolateLinearlyAndHoldAtTheEnds() {
        val a = LayerTransform(offsetX = 0f, scale = 1f, opacity = 1f)
        val b = LayerTransform(offsetX = 0.4f, scale = 2f, opacity = 0f)
        val kfs = listOf(Keyframe(timeMs = 1000L, transform = a), Keyframe(timeMs = 3000L, transform = b))
        val base = LayerTransform(offsetX = 9f)

        assertEquals(a, KeyframeEngine.resolve(base, kfs, 0L))
        assertEquals(b, KeyframeEngine.resolve(base, kfs, 5000L))
        val mid = KeyframeEngine.resolve(base, kfs, 2000L)
        assertEquals(0.2f, mid.offsetX, 0.001f)
        assertEquals(1.5f, mid.scale, 0.001f)
        assertEquals(0.5f, mid.opacity, 0.001f)
        // No keyframes -> the static transform is used
        assertEquals(base, KeyframeEngine.resolve(base, emptyList(), 1234L))
    }

    @Test
    fun upsertReplacesNearbyKeyframeInsteadOfDuplicating() {
        val t1 = LayerTransform(scale = 1f)
        val t2 = LayerTransform(scale = 2f)
        var list = KeyframeEngine.upsert(emptyList(), 1000L, t1)
        list = KeyframeEngine.upsert(list, 1020L, t2)
        assertEquals(1, list.size)
        assertEquals(2f, list.first().transform.scale, 0.001f)
        list = KeyframeEngine.upsert(list, 2500L, t1)
        assertEquals(listOf(1000L, 2500L), list.map { it.timeMs })
    }

    @Test
    fun splittingALayerKeepsAnimationContinuous() {
        val kfs = listOf(
            Keyframe(timeMs = 0L, transform = LayerTransform(offsetX = 0f)),
            Keyframe(timeMs = 4000L, transform = LayerTransform(offsetX = 0.4f))
        )
        val (first, second) = KeyframeEngine.split(LayerTransform(), kfs, 2000L)
        assertEquals(0.2f, first.last().transform.offsetX, 0.001f)
        assertEquals(2000L, first.last().timeMs)
        assertEquals(0L, second.first().timeMs)
        assertEquals(0.2f, second.first().transform.offsetX, 0.001f)
        assertEquals(2000L, second.last().timeMs)
    }

    @Test
    fun splitAndAdaptersWorkOnTextLayers() {
        val layer = TextLayer(
            id = "t1", startTimeMs = 1000L, durationMs = 4000L,
            keyframes = listOf(
                Keyframe(timeMs = 0L, transform = LayerTransform(scale = 1f)),
                Keyframe(timeMs = 4000L, transform = LayerTransform(scale = 3f))
            )
        )
        assertEquals(2f, layer.resolvedTransform(2000L).scale, 0.001f)
        val project = EditorProject(textLayers = listOf(layer))
        val result = com.example.viewmodel.EditorTimelineHelpers.splitClipAt(
            project, SelectionTarget.Text("t1"), 3000L
        )
        assertEquals(2, result.textLayers.size)
        assertEquals(2f, result.textLayers[0].keyframes.last().transform.scale, 0.001f)
        assertEquals(2f, result.textLayers[1].keyframes.first().transform.scale, 0.001f)
    }

    @Test
    fun trackOrderIsAlwaysAFullPermutation() {
        assertEquals(TrackLane.defaultOrder, TrackLane.normalize(emptyList()))
        val normalized = TrackLane.normalize(listOf(TrackLane.TEXT, TrackLane.TEXT, TrackLane.MAIN))
        assertEquals(TrackLane.entries.size, normalized.size)
        assertEquals(TrackLane.TEXT, normalized.first())
        assertEquals(TrackLane.entries.toSet(), normalized.toSet())
    }

    @Test
    fun keyframeIsNeverInTheLayerToolbar() {
        LayerType.entries.forEach {
            assertFalse(EditorTool.toolsFor(it).contains(EditorTool.KEYFRAME))
        }
    }
}

class TimelineSectionAndKeyframeTest {

    @Test
    fun everySectionShowsExactlyItsOwnLane() {
        assertEquals(TrackLane.MAIN, TimelineSection.VIDEO.lane)
        assertEquals(TrackLane.PIP, TimelineSection.OVERLAY.lane)
        assertEquals(TrackLane.AUDIO, TimelineSection.AUDIO.lane)
        assertEquals(TrackLane.TEXT, TimelineSection.TEXT.lane)
        assertEquals(TrackLane.TEXT, TimelineSection.STICKER.lane)
        assertEquals(TrackLane.EFFECT, TimelineSection.EFFECT.lane)
    }

    @Test
    fun pickingALayerOnTheCanvasJumpsToItsSection() {
        assertNull(TimelineSection.forSelection(SelectionTarget.None))
        assertEquals(TimelineSection.VIDEO, TimelineSection.forSelection(SelectionTarget.MainClip("a", true)))
        assertEquals(TimelineSection.OVERLAY, TimelineSection.forSelection(SelectionTarget.Pip("a", false)))
        assertEquals(TimelineSection.AUDIO, TimelineSection.forSelection(SelectionTarget.Audio("a")))
        assertEquals(TimelineSection.TEXT, TimelineSection.forSelection(SelectionTarget.Text("a")))
        assertEquals(TimelineSection.STICKER, TimelineSection.forSelection(SelectionTarget.Sticker("a")))
    }

    @Test
    fun keyframeUnderThePlayheadIsSelectedAndNeverDuplicated() {
        val t = LayerTransform(opacity = 0.5f)
        var list = KeyframeEngine.upsert(emptyList(), 1000L, t)
        // Same spot again -> still one keyframe (the existing one is updated)
        list = KeyframeEngine.upsert(list, 1010L, t.copy(opacity = 0.2f))
        assertEquals(1, list.size)
        assertEquals(0.2f, list.first().transform.opacity, 0.0001f)

        assertNotNull(KeyframeEngine.keyframeAt(list, 1005L))
        assertNull(KeyframeEngine.keyframeAt(list, 2000L))
        assertNull(KeyframeEngine.keyframeAt(emptyList(), 0L))
    }
}

class PlayheadLimitAndCropTest {
    private fun clip(id: String, ms: Long) = MediaClip(id = id, uri = "u", type = ClipMediaType.VIDEO, sourceDurationMs = ms, trimEndMs = ms)

    @Test
    fun playheadLimitIsTheMainLayerNotLongerOverlays() {
        val p = EditorProject(
            clips = listOf(clip("a", 2000L), clip("b", 3000L)),
            textLayers = listOf(TextLayer(text = "x", startTimeMs = 0L, durationMs = 9000L))
        )
        assertEquals(5000L, p.playheadLimitMs)
        assertEquals(9000L, p.totalDurationMs)
    }

    @Test
    fun mainClipKeyframesResolveAndStartIsComputed() {
        val p = EditorProject(clips = listOf(clip("a", 2000L), clip("b", 3000L)))
        assertEquals(2000L, p.mainClipStartMs("b"))
        val c = clip("b", 3000L).copy(keyframes = listOf(
            Keyframe(timeMs = 0L, transform = LayerTransform(opacity = 1f)),
            Keyframe(timeMs = 1000L, transform = LayerTransform(opacity = 0f))
        ))
        assertEquals(0.5f, c.resolvedTransform(500L).opacity, 0.001f)
        assertNotNull(p.copy(clips = listOf(c)).overlayKeyframeInfo(SelectionTarget.MainClip("b", true)))
    }

    @Test
    fun cropRatiosCoverTheRequestedPresets() {
        assertEquals(listOf("Free", "Original", "1:1", "4:5", "9:16", "16:9", "4:3", "21:9"), CropRatio.entries.map { it.label })
        // Crop sizes and Canvas sizes are one shared list
        assertEquals(CropRatio.entries.filter { it.isSize }.map { it.label }.sorted(), AspectRatioPreset.entries.map { it.label }.sorted())
        assertNull(CropRatio.FREE.aspect)
        assertEquals(0.8f, CropRatio.R4_5.aspect!!, 0.0001f)
    }
}

class KeyframeVolumeSpeedTest {

    @Test
    fun volumeInterpolatesBetweenKeyframes() {
        val base = LayerTransform(volume = 1f, speed = 1f)
        val kfs = listOf(
            Keyframe(timeMs = 0L, transform = LayerTransform(volume = 0f, speed = 1f)),
            Keyframe(timeMs = 1000L, transform = LayerTransform(volume = 1f, speed = 1f))
        )
        assertEquals(0.5f, KeyframeEngine.resolve(base, kfs, 500L).volume, 0.001f)
        assertEquals(1f, KeyframeEngine.resolve(base, kfs, 5000L).volume, 0.001f)
    }

    @Test
    fun oldKeyframesWithoutVolumeOrSpeedUseTheLayerValues() {
        val base = LayerTransform(volume = 0.6f, speed = 2f)
        val kfs = listOf(Keyframe(timeMs = 0L, transform = LayerTransform(opacity = 0.5f)))
        val r = KeyframeEngine.resolve(base, kfs, 100L)
        assertEquals(0.6f, r.volume, 0.001f)
        assertEquals(2f, r.speed, 0.001f)
    }

    @Test
    fun speedRampMapsTimelineTimeToSourceTime() {
        val base = LayerTransform(volume = 1f, speed = 1f)
        val kfs = listOf(
            Keyframe(timeMs = 0L, transform = LayerTransform(volume = 1f, speed = 1f)),
            Keyframe(timeMs = 2000L, transform = LayerTransform(volume = 1f, speed = 3f))
        )
        // 0..2000 ms ramps 1x -> 3x (average 2x = 4000 ms of source), afterwards 3x.
        assertEquals(4000L, KeyframeEngine.mediaOffsetMs(base, kfs, 2000L))
        assertEquals(7000L, KeyframeEngine.mediaOffsetMs(base, kfs, 3000L))
        assertEquals(2666L, KeyframeEngine.durationForSpanMs(base, kfs, 6000L))
        // No keyframes: plain speed.
        assertEquals(3000L, KeyframeEngine.mediaOffsetMs(LayerTransform(speed = 2f), emptyList(), 1500L))
        assertEquals(2500L, KeyframeEngine.durationForSpanMs(LayerTransform(speed = 2f), emptyList(), 5000L))
    }

    @Test
    fun overlayVideoKeepsItsFullLengthAndNeverRepeats() {
        val pip = PipLayer(uri = "x", isVideo = true, sourceDurationMs = 20_000L, trimEndMs = 20_000L)
        assertEquals(20_000L, pip.timelineDurationMs)
        assertEquals(1, pip.copyCount)
    }
}

class ZoomRangeTest {
    @Test
    fun zoomStaysBetweenZeroAndTenTimesAndCanRecoverFromZero() {
        assertEquals(ZoomRange.MAX, ZoomRange.apply(40f, 5f), 0.0001f)
        assertEquals(0f, ZoomRange.apply(0.05f, 0.01f), 0.0001f)
        assertTrue(ZoomRange.apply(0f, 2f) > 0f)
        assertEquals(2f, ZoomRange.apply(1f, 2f), 0.0001f)
    }

    @Test
    fun switchMovesClipToOverlayAndBack() {
        val a = com.example.model.MediaClip(id = "a", uri = "a", type = com.example.model.ClipMediaType.VIDEO)
        val b = a.copy(id = "b", uri = "b", scale = 1.2f, offsetX = 0.1f)
        val start = com.example.model.EditorProject(clips = listOf(a, b))

        val over = com.example.model.ClipSwitch.toOverlay(start, "b", 0.5625f)
        assertEquals(listOf("a"), over.clips.map { it.id })
        assertEquals("b", over.pipLayers.single().id)
        assertEquals(a.timelineDurationMs, over.pipLayers.single().startTimeMs)

        val back = com.example.model.ClipSwitch.toMain(over, "b", 0.5625f, emptyList())
        assertTrue(back.pipLayers.isEmpty())
        assertEquals(listOf("a", "b"), back.clips.map { it.id })
        assertEquals(1.2f, back.clips[1].scale, 0.001f)
        assertEquals(0.1f, back.clips[1].offsetX, 0.001f)
    }

    @Test
    fun playheadCanBeParkedPastTheMainLayer() {
        val clip = com.example.model.MediaClip(uri = "a", type = com.example.model.ClipMediaType.VIDEO)
        val audio = com.example.model.AudioLayer(uri = "m", startTimeMs = 6000L)
        val p = com.example.model.EditorProject(clips = listOf(clip), audioLayers = listOf(audio))
        assertEquals(clip.timelineDurationMs, p.playheadLimitMs)
        assertEquals(audio.endTimeMs, p.seekLimitMs)
    }

    @Test
    fun effectItemPastTheEndDoesNotExtendPlayback() {
        // Main tail split off and deleted: main is 14 s, but an effect item that
        // covered the whole video is still timed to the old 22 s end. Playback and
        // seeking must stop at 14 s (the timeline's real end), not run on to 22 s
        // over a black preview with the playhead stuck at the end of the tracks.
        val clip = com.example.model.MediaClip(
            uri = "a", type = com.example.model.ClipMediaType.VIDEO,
            trimStartMs = 0L, trimEndMs = 14_000L
        )
        val effect = com.example.model.EffectLayer(startMs = 0L, endMs = 22_000L)
        val p = com.example.model.EditorProject(clips = listOf(clip), effectLayers = listOf(effect))
        assertEquals(14_000L, p.mainTrackDurationMs)
        assertEquals(14_000L, p.totalDurationMs)
        assertEquals(14_000L, p.playbackEndMs)
        assertEquals(14_000L, p.seekLimitMs)
        // Real content past the main layer still extends playback (audio here),
        // and the effect item then simply runs inside that span.
        val audio = com.example.model.AudioLayer(uri = "m", startTimeMs = 0L, trimEndMs = 22_000L)
        val withAudio = p.copy(audioLayers = listOf(audio))
        assertEquals(22_000L, withAudio.playbackEndMs)
        assertEquals(22_000L, withAudio.seekLimitMs)
    }

    @Test
    fun copyAndDuplicateKeepTheCanvasPlace() {
        val pip = com.example.model.PipLayer(id = "a", uri = "a", isVideo = true, offsetX = 0.2f, offsetY = -0.1f)
        val p = com.example.model.EditorProject(pipLayers = listOf(pip))
        val target = SelectionTarget.Pip("a", true)

        val copy = com.example.model.LayerCopy.copy(p, target, "b").pipLayers.first { it.id == "b" }
        assertEquals(pip.startTimeMs, copy.startTimeMs)
        assertEquals(1, copy.trackIndex)

        val dup = com.example.viewmodel.EditorTimelineHelpers.duplicateTarget(p, target).pipLayers.last()
        listOf(copy, dup).forEach {
            assertEquals(0.2f, it.offsetX, 0.001f)
            assertEquals(-0.1f, it.offsetY, 0.001f)
        }
    }
}
