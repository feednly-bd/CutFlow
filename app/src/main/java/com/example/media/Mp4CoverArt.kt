package com.example.media

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Embeds a JPEG as the cover art of an MP4 (moov/udta/meta/ilst/covr), which Android's gallery
 * thumbnails read. The new movie header is appended at the end of the file and the old one is marked
 * as free space, so no picture or sound data moves and no offset has to change.
 */
object Mp4CoverArt {

    fun embed(file: File, jpeg: ByteArray): Boolean = RandomAccessFile(file, "rw").use { raf ->
        val length = raf.length()
        var at = 0L
        var moovAt = -1L
        var moovSize = 0L
        while (at + 8 <= length) {
            raf.seek(at)
            var size = raf.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4).also { raf.readFully(it) }.toString(Charsets.ISO_8859_1)
            if (size == 1L) size = raf.readLong() else if (size == 0L) size = length - at
            if (size < 8 || at + size > length) return false
            if (type == "moov") {
                moovAt = at
                moovSize = size
            }
            at += size
        }
        // A broken tail or a 64-bit / oversized header: leave the file exactly as it is.
        if (at != length || moovAt < 0 || moovSize > 32L * 1024 * 1024) return false
        val moov = ByteArray(moovSize.toInt())
        raf.seek(moovAt)
        raf.readFully(moov)
        if (ByteBuffer.wrap(moov).int == 1) return false

        val children = moov.copyOfRange(8, moov.size)
        val updated = box("moov", withCover(children, jpeg))
        raf.seek(length)
        try {
            raf.write(updated)
        } catch (e: Throwable) {
            raf.setLength(length)
            throw e
        }
        raf.seek(moovAt + 4)
        raf.write("free".toByteArray(Charsets.ISO_8859_1))
        true
    }

    /** The moov children with the cover added inside udta (an existing udta keeps its other entries). */
    private fun withCover(children: ByteArray, jpeg: ByteArray): ByteArray {
        val kept = ByteArrayOutputStream()
        val udta = ByteArrayOutputStream()
        forEachBox(children) { type, start, size ->
            if (type == "udta") {
                forEachBox(children.copyOfRange(start + 8, start + size)) { inner, s, n ->
                    if (inner != "meta") udta.write(children, start + 8 + s, n)
                }
            } else kept.write(children, start, size)
        }
        val handler = box("hdlr", ByteArray(8) + "mdirappl".toByteArray(Charsets.ISO_8859_1) + ByteArray(9))
        // data: type 13 = JPEG, then a 4-byte locale.
        val data = box("data", byteArrayOf(0, 0, 0, 13, 0, 0, 0, 0) + jpeg)
        val meta = box("meta", ByteArray(4) + handler + box("ilst", box("covr", data)))
        udta.write(meta)
        kept.write(box("udta", udta.toByteArray()))
        return kept.toByteArray()
    }

    private inline fun forEachBox(data: ByteArray, action: (type: String, start: Int, size: Int) -> Unit) {
        var at = 0
        while (at + 8 <= data.size) {
            val size = ByteBuffer.wrap(data, at, 4).int
            if (size < 8 || size > data.size - at) break
            action(String(data, at + 4, 4, Charsets.ISO_8859_1), at, size)
            at += size
        }
    }

    private fun box(type: String, body: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + body.size).putInt(8 + body.size)
            .put(type.toByteArray(Charsets.ISO_8859_1)).put(body).array()
}
