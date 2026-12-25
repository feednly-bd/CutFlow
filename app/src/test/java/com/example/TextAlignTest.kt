package com.example

import com.example.model.TextAlignMode
import com.example.model.TextLayer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class TextAlignTest {
    @Test fun fourAlignmentsInOrder() {
        assertEquals(listOf("Left", "Center", "Right", "Justify"), TextAlignMode.entries.map { it.label })
    }

    @Test fun defaultsToLeftAndRoundTrips() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        assertEquals(TextAlignMode.LEFT, TextLayer().textAlign)
        val back = json.decodeFromString<TextLayer>(json.encodeToString(TextLayer(textAlign = TextAlignMode.JUSTIFY, fontKey = "custom:ab_x.ttf")))
        assertEquals(TextAlignMode.JUSTIFY, back.textAlign)
        assertEquals("custom:ab_x.ttf", back.fontKey)
        // a project saved before this feature has no textAlign
        assertEquals(TextAlignMode.LEFT, json.decodeFromString<TextLayer>("""{"text":"hi"}""").textAlign)
        // box width (side handles): auto by default, round-trips when set
        assertEquals(0f, TextLayer().boxWidthDp)
        assertEquals(0f, json.decodeFromString<TextLayer>("""{"text":"hi"}""").boxWidthDp)
        assertEquals(
            140f,
            json.decodeFromString<TextLayer>(json.encodeToString(TextLayer(boxWidthDp = 140f))).boxWidthDp
        )
    }
}
