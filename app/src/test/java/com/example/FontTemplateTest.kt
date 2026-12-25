package com.example

import com.example.catalog.CatalogItem
import com.example.catalog.KIND_FONT_TEMPLATE
import com.example.model.AnimationParams
import com.example.model.AnimationSetting
import com.example.model.AnimationType
import com.example.model.computeAnimationTransform
import com.example.model.easeProgress
import com.example.model.typewriterProgress
import com.example.model.typewriterVisibleChars
import com.example.model.FontTemplates
import com.example.model.TextAlignMode
import com.example.model.TextBgStyle
import com.example.model.TextLayer
import org.junit.Assert.*
import org.junit.Test

class FontTemplateTest {
    private val json = """
        {"font":"bebas","color":"#FFFFFF","bold":true,"size":32,"align":"center",
         "bg":{"style":"BOX","color":"#D50000","opacity":1,"padding":10,"corner":4},
         "shadow":{"color":"#000000","blur":6,"opacity":0.7,"dx":2,"dy":3},
         "anim":{"in":"SLIDE_LEFT","out":"FADE","durationMs":600},"sample":"BREAKING NEWS"}
    """.trimIndent()

    @Test
    fun applyingATemplateKeepsWordsPlaceAndTiming() {
        val base = TextLayer(text = "My words", startTimeMs = 1200, durationMs = 4000, offsetX = 0.1f, offsetY = 0.3f, scale = 1.4f)
        val out = FontTemplates.parse(json)!!.applyTo(base)
        assertEquals("My words", out.text)
        assertEquals(1200L, out.startTimeMs); assertEquals(4000L, out.durationMs)
        assertEquals(0.1f, out.offsetX); assertEquals(0.3f, out.offsetY); assertEquals(1.4f, out.scale)
        assertEquals(base.id, out.id)
    }

    @Test
    fun applyingATemplateSetsLookAndMotion() {
        val out = FontTemplates.parse(json)!!.applyTo(TextLayer())
        assertEquals("bebas", out.fontKey)
        assertTrue(out.boldEnabled)
        assertEquals(TextAlignMode.CENTER, out.textAlign)
        assertEquals(TextBgStyle.BOX, out.bgStyle)
        assertEquals(0xFFD50000L, out.bgColorArgb)
        assertTrue(out.shadowEnabled)
        assertEquals(AnimationType.SLIDE_LEFT, out.animation.inType)
        assertEquals(AnimationType.FADE, out.animation.outType)
        assertEquals(600L, out.animation.durationMs)
    }

    @Test
    fun aTemplateWithoutShadowSwitchesTheOldShadowOff() {
        val out = FontTemplates.parse("""{"font":"jakarta"}""")!!.applyTo(TextLayer(shadowEnabled = true))
        assertFalse(out.shadowEnabled)
    }

    @Test
    fun unknownFontOrAnimationNeverBreaksTheText() {
        val out = FontTemplates.parse("""{"font":"nope","anim":{"in":"EXPLODE"},"bg":{"style":"STAR"}}""")!!
            .applyTo(TextLayer(fontKey = "mono"))
        assertEquals("mono", out.fontKey)
        assertEquals(AnimationType.NONE, out.animation.inType)
        assertEquals(TextBgStyle.NONE, out.bgStyle)
    }

    @Test
    fun valuesAreClamped() {
        val out = FontTemplates.parse("""{"size":999,"bg":{"padding":500,"opacity":90},"anim":{"durationMs":1}}""")!!.applyTo(TextLayer())
        assertEquals(96f, out.fontSizeSp)
        assertEquals(60f, out.bgPadding)
        assertEquals(0.9f, out.bgOpacity, 0.001f)
        assertEquals(50L, out.animation.durationMs)
    }

    @Test
    fun brokenOrHugeStyleIsRejected() {
        assertNull(FontTemplates.parse(""))
        assertNull(FontTemplates.parse("not json"))
        assertNull(FontTemplates.parse("{".padEnd(5000, 'x')))
    }

    @Test
    fun catalogItemsNeedAUsableStyle() {
        val ok = CatalogItem(id = "ft-news", kind = KIND_FONT_TEMPLATE, title = "News", style = json)
        assertTrue(ok.usable)
        assertEquals("BREAKING NEWS", FontTemplates.fromCatalog(ok)!!.sampleText)
        assertFalse(ok.copy(style = "").usable)
        assertEquals("fonttemplate:ft-news", ok.key)
    }

    @Test
    fun builtInTemplatesAreValidAndUnique() {
        val all = FontTemplates.builtIn
        assertTrue(all.size >= 10)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        all.forEach { t ->
            assertTrue(t.id, t.style.font in FontTemplates.FONT_KEYS)
            assertNotNull(t.id, FontTemplates.parse(FontTemplates.encode(t.style)))
            assertTrue(t.id, TextBgStyle.entries.any { it.name == t.style.bg.style })
            assertTrue(t.id, AnimationType.entries.any { it.name == t.style.anim.inType })
            assertTrue(t.id, AnimationType.entries.any { it.name == t.style.anim.outType })
        }
    }

    @Test
    fun uploadedFontIsNotAnAnimationTemplate() {
        // A plain uploaded font has no animation: it is a font, not a template,
        // and must never show in Font Template (fonts live in the Font option).
        val uploadedFont = com.example.model.FontTemplate(
            id = "u1", title = "My Font", category = "Uploaded",
            style = com.example.model.FontTemplateStyle(font = "custom:myfont.ttf")
        )
        assertFalse(uploadedFont.isAnimationTemplate)
        assertTrue(FontTemplates.builtIn.all { it.isAnimationTemplate })
    }

    @Test
    fun colourParsing() {
        assertEquals(0xFF112233L, FontTemplates.argb("#112233", 0))
        assertEquals(0xFF112233L, FontTemplates.argb("#123", 0))
        assertEquals(0x80112233L, FontTemplates.argb("#80112233", 0))
        assertEquals(0xFFFF0000L, FontTemplates.argb("rgb(255,0,0)", 0))
        assertEquals(0x80FF0000L, FontTemplates.argb("rgba(255,0,0,0.5)", 0))
        assertEquals(0xFFFF0000L, FontTemplates.argb("red", 0))
        assertEquals(7L, FontTemplates.argb("zzz", 7L))
    }

    @Test
    fun aliasRichDesignIsNormalisedNotDropped() {
        val style = FontTemplates.parse(
            """{"fontFamily":"Bebas Neue","textColor":"#f00","fontSize":"40","align":"centre",
                "background":{"style":"box","color":"rgb(0,255,0)","opacity":50,"padding":12.5,
                              "gradientMid":"#00f"},
                "animation":{"in":"slide_from_left","out":"fade_out","duration":0.6,
                             "delay":0.2,"intensity":150,"easing":"ease-out",
                             "outDurationMs":300,"outDelayMs":100},
                "sampleText":"HELLO"}"""
        )!!
        assertEquals("bebas", style.font)
        assertEquals("#FF0000", style.color)
        assertEquals(40f, style.size)
        assertEquals("center", style.align)
        assertEquals("BOX", style.bg.style)
        assertEquals("#00FF00", style.bg.color)
        assertEquals(0.5f, style.bg.opacity, 0.001f)
        assertEquals(12.5f, style.bg.padding)
        // A single gradient stop is completed, so the gradient renders.
        assertEquals("#0000FF", style.bg.gradientMid)
        assertEquals("#0000FF", style.bg.gradientEnd)
        assertEquals("SLIDE_RIGHT", style.anim.inType)
        assertEquals("FADE", style.anim.outType)
        assertEquals(600L, style.anim.durationMs)
        assertEquals(200L, style.anim.delayMs)
        assertEquals(1.5f, style.anim.intensity, 0.001f)
        assertEquals("EASE_OUT", style.anim.easing)
        assertEquals(300L, style.anim.outDurationMs)
        assertEquals(100L, style.anim.outDelayMs)
        assertEquals("HELLO", style.sample)
    }

    @Test
    fun arbitraryJsonIsNotATemplate() {
        assertNull(FontTemplates.parse("{}"))
        assertNull(FontTemplates.parse("""{"shader":"void main(){}"}"""))
        assertNull(FontTemplates.parse("""{"templates":[]}"""))
    }

    @Test
    fun everyDesignElementSurvivesApply() {
        val style = FontTemplates.parse(
            """{"font":"mono","color":"#80FF0000","opacity":0.5,"letterSpacing":3,
                "lineHeight":34,"align":"justify",
                "bg":{"style":"PILL","color":"#112233","opacity":0.8,"padding":9,"corner":20,
                      "gradientMid":"#445566","gradientEnd":"#778899"},
                "shadow":{"color":"#000000","blur":10,"opacity":0.6,"dx":-4,"dy":5},
                "border":{"color":"#123456","width":3,"opacity":0.9},
                "glow":{"color":"#1BE3DA","blur":14,"opacity":0.7},
                "anim":{"in":"TYPEWRITER","out":"FADE","durationMs":1400,"delayMs":100,
                        "intensity":1.2,"easing":"EASE_IN_OUT","outDurationMs":300},
                "layout":{"offsetX":0.1,"offsetY":-0.2,"scale":1.5,"rotation":15,"boxWidth":300},
                "sample":"TYPE"}"""
        )!!
        val out = style.applyTo(TextLayer())
        assertEquals(0.25f, out.opacity, 0.01f) // colour alpha x opacity
        assertEquals(3f, out.letterSpacingSp)
        assertEquals(34f, out.lineHeightSp)
        assertEquals(TextAlignMode.JUSTIFY, out.textAlign)
        assertEquals(TextBgStyle.PILL, out.bgStyle)
        assertEquals(0xFF445566L, out.bgGradientMidArgb)
        assertEquals(0xFF778899L, out.bgGradientEndArgb)
        assertTrue(out.shadowEnabled); assertEquals(10f, out.shadowBlur)
        assertTrue(out.borderEnabled); assertEquals(3f, out.borderWidth)
        assertTrue(out.glowEnabled); assertEquals(14f, out.glowBlur)
        assertEquals(AnimationType.TYPEWRITER, out.animation.inType)
        assertEquals(1400L, out.animation.inSetting.durationMs)
        assertEquals(100L, out.animation.inSetting.delayMs)
        assertEquals(300L, out.animation.outSetting.durationMs)
        assertEquals(0.1f, out.offsetX); assertEquals(1.5f, out.scale)
        assertEquals(15f, out.rotationDegrees); assertEquals(300f, out.boxWidthDp)
        // Round trip keeps every field.
        val again = FontTemplates.parse(FontTemplates.encode(style))!!
        assertEquals(style, again)
    }

    @Test
    fun applyingAPlainTemplateClearsThePreviousTemplatesElements() {
        val fancy = FontTemplates.parse(
            """{"border":{"color":"#FF0000","width":4},"glow":{"blur":20},
                "shadow":{"blur":9},"bg":{"style":"BOX","color":"#00FF00"}}"""
        )!!.applyTo(TextLayer(flipH = true, boxWidthDp = 400f, opacity = 0.4f))
        val plain = FontTemplates.parse("""{"font":"jakarta","color":"#FFFFFF"}""")!!
            .applyTo(fancy)
        assertFalse(plain.borderEnabled)
        assertFalse(plain.glowEnabled)
        assertFalse(plain.shadowEnabled)
        assertEquals(TextBgStyle.NONE, plain.bgStyle)
        assertFalse(plain.flipH)
        assertEquals(0f, plain.boxWidthDp)
        assertEquals(1f, plain.opacity)
    }

    @Test
    fun staticDesignIsATemplateAndPlainFontFileIsNot() {
        val static = com.example.model.FontTemplate(
            "s", "Static", "Uploaded",
            FontTemplates.parse("""{"font":"bebas","color":"#FF0000"}""")!!
        )
        assertFalse(static.isAnimationTemplate)
        assertFalse(static.isFontFile)
        val fontFile = com.example.model.FontTemplate(
            "f", "My Font", "Uploaded",
            com.example.model.FontTemplateStyle(
                font = "custom:abc_MyFont.ttf", size = 30f, align = "center",
                sample = "My Font", fontFile = true
            )
        )
        assertTrue(fontFile.isFontFile)
        // Older stored font files have no marker; the plain stored design is recognised.
        val legacy = fontFile.copy(style = fontFile.style.copy(fontFile = false))
        assertTrue(legacy.isFontFile)
    }

    @Test
    fun eachAnimationKeepsItsOwnSettings() {
        var a = AnimationParams()
            .withType(false, AnimationType.SLIDE_LEFT)
            .withSetting(false, AnimationSetting(900, 200, 1.5f, "EASE_OUT"))
        // Selecting another animation starts from ITS defaults, not Slide Left's.
        a = a.withType(false, AnimationType.FADE)
        assertEquals(500L, a.inSetting.durationMs)
        assertEquals(0L, a.inSetting.delayMs)
        assertEquals(1f, a.inSetting.intensity)
        // Adjusting Fade does not touch Slide Left; going back restores it.
        a = a.withSetting(false, AnimationSetting(300, 0, 0.5f, "LINEAR"))
        a = a.withType(false, AnimationType.SLIDE_LEFT)
        assertEquals(900L, a.inSetting.durationMs)
        assertEquals(200L, a.inSetting.delayMs)
        assertEquals(1.5f, a.inSetting.intensity)
        assertEquals("EASE_OUT", a.inSetting.easing)
        a = a.withType(false, AnimationType.FADE)
        assertEquals(300L, a.inSetting.durationMs)
    }

    @Test
    fun entranceAndExitSettingsAreIndependent() {
        var a = AnimationParams()
            .withType(false, AnimationType.FADE)
            .withType(true, AnimationType.SLIDE_UP)
            .withSetting(true, AnimationSetting(250, 100, 0.5f, "EASE_IN"))
        assertEquals(500L, a.inSetting.durationMs)
        assertEquals(250L, a.outSetting.durationMs)
        a = a.withSetting(false, AnimationSetting(800, 0, 1f, "LINEAR"))
        assertEquals(800L, a.inSetting.durationMs)
        assertEquals(250L, a.outSetting.durationMs)
        assertEquals(100L, a.outSetting.delayMs)
    }

    @Test
    fun delayIntensityAndEasingShapeTheMotion() {
        val a = AnimationParams()
            .withType(false, AnimationType.FADE)
            .withSetting(false, AnimationSetting(1000, 500, 1f, "LINEAR"))
        assertEquals(0f, computeAnimationTransform(a, 250, 5000).alpha, 0.001f)
        assertEquals(0.5f, computeAnimationTransform(a, 1000, 5000).alpha, 0.001f)
        assertEquals(1f, computeAnimationTransform(a, 2000, 5000).alpha, 0.001f)
        assertEquals(0.25f, easeProgress(0.5f, "EASE_IN"), 0.001f)
        assertEquals(0.75f, easeProgress(0.5f, "EASE_OUT"), 0.001f)
        val strong = AnimationParams()
            .withType(false, AnimationType.SLIDE_LEFT)
            .withSetting(false, AnimationSetting(1000, 0, 2f, "LINEAR"))
        assertEquals(1f, computeAnimationTransform(strong, 500, 5000).offsetX, 0.001f)
    }

    @Test
    fun typewriterRevealsAndHidesLetters() {
        val a = AnimationParams()
            .withType(false, AnimationType.TYPEWRITER)
            .withSetting(false, AnimationSetting(1000, 0, 1f, "LINEAR"))
            .withType(true, AnimationType.TYPEWRITER)
            .withSetting(true, AnimationSetting(1000, 0, 1f, "LINEAR"))
        assertEquals(0f, typewriterProgress(a, 0, 4000)!!, 0.001f)
        assertEquals(0.5f, typewriterProgress(a, 500, 4000)!!, 0.001f)
        assertEquals(1f, typewriterProgress(a, 2000, 4000)!!, 0.001f)
        assertEquals(0.5f, typewriterProgress(a, 3500, 4000)!!, 0.001f)
        assertEquals(5, typewriterVisibleChars(0.5f, 10))
        assertEquals(0, typewriterVisibleChars(0f, 10))
        assertNull(typewriterProgress(AnimationParams(), 0, 4000))
    }

    @Test
    fun wrapperSampleNestedAnimSidesPercentColourAndTwoStopGradient() {
        val style = FontTemplates.parse(
            """{"title":"Wrapped","sample":"HELLO","style":{
                "fontFamily":"Bebas Neue","textColor":"rgb(100%,0%,0%)",
                "background":{"gradientColors":["#000000","#FFFFFF"]},
                "animation":{
                  "in":{"type":"slide_from_left","durationMs":15,"delay":0.2,
                        "intensity":150,"easing":"ease-out"},
                  "out":{"type":"fade_out","duration":0.3}}}}"""
        )!!
        assertEquals("HELLO", style.sample)
        assertEquals("bebas", style.font)
        assertEquals("#FF0000", style.color)
        assertEquals("BOX", style.bg.style)
        assertEquals("#000000", style.bg.color)
        assertEquals("#808080", style.bg.gradientMid)
        assertEquals("#FFFFFF", style.bg.gradientEnd)
        assertEquals("SLIDE_RIGHT", style.anim.inType)
        // Explicit milliseconds are clamped, never read as seconds.
        assertEquals(50L, style.anim.durationMs)
        assertEquals(200L, style.anim.delayMs)
        assertEquals(1.5f, style.anim.intensity, 0.001f)
        assertEquals("EASE_OUT", style.anim.easing)
        assertEquals("FADE", style.anim.outType)
        assertEquals(300L, style.anim.outDurationMs)
        assertEquals(0x80FF0000L, FontTemplates.argb("rgba(255,0,0,50%)", 0))
    }

    @Test
    fun stagedAnimationsStartAtTheirOwnLength() {
        assertEquals(
            com.example.model.CinematicBarReveal.DEFAULT_DURATION_MS,
            AnimationParams().withType(false, AnimationType.BAR_REVEAL)
                .inSetting.durationMs
        )
        assertEquals(
            1400L,
            AnimationParams().withType(false, AnimationType.TYPEWRITER)
                .inSetting.durationMs
        )
    }
}
