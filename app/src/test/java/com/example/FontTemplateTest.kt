package com.example

import com.example.catalog.CatalogItem
import com.example.catalog.KIND_FONT_TEMPLATE
import com.example.model.AnimationType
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
        val out = FontTemplates.parse("""{"size":999,"bg":{"padding":500,"opacity":9},"anim":{"durationMs":1}}""")!!.applyTo(TextLayer())
        assertEquals(60f, out.fontSizeSp)
        assertEquals(30f, out.bgPadding)
        assertEquals(1f, out.bgOpacity)
        assertEquals(100L, out.animation.durationMs)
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
    fun colourParsing() {
        assertEquals(0xFF112233L, FontTemplates.argb("#112233", 0))
        assertEquals(7L, FontTemplates.argb("zzz", 7L))
    }
}
