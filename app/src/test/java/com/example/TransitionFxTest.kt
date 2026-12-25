package com.example

import com.example.model.*
import org.junit.Assert.*
import org.junit.Test

class TransitionFxTest {
    private val newTypes = listOf(
        TransitionType.MIX, TransitionType.SOFT_FLASH, TransitionType.BLACK_FADE, TransitionType.GLARE_II,
        TransitionType.ZOOM_SWIPE, TransitionType.PULL_OUT, TransitionType.ECHO_SHIFT, TransitionType.PAGE_FOLD
    )

    private fun clip(ms: Long, type: TransitionType = TransitionType.NONE, dur: Long = 600L) = MediaClip(
        uri = "file://x", type = ClipMediaType.IMAGE, trimEndMs = ms, transition = TransitionParams(type, dur)
    )

    @Test
    fun mixIsATrueCrossDissolveWithoutZoomOrBlack() {
        for (i in 0..10) {
            val p = i / 10f
            val o = TransitionFx.apply(TransitionType.MIX, p, true)
            val n = TransitionFx.apply(TransitionType.MIX, p, false)
            // The clip itself never fades to black, never zooms.
            assertEquals(1f, o.alpha, 0.001f); assertEquals(1f, n.alpha, 0.001f)
            assertEquals(1f, o.scale, 0.001f); assertEquals(1f, n.scale, 0.001f)
            // Outgoing side brings in the NEXT clip, incoming side lets the PREVIOUS one go.
            assertEquals(0f, o.mixPrev, 0.001f); assertEquals(0f, n.mixNext, 0.001f)
            assertEquals(o.mixNext, n.mixPrev, 0.001f)
        }
        assertEquals(0.5f, TransitionFx.apply(TransitionType.MIX, 0f, true).mixNext, 0.001f)
        assertEquals(0f, TransitionFx.apply(TransitionType.MIX, 1f, true).mixNext, 0.001f)
    }

    @Test
    fun allEightAreInTheList() {
        val labels = TransitionType.entries.map { it.label }
        listOf("Mix", "Soft Flash", "Black Fade", "Glare II", "Zoom Swipe", "Pull Out", "Echo Shift", "Page Fold")
            .forEach { assertTrue("$it missing", it in labels) }
        newTypes.forEach { assertTrue(TransitionFx.handles(it)) }
        assertFalse(TransitionFx.handles(TransitionType.FADE))
    }

    @Test
    fun verticalBlurIIIsInTheListAndHandled() {
        assertTrue("Vertical Blur II" in TransitionType.entries.map { it.label })
        assertTrue(TransitionFx.handles(TransitionType.VERTICAL_BLUR_II))
    }

    @Test
    fun verticalBlurIIGrowsToTheCutAndBothSidesMeet() {
        for (out in listOf(true, false)) {
            // Far from the cut the picture is untouched; at the cut the blur is full.
            assertEquals(0f, TransitionFx.apply(TransitionType.VERTICAL_BLUR_II, 1f, out).verticalBlur, 0.001f)
            assertEquals(1f, TransitionFx.apply(TransitionType.VERTICAL_BLUR_II, 0f, out).verticalBlur, 0.001f)
            // Alpha stays 1 (the blur hides the cut), and nothing moves via offset/scale:
            // the downward smear lives in the renderers, driven by verticalBlur alone.
            val a = TransitionFx.apply(TransitionType.VERTICAL_BLUR_II, 0f, out)
            assertEquals(1f, a.alpha, 0.001f)
            assertEquals(1f, a.scale, 0.001f)
            assertEquals(0f, a.offsetX, 0.001f)
            assertEquals(0f, a.offsetY, 0.001f)
        }
        // Blur amount is inv^2, and both sides agree at every progress.
        for (i in 0..10) {
            val p = i / 10f
            val o = TransitionFx.apply(TransitionType.VERTICAL_BLUR_II, p, true).verticalBlur
            val n = TransitionFx.apply(TransitionType.VERTICAL_BLUR_II, p, false).verticalBlur
            assertEquals((1f - p) * (1f - p), o, 0.001f)
            assertEquals(o, n, 0.001f)
        }
        // Measured from the reference: sigma 4.5 % of height, shift 27 % at the cut.
        assertEquals(0.045f, TransitionFx.VERTICAL_BLUR_MAX_SIGMA, 0.0001f)
        assertEquals(0.27f, TransitionFx.verticalBlurShift(1f), 0.0001f)
        assertEquals(0f, TransitionFx.verticalBlurShift(0f), 0.0001f)
        assertTrue(TransitionFx.verticalBlurShift(0.25f) < TransitionFx.verticalBlurShift(0.5f))
    }

    @Test
    fun clipIsUntouchedAtTheFarEndOfTheWindow() {
        for (t in newTypes) for (out in listOf(true, false)) {
            val a = TransitionFx.apply(t, 1f, out)
            assertEquals("$t alpha", 1f, a.alpha, 0.001f)
            assertEquals("$t scale", 1f, a.scale, 0.001f)
            assertEquals("$t squeeze", 1f, a.squeezeX, 0.001f)
            assertEquals("$t offX", 0f, a.offsetX, 0.001f)
            assertEquals("$t offY", 0f, a.offsetY, 0.001f)
            assertEquals("$t rot", 0f, a.rotation, 0.001f)
            assertEquals("$t flash", 0f, a.flash, 0.001f)
            assertEquals("$t dim", 0f, a.dim, 0.001f)
            assertEquals("$t echo", 0f, a.echo, 0.001f)
            // Glare II: the band is fully outside the picture (the band is 0.16 wide on each side).
            if (a.glare > 0f) assertTrue("$t glare visible", a.glarePos + 0.16f <= 0f || a.glarePos - 0.16f >= 1f)
        }
    }

    @Test
    fun theCutItselfIsHiddenOnBothSides() {
        for (t in newTypes) for (out in listOf(true, false)) {
            val a = TransitionFx.apply(t, 0f, out)
            val hidden = a.alpha <= 0.01f || a.flash >= 0.89f || a.dim >= 0.99f || a.squeezeX <= 0.01f ||
                maxOf(a.mixNext, a.mixPrev) >= 0.49f   // Mix: both pictures are 50 / 50 at the cut
            assertTrue("$t out=$out is visible at the cut: $a", hidden)
        }
    }

    @Test
    fun bothSidesMeetAtTheSameLightAtTheCut() {
        for (t in listOf(TransitionType.SOFT_FLASH, TransitionType.BLACK_FADE, TransitionType.GLARE_II, TransitionType.PAGE_FOLD)) {
            val o = TransitionFx.apply(t, 0f, true)
            val i = TransitionFx.apply(t, 0f, false)
            assertEquals("$t flash", o.flash, i.flash, 0.001f)
            assertEquals("$t dim", o.dim, i.dim, 0.001f)
            assertEquals("$t glarePos", o.glarePos, i.glarePos, 0.001f)
        }
    }

    @Test
    fun softFlashGoesFullWhiteAndBlackFadeFullBlack() {
        assertEquals(1f, TransitionFx.apply(TransitionType.SOFT_FLASH, 0f, true).flash, 0.001f)
        assertEquals(1f, TransitionFx.apply(TransitionType.BLACK_FADE, 0f, false).dim, 0.001f)
        // halfway it is partly lit, not all or nothing
        val mid = TransitionFx.apply(TransitionType.SOFT_FLASH, 0.5f, true).flash
        assertTrue(mid > 0.2f && mid < 0.9f)
    }

    @Test
    fun glareBandSweepsAcrossTheWholeTransition() {
        val start = TransitionFx.apply(TransitionType.GLARE_II, 1f, true).glarePos
        val cut = TransitionFx.apply(TransitionType.GLARE_II, 0f, true).glarePos
        val cutIn = TransitionFx.apply(TransitionType.GLARE_II, 0f, false).glarePos
        val end = TransitionFx.apply(TransitionType.GLARE_II, 1f, false).glarePos
        assertEquals(0.5f, cut, 0.001f)
        assertEquals(cut, cutIn, 0.001f)
        assertTrue(start < cut && cut < end)
    }

    @Test
    fun zoomSwipeLeavesLeftAndEntersFromTheRight() {
        assertTrue(TransitionFx.apply(TransitionType.ZOOM_SWIPE, 0.3f, true).offsetX < 0f)
        assertTrue(TransitionFx.apply(TransitionType.ZOOM_SWIPE, 0.3f, false).offsetX > 0f)
        assertTrue(TransitionFx.apply(TransitionType.ZOOM_SWIPE, 0.3f, true).scale > 1f)
    }

    @Test
    fun pullOutShrinksAndDropsTheOutgoingPicture() {
        val a = TransitionFx.apply(TransitionType.PULL_OUT, 0.2f, true)
        assertTrue(a.scale < 1f && a.offsetY > 0f && a.rotation < 0f)
    }

    @Test
    fun echoTrailGrowsTowardTheCutAndNeverExceedsTheMax() {
        val far = TransitionFx.apply(TransitionType.ECHO_SHIFT, 0.9f, true).echo
        val near = TransitionFx.apply(TransitionType.ECHO_SHIFT, 0.1f, true).echo
        assertTrue(near > far && near <= TransitionFx.ECHO_MAX + 0.0001f)
    }

    @Test
    fun pageFoldHingesOnTheLeftEdge() {
        val a = TransitionFx.apply(TransitionType.PAGE_FOLD, 0.4f, true)
        assertTrue(a.squeezeX < 1f && a.dim > 0f)
        // left edge of the picture stays on the canvas edge: centre moves left by half of what was lost
        assertEquals(-(1f - a.squeezeX) / 2f, a.offsetX, 0.0001f)
        assertTrue(TransitionFx.apply(TransitionType.PAGE_FOLD, 0f, false).squeezeX < 0.01f)
    }

    @Test
    fun theTransitionPlaysAtTheCutBetweenTwoClips() {
        val clips = listOf(clip(3000, TransitionType.SOFT_FLASH, 600), clip(3000))
        val d = clips.map { it.timelineDurationMs }
        assertEquals(0f, ClipTransition.forClip(clips, 0, 1000, d).flash, 0.001f)
        assertEquals(1f, ClipTransition.forClip(clips, 0, 3000, d).flash, 0.001f)
        assertEquals(1f, ClipTransition.forClip(clips, 1, 0, d).flash, 0.001f)
        assertEquals(0f, ClipTransition.forClip(clips, 1, 300, d).flash, 0.001f)
        // the last clip never plays a transition of its own
        assertEquals(AnimTransform(), ClipTransition.forClip(clips, 1, 2990, d))
    }

    @Test
    fun combiningKeepsTheStrongerLightAndMultipliesTheSqueeze() {
        val a = AnimTransform(flash = 0.3f, squeezeX = 0.5f, echo = 0.02f)
        val b = AnimTransform(flash = 0.7f, squeezeX = 0.5f, echo = 0.03f, glare = 1f, glarePos = 0.4f)
        val c = a.combineWith(b)
        assertEquals(0.7f, c.flash, 0.0001f)
        assertEquals(0.25f, c.squeezeX, 0.0001f)
        assertEquals(0.05f, c.echo, 0.0001f)
        assertEquals(0.4f, c.glarePos, 0.0001f)
    }
}
