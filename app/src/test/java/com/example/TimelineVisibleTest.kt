package com.example

import com.example.ui.screens.MAIN_TIMELINE_STRIP_HEIGHT_DP
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Original layout, restored: a gallery / panel open takes ALL the height under
 * the Player Control Toolbar — only the gallery is shown, no timeline at all.
 * With no gallery open, the Main Timeline workspace is under that toolbar in
 * every option section. The Crop page shows the Main Timeline strip (ruler +
 * main track) between the media and the crop controls.
 */
class TimelineVisibleTest {

    @Test
    fun `crop page main timeline strip is ruler plus main track`() {
        // Ruler 26 + main track 52 + padding 8 = 86dp.
        assertEquals(86f, MAIN_TIMELINE_STRIP_HEIGHT_DP, 0.01f)
    }
}
