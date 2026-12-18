package com.example

import com.example.model.AudioLayer
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.MediaClip
import com.example.model.PipLayer
import com.example.templates.TemplateFile
import com.example.templates.TemplateRecipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TemplateFileTest {

    private fun recipe() = TemplateRecipe.fromProject(
        EditorProject(
            name = "mine",
            clips = listOf(MediaClip(uri = "content://a", type = ClipMediaType.VIDEO, trimEndMs = 3000L)),
            pipLayers = listOf(PipLayer(uri = "content://c", isVideo = true, startTimeMs = 500L, offsetX = 0.2f)),
            audioLayers = listOf(AudioLayer(uri = "content://music"))
        )
    )

    @Test
    fun roundTripKeepsEveryPositionAndSetting() {
        val r = recipe()
        val back = TemplateFile.decode(TemplateFile.encode(r, TemplateRecipe.slots(r)))
        assertEquals(r.clips.size, back.recipe.clips.size)
        assertEquals(500L, back.recipe.pipLayers[0].startTimeMs)
        assertEquals(0.2f, back.recipe.pipLayers[0].offsetX, 0f)
        assertEquals(TemplateRecipe.slots(r), back.slots)
    }

    @Test
    fun theFileIsNotAZipAndHoldsNoMedia() {
        val r = recipe()
        val bytes = TemplateFile.encode(r, TemplateRecipe.slots(r))
        assertEquals("CFTPL", String(bytes, 0, 5, Charsets.US_ASCII))
        assertFalse(bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())
        assertTrue(bytes.size < TemplateFile.MAX_BYTES)
        // nothing in the recipe points at a file
        assertTrue(r.clips.all { it.uri.isEmpty() })
        assertTrue(r.pipLayers.all { it.uri.isEmpty() })
        assertTrue(r.audioLayers.all { it.uri.isEmpty() })
    }

    @Test
    fun damagedOrForeignFilesAreRejected() {
        val r = recipe()
        val bytes = TemplateFile.encode(r, TemplateRecipe.slots(r))
        val tampered = bytes.copyOf().also { it[it.size - 3] = (it[it.size - 3].toInt() xor 0xFF).toByte() }
        for (bad in listOf(tampered, "PK\u0003\u0004 a zip".toByteArray(), ByteArray(10))) {
            try {
                TemplateFile.decode(bad)
                fail("should have been rejected")
            } catch (_: TemplateFile.InvalidTemplateFile) {
            }
        }
    }
}
