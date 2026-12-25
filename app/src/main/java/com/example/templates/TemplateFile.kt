package com.example.templates

import android.content.Context
import com.example.model.EditorProject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The template file (.cftpl): everything about HOW a video was edited, and nothing else.
 *
 * It is NOT a ZIP and never carries media itself: no video, photo or audio is put in it. Media that must stay with a
 * template (Disabled clips, sticker pictures, picture backgrounds) is uploaded next to it as separate files and
 * referenced as "tplasset:N". It is a small binary container
 * around one JSON document: the edit structure of the project (every clip, overlay, text, sticker, effect and
 * animation with its position and settings, see [TemplateRecipe.fromProject]) plus the length of every clip slot.
 *
 *   bytes 0-4    "CFTPL"
 *   byte  5      format version (1)
 *   bytes 6-7    reserved (0)
 *   bytes 8-11   payload length, unsigned big-endian
 *   bytes 12-43  SHA-256 of the payload
 *   bytes 44-    payload = gzip( UTF-8 JSON {format, version, recipe, slots} )
 *
 * Same layout as cloudflare-worker/src/tplfile.js. The user never sees this file: it lives in the app's private
 * folder, is created when "Publish as Template" is tapped, is uploaded together with the exported MP4 and deleted.
 */
object TemplateFile {
    const val VERSION = 1
    const val FORMAT = "cutflow-template"
    const val MAX_BYTES = 1024 * 1024
    private const val MAX_JSON_BYTES = 4 * 1024 * 1024
    private const val HEADER = 44
    private val MAGIC = byteArrayOf(0x43, 0x46, 0x54, 0x50, 0x4C)   // "CFTPL"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** What a template file holds. */
    class Content(val recipe: EditorProject, val slots: List<TemplateSlot>)

    class InvalidTemplateFile(message: String) : Exception(message)

    fun encode(recipe: EditorProject, slots: List<TemplateSlot>): ByteArray {
        val doc = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("recipe", json.encodeToJsonElement(EditorProject.serializer(), recipe))
            put("slots", JsonArray(slots.map { s ->
                buildJsonObject {
                    put("ms", s.ms); put("video", s.video); put("overlay", s.overlay); put("locked", s.locked)
                }
            }))
        }
        val payload = ByteArrayOutputStream().also { bos ->
            GZIPOutputStream(bos).use { it.write(doc.toString().toByteArray(Charsets.UTF_8)) }
        }.toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(payload)
        return ByteBuffer.allocate(HEADER + payload.size).apply {
            put(MAGIC)
            put(VERSION.toByte())
            put(0); put(0)
            putInt(payload.size)          // big-endian
            put(hash)
            put(payload)
        }.array()
    }

    fun decode(bytes: ByteArray): Content {
        if (bytes.size < HEADER || !MAGIC.indices.all { bytes[it] == MAGIC[it] })
            throw InvalidTemplateFile("This is not a CutFlow template file.")
        if (bytes[5].toInt() != VERSION) throw InvalidTemplateFile("This template needs a newer version of the app.")
        val len = ByteBuffer.wrap(bytes, 8, 4).int
        if (len != bytes.size - HEADER) throw InvalidTemplateFile("The template file is damaged.")
        val payload = bytes.copyOfRange(HEADER, bytes.size)
        val hash = MessageDigest.getInstance("SHA-256").digest(payload)
        if (!hash.contentEquals(bytes.copyOfRange(12, 44))) throw InvalidTemplateFile("The template file is damaged.")
        val text = try {
            GZIPInputStream(payload.inputStream()).use { gz ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = gz.read(buf)
                    if (n < 0) break
                    if (out.size() + n > MAX_JSON_BYTES) throw InvalidTemplateFile("The template file is too large.")
                    out.write(buf, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            }
        } catch (e: InvalidTemplateFile) {
            throw e
        } catch (e: Exception) {
            throw InvalidTemplateFile("The template file is damaged.")
        }
        return try {
            val doc = json.parseToJsonElement(text).jsonObject
            if (doc["format"]?.jsonPrimitive?.content != FORMAT) throw InvalidTemplateFile("This is not a CutFlow template file.")
            Content(
                recipe = json.decodeFromJsonElement(EditorProject.serializer(), doc.getValue("recipe")),
                slots = doc.getValue("slots").jsonArray.map { json.decodeFromJsonElement(TemplateSlot.serializer(), it) }
            )
        } catch (e: InvalidTemplateFile) {
            throw e
        } catch (e: Exception) {
            throw InvalidTemplateFile("The template file is damaged.")
        }
    }

    /** The app's private folder for template files (not visible in the gallery or any file manager). */
    fun dir(context: Context): File = File(context.filesDir, "template_files").apply { mkdirs() }

    /** A freshly written template file and the media files that have to be uploaded with it. */
    class Built(val file: File, val assets: List<TemplateAsset>)

    /** Largest single stored media file (a Disabled clip, a sticker picture, a background). */
    const val MAX_ASSET_BYTES = 25L * 1024 * 1024

    /**
     * Writes a new template file for [project] into the private folder. [enabled] = one entry per clip slot (main
     * clips first, then overlays): true = the user may replace it, false = Disabled, its media is stored with the
     * template (listed in [Built.assets], referenced as "tplasset:N"). Default: the system's own choice.
     */
    fun create(context: Context, project: EditorProject, enabled: List<Boolean> = TemplateRecipe.autoEnabled(project)): Built {
        require(project.clips.isNotEmpty()) { "The project has no video clips." }
        require(enabled.any { it }) { "At least one clip must stay Enabled so the template has something to replace." }
        val assets = ArrayList<TemplateAsset>()
        val recipe = TemplateRecipe.fromProject(project, enabled, assets)
        require(recipe.clips.isNotEmpty()) { "The project has no video clips." }
        val bytes = encode(recipe, TemplateRecipe.slots(recipe))
        require(bytes.size <= MAX_BYTES) { "The edit of this video is too large to publish as a template." }
        val file = File(dir(context), "tpl_${UUID.randomUUID()}.cftpl").also { it.writeBytes(bytes) }
        return Built(file, assets)
    }
}
