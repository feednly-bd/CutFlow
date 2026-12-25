package com.example

import com.example.model.DoodleBrush
import com.example.model.DoodleData
import com.example.model.DoodleDraw
import com.example.model.DoodleShape
import com.example.model.DoodleStroke
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Doodle: the geometry shared by the live canvas, the finished sticker layer and the export. */
class DoodleGeometryTest {
    private fun free(vararg p: Float, w: Float = 6f) = DoodleStroke(pts = p.toList(), widthDp = w)

    @Test
    fun nothingDrawnHasNoBounds() {
        assertNull(DoodleDraw.bounds(emptyList()))
    }

    @Test
    fun boundsCoverEveryPointAndTheBrushReach() {
        val b = DoodleDraw.bounds(listOf(free(10f, 20f, 50f, 80f)))!!
        assertTrue(b[0] < 10f && b[1] < 20f && b[2] > 50f && b[3] > 80f)
    }

    @Test
    fun rectangleOutlineIsFourEdges() {
        val s = DoodleStroke(shape = DoodleShape.RECT, pts = listOf(0f, 0f, 10f, 5f))
        assertEquals(listOf(0f, 0f, 10f, 0f, 10f, 5f, 0f, 5f, 0f, 0f), DoodleDraw.outline(s))
    }

    @Test
    fun arrowOutlineReachesBeyondTheLineForItsHead() {
        val s = DoodleStroke(shape = DoodleShape.ARROW, pts = listOf(0f, 0f, 100f, 0f))
        val o = DoodleDraw.outline(s)
        // line end + two head tips, so the arrow head's tips are part of the outline (and of the bounds)
        assertEquals(10, o.size)
        assertTrue(o[5].let { kotlin.math.abs(it) > 1f })
    }

    @Test
    fun eraserHitsOnlyStrokesItTouches() {
        val near = free(0f, 0f, 100f, 0f)
        val far = free(0f, 200f, 100f, 200f)
        val hit = DoodleDraw.hit(listOf(near, far), 50f, 3f, 10f)
        assertEquals(listOf(0), hit)
    }

    @Test
    fun singleTouchIsADotThatCanBeErased() {
        val dot = free(30f, 30f)
        assertEquals(listOf(0), DoodleDraw.hit(listOf(dot), 32f, 31f, 6f))
        assertNotNull(DoodleDraw.bounds(listOf(dot)))
    }

    @Test
    fun everyBrushAndShapeSurvivesSaving() {
        val strokes = DoodleBrush.entries.flatMapIndexed { i, b ->
            DoodleShape.entries.map { sh ->
                DoodleStroke(brush = b, shape = sh, color = 0xFF3A86FF, widthDp = 4f + i, opacity = 0.8f, pts = listOf(1f, 2f, 30f, 40f))
            }
        }
        val data = DoodleData(120f, 90f, strokes)
        val json = Json.encodeToString(data)
        assertEquals(data, Json.decodeFromString<DoodleData>(json))
    }
}
