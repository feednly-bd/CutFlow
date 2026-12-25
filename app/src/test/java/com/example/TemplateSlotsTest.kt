package com.example

import com.example.model.BackgroundConfig
import com.example.model.BackgroundMode
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.MediaClip
import com.example.model.PipBlend
import com.example.model.PipLayer
import com.example.model.StickerLayer
import com.example.templates.PendingTemplateFile
import com.example.templates.PreparedTemplate
import com.example.templates.TemplateAsset
import com.example.templates.TemplateFile
import com.example.templates.TemplateRecipe
import com.example.templates.TemplateSlot
import com.example.templates.TemplateSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Add Media Slots: automatic Enabled / Disabled, manual choice, and what is stored for a Disabled clip. */
class TemplateSlotsTest {

    private fun project() = EditorProject(
        name = "mine",
        clips = listOf(
            MediaClip(uri = "content://main1", type = ClipMediaType.VIDEO, trimEndMs = 3000L),
            MediaClip(uri = "content://main2", type = ClipMediaType.IMAGE, trimEndMs = 2000L)
        ),
        pipLayers = listOf(
            PipLayer(uri = "content://plain", isVideo = true, startTimeMs = 500L),
            PipLayer(uri = "content://leak", isVideo = true, startTimeMs = 1000L, blendMode = PipBlend.SCREEN)
        ),
        stickerLayers = listOf(
            StickerLayer(stickerId = "s1", glyph = "x", label = "x", imagePath = "/data/files/sticker1.png"),
            StickerLayer(stickerId = "s2", glyph = "y", label = "y")
        )
    )

    @Test
    fun blendOverlaysAreDisabledAutomatically() {
        // main clips + overlays, in fill order: only the overlay with a Blend effect starts Disabled
        assertEquals(listOf(true, true, true, false), TemplateRecipe.autoEnabled(project()))
    }

    @Test
    fun withoutAChoiceEverySlotStaysEnabledAndNothingIsStored() {
        val r = TemplateRecipe.fromProject(project())
        assertTrue(r.clips.all { it.uri.isEmpty() && !it.templateLocked })
        assertTrue(r.pipLayers.all { it.uri.isEmpty() && !it.templateLocked })
        assertTrue(TemplateRecipe.slots(r).none { it.locked })
        assertEquals(4, TemplateRecipe.userSlotCount(r))
    }

    @Test
    fun aDisabledSlotKeepsItsFileInsideTheTemplateAndOnlyEnabledOnesAreFilledByUsers() {
        val assets = ArrayList<TemplateAsset>()
        val r = TemplateRecipe.fromProject(project(), TemplateRecipe.autoEnabled(project()), assets)

        // the Disabled overlay is stored and referenced, the Enabled ones are empty
        assertEquals("content://leak", assets.first { TemplateRecipe.assetRef(it.index) == r.pipLayers[1].uri }.source)
        assertTrue(r.pipLayers[1].templateLocked)
        assertEquals("", r.pipLayers[0].uri)
        assertTrue(r.clips.all { it.uri.isEmpty() })

        val slots = TemplateRecipe.slots(r)
        assertEquals(listOf(false, false, false, true), slots.map { it.locked })
        assertEquals(3, TemplateRecipe.userSlotCount(r))

        // the sticker picture is stored too (it used to be dropped)
        assertEquals(TemplateRecipe.assetRef(assets.first { it.source == "/data/files/sticker1.png" }.index), r.stickerLayers[0].imagePath)
        assertNull(r.stickerLayers[1].imagePath)
    }

    @Test
    fun theCreatorCanDisableAnyClipByHandIncludingMainClips() {
        val assets = ArrayList<TemplateAsset>()
        val r = TemplateRecipe.fromProject(project(), listOf(false, true, true, true), assets)
        assertTrue(r.clips[0].templateLocked)
        assertEquals("content://main1", assets.first { TemplateRecipe.assetRef(it.index) == r.clips[0].uri }.source)
        assertFalse(r.clips[1].templateLocked)
        assertEquals(3, TemplateRecipe.userSlotCount(r))
    }

    @Test
    fun theSameFileIsStoredOnlyOnce() {
        val p = project().copy(
            clips = listOf(MediaClip(uri = "content://same", type = ClipMediaType.VIDEO, trimEndMs = 3000L)),
            pipLayers = listOf(PipLayer(uri = "content://same", isVideo = true)),
            stickerLayers = emptyList()
        )
        val assets = ArrayList<TemplateAsset>()
        val r = TemplateRecipe.fromProject(p, listOf(false, false), assets)
        assertEquals(1, assets.size)
        assertEquals(r.clips[0].uri, r.pipLayers[0].uri)
    }

    @Test
    fun aPictureBackgroundIsStoredInsteadOfBeingReplacedByBlur() {
        val bg = BackgroundConfig(mode = BackgroundMode.IMAGE, imageUri = "file:///bg.jpg")
        val assets = ArrayList<TemplateAsset>()
        val r = TemplateRecipe.fromProject(project().copy(globalBackground = bg, stickerLayers = emptyList()), null, assets)
        assertEquals(BackgroundMode.IMAGE, r.globalBackground.mode)
        assertEquals(1, assets.size)
        assertEquals("file:///bg.jpg", assets[0].source)
        assertEquals(TemplateRecipe.assetRef(0), r.globalBackground.imageUri)
        // without storing, the old behaviour stays: a blurred background, no file
        val old = TemplateRecipe.fromProject(project().copy(globalBackground = bg))
        assertEquals(BackgroundMode.BLUR, old.globalBackground.mode)
        assertNull(old.globalBackground.imageUri)
    }

    @Test
    fun theLockedFlagSurvivesTheTemplateFile() {
        val assets = ArrayList<TemplateAsset>()
        val r = TemplateRecipe.fromProject(project(), TemplateRecipe.autoEnabled(project()), assets)
        val back = TemplateFile.decode(TemplateFile.encode(r, TemplateRecipe.slots(r)))
        assertEquals(listOf(false, false, false, true), back.slots.map { it.locked })
        assertTrue(back.recipe.pipLayers[1].templateLocked)
        assertEquals(r.pipLayers[1].uri, back.recipe.pipLayers[1].uri)
        // an old file without the flag reads as "all Enabled"
        assertFalse(TemplateSlot(1000L).locked)
    }

    @Test
    fun usersOnlyFillEnabledSlots() {
        val r = TemplateRecipe.fromProject(project(), listOf(true, false, true, false), ArrayList())
        val slots = TemplateRecipe.slots(r)
        val item = TemplateSummary(id = "t", title = "t", videoUrl = "u")
        val prepared = PreparedTemplate(item, r, slots)
        assertEquals(2, prepared.userSlots.size)
        assertEquals(listOf(0, 2), prepared.userSlotIndexes)
    }

    @Test
    fun pendingStateIsReadyOnlyWithAProjectAndNoError() {
        assertFalse(PendingTemplateFile(building = true).ready)
        assertFalse(PendingTemplateFile(building = false, error = "x").ready)
        assertTrue(PendingTemplateFile(building = false, project = project()).ready)
    }
}
