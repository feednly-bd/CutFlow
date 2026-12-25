package com.example

import com.example.ui.editor.GALLERY_COLUMNS
import com.example.ui.editor.GALLERY_TILE_ASPECT_RATIO
import com.example.ui.editor.galleryTileTimeMs
import com.example.ui.editor.galleryPreviewStaggerMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Effect galleries layout and tile-animation timing: 3 columns of 4:5 previews, and a
 * tile clock that ticks at ~30fps and freezes while the gallery is scrolling (so tile
 * shader redraws never compete with the scroll — the gallery's scroll-lag fix).
 */
class EffectGalleryTest {

    @Test
    fun `effect galleries are three columns of 4 to 5 previews`() {
        assertEquals(3, GALLERY_COLUMNS)
        assertEquals(4f / 5f, GALLERY_TILE_ASPECT_RATIO, 0.0001f)
    }

    @Test
    fun `tile time is quantised to about 30fps`() {
        assertEquals(0L, galleryTileTimeMs(0L, scrolling = false, lastTimeMs = 0L))
        assertEquals(0L, galleryTileTimeMs(32L, scrolling = false, lastTimeMs = 0L))
        assertEquals(33L, galleryTileTimeMs(33L, scrolling = false, lastTimeMs = 0L))
        assertEquals(33L, galleryTileTimeMs(65L, scrolling = false, lastTimeMs = 0L))
        assertEquals(66L, galleryTileTimeMs(66L, scrolling = false, lastTimeMs = 0L))
        // The whole 1600ms loop stays inside the loop.
        assertEquals(1584L, galleryTileTimeMs(1599L, scrolling = false, lastTimeMs = 0L))
    }

    @Test
    fun `tile time freezes while scrolling and resumes after`() {
        // Whatever the loop clock says, a scrolling gallery keeps the last shown time,
        // so no tile layer is invalidated by the animation during the scroll.
        assertEquals(330L, galleryTileTimeMs(900L, scrolling = true, lastTimeMs = 330L))
        assertEquals(330L, galleryTileTimeMs(1599L, scrolling = true, lastTimeMs = 330L))
        assertEquals(0L, galleryTileTimeMs(900L, scrolling = true, lastTimeMs = 0L))
        // Scrolling stopped: the animation picks the loop position up again.
        assertEquals(891L, galleryTileTimeMs(900L, scrolling = false, lastTimeMs = 330L))
    }

    @Test
    fun `tile preview stagger is visual only and bounded`() {
        // The stagger only delays a tile's live shader preview (the fixed picture
        // shows meanwhile); it never gates clicks. There is no entry guard /
        // click-blocking timer in the gallery: tiles, Check, Upload, tabs and
        // search respond from the first frame. This pins the stagger itself so
        // it stays a short visual ramp, a few tiles per frame.
        assertEquals(80L, galleryPreviewStaggerMs(0))
        assertEquals(108L, galleryPreviewStaggerMs(1))
        assertEquals(472L, galleryPreviewStaggerMs(14))
        // Wraps for tiles beyond the first screenful, and never goes negative.
        assertEquals(80L, galleryPreviewStaggerMs(15))
        assertEquals(80L, galleryPreviewStaggerMs(-3))
        for (i in 0 until 200) {
            val ms = galleryPreviewStaggerMs(i)
            assertTrue(ms in 80L..472L)
        }
    }
}
