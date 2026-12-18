package com.example

import com.example.model.DetailRegion
import com.example.ui.editor.resizeDetail
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailResizeTest {
    private val d = DetailRegion(x = 0.5f, y = 0.5f, size = 0.2f, aspect = 1f)
    private val w = 1000f
    private val h = 1000f

    private fun edges(r: DetailRegion) = floatArrayOf(
        r.x * w - r.size * w, r.x * w + r.size * w,
        r.y * h - r.size * r.aspect * w, r.y * h + r.size * r.aspect * w
    )

    @Test
    fun rightSideOnlyChangesWidth() {
        val r = resizeDetail(d, 1, 0, -100f, 0f, w, h)
        val e0 = edges(d); val e = edges(r)
        assertEquals(e0[0], e[0], 0.01f)       // left stays
        assertEquals(e0[1] - 100f, e[1], 0.01f)
        assertEquals(e0[2], e[2], 0.01f)       // top / bottom untouched
        assertEquals(e0[3], e[3], 0.01f)
    }

    @Test
    fun topSideOnlyChangesHeight() {
        val r = resizeDetail(d, 0, -1, 0f, 60f, w, h)
        val e0 = edges(d); val e = edges(r)
        assertEquals(e0[0], e[0], 0.01f); assertEquals(e0[1], e[1], 0.01f)
        assertEquals(e0[2] + 60f, e[2], 0.01f)
        assertEquals(e0[3], e[3], 0.01f)
    }

    @Test
    fun cornerKeepsOppositeCornerFixed() {
        val r = resizeDetail(d, -1, -1, 50f, 20f, w, h)
        val e0 = edges(d); val e = edges(r)
        assertEquals(e0[1], e[1], 0.01f); assertEquals(e0[3], e[3], 0.01f)
        assertEquals(e0[0] + 50f, e[0], 0.01f); assertEquals(e0[2] + 20f, e[2], 0.01f)
    }

    @Test
    fun neverCollapsesBelowMinimum() {
        val r = resizeDetail(d, 1, 0, -5000f, 0f, w, h)
        assertEquals(24f, (r.size * w * 2f), 0.01f)
    }
}
