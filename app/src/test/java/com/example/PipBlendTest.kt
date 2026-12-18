package com.example

import com.example.model.EditorTool
import com.example.model.LayerType
import com.example.model.PipBlend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PipBlendTest {
    @Test fun tenModesInTheRequestedOrder() {
        assertEquals(
            listOf("Normal", "Lighten", "Screen", "Dodge", "Darken", "Multiply", "Overlay", "Hard", "Isolate Contrast", "Divide"),
            PipBlend.entries.map { it.label }
        )
        // The export shader picks its formula by ordinal: the order above is part of the contract.
        assertEquals(0, PipBlend.NORMAL.ordinal)
        assertEquals(9, PipBlend.DIVIDE.ordinal)
    }

    @Test fun blendToolIsOnBothOverlayToolbars() {
        assertTrue(EditorTool.BLEND in EditorTool.toolsFor(LayerType.PIP_VIDEO))
        assertTrue(EditorTool.BLEND in EditorTool.toolsFor(LayerType.PIP_IMAGE))
    }
}
