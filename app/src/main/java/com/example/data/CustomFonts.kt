package com.example.data

import android.content.Context
import android.graphics.Typeface
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import java.io.File
import java.util.UUID

/**
 * Fonts the user uploaded (TTF / OTF / TTC). A file is copied into the app's private storage so projects keep
 * working after the original is moved or deleted. A text layer refers to one as `custom:<stored file name>`,
 * the same key in preview and export.
 */
object CustomFonts {
    const val PREFIX = "custom:"
    private const val DIR = "fonts"
    private const val MAX_BYTES = 30L * 1024 * 1024
    private val EXTENSIONS = setOf("ttf", "otf", "ttc")

    /** Fonts in the Font list (newest last). Compose-observable. */
    val fonts = mutableStateListOf<FontOption>()

    private var appContext: Context? = null
    private val families = HashMap<String, FontFamily?>()
    private val typefaces = HashMap<String, Typeface?>()

    fun init(context: Context) {
        appContext = context.applicationContext
        if (fonts.isNotEmpty()) return
        dir(context).listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in EXTENSIONS }
            ?.sortedBy { it.lastModified() }
            ?.forEach { f -> familyOf(f)?.let { fonts += FontOption(PREFIX + f.name, labelOf(f.name), it) } }
    }

    private fun dir(context: Context) = File(context.applicationContext.filesDir, DIR).apply { mkdirs() }

    private fun labelOf(storedName: String): String =
        storedName.substringAfter('_').substringBeforeLast('.').replace('_', ' ').ifBlank { "Custom font" }

    private fun fileFor(context: Context, key: String): File? {
        if (!key.startsWith(PREFIX)) return null
        val name = key.removePrefix(PREFIX)
        if (name.isEmpty() || '/' in name || '\\' in name) return null
        File(dir(context), name).takeIf { it.isFile }?.let { return it }
        // A template may name its font by the ORIGINAL file name ("MyFont.ttf")
        // while the stored copy carries a unique prefix. Resolve by the stored
        // suffix or by the font's label, so the template's own font is used
        // whichever order the font and the template were uploaded in.
        val wanted = name.substringBeforeLast('.').lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
        if (wanted.isEmpty()) return null
        return dir(context).listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in EXTENSIONS }
            ?.firstOrNull { f ->
                val stored = f.name.substringBeforeLast('.')
                val suffix = stored.substringAfter('_', stored)
                suffix.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "") == wanted ||
                    labelOf(f.name).lowercase()
                        .replace(Regex("[^\\p{L}\\p{N}]"), "") == wanted
            }
    }

    private fun familyOf(file: File): FontFamily? = runCatching { FontFamily(Font(file)) }.getOrNull()

    /** Compose family for a custom key, or null (not custom / file gone) so callers fall back to the default font. */
    fun familyFor(key: String): FontFamily? {
        if (!key.startsWith(PREFIX)) return null
        return families.getOrPut(key) {
            appContext?.let { c -> fileFor(c, key)?.let { familyOf(it) } }
        }
    }

    /** Android typeface for the exporter; null when [key] is not a custom font or its file is gone. */
    fun typefaceFor(context: Context, key: String): Typeface? {
        if (!key.startsWith(PREFIX)) return null
        return typefaces.getOrPut(key) {
            fileFor(context, key)?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
        }
    }

    /**
     * Deletes an uploaded font: its stored file, its Font-list entry and its cached
     * family / typeface. Text already using it falls back to the default font, exactly
     * as when the file is gone. Returns true when a font was removed.
     */
    fun delete(context: Context, key: String): Boolean {
        if (!key.startsWith(PREFIX)) return false
        val removed = fonts.removeAll { it.key == key }
        families.remove(key); typefaces.remove(key)
        val fileGone = fileFor(context, key)?.delete() ?: false
        return removed || fileGone
    }

    sealed interface Result {
        data class Ok(val option: FontOption) : Result
        data class Failed(val reason: String) : Result
    }

    private fun isFontData(h: ByteArray): Boolean {
        if (h.size < 4) return false
        val tag = String(h, 0, 4, Charsets.ISO_8859_1)
        return tag == "OTTO" || tag == "true" || tag == "ttcf" ||
            (h[0] == 0.toByte() && h[1] == 1.toByte() && h[2] == 0.toByte() && h[3] == 0.toByte())
    }

    /** Stores font [bytes] (picked file or a ZIP entry) and adds it to [fonts]. Call off the main thread. */
    fun importBytes(context: Context, display: String, bytes: ByteArray): Result {
        val app = context.applicationContext
        init(app)
        val ext = display.substringAfterLast('.', "").lowercase()
        if (ext !in EXTENSIONS) return Result.Failed("Choose a TTF, OTF or TTC font file")
        if (bytes.size > MAX_BYTES) return Result.Failed("Font file is too large (max 30 MB)")
        if (!isFontData(bytes.copyOfRange(0, minOf(4, bytes.size)))) return Result.Failed("This file is not a valid font")

        val base = display.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(40)
            .ifBlank { "Custom font" }.replace(' ', '_')
        val target = File(dir(app), "${UUID.randomUUID().toString().take(8)}_$base.$ext")
        return runCatching {
            target.writeBytes(bytes)
            val family = familyOf(target) ?: error("unreadable")
            Typeface.createFromFile(target) // throws when the system cannot load it
            val option = FontOption(PREFIX + target.name, labelOf(target.name), family)
            fonts += option
            Result.Ok(option)
        }.getOrElse {
            target.delete()
            Result.Failed("This file is not a valid font")
        }
    }
}
