package com.example

import com.example.catalog.*
import com.example.model.StickerLayer
import com.example.model.VideoEffectPreset
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CatalogItemTest {
    private fun effect(base: String) = CatalogItem(id = "fx1", kind = KIND_EFFECT, title = "Fx", baseEffect = base)

    @Test
    fun effectUsesABuiltInShader() {
        assertEquals(VideoEffectPreset.WAVY, effect("WAVY").basePreset)
        assertTrue(effect("WAVY").usable)
    }

    @Test
    fun effectsThisAppCannotRenderAreHidden() {
        assertNull(effect("DOES_NOT_EXIST").basePreset)
        assertFalse(effect("DOES_NOT_EXIST").usable)
        assertFalse("NONE has no shader", effect("NONE").usable)
    }

    @Test
    fun pictureStickerNeedsAnAddress() {
        val s = CatalogItem(id = "pic1", kind = KIND_STICKER, title = "P", assetType = "image")
        assertFalse(s.usable)
        assertTrue(s.copy(fileUrl = "https://x.example/catalog/pic1/file").usable)
        assertTrue(CatalogItem(id = "g1", kind = KIND_STICKER, title = "G", glyph = "🔥").usable)
    }

    @Test
    fun itemsAreKeyedPerKind() {
        assertEquals("effect:fx1", effect("WAVY").key)
        assertNotEquals(effect("WAVY").key, CatalogItem(id = "fx1", kind = KIND_STICKER, title = "x").key)
    }

    @Test
    fun serverJsonAndSavedListRoundTrip() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val fromServer = """{"id":"fx1","kind":"effect","title":"Fx","baseEffect":"RIPPLE","power":0.5,"speed":2,"extra":"ignored"}"""
        val item = json.decodeFromString(CatalogItem.serializer(), fromServer)
        assertEquals(2f, item.speed, 0f)
        val saved = SavedFile(listOf(SavedEntry(SOURCE_REMOTE, KIND_EFFECT, item.id, item), SavedEntry(SOURCE_BUILTIN, KIND_STICKER, "fire")))
        val back = json.decodeFromString(SavedFile.serializer(), json.encodeToString(SavedFile.serializer(), saved))
        assertEquals(saved, back)
        assertEquals("remote:effect:fx1", back.entries[0].key)
    }

    @Test
    fun stickerLayerWithoutPictureStaysOldFormat() {
        val json = Json { ignoreUnknownKeys = true }
        // a project saved before picture stickers existed has no imagePath
        val old = json.decodeFromString(StickerLayer.serializer(), """{"stickerId":"fire","glyph":"🔥","label":"Fire"}""")
        assertNull(old.imagePath)
    }

    @Test
    fun effectCarriesItsOwnOriginalKnobs() {
        val a = CatalogItem(id = "fxa", kind = KIND_EFFECT, title = "A", baseEffect = "WAVY", power = 0.4f, speed = 2f, size = 1.5f, blend = 0.6f)
        val b = CatalogItem(id = "fxb", kind = KIND_EFFECT, title = "B", baseEffect = "WAVY")
        assertEquals(com.example.model.EffectKnobs(0.4f, 2f, 1.5f, 0.6f), a.originalKnobs)
        // two effects on the same shader never share values
        assertEquals(com.example.model.EffectKnobs(0.7f, 1f, 1f, 1f), b.originalKnobs)
    }

    @Test
    fun originalKnobsAreKeptInsideTheSliderRanges() {
        val k = com.example.model.EffectKnobs(power = 5f, speed = 0f, size = 9f, blend = -1f).clamped()
        assertEquals(com.example.model.EffectKnobs(1f, 0.25f, 2f, 0f), k)
    }
}
