package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.catalog.KIND_EFFECT
import com.example.catalog.KIND_FILTER
import com.example.catalog.KIND_FONT_TEMPLATE
import com.example.catalog.UploadedItems
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

/** Something a picked file turned into that belongs on the timeline. */
sealed interface Imported {
    data class Visual(val uri: Uri, val isVideo: Boolean) : Imported
    data class Audio(val uri: Uri) : Imported
    /** startMs = null: put it at the playhead. */
    data class Caption(val text: String, val startMs: Long?, val durationMs: Long) : Imported
}

/**
 * Takes ANY picked file, identifies it by its CONTENT and sends it where it can be used:
 * picture / video / audio / PDF / subtitle / text go to the timeline, effect / filter / font files
 * go to their panel ([UploadedItems]), a ZIP is opened and every file inside is handled the same way.
 * Media is streamed into private storage (no size cap, readable after restart).
 */
object UniversalImport {
    private const val MAX_ZIP_ENTRIES = 200
    private const val MAX_ZIP_DEPTH = 3
    private const val MAX_ZIP_BYTES = 2L * 1024 * 1024 * 1024
    private const val MAX_PDF_PAGES = 30
    private const val MAX_TEXT_BYTES = 2L * 1024 * 1024

    private val DEFINITION_EXT = setOf(
        "kt", "glsl", "frag", "shader", "fx", "fs", "vert", "vs", "json", "cube", "3dl",
        "xml", "yaml", "yml", "ttf", "otf", "ttc"
    )
    private val DOCUMENT_EXT = setOf(
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "apk", "exe", "rar", "7z"
    )

    private val _toProject = MutableSharedFlow<List<Imported>>(extraBufferCapacity = 16)
    /** The open editor collects this and places the items on the timeline. */
    val toProject = _toProject.asSharedFlow()

    class Result {
        val added = ArrayList<String>()
        val failed = ArrayList<String>()
        val timeline = ArrayList<Imported>()
    }

    /** Upload button of a panel. Call off the main thread. */
    fun importIntoEditor(context: Context, kind: String, uris: List<Uri>): Result {
        val result = Result()
        uris.forEach { handleUri(context.applicationContext, kind, it, result) }
        if (result.timeline.isNotEmpty()) _toProject.tryEmit(result.timeline.toList())
        return result
    }

    /** The "Browse files" button of the media picker: only pictures / videos (PDF pages, ZIP contents too). */
    fun importVisuals(context: Context, uris: List<Uri>): Result {
        val result = Result()
        uris.forEach { handleUri(context.applicationContext, null, it, result) }
        return result
    }

    private fun handleUri(context: Context, kind: String?, uri: Uri, result: Result) {
        val name = displayName(context, uri)
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("could not open the file")
            val file = input.use { store(context, it, name, Long.MAX_VALUE) }
            route(context, kind, file, result, 0)
        } catch (e: Exception) {
            result.failed += "$name: ${e.message ?: "could not read the file"}"
        }
    }

    /** Streams [input] to filesDir/imports/<content hash>/<name>, so the same file is stored once. */
    private fun store(context: Context, input: InputStream, name: String, limit: Long): File {
        val root = File(context.filesDir, "imports").apply { mkdirs() }
        val temp = File(root, "tmp-${UUID.randomUUID()}")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            temp.outputStream().use { out ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > limit) error("file is too large")
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
            if (total == 0L) error("file is empty")
            val hash = digest.digest().joinToString("") { "%02x".format(it) }.take(16)
            val safe = name.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), "_").takeLast(80)
                .trimStart('.').ifBlank { "file" }
            val target = File(File(root, hash).apply { mkdirs() }, safe)
            if (!target.exists() && !temp.renameTo(target)) error("could not save the file")
            return target
        } finally {
            temp.delete()
        }
    }

    /** [kind] = null: media picker (pictures / videos only). */
    private fun route(context: Context, kind: String?, file: File, result: Result, depth: Int) {
        val name = file.name
        val ext = name.substringAfterLast('.', "").lowercase()
        val head = file.inputStream().use { s -> ByteArray(8).also { s.read(it) } }
        val magic = String(head, Charsets.ISO_8859_1)

        if (ext in DOCUMENT_EXT) return fail(context, file, result, "this document / package type cannot be used in a video")
        if (ext == "zip" || magic.startsWith("PK\u0003\u0004")) return unzip(context, kind, file, result, depth)
        if (ext == "svg") return fail(context, file, result, "SVG is not supported; save it as PNG")
        if (ext == "srt" || ext == "vtt") {
            if (kind == KIND_FONT_TEMPLATE) return fail(
                context, file, result,
                "this is a subtitle file, not a font template"
            )
            return subtitles(context, kind, file, result)
        }
        if (ext in DEFINITION_EXT || magic.startsWith("OTTO") || magic.startsWith("ttcf")) {
            return definition(context, kind, file, result)
        }
        if (magic.startsWith("%PDF")) {
            if (kind == KIND_FONT_TEMPLATE) return fail(
                context, file, result, "this is a PDF, not a font template"
            )
            return pdf(context, file, result)
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            if (kind == KIND_FONT_TEMPLATE) return fail(
                context, file, result,
                "this is a picture, not a font template; upload a template JSON or font file"
            )
            result.timeline += Imported.Visual(Uri.fromFile(file), false)
            result.added += name
            return
        }

        val tracks = trackMimes(file)
        val video = tracks.firstOrNull { it.startsWith("video/") }
        val audio = tracks.firstOrNull { it.startsWith("audio/") }
        when {
            video != null -> {
                if (kind == KIND_FONT_TEMPLATE) return fail(
                    context, file, result,
                    "this is a video, not a font template; upload a template JSON or font file"
                )
                if (!canDecode(video)) return fail(context, file, result, "this phone cannot play the video codec ($video)")
                result.timeline += Imported.Visual(Uri.fromFile(file), true)
                result.added += name
            }
            audio != null -> {
                if (kind == KIND_FONT_TEMPLATE) return fail(
                    context, file, result, "this is an audio file, not a font template"
                )
                if (kind == null) return fail(context, file, result, "audio files are added from the Audio section")
                if (!canDecode(audio)) return fail(context, file, result, "this phone cannot play the audio codec ($audio)")
                result.timeline += Imported.Audio(Uri.fromFile(file))
                result.added += name
            }
            else -> definition(context, kind, file, result) // text of any extension
        }
    }

    private fun fail(context: Context, file: File, result: Result, reason: String) {
        result.failed += "${file.name}: $reason"
        discard(context, file)
    }

    /** Removes a stored copy that nothing will refer to. */
    private fun discard(context: Context, file: File) {
        if (file.parentFile?.parentFile == File(context.filesDir, "imports")) {
            file.delete()
            file.parentFile?.delete() // only succeeds when empty
        }
    }

    private fun trackMimes(file: File): List<String> {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            (0 until extractor.trackCount).mapNotNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            extractor.release()
        }
    }

    private fun canDecode(mime: String): Boolean =
        mime.equals("audio/raw", true) || MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { info ->
            !info.isEncoder && info.supportedTypes.any { it.equals(mime, true) }
        }

    /** Effect / filter / font files: the panel they were picked in first, then whichever one understands them. */
    private fun definition(context: Context, kind: String?, file: File, result: Result) {
        val ext = file.extension.lowercase()
        if (kind == null) return fail(context, file, result, "not a picture or video")
        val isFont = ext in setOf("ttf", "otf", "ttc")
        val order = if (isFont) listOf(KIND_FONT_TEMPLATE)
        else listOf(kind, KIND_EFFECT, KIND_FILTER, KIND_FONT_TEMPLATE).distinct()

        var reason: String? = null
        for (target in order) {
            val r = UploadedItems.importFiles(context, target, listOf(Uri.fromFile(file)))
            if (r.added.isNotEmpty()) {
                val where = if (target == kind) "" else " → " + label(target)
                r.added.forEach { result.added += it + where }
                discard(context, file)
                return
            }
            if (reason == null) reason = r.failed.firstOrNull()
        }
        if ((ext == "txt" || ext == "md") && kind != KIND_FONT_TEMPLATE) {
            val text = readText(file).trim().take(500)
            if (text.isNotEmpty()) {
                result.timeline += Imported.Caption(text, null, 3000L)
                result.added += file.name
                discard(context, file)
                return
            }
        }
        result.failed += reason ?: "${file.name}: this file type cannot be used"
        discard(context, file)
    }

    private fun label(kind: String) = when (kind) {
        KIND_FONT_TEMPLATE -> "Font Template"
        KIND_FILTER -> "Filters"
        KIND_EFFECT -> "Effects"
        else -> "Visualizer"
    }

    private fun readText(file: File): String {
        if (file.length() > MAX_TEXT_BYTES) return ""
        return file.readText().removePrefix("\uFEFF")
    }

    private fun subtitles(context: Context, kind: String?, file: File, result: Result) {
        if (kind == null) return fail(context, file, result, "not a picture or video")
        val time = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{3})""")
        fun ms(g: List<String>, i: Int) =
            (g[i].toLongOrNull() ?: 0L) * 3_600_000 + g[i + 1].toLong() * 60_000 + g[i + 2].toLong() * 1000 + g[i + 3].toLong()
        val captions = readText(file).replace("\r", "").split(Regex("\n\\s*\n")).mapNotNull { block ->
            val lines = block.lines()
            val at = lines.indexOfFirst { time.containsMatchIn(it) }
            if (at < 0) return@mapNotNull null
            val g = time.find(lines[at])!!.groupValues
            val start = ms(g, 1)
            val end = ms(g, 5)
            val text = lines.drop(at + 1).joinToString("\n").replace(Regex("<[^>]+>"), "").trim()
            if (text.isEmpty() || end <= start) null else Imported.Caption(text, start, end - start)
        }.take(1000)
        if (captions.isEmpty()) return fail(context, file, result, "no subtitle lines found")
        result.timeline += captions
        result.added += "${file.name} (${captions.size} subtitles)"
        discard(context, file)
    }

    /** Every PDF page becomes a picture. */
    private fun pdf(context: Context, file: File, result: Result) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                for (i in 0 until minOf(renderer.pageCount, MAX_PDF_PAGES)) {
                    renderer.openPage(i).use { page ->
                        val scale = 1920f / maxOf(page.width, page.height, 1)
                        val bitmap = Bitmap.createBitmap(
                            (page.width * scale).toInt().coerceAtLeast(1),
                            (page.height * scale).toInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val out = File(file.parentFile, "${file.nameWithoutExtension}_p${i + 1}.png")
                        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        bitmap.recycle()
                        result.timeline += Imported.Visual(Uri.fromFile(out), false)
                    }
                }
                if (renderer.pageCount > MAX_PDF_PAGES) {
                    result.failed += "${file.name}: only the first $MAX_PDF_PAGES pages were added"
                }
            }
        }
        result.added += file.name
        file.delete()
    }

    private fun unzip(context: Context, kind: String?, file: File, result: Result, depth: Int) {
        if (depth >= MAX_ZIP_DEPTH) return fail(context, file, result, "ZIP files nested too deeply")
        var count = 0
        var total = 0L
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val entryName = entry.name.substringAfterLast('/')
                if (entry.isDirectory || entryName.isBlank() || entryName.startsWith(".") ||
                    entry.name.contains("__MACOSX")
                ) continue
                if (++count > MAX_ZIP_ENTRIES) {
                    result.failed += "${file.name}: too many files inside the ZIP"
                    break
                }
                try {
                    val out = store(context, zip, entryName, MAX_ZIP_BYTES - total)
                    total += out.length()
                    route(context, kind, out, result, depth + 1)
                } catch (e: Exception) {
                    result.failed += "$entryName: ${e.message ?: "could not read the file"}"
                }
            }
        }
        if (count == 0) result.failed += "${file.name}: the ZIP contains no files"
        discard(context, file)
    }

    private fun displayName(context: Context, uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
}
