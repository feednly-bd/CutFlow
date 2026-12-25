package com.example

import com.example.model.AnimationParams
import com.example.model.AnimationType
import com.example.model.CinematicBarReveal
import com.example.model.FontTemplates
import com.example.model.TextBgStyle
import com.example.model.TextLayer
import com.example.model.applyAnimType
import com.example.model.barRevealProgress
import org.junit.Assert.*
import org.junit.Test

class CinematicBarRevealTest {

    @Test
    fun barExpandsFirstThenSeparatorAppears() {
        val start = CinematicBarReveal.stateAtTimeMs(0)
        assertEquals(0f, start.barWidthFraction, 0.0001f)
        assertEquals(0f, start.separatorAlpha, 0.0001f)
        assertEquals(0f, start.textProgress, 0.0001f)
        assertTrue(start.clipTextToBar)

        val midBar = CinematicBarReveal.stateAtTimeMs(185)
        assertEquals(0.5f, midBar.barWidthFraction, 0.0001f) // smoothstep(0.5)
        assertEquals(0f, midBar.separatorAlpha, 0.0001f)

        val barDone = CinematicBarReveal.stateAtTimeMs(370)
        assertEquals(1f, barDone.barWidthFraction, 0.0001f)
        assertEquals(1f, barDone.separatorAlpha, 0.0001f)
        assertEquals(0f, barDone.textProgress, 0.0001f)
    }

    @Test
    fun textSlidesBetween460And1320ThenHolds() {
        assertEquals(0f, CinematicBarReveal.stateAtTimeMs(460).textProgress, 0.0001f)
        val mid = CinematicBarReveal.stateAtTimeMs(890) // halfway 460..1320
        assertEquals(0.5f, mid.textProgress, 0.0001f)
        assertTrue(mid.clipTextToBar)

        val done = CinematicBarReveal.stateAtTimeMs(1320)
        assertEquals(1f, done.barWidthFraction, 0.0001f)
        assertEquals(1f, done.separatorAlpha, 0.0001f)
        assertEquals(1f, done.textProgress, 0.0001f)
        assertFalse(done.clipTextToBar) // finished look from here on

        val held = CinematicBarReveal.stateAtTimeMs(3067)
        assertEquals(done, held)
    }

    @Test
    fun textOffsetHidesTextBehindBarLeftEdgeAtStart() {
        val s0 = CinematicBarReveal.stateAtTimeMs(460)
        // barLeft 60, final text left 155, text width 500: right edge at 60.
        assertEquals(-595f, s0.textOffsetPx(60f, 155f, 500f), 0.0001f)
        val s1 = CinematicBarReveal.stateAtTimeMs(1320)
        assertEquals(0f, s1.textOffsetPx(60f, 155f, 500f), 0.0001f)
        assertEquals(660f, s1.barRightPx(60f, 600f), 0.0001f)
    }

    @Test
    fun separatorSplitKeepsPrefixForExactPlacement() {
        val (prefix, rest) = CinematicBarReveal.splitSeparator("| CINEMATIC")
        assertEquals("| ", prefix)
        assertEquals("CINEMATIC", rest)
        assertEquals(null to "CINEMATIC", CinematicBarReveal.splitSeparator("CINEMATIC"))
        assertEquals(null to "a | b", CinematicBarReveal.splitSeparator("a | b"))
        assertEquals(null to "| one\ntwo", CinematicBarReveal.splitSeparator("| one\ntwo"))
    }

    @Test
    fun barRevealIsIdentityTransformAndProgressIsStaged() {
        val t = applyAnimType(AnimationType.BAR_REVEAL, 0.5f, isOut = false)
        assertEquals(1f, t.alpha, 0.0001f)
        assertEquals(1f, t.scale, 0.0001f)
        assertEquals(0f, t.offsetX, 0.0001f)
        assertEquals(0f, t.offsetY, 0.0001f)

        val anim = AnimationParams(AnimationType.BAR_REVEAL, AnimationType.NONE, 1320L)
        assertEquals(0f, barRevealProgress(anim, 0L)!!, 0.0001f)
        assertEquals(0.5f, barRevealProgress(anim, 660L)!!, 0.0001f)
        assertEquals(1f, barRevealProgress(anim, 5000L)!!, 0.0001f)
        assertNull(barRevealProgress(AnimationParams(AnimationType.FADE), 100L))
    }

    @Test
    fun cinematicTemplateAppliesGradientAndBarReveal() {
        val json = """
            {"font":"jakarta","color":"#FFFFFF","bold":true,"size":35,"align":"left",
             "bg":{"style":"SQUARE","color":"#800820","gradientMid":"#691226","gradientEnd":"#342630",
                   "opacity":1,"padding":14,"corner":0},
             "shadow":null,"anim":{"in":"BAR_REVEAL","out":"NONE","durationMs":1320},
             "sample":"| CINEMATIC"}
        """.trimIndent()
        val out = FontTemplates.parse(json)!!.applyTo(TextLayer(text = "| CINEMATIC"))
        assertEquals(AnimationType.BAR_REVEAL, out.animation.inType)
        assertEquals(1320L, out.animation.durationMs)
        assertEquals(TextBgStyle.SQUARE, out.bgStyle)
        val stops = out.backgroundGradientArgb!!
        assertEquals(CinematicBarReveal.BAR_GRADIENT_START_ARGB, stops[0])
        assertEquals(CinematicBarReveal.BAR_GRADIENT_MID_ARGB, stops[1])
        assertEquals(CinematicBarReveal.BAR_GRADIENT_END_ARGB, stops[2])

        // A plain template afterwards clears the gradient again.
        val plain = FontTemplates.parse("""{"font":"jakarta"}""")!!.applyTo(out)
        assertNull(plain.backgroundGradientArgb)
        assertNull(plain.bgGradientMidArgb)
    }

    @Test
    fun oldLayersHaveNoGradient() {
        assertNull(TextLayer().backgroundGradientArgb)
        assertNull(TextLayer().bgGradientMidArgb)
        assertNull(TextLayer().bgGradientEndArgb)
    }
}
