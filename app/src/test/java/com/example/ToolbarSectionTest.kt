package com.example

import com.example.model.*
import com.example.ui.editor.ToolbarMode
import com.example.ui.editor.toolbarBackTarget
import com.example.ui.editor.isEmptySectionToolbar
import com.example.ui.editor.effectiveWorkspace
import com.example.ui.editor.sectionAfterDeselect
import com.example.ui.editor.toolbarModeFor
import com.example.ui.editor.TOOLBAR_HEIGHT_DP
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
    fun deselectReturnsToRootFromEmptySectionToolbars() {
        // Tap outside the timeline with a main clip selected: selection clears AND
        // the toolbar returns to the root (previous) state — never an empty bar.
        assertEquals(null, sectionAfterDeselect(ToolbarSection.MAIN))
        assertEquals(null, sectionAfterDeselect(ToolbarSection.STICKER))
        assertEquals(ToolbarMode.Root, toolbarModeFor(SelectionTarget.None, sectionAfterDeselect(ToolbarSection.MAIN)))
        // Sections whose toolbar shows something stay open on deselect, as before.
        assertEquals(ToolbarSection.AUDIO, sectionAfterDeselect(ToolbarSection.AUDIO))
        assertEquals(ToolbarSection.OVERLAY, sectionAfterDeselect(ToolbarSection.OVERLAY))
        assertEquals(ToolbarSection.TEXT, sectionAfterDeselect(ToolbarSection.TEXT))
        assertEquals(ToolbarSection.EFFECT, sectionAfterDeselect(ToolbarSection.EFFECT))
        assertEquals(ToolbarSection.FILTER, sectionAfterDeselect(ToolbarSection.FILTER))
        assertEquals(null, sectionAfterDeselect(null))
    }

    @Test
    fun deselectDrawsRootWorkspaceInTheSameFrame() {
        // The state vars still say MAIN/STICKER for one frame after the tap
        // outside (they sync in a LaunchedEffect); what is DRAWN must already
        // be the root workspace, or the toolbar vanishes for that frame, the
        // timeline expands and the playhead jumps, then everything returns.
        val main = effectiveWorkspace(
            SelectionTarget.None, null, ToolbarSection.MAIN,
            inMainWorkspace = false, section = TimelineSection.VIDEO
        )
        assertEquals(null, main.openSection)
        assertTrue(main.inMainWorkspace)
        assertEquals(TimelineSection.VIDEO, main.section)
        assertEquals(ToolbarMode.Root, toolbarModeFor(SelectionTarget.None, main.openSection))
        assertFalse(isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, main.openSection)))

        val sticker = effectiveWorkspace(
            SelectionTarget.None, null, ToolbarSection.STICKER,
            inMainWorkspace = false, section = TimelineSection.STICKER
        )
        assertEquals(null, sticker.openSection)
        assertTrue(sticker.inMainWorkspace)
        assertEquals(TimelineSection.VIDEO, sticker.section)

        // A selected clip / effect item keeps its workspace exactly as before.
        val selected = effectiveWorkspace(
            clip, null, ToolbarSection.MAIN,
            inMainWorkspace = false, section = TimelineSection.VIDEO
        )
        assertEquals(ToolbarSection.MAIN, selected.openSection)
        assertFalse(selected.inMainWorkspace)
        val fx = effectiveWorkspace(
            SelectionTarget.None, "fx1", ToolbarSection.STICKER,
            inMainWorkspace = false, section = TimelineSection.STICKER
        )
        assertEquals(ToolbarSection.STICKER, fx.openSection)

        // Sections with a real toolbar stay open on deselect, unchanged.
        val audio = effectiveWorkspace(
            SelectionTarget.None, null, ToolbarSection.AUDIO,
            inMainWorkspace = false, section = TimelineSection.AUDIO
        )
        assertEquals(ToolbarSection.AUDIO, audio.openSection)
        assertFalse(audio.inMainWorkspace)
        assertEquals(TimelineSection.AUDIO, audio.section)
    }

    @Test
    fun deselectWorkspaceIsStableInEverySection() {
        // For every section, the workspace DRAWN in the deselect frame is
        // already final: Edit/Stickers land on root+main, every other section
        // stays exactly where it was. No intermediate frame may differ, or
        // the toolbar slot / timeline / playhead would jump for that frame.
        for (section in ToolbarSection.entries) {
            val drawn = effectiveWorkspace(
                SelectionTarget.None, null, section,
                inMainWorkspace = false, section = section.timeline
            )
            if (section == ToolbarSection.MAIN || section == ToolbarSection.STICKER) {
                assertEquals(null, drawn.openSection)
                assertTrue(drawn.inMainWorkspace)
                assertEquals(TimelineSection.VIDEO, drawn.section)
            } else {
                assertEquals(section, drawn.openSection)
                assertFalse(drawn.inMainWorkspace)
                assertEquals(section.timeline, drawn.section)
            }
            // Whatever is drawn, its toolbar has content or is the root: the
            // empty Edit/Stickers bar is never the drawn state after deselect.
            assertFalse(
                isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, drawn.openSection))
            )
        }
        // A selected Visualizer/Effect item keeps its own section/workspace.
        val viz = effectiveWorkspace(
            SelectionTarget.None, "viz1", ToolbarSection.VISUALIZER,
            inMainWorkspace = false, section = TimelineSection.VISUALIZER
        )
        assertEquals(ToolbarSection.VISUALIZER, viz.openSection)
        assertEquals(TimelineSection.VISUALIZER, viz.section)
    }

    @Test
    fun toolbarSlotHeightIsFixed() {
        // The slot never collapses: one fixed height in every mode, so the
        // timeline above it cannot expand/shrink on select/deselect.
        assertEquals(66, TOOLBAR_HEIGHT_DP)
    }

    @Test
    fun emptySectionToolbarIsRemovedCompletely() {
        // Edit / Stickers with nothing selected: the empty toolbar does not exist.
        assertTrue(isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, ToolbarSection.MAIN)))
        assertTrue(isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, ToolbarSection.STICKER)))
        // Every toolbar with actual content stays.
        assertFalse(isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, null)))
        assertFalse(isEmptySectionToolbar(toolbarModeFor(clip, ToolbarSection.MAIN)))
        assertFalse(isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, ToolbarSection.AUDIO)))
        assertFalse(isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, ToolbarSection.OVERLAY)))
        assertFalse(isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, ToolbarSection.TEXT)))
        assertFalse(isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, ToolbarSection.EFFECT)))
        assertFalse(isEmptySectionToolbar(toolbarModeFor(SelectionTarget.None, ToolbarSection.FILTER)))
    }

    @Test
    fun backGoesLayerToSectionToRoot() {
        // Main timeline: its section toolbar holds nothing but "<", so ONE back
        // click goes straight to the root (no empty-toolbar stop in between).
        assertEquals(SelectionTarget.None to null, toolbarBackTarget(clip, ToolbarSection.MAIN))
        assertEquals(SelectionTarget.None to null, toolbarBackTarget(SelectionTarget.None, ToolbarSection.MAIN))
        assertEquals(SelectionTarget.None to null, toolbarBackTarget(clip, ToolbarSection.FILTER))
        // Stickers section toolbar is empty too: straight to the root.
        val sticker = SelectionTarget.Sticker("s1")
        assertEquals(SelectionTarget.None to null, toolbarBackTarget(sticker, ToolbarSection.STICKER))
        // Sections whose toolbar shows something keep the two-level back:
        // layer -> section toolbar (Audio tools / Overlay & Text "+"), then root.
        val audio = SelectionTarget.Audio("a1")
        assertEquals(SelectionTarget.None to ToolbarSection.AUDIO, toolbarBackTarget(audio, ToolbarSection.AUDIO))
        assertEquals(SelectionTarget.None to null, toolbarBackTarget(SelectionTarget.None, ToolbarSection.AUDIO))
        val pip = SelectionTarget.Pip("p1", isVideo = true)
        assertEquals(SelectionTarget.None to ToolbarSection.OVERLAY, toolbarBackTarget(pip, ToolbarSection.OVERLAY))
        val text = SelectionTarget.Text("t1")
        assertEquals(SelectionTarget.None to ToolbarSection.TEXT, toolbarBackTarget(text, ToolbarSection.TEXT))
    }
}
