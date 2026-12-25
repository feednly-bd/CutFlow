package com.example

import com.example.media.Mp4CoverArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

class Mp4CoverArtTest {
    private fun box(type: String, body: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray()).put(body).array()

    @Test
    fun addsCoverWithoutMovingMediaData() {
        val head = box("ftyp", ByteArray(8))
        val moov = box("moov", box("mvhd", ByteArray(100)))
        val mdat = box("mdat", ByteArray(64) { it.toByte() })
        val file = File.createTempFile("cover", ".mp4").apply { writeBytes(head + moov + mdat) }
        assertTrue(Mp4CoverArt.embed(file, byteArrayOf(1, 2, 3)))
        val out = file.readBytes()
        assertEquals("free", String(out, head.size + 4, 4))
        val mdatAt = head.size + moov.size
        assertTrue(out.copyOfRange(mdatAt, mdatAt + mdat.size).contentEquals(mdat))
        assertEquals("moov", String(out, mdatAt + mdat.size + 4, 4))
        assertTrue(String(out, Charsets.ISO_8859_1).contains("covr"))
        file.delete()
    }
}
