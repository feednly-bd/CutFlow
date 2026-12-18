package com.example

import com.example.model.*
import com.example.ui.editor.ToolbarMode
import com.example.ui.editor.toolbarBackTarget
import com.example.ui.editor.toolbarModeFor
import org.junit.Assert.*
import org.junit.Test

class ToolbarSectionTest {
    private val clip = SelectionTarget.MainClip("c1", isVideo = true)

    @Test
    fun rootShowsPickerUntilASectionIsOpened() {
        assertEquals(ToolbarMode.Root, toolbarModeFor(SelectionTarget.None, null))
        assertEquals(ToolbarMode.Section(ToolbarSection.AUDIO), toolbarModeFor(SelectionTarget.None, ToolbarSection.AUDIO))
    }

    @Test
    fun selectedLayerShowsOnlyItsOwnTools() {
        assertEquals(ToolbarMode.Layer(clip), toolbarModeFor(clip, ToolbarSection.MAIN))
    }

    @Test
    fun effectAndFilterKeepTheirOwnToolbarWhileAClipIsSelected() {
        assertEquals(ToolbarMode.Section(ToolbarSection.EFFECT), toolbarModeFor(clip, ToolbarSection.EFFECT))
        assertEquals(ToolbarMode.Section(ToolbarSection.FILTER), toolbarModeFor(clip, ToolbarSection.FILTER))
    }

    @Test
    fun sectionToolsAreIsolatedPerTimeline() {
        assertEquals(listOf(EditorTool.EFFECT), ToolbarSection.EFFECT.tools)
        assertEquals(listOf(EditorTool.FILTER, EditorTool.ENHANCE), ToolbarSection.FILTER.tools)
        // No section borrows another section's tools.
        assertFalse(ToolbarSection.EFFECT.tools.contains(EditorTool.FILTER))
        assertFalse(ToolbarSection.FILTER.tools.contains(EditorTool.EFFECT))
        assertFalse(ToolbarSection.MAIN.tools.contains(EditorTool.AUDIO))
        // Each toolbar is its own: Edit / Overlay / Text / Stickers have no section tools, Audio has exactly three.
        assertTrue(ToolbarSection.MAIN.tools.isEmpty())
        assertTrue(ToolbarSection.OVERLAY.tools.isEmpty())
        assertTrue(ToolbarSection.TEXT.tools.isEmpty())
        assertTrue(ToolbarSection.STICKER.tools.isEmpty())
        assertEquals(
            listOf(EditorTool.EXTRACT_AUDIO, EditorTool.SOUNDS, EditorTool.RECORD),
            ToolbarSection.AUDIO.tools
        )
    }

    @Test
    fun backGoesLayerToSectionToRoot() {
        assertEquals(SelectionTarget.None to ToolbarSection.MAIN, toolbarBackTarget(clip, ToolbarSection.MAIN))
        assertEquals(SelectionTarget.None to null, toolbarBackTarget(SelectionTarget.None, ToolbarSection.MAIN))
        assertEquals(SelectionTarget.None to null, toolbarBackTarget(clip, ToolbarSection.FILTER))
    }
}
