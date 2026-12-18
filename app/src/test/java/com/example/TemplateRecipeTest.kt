package com.example

import com.example.model.AudioLayer
import com.example.model.BackgroundConfig
import com.example.model.BackgroundMode
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.EffectLayer
import com.example.model.VideoEffectPreset
import com.example.model.MediaClip
import com.example.model.PipLayer
import com.example.templates.TemplateRecipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateRecipeTest {

    private fun project() = EditorProject(
        name = "mine",
        clips = listOf(
            MediaClip(uri = "content://a", type = ClipMediaType.VIDEO, trimEndMs = 3000L),
            MediaClip(uri = "content://b", type = ClipMediaType.IMAGE, trimEndMs = 2000L)
        ),
        pipLayers = listOf(
            PipLayer(uri = "content://c", isVideo = true, startTimeMs = 500L, offsetX = 0.2f, scale = 0.3f, proxyUri = "file://p")
        ),
        audioLayers = listOf(AudioLayer(uri = "content://music")),
        isTemplateLocked = true
    )

    @Test
    fun recipeKeepsOverlaysButNoPersonalMedia() {
        val r = TemplateRecipe.fromProject(project())
        assertEquals(2, r.clips.size)
        assertEquals(1, r.pipLayers.size)
        assertEquals(3, TemplateRecipe.slotCount(r))
        assertTrue(r.clips.all { it.uri.isEmpty() })
        assertEquals("", r.pipLayers[0].uri)
        assertEquals(null, r.pipLayers[0].proxyUri)
        // overlay placement and timing survive
        assertEquals(500L, r.pipLayers[0].startTimeMs)
        assertEquals(0.2f, r.pipLayers[0].offsetX, 0f)
        assertEquals(0.3f, r.pipLayers[0].scale, 0f)
        // music: its settings are described, but no file reference is stored
        assertEquals(1, r.audioLayers.size)
        assertEquals("", r.audioLayers[0].uri)
        assertEquals(null, TemplateRecipe.audioIndexOf(r.audioLayers[0].uri))
        assertEquals(0, TemplateRecipe.audioIndexOf("tplaudio:0"))   // legacy templates only
        val slots = TemplateRecipe.slots(r)
        assertEquals(3, slots.size)
        assertEquals(listOf(false, false, true), slots.map { it.overlay })
        assertEquals(listOf(true, false, true), slots.map { it.video })
        assertFalse(r.isTemplateLocked)
    }

    @Test
    fun pictureBackgroundIsNotStoredAsAFileButBecomesBlur() {
        val p = project().copy(
            globalBackground = BackgroundConfig(mode = BackgroundMode.IMAGE, imageUri = "content://bg"),
            clips = project().clips.map { it.copy(background = BackgroundConfig(mode = BackgroundMode.BLUR, blurLevel = 3)) }
        )
        val r = TemplateRecipe.fromProject(p)
        assertEquals(BackgroundMode.BLUR, r.globalBackground.mode)
        assertEquals(null, r.globalBackground.imageUri)
        // blur / colour / gradient settings are kept exactly
        assertTrue(r.clips.all { it.background.mode == BackgroundMode.BLUR && it.background.blurLevel == 3 })
    }

    @Test
    fun recipeContainsNoFileReferenceAtAll() {
        val r = TemplateRecipe.fromProject(
            project().copy(clips = project().clips.map { it.copy(thumbnailUris = listOf("/t.jpg"), proxyUri = "/p.mp4") })
        )
        assertTrue(r.clips.all { it.uri.isEmpty() && it.thumbnailUris.isEmpty() && it.proxyUri == null })
        assertTrue(r.pipLayers.all { it.uri.isEmpty() && it.proxyUri == null })
        assertTrue(r.audioLayers.all { it.uri.isEmpty() && it.waveformSamples.isEmpty() })
        assertEquals(null, r.globalBackground.imageUri)
    }

    @Test
    fun effectsFollowTheirOverlayWhenIdsChange() {
        val layers = listOf(
            EffectLayer(effect = VideoEffectPreset.GLITCH, pipId = "old1"),
            EffectLayer(effect = VideoEffectPreset.GLITCH, objects = listOf("main", "old2")),
            EffectLayer(effect = VideoEffectPreset.GLITCH)
        )
        val out = TemplateRecipe.remapOverlayIds(layers, mapOf("old1" to "new1", "old2" to "new2"))
        assertEquals("new1", out[0].pipId)
        assertEquals(listOf("main", "new2"), out[1].objects)
        assertEquals(null, out[2].pipId)
    }

    @Test
    fun onlyACompleteExportMatchesTheProject() {
        val p = project()   // main layer: 3000 + 2000 ms, overlay ends before that
        assertTrue(TemplateRecipe.durationFitsProject(5000L, p))
        assertTrue(TemplateRecipe.durationFitsProject(5400L, p))
        assertFalse(TemplateRecipe.durationFitsProject(2000L, p))    // cut off
        assertFalse(TemplateRecipe.durationFitsProject(0L, p))
    }

    @Test
    fun editInfoSummaryLine() {
        val info = com.example.templates.TemplateEditInfo(
            counts = com.example.templates.TemplateCounts(clips = 3, overlays = 1, effects = 3, animations = 0, texts = 2)
        )
        assertEquals("1 overlay · 2 texts · 3 effects", info.summaryLine())
        assertTrue(com.example.templates.TemplateEditInfo().isEmpty)
        assertEquals("RGB Glitch", com.example.templates.TemplateEffectUse("GLITCH").label)
        assertEquals("SOMETHING_NEW", com.example.templates.TemplateEffectUse("SOMETHING_NEW").label)
    }

    @Test
    fun overlayAtTheCutStaysAtTheCutWhenClipLengthsChange() {
        // overlay starts exactly where clip 2 starts (3000 ms)
        val p = project().copy(pipLayers = listOf(PipLayer(uri = "content://c", isVideo = true, startTimeMs = 3000L)))
        val r = TemplateRecipe.fromProject(p)
        assertEquals(1, r.pipLayers[0].anchorClipIndex)
        assertEquals(0L, r.pipLayers[0].anchorOffsetMs)
        // the user's first clip ends up 1 s shorter -> the overlay follows the cut
        val shorter = r.copy(clips = r.clips.mapIndexed { i, c -> if (i == 0) c.copy(trimEndMs = 2000L) else c })
        assertEquals(2000L, TemplateRecipe.reanchor(shorter).pipLayers[0].startTimeMs)
    }
}

class TemplateFitTest {
    @org.junit.Test
    fun longVideoKeepsSlotLength() {
        val f = com.example.templates.TemplateFit.fit(true, 10_000L, 2_000L, 1f, 2_000L, false, 200L)
        org.junit.Assert.assertEquals(2_000L, f.trimEndMs)
        org.junit.Assert.assertEquals(1f, f.speed, 0f)
    }

    @org.junit.Test
    fun shortVideoIsSlowedToFillSlot() {
        val f = com.example.templates.TemplateFit.fit(true, 1_000L, 2_000L, 1f, 2_000L, false, 200L)
        org.junit.Assert.assertEquals(1_000L, f.trimEndMs)
        org.junit.Assert.assertEquals(0.5f, f.speed, 0.001f)
    }

    @org.junit.Test
    fun veryShortVideoNeverSlowerThanQuarterSpeed() {
        val f = com.example.templates.TemplateFit.fit(true, 300L, 6_000L, 1f, 6_000L, false, 200L)
        org.junit.Assert.assertEquals(0.25f, f.speed, 0f)
    }

    @org.junit.Test
    fun photoLastsAsLongAsSlot() {
        val f = com.example.templates.TemplateFit.fit(false, 0L, 1_300L, 1f, 1_300L, false, 200L)
        org.junit.Assert.assertEquals(1_300L, f.trimEndMs)
        org.junit.Assert.assertEquals(1f, f.speed, 0f)
    }
}
