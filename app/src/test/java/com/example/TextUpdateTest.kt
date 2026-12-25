package com.example

import com.example.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class TextUpdateTest {

    @Test
    fun textToolbarIsExactlyTheRequestedOrder() {
        assertEquals(
            listOf(
                EditorTool.EDIT_TEXT, EditorTool.SPLIT, EditorTool.TEXT_STYLE,
                EditorTool.TEXT_EFFECT, EditorTool.EFFECT_ANIMATIONS, EditorTool.TEXT_TEMPLATE,
                EditorTool.DELETE, EditorTool.DUPLICATE, EditorTool.TEXT_ALIGN,
                EditorTool.TEXT_FONT, EditorTool.TEXT_TRACKING, EditorTool.ROTATE
            ),
            EditorTool.toolsFor(LayerType.TEXT)
        )
        // Effect and Animations are two separate options.
        assertEquals("Effect", EditorTool.TEXT_EFFECT.label)
        assertEquals("Animations", EditorTool.EFFECT_ANIMATIONS.label)
        assertEquals(
            listOf("Left", "Center", "Right", "Justify"),
            TextAlignMode.entries.map { it.label }
        )
    }

    @Test
    fun animationsMatchTheGalleryTiles() {
        // Gallery tile (demoMotion) values at progress 0 and 1, for every animation.
        val slideLeft = applyAnimType(AnimationType.SLIDE_LEFT, 0f, isOut = false)
        assertEquals(1f, slideLeft.offsetX, 0.001f)
        assertEquals(1f, slideLeft.alpha, 0.001f)
        assertEquals(0f, applyAnimType(AnimationType.SLIDE_LEFT, 1f, false).offsetX, 0.001f)
        assertEquals(-1f, applyAnimType(AnimationType.SLIDE_RIGHT, 0f, false).offsetX, 0.001f)
        assertEquals(1f, applyAnimType(AnimationType.SLIDE_UP, 0f, false).offsetY, 0.001f)
        assertEquals(-1f, applyAnimType(AnimationType.SLIDE_DOWN, 0f, false).offsetY, 0.001f)

        assertEquals(0f, applyAnimType(AnimationType.FADE, 0f, false).alpha, 0.001f)
        assertEquals(1f, applyAnimType(AnimationType.FADE, 1f, false).alpha, 0.001f)

        val zoomIn = applyAnimType(AnimationType.ZOOM_IN, 0f, false)
        assertEquals(0.3f, zoomIn.scale, 0.001f)
        assertEquals(0f, zoomIn.alpha, 0.001f)
        assertEquals(1f, applyAnimType(AnimationType.ZOOM_IN, 1f, false).scale, 0.001f)
        assertEquals(1.7f, applyAnimType(AnimationType.ZOOM_OUT, 0f, false).scale, 0.001f)
        assertEquals(1f, applyAnimType(AnimationType.ZOOM_OUT, 1f, false).scale, 0.001f)

        val spin = applyAnimType(AnimationType.SPIN, 0f, false)
        assertEquals(360f, spin.rotation, 0.001f)
        assertEquals(0f, spin.scale, 0.001f)
        assertEquals(0f, applyAnimType(AnimationType.SPIN, 1f, false).rotation, 0.001f)
        assertEquals(1f, applyAnimType(AnimationType.SPIN, 1f, false).scale, 0.001f)

        // Bounce drops in from above and lands exactly in place.
        assertEquals(-1f, applyAnimType(AnimationType.BOUNCE, 0f, false).offsetY, 0.001f)
        assertEquals(0f, applyAnimType(AnimationType.BOUNCE, 1f, false).offsetY, 0.001f)

        // Exit is the entrance backwards, as the gallery's Out tab shows.
        val outStart = computeAnimationTransform(
            AnimationParams(inType = AnimationType.NONE, outType = AnimationType.SLIDE_LEFT, durationMs = 500),
            localMs = 2500, clipDurationMs = 3000
        )
        assertEquals(0f, outStart.offsetX, 0.05f)
        val outEnd = computeAnimationTransform(
            AnimationParams(inType = AnimationType.NONE, outType = AnimationType.SLIDE_LEFT, durationMs = 500),
            localMs = 2999, clipDurationMs = 3000
        )
        assertTrue(outEnd.offsetX > 0.9f)
    }

    @Test
    fun templateMatcherFollowsAMovingObject() {
        // 160x120 frame, a bright patterned square moving right and down.
        fun frameAt(cx: Int, cy: Int): GrayFrame {
            val w = 160
            val h = 120
            val px = IntArray(w * h) { 30 }
            for (y in cy - 12 until cy + 12) for (x in cx - 12 until cx + 12) {
                if (x in 0 until w && y in 0 until h) {
                    px[y * w + x] = if ((x + y) % 7 < 3) 230 else 160
                }
            }
            return GrayFrame(w, h, px)
        }
        var frame = frameAt(40, 50)
        val template = TrackTemplate.from(frame, 40, 50, 41)
        var px = 40
        var py = 50
        for (step in 1..6) {
            val cx = 40 + step * 9
            val cy = 50 + step * 5
            frame = frameAt(cx, cy)
            val match = TemplateMatcher.find(frame, template, px, py, 24, 24)
            assertTrue("step $step x: ${match.x} vs $cx", abs(match.x - cx) <= 2)
            assertTrue("step $step y: ${match.y} vs $cy", abs(match.y - cy) <= 2)
            px = match.x
            py = match.y
        }
    }

    @Test
    fun trackedTextFollowsItsPoints() {
        val layer = TextLayer(
            text = "Hi", durationMs = 3000,
            trackPoints = listOf(
                TextTrackPoint(0, -0.2f, 0.1f),
                TextTrackPoint(1000, 0.0f, 0.0f),
                TextTrackPoint(2000, 0.3f, -0.1f)
            )
        )
        assertEquals(-0.2f, layer.resolvedTransform(0).offsetX, 0.001f)
        assertEquals(-0.1f, layer.resolvedTransform(500).offsetX, 0.001f)
        assertEquals(0.05f, layer.resolvedTransform(500).offsetY, 0.001f)
        assertEquals(0.3f, layer.resolvedTransform(2500).offsetX, 0.001f)
    }

    @Test
    fun clipRectMappingRoundTrips() {
        // 9:16 canvas, 16:9 clip, Fit: full width, centred vertically.
        val rect = clipRectInCanvas(9f / 16f, 16f / 9f, fill = false, 1f, 0f, 0f)
        assertEquals(1f, rect.width, 0.001f)
        assertTrue(rect.height < 1f)
        val (x, y) = rect.toCanvas(0.25f, 0.75f)
        val (u, v) = rect.fromCanvas(x, y)
        assertEquals(0.25f, u, 0.001f)
        assertEquals(0.75f, v, 0.001f)
        // Fill covers the whole canvas.
        val fill = clipRectInCanvas(9f / 16f, 16f / 9f, fill = true, 1f, 0f, 0f)
        assertEquals(1f, fill.height, 0.001f)
        assertTrue(fill.width > 1f)
    }

    @Test
    fun textEffectPresetsOnlyChangeTheLook() {
        val layer = TextLayer(
            text = "Hello", fontKey = "jakarta", fontSizeSp = 40f,
            offsetX = 0.2f, trackPoints = listOf(TextTrackPoint(0, 0.1f, 0.1f))
        )
        assertEquals("None", TextEffectPresets.all.first().name)
        assertTrue(TextEffectPresets.all.size >= 20)
        for (preset in TextEffectPresets.all) {
            val applied = preset.apply(layer)
            assertEquals(preset.name, "Hello", applied.text)
            assertEquals(preset.name, 40f, applied.fontSizeSp, 0.001f)
            assertEquals(preset.name, 0.2f, applied.offsetX, 0.001f)
            assertEquals(preset.name, layer.trackPoints, applied.trackPoints)
            assertEquals(preset.name, layer.animation, applied.animation)
        }
        val none = TextEffectPresets.all.first().apply(
            layer.copy(glowEnabled = true, bgStyle = TextBgStyle.BOX, shadowEnabled = true)
        )
        assertFalse(none.glowEnabled)
        assertFalse(none.shadowEnabled)
        assertEquals(TextBgStyle.NONE, none.bgStyle)
    }
}
