package com.example

import com.example.model.*
import com.example.ui.editor.ToolbarMode
import com.example.ui.editor.toolbarScrollKey
import com.example.viewmodel.ToolbarScrollMemory
import org.junit.Assert.*
import org.junit.Test

class ToolbarScrollMemoryTest {
    @Test
    fun sameToolbarKeepsItsStateUntilReset() {
        val memory = ToolbarScrollMemory()
        val first = memory.stateFor("root")
        assertSame(first, memory.stateFor("root"))
        assertNotSame(first, memory.stateFor("layer_VIDEO"))

        memory.reset()
        assertNotSame(first, memory.stateFor("root"))
        assertEquals(0, memory.stateFor("root").firstVisibleItemIndex)
    }

    @Test
    fun clipsOfTheSameTypeShareOnePosition() {
        fun key(id: String, video: Boolean) =
            toolbarScrollKey(ToolbarMode.Layer(SelectionTarget.MainClip(id, isVideo = video)))

        assertEquals(key("a", true), key("b", true))
        assertNotEquals(key("a", true), key("a", false))
        assertNotEquals(toolbarScrollKey(ToolbarMode.Root), key("a", true))
    }
}
