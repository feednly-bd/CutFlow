package com.example.catalog

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.CustomFonts
import com.example.data.PresetCatalog
import com.example.model.AdjustParams
import com.example.model.CustomEffectDef
import com.example.model.CustomEffects
import com.example.model.EffectShader
import com.example.model.FilterPreset
import com.example.model.AnimationType
import com.example.model.FontTemplateAnim
import com.example.model.FontTemplateBg
import com.example.model.FontTemplateBorder
import com.example.model.FontTemplateGlow
import com.example.model.FontTemplateShadow
import com.example.model.FontTemplateStyle
import com.example.model.FontTemplates
import com.example.model.TextBgStyle
import com.example.model.VideoEffectPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** An uploaded colour filter: a colour matrix and/or Adjust values, or its own shader. */
@Serializable
data class UploadedFilter(
    val id: String,
    val title: String,
    val category: String = "Uploaded",
    /** 20-value colour matrix (Android order), empty when this filter has none. */
    val matrix: List<Float> = emptyList(),
    val adjust: AdjustParams = AdjustParams(),
    /** Own shader code (entry function [entry]); empty for matrix / adjust filters. */
    val shader: String = "",
    val entry: String = "",
    val power: Float = 0.9f,
    val speed: Float = 1f,
    val size: Float = 1f,
    val blend: Float = 1f,
    /** The parameters the file itself declares, with its original defaults. */
    val params: List<UploadedParam> = emptyList()
) {
    val isShader: Boolean get() = shader.isNotBlank() && entry.isNotBlank()
}

/**
 * THE Universal File Upload & Configuration System — the only upload system in the app.
 * Files the user uploads into Font Template / Effects / Visualizer / Filters.
 *
 * Every picked file is read, identified by its CONTENT (not only its name), converted into the
 * same definition the panels already use (a catalog item with its own shader, a font-template
 * design, a colour filter) and stored in the app's private storage, so it shows in its panel,
 * can be applied to the project at once and keeps working offline / after reopening the app.
 * Several files can be picked at once; a ZIP is opened and every usable file inside it is
 * imported. One bad file never stops the others: the result names what was added and what failed.
 *
 * Supported, per section:
 *  - Effects / Visualizer: .kt effect files (const val GLSL = """...""" + metadata), raw GLSL
 *    (.glsl/.frag/.shader/.txt), Shadertoy-style mainImage and plain void main() fragment shaders,
 *    JSON definitions (one object, an array, or {"items":[...]}), .cube LUTs and filter JSON
 *    (converted to a shader), ZIP archives of any of those.
 *  - Font Template: JSON designs (style object / catalog definition / array), font files
 *    (TTF/OTF/TTC become a template using that font), ZIP archives.
 *  - Filters: .cube LUTs, JSON colour matrix / Adjust values / preset name, shader files
 *    (.kt/.glsl/... run as a shader filter item), ZIP archives.
 */
object UploadedItems {
    const val PREFIX = "up-"
    private const val MAX_FILE_BYTES = 40L * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 200
    private const val MAX_ZIP_DEPTH = 3

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true; encodeDefaults = true }

    private val _effects = MutableStateFlow<List<CatalogItem>>(emptyList())
    private val _visualizers = MutableStateFlow<List<CatalogItem>>(emptyList())
    private val _fontTemplates = MutableStateFlow<List<CatalogItem>>(emptyList())
    private val _filters = MutableStateFlow<List<UploadedFilter>>(emptyList())
    val effects: StateFlow<List<CatalogItem>> = _effects.asStateFlow()
    val visualizers: StateFlow<List<CatalogItem>> = _visualizers.asStateFlow()
    val fontTemplates: StateFlow<List<CatalogItem>> = _fontTemplates.asStateFlow()
    val filters: StateFlow<List<UploadedFilter>> = _filters.asStateFlow()

    @Volatile private var loaded = false

    fun isUploadedId(id: String): Boolean = id.startsWith(PREFIX)

    /** Loads every uploaded item from private storage and registers shader code. Safe to call often. */
    fun init(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val app = context.applicationContext
            _effects.value = readItems(app, KIND_EFFECT).map { applyUser(app, it) }
            _visualizers.value = readItems(app, KIND_VISUALIZER).map { applyUser(app, it) }
            _fontTemplates.value = readItems(app, KIND_FONT_TEMPLATE).map { applyUser(app, it) }
            _filters.value = readFilters(app).map { applyUserFilter(app, it) }
            (_effects.value + _visualizers.value).forEach { registerItemShader(app, it) }
            _filters.value.filter { it.isShader }.forEach { registerFilterShader(app, it) }
            loaded = true
        }
    }

    /**
     * Deletes ONE uploaded item ([kind] = KIND_EFFECT / KIND_VISUALIZER / KIND_FILTER /
     * KIND_FONT_TEMPLATE): its stored definition, its saved Settings configuration and
     * its registered shader code, so it leaves its gallery at once and stays gone after
     * reopening the app. A font template that came from an uploaded font file deletes
     * that font file too (it leaves the Font list as well). Built-in and catalog items
     * are never touched: only an uploaded id ([isUploadedId]) can be deleted here.
     * Returns true when the item was there and is now deleted.
     */
    fun delete(context: Context, kind: String, id: String): Boolean {
        if (!isUploadedId(id)) return false
        init(context)
        val app = context.applicationContext
        // A font template from an uploaded font file: remember its font before it goes.
        val fontKey = if (kind == KIND_FONT_TEMPLATE)
            _fontTemplates.value.firstOrNull { it.id == id }
                ?.let { FontTemplates.parse(it.style)?.font }
                ?.takeIf { it.startsWith(CustomFonts.PREFIX) }
        else null
        val wasListed = when (kind) {
            KIND_EFFECT -> _effects.value.any { it.id == id }
            KIND_VISUALIZER -> _visualizers.value.any { it.id == id }
            KIND_FONT_TEMPLATE -> _fontTemplates.value.any { it.id == id }
            KIND_FILTER -> _filters.value.any { it.id == id }
            else -> false
        }
        val fileGone = File(dir(app, kind), "$id.json").delete()
        configFile(app, id).delete()
        when (kind) {
            KIND_EFFECT -> _effects.value = _effects.value.filter { it.id != id }
            KIND_VISUALIZER -> _visualizers.value = _visualizers.value.filter { it.id != id }
            KIND_FONT_TEMPLATE -> _fontTemplates.value = _fontTemplates.value.filter { it.id != id }
            KIND_FILTER -> _filters.value = _filters.value.filter { it.id != id }
        }
        CustomEffects.unregister(id)
        if (fontKey != null) CustomFonts.delete(app, fontKey)
        return wasListed || fileGone
    }

    private fun dir(context: Context, kind: String) =
        File(context.applicationContext.filesDir, "uploads/$kind").apply { mkdirs() }

    private fun readItems(context: Context, kind: String): List<CatalogItem> =
        (dir(context, kind).listFiles { f -> f.extension == "json" }?.toList() ?: emptyList())
            .sortedByDescending { it.lastModified() }
            .mapNotNull { f ->
                runCatching { json.decodeFromString(CatalogItem.serializer(), f.readText()) }.getOrNull()
                    ?.takeIf { it.kind == kind && it.usable }
                    ?.let { if (it.kind == KIND_FONT_TEMPLATE) refreshFontParams(it) else it }
            }
            .distinctBy { it.id }

    private fun readFilters(context: Context): List<UploadedFilter> =
        (dir(context, KIND_FILTER).listFiles { f -> f.extension == "json" }?.toList() ?: emptyList())
            .sortedByDescending { it.lastModified() }
            .mapNotNull { f -> runCatching { json.decodeFromString(UploadedFilter.serializer(), f.readText()) }.getOrNull() }
            .distinctBy { it.id }

    data class ImportResult(
        val added: List<String>, val failed: List<String>, val ids: List<String> = emptyList()
    )

    private val lastStoredIds = ArrayList<String>()
    private val importLock = Any()

    /**
     * Imports every picked file into [kind] (KIND_EFFECT / KIND_VISUALIZER / KIND_FONT_TEMPLATE /
     * KIND_FILTER). Call off the main thread. Each file is processed on its own: failures are
     * collected with their reason and never lose the files that worked.
     */
    fun importFiles(context: Context, kind: String, uris: List<Uri>): ImportResult =
        synchronized(importLock) { importFilesLocked(context, kind, uris) }

    private fun importFilesLocked(context: Context, kind: String, uris: List<Uri>): ImportResult {
        init(context)
        val app = context.applicationContext
        val added = ArrayList<String>()
        val failed = ArrayList<String>()
        synchronized(lastStoredIds) { lastStoredIds.clear() }
        for (uri in uris) {
            val name = displayName(app, uri)
            try {
                val bytes = app.contentResolver.openInputStream(uri)?.use { readCapped(it) }
                    ?: throw IllegalStateException("could not open the file")
                importBytes(app, kind, name, bytes, added, failed)
            } catch (e: Exception) {
                failed += "$name: ${e.message ?: "could not read the file"}"
            }
        }
        return ImportResult(added, failed, synchronized(lastStoredIds) { lastStoredIds.toList() })
    }

    private fun readCapped(input: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_FILE_BYTES) throw IllegalStateException("file is too large (max 40 MB)")
            out.write(buf, 0, n)
        }
        if (total == 0L) throw IllegalStateException("file is empty")
        return out.toByteArray()
    }

    private fun displayName(context: Context, uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    /** One file (or every file inside a ZIP). Appends titles to [added] and "name: reason" to [failed]. */
    private fun importBytes(
        context: Context, kind: String, name: String, bytes: ByteArray,
        added: MutableList<String>, failed: MutableList<String>, depth: Int = 0
    ) {
        if (isZip(name, bytes)) {
            if (depth >= MAX_ZIP_DEPTH) { failed += "$name: ZIP files nested too deeply"; return }
            var count = 0
            var any = false
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val entryName = entry.name.substringAfterLast('/')
                    if (entryName.isBlank() || entryName.startsWith(".") || entry.name.contains("__MACOSX")) continue
                    if (++count > MAX_ZIP_ENTRIES) { failed += "$name: too many files inside the ZIP"; break }
                    any = true
                    try {
                        val data = readCapped(zip)
                        importBytes(context, kind, entryName, data, added, failed, depth + 1)
                    } catch (e: Exception) {
                        failed += "$entryName: ${e.message ?: "could not read the file"}"
                    }
                }
            }
            if (!any) failed += "$name: the ZIP contains no files"
            return
        }
        try {
            val titles = process(context, kind, name, bytes)
            if (titles.isEmpty()) failed += "$name: ${unsupportedReason(kind, name)}"
            else added += titles
        } catch (e: Exception) {
            failed += "$name: ${e.message ?: "could not process the file"}"
        }
    }

    private fun isZip(name: String, bytes: ByteArray): Boolean =
        name.lowercase().endsWith(".zip") ||
            (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
                bytes[2] == 3.toByte() && bytes[3] == 4.toByte())

    private fun unsupportedReason(kind: String, name: String): String = when {
        isFontFile(name) -> "a font file belongs in Font Template"
        else -> when (kind) {
            KIND_FONT_TEMPLATE -> "not a font template design or font file"
            KIND_FILTER -> "not a filter file (.cube, JSON matrix/adjust, or shader)"
            else -> "not an effect file (.kt, GLSL shader, or JSON definition)"
        }
    }

    private fun isFontFile(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in setOf("ttf", "otf", "ttc")

    // ------------------------------------------------------------------ processing

    /** Converts one file into stored item(s) of [kind]; returns the titles added (empty = unsupported). */
    private fun process(context: Context, kind: String, name: String, bytes: ByteArray): List<String> {
        // Security: executable / binary code is never run or stored as an effect.
        if (isExecutable(bytes)) {
            throw IllegalStateException("executable/binary files are not allowed")
        }
        if (name.lowercase().endsWith(".vert") || name.lowercase().endsWith(".vs")) {
            throw IllegalStateException("a vertex shader alone cannot be used; upload its fragment shader")
        }
        if (isFontFile(name) || isFontData(bytes)) {
            if (kind != KIND_FONT_TEMPLATE) return emptyList()
            return listOf(importFontTemplate(context, name, bytes))
        }
        var text = decodeText(bytes).trim().trim('\uFEFF')
        if (text.isEmpty()) return emptyList()
        // XML wrapper: the shader / design inside CDATA or a <shader> element is the file.
        if (text.startsWith("<")) {
            text = xmlInner(text) ?: return emptyList()
        }
        // YAML configuration: flat keys plus an optional block-scalar shader become JSON.
        if (!looksLikeJson(text) && (name.lowercase().endsWith(".yaml") || name.lowercase().endsWith(".yml"))) {
            yamlToJson(text)?.let { return process(context, kind, name, it.toByteArray(Charsets.UTF_8)) }
            return emptyList()
        }
        return when (kind) {
            KIND_EFFECT, KIND_VISUALIZER -> processEffectLike(context, kind, name, text)
            KIND_FONT_TEMPLATE -> processFontTemplate(context, name, text)
            KIND_FILTER -> processFilter(context, name, text)
            else -> emptyList()
        }
    }

    /** Text files in UTF-8 or UTF-16 (with or without BOM) all read the same. */
    private fun decodeText(bytes: ByteArray): String = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
            bytes.toString(Charsets.UTF_16LE)
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
            bytes.toString(Charsets.UTF_16BE)
        bytes.size >= 4 && bytes[1] == 0.toByte() && bytes[3] == 0.toByte() &&
            bytes[0] != 0.toByte() && bytes[2] != 0.toByte() ->
            bytes.toString(Charsets.UTF_16LE)
        else -> bytes.toString(Charsets.UTF_8)
    }

    private fun isFontData(b: ByteArray): Boolean {
        if (b.size < 4) return false
        val tag = String(b, 0, 4, Charsets.ISO_8859_1)
        return tag == "OTTO" || tag == "true" || tag == "ttcf" ||
            (b[0] == 0.toByte() && b[1] == 1.toByte() && b[2] == 0.toByte() && b[3] == 0.toByte())
    }

    // ---- effects & visualizers ----

    private fun processEffectLike(context: Context, kind: String, name: String, text: String): List<String> {
        val items = ArrayList<CatalogItem>()
        when {
            isCube(name, text) || is3dl(name, text) -> {
                val matrix = (if (isCube(name, text)) cubeToMatrix(text) else lut3dlToMatrix(text))
                    ?: return emptyList()
                items += shaderItem(kind, titleOf(name), "Uploaded", matrixShader(matrix), entryOfMatrix(), 0.9f, 1f, 1f, 1f, "")
            }
            looksLikeJson(text) -> {
                for (obj in jsonObjects(text)) {
                    effectFromJson(kind, name, obj)?.let { items += it }
                }
                if (items.isEmpty()) {
                    // A filter JSON (matrix / adjust) uploaded here still works: it becomes a shader effect.
                    filterFromJson(name, text)?.let { f ->
                        val m = if (f.matrix.size == 20) f.matrix
                        else com.example.model.AdjustShader.fallbackMatrix(f.adjust).toList()
                        items += shaderItem(kind, f.title, "Uploaded", matrixShader(m), entryOfMatrix(), 0.9f, 1f, 1f, 1f, "")
                    }
                }
            }
            else -> {
                val parsed = parseShaderFile(name, text) ?: return emptyList()
                items += shaderItem(
                    kind, parsed.title, parsed.category, parsed.glsl, parsed.entry,
                    parsed.power, parsed.speed, parsed.size, parsed.blend, parsed.sizeLabel,
                    parsed.params
                )
            }
        }
        val stored = items.filter { it.usable }
        stored.forEach { storeItem(context, it) }
        return stored.map { it.title }
    }

    private fun effectFromJson(kind: String, name: String, obj: JsonObject): CatalogItem? {
        val title = str(obj, "title") ?: str(obj, "name") ?: str(obj, "label") ?: titleOf(name)
        val category = str(obj, "category") ?: "Uploaded"
        val shader = str(obj, "shader") ?: str(obj, "glsl") ?: str(obj, "code")
        val base = str(obj, "baseEffect") ?: str(obj, "base") ?: str(obj, "preset")
        val power = num(obj, "power") ?: num(obj, "intensity") ?: 0.7f
        val speed = num(obj, "speed") ?: 1f
        val size = num(obj, "size") ?: 1f
        val blend = num(obj, "blend") ?: num(obj, "opacity") ?: 1f
        if (!shader.isNullOrBlank()) {
            val norm = normalizeShader(shader) ?: return null
            val entry = str(obj, "entry")?.takeIf { CustomEffects.findEntry(norm, it) == it } ?: CustomEffects.findEntry(norm)
                ?: return null
            return shaderItem(
                kind, title, category, norm, entry, power, speed, size, blend,
                str(obj, "sizeLabel") ?: "",
                knobParams(
                    num(obj, "power") ?: num(obj, "intensity"), num(obj, "speed"),
                    num(obj, "size"), num(obj, "blend") ?: num(obj, "opacity")
                ) + jsonParams(obj) + shaderParams(shader, norm)
            )
        }
        // A definition that reuses a built-in shader with its own start values.
        val preset = VideoEffectPreset.entries.firstOrNull {
            it.name.equals(base, true) || it.label.equals(base, true)
        }?.takeIf { it != VideoEffectPreset.CUSTOM && it != VideoEffectPreset.NONE } ?: return null
        val id = newId(kind, title + preset.name + power + speed + size + blend)
        return CatalogItem(
            id = id, kind = kind, title = title.take(40), category = category.take(24),
            assetType = "definition", baseEffect = preset.name,
            power = power.coerceIn(0.1f, 1f), speed = speed.coerceIn(0.25f, 3f),
            size = size.coerceIn(0.5f, 2f), blend = blend.coerceIn(0f, 1f),
            params = (knobParams(power, speed, size, blend) + jsonParams(obj)).distinctBy { it.name }
        )
    }

    private fun shaderItem(
        kind: String, title: String, category: String, glsl: String, entry: String,
        power: Float, speed: Float, size: Float, blend: Float, sizeLabel: String,
        params: List<UploadedParam> = emptyList()
    ): CatalogItem {
        val id = newId(kind, title + glsl)
        return CatalogItem(
            id = id, kind = kind, title = title.take(40).ifBlank { "Uploaded" },
            category = category.take(24).ifBlank { "Uploaded" },
            assetType = "definition", baseEffect = VideoEffectPreset.CUSTOM.name,
            power = power.coerceIn(0.1f, 1f), speed = speed.coerceIn(0.25f, 3f),
            size = size.coerceIn(0.5f, 2f), blend = blend.coerceIn(0f, 1f),
            shader = glsl, entry = entry, sizeLabel = sizeLabel.take(24),
            params = params.distinctBy { it.name }.take(32)
        )
    }

    // ---- font templates ----

    private fun importFontTemplate(context: Context, name: String, bytes: ByteArray): String {
        val fontName = if (isFontFile(name)) name else titleOf(name).replace(' ', '_') + ".ttf"
        when (val r = CustomFonts.importBytes(context, fontName, bytes)) {
            is CustomFonts.Result.Failed -> throw IllegalStateException(r.reason)
            is CustomFonts.Result.Ok -> {
                val title = titleOf(name)
                val style = FontTemplateStyle(
                    font = r.option.key, color = "#FFFFFF", size = 30f, align = "center",
                    sample = title, fontFile = true
                )
                val item = CatalogItem(
                    id = newId(KIND_FONT_TEMPLATE, title + r.option.key),
                    kind = KIND_FONT_TEMPLATE, title = title.take(40), category = "Uploaded",
                    assetType = "definition", style = FontTemplates.encode(style),
                    params = fontParams(style)
                )
                storeItem(context, item)
                return item.title
            }
        }
    }

    private fun processFontTemplate(context: Context, name: String, text: String): List<String> {
        val items = ArrayList<CatalogItem>()
        val objects = if (looksLikeJson(text)) jsonObjects(text) else emptyList()
        if (objects.isEmpty()) {
            // A .kt/.txt/.md file that carries design JSON inside it: every
            // balanced {...} object that is a real design becomes a template.
            var i = 0
            while (i < text.length && items.size < 50) {
                val start = text.indexOf('{', i)
                if (start < 0) break
                val end = matchingBrace(text, start)
                if (end == null) break
                val item = fontTemplateFromJson(name, text.substring(start, end + 1))
                if (item != null) {
                    items += item
                    i = end + 1
                } else {
                    i = start + 1
                }
            }
        } else {
            for (obj in objects) fontTemplateFromObject(name, obj)?.let { items += it }
        }
        val stored = items.filter { it.usable }
        stored.forEach { storeItem(context, it) }
        return stored.map { it.title }
    }

    private fun fontTemplateFromJson(name: String, text: String): CatalogItem? {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        return fontTemplateFromObject(name, obj)
    }

    private fun fontTemplateFromObject(name: String, obj: JsonObject): CatalogItem? {
        val title = str(obj, "title") ?: str(obj, "name") ?: str(obj, "label") ?: titleOf(name)
        val category = str(obj, "category") ?: "Uploaded"
        // The design may be nested (style/design/template/data/config, as an
        // object or as JSON text) or be the object itself. A nested design that
        // does not parse fails the file: it is NEVER replaced by defaults.
        val styleEl = listOf("style", "design", "template", "data", "config")
            .firstNotNullOfOrNull { k -> obj[k]?.takeIf { it !is kotlinx.serialization.json.JsonNull } }
        val style: FontTemplateStyle = when (styleEl) {
            is JsonObject -> FontTemplates.parse(styleEl.toString()) ?: return null
            is JsonPrimitive -> styleEl.content.takeIf { it.isNotBlank() }
                ?.let { FontTemplates.parse(it) } ?: return null
            null -> FontTemplates.parse(obj.toString()) ?: return null
            else -> return null
        }
        val outerSample = str(obj, "sample") ?: str(obj, "sampleText") ?: str(obj, "text")
        val withSample = if (style.sample.isBlank()) {
            style.copy(sample = outerSample ?: title)
        } else style
        // Parameters the file itself declares (top level or inside the design):
        // ones that name a design field set that field's starting value, the
        // rest stay as this template's own extra settings.
        val declared = (jsonParams(obj) +
            ((styleEl as? JsonObject)?.let { jsonParams(it) } ?: emptyList()))
            .distinctBy { it.name }
        val mappedValues = HashMap<String, List<Float>>()
        val extraParams = ArrayList<UploadedParam>()
        for (param in declared) {
            val canonical = canonicalFontParam(param.name)
            if (canonical != null) mappedValues[canonical] = param.values
            else extraParams += param
        }
        val effective = if (mappedValues.isEmpty()) withSample
            else applyFontValues(withSample, mappedValues)
        val params = fontParamsFor(effective, extraParams)
        return CatalogItem(
            id = newId(
                KIND_FONT_TEMPLATE,
                title + "|" + category + "|" + FontTemplates.encode(effective) + "|" +
                    params.joinToString(",") { it.name + "=" + it.values.joinToString("/") }
            ),
            kind = KIND_FONT_TEMPLATE, title = title.take(80), category = category.take(40),
            assetType = "definition", style = FontTemplates.encode(effective),
            params = params
        )
    }

    /** A declared parameter name -> the design field it controls, or null for a free extra. */
    private fun canonicalFontParam(name: String): String? {
        if (name.startsWith("font_")) return name
        return when (name.lowercase().replace("_", "").replace("-", "")) {
            "size", "fontsize", "textsize" -> "font_size"
            "color", "colour", "textcolor", "textcolour" -> "font_color"
            "opacity", "alpha", "textopacity" -> "font_opacity"
            "bold" -> "font_bold"
            "italic" -> "font_italic"
            "underline" -> "font_underline"
            "align", "textalign", "alignment" -> "font_align"
            "letterspacing", "tracking" -> "font_letter_spacing"
            "lineheight", "leading" -> "font_line_height"
            "bgstyle", "backgroundstyle" -> "font_bg_style"
            "bgcolor", "backgroundcolor" -> "font_bg_color"
            "bgopacity", "backgroundopacity" -> "font_bg_opacity"
            "bgpadding", "padding" -> "font_bg_padding"
            "bgcorner", "corner", "cornerradius" -> "font_bg_corner"
            "shadowblur" -> "font_shadow_blur"
            "shadowopacity" -> "font_shadow_opacity"
            "borderwidth", "strokewidth" -> "font_border_width"
            "glowblur" -> "font_glow_blur"
            "shadowdx", "shadowoffsetx" -> "font_shadow_dx"
            "shadowdy", "shadowoffsety" -> "font_shadow_dy"
            "shadowcolor" -> "font_shadow_color"
            "bordercolor", "strokecolor" -> "font_border_color"
            "borderopacity", "strokeopacity" -> "font_border_opacity"
            "glowcolor" -> "font_glow_color"
            "glowopacity" -> "font_glow_opacity"
            "bggradientmid", "gradientmid" -> "font_bg_gradient_mid"
            "bggradientend", "gradientend" -> "font_bg_gradient_end"
            "positionx", "offsetx" -> "font_position_x"
            "positiony", "offsety" -> "font_position_y"
            "scale" -> "font_scale"
            "rotation", "angle" -> "font_rotation"
            "boxwidth" -> "font_box_width"
            "duration", "durationms", "animduration", "animationduration" ->
                "font_anim_duration"
            "delay", "delayms", "animdelay" -> "font_anim_delay"
            "intensity", "strength", "power" -> "font_anim_intensity"
            "easing", "ease" -> "font_anim_easing"
            else -> null
        }
    }

    // ---- filters ----

    private fun processFilter(context: Context, name: String, text: String): List<String> {
        val filters = ArrayList<UploadedFilter>()
        when {
            isCube(name, text) || is3dl(name, text) -> {
                val matrix = (if (isCube(name, text)) cubeToMatrix(text) else lut3dlToMatrix(text))
                    ?: return emptyList()
                filters += UploadedFilter(
                    id = newId(KIND_FILTER, titleOf(name) + matrix.joinToString()),
                    title = titleOf(name).take(40), matrix = matrix
                )
            }
            looksLikeJson(text) -> {
                for (obj in jsonObjects(text)) filterFromObject(name, obj)?.let { filters += it }
                if (filters.isEmpty()) {
                    // An effect JSON uploaded here works as a shader filter.
                    for (obj in jsonObjects(text)) {
                        effectFromJson(KIND_EFFECT, name, obj)?.let { item ->
                            if (item.isCustom) filters += UploadedFilter(
                                id = newId(KIND_FILTER, item.title + item.shader),
                                title = item.title, shader = item.shader, entry = item.entry,
                                power = item.power, speed = item.speed, size = item.size, blend = item.blend,
                                params = item.params
                            )
                        }
                    }
                }
            }
            else -> {
                val parsed = parseShaderFile(name, text) ?: return emptyList()
                filters += UploadedFilter(
                    id = newId(KIND_FILTER, parsed.title + parsed.glsl),
                    title = parsed.title.take(40), shader = parsed.glsl, entry = parsed.entry,
                    power = parsed.power, speed = parsed.speed, size = parsed.size, blend = parsed.blend,
                    params = parsed.params
                )
            }
        }
        filters.forEach { storeFilter(context, it) }
        return filters.map { it.title }
    }

    private fun filterFromJson(name: String, text: String): UploadedFilter? =
        jsonObjects(text).firstNotNullOfOrNull { filterFromObject(name, it) }

    private fun filterFromObject(name: String, obj: JsonObject): UploadedFilter? {
        val title = (str(obj, "title") ?: str(obj, "name") ?: str(obj, "label") ?: titleOf(name)).take(40)
        val category = (str(obj, "category") ?: "Uploaded").take(24)
        // Colour matrix: 20 values, or 16 (4x4), or 9 (3x3).
        val matrixEl = obj["matrix"] ?: obj["colorMatrix"] ?: obj["colourMatrix"] ?: obj["values"]
        val rawMatrix = (matrixEl as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toFloat() }
        if (rawMatrix != null && rawMatrix.size in listOf(9, 16, 20)) {
            val matrix = expandMatrix(rawMatrix)
            return UploadedFilter(
                id = newId(KIND_FILTER, title + matrix.joinToString()),
                title = title, category = category, matrix = matrix
            )
        }
        // A built-in preset by name.
        val presetName = str(obj, "preset") ?: str(obj, "baseFilter") ?: str(obj, "filter")
        val preset = FilterPreset.entries.firstOrNull {
            it.name.equals(presetName, true) || it.label.equals(presetName, true)
        }?.takeIf { it != FilterPreset.NONE }
        if (preset != null) {
            val matrix = PresetCatalog.presetMatrix(preset).toList()
            return UploadedFilter(
                id = newId(KIND_FILTER, title + preset.name), title = title,
                category = category, matrix = matrix
            )
        }
        // Adjust values, nested under "adjust" or at the top level.
        val adjObj = (obj["adjust"] as? JsonObject) ?: obj
        val adjust = adjustFromObject(adjObj)
        if (adjust != null && !adjust.isNeutral) {
            return UploadedFilter(
                id = newId(KIND_FILTER, title + adjust.toString()),
                title = title, category = category, adjust = adjust,
                params = (jsonParams(obj) + adjustParams(adjObj, adjust)).distinctBy { it.name }
            )
        }
        return null
    }

    private fun expandMatrix(raw: List<Float>): List<Float> = when (raw.size) {
        20 -> raw
        16 -> listOf(
            raw[0], raw[1], raw[2], raw[3], raw[4] * 255f,
            raw[5], raw[6], raw[7], raw[8], raw[9] * 255f,
            raw[10], raw[11], raw[12], raw[13], raw[14] * 255f,
            0f, 0f, 0f, 1f, 0f
        )
        else -> listOf( // 9
            raw[0], raw[1], raw[2], 0f, 0f,
            raw[3], raw[4], raw[5], 0f, 0f,
            raw[6], raw[7], raw[8], 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    }

    private fun adjustFromObject(obj: JsonObject): AdjustParams? {
        fun v(vararg keys: String): Float? {
            for (k in keys) num(obj, k)?.let { return it }
            return null
        }
        val fields = listOf(
            v("exposure"), v("brilliance"), v("highlights"), v("shadows"), v("contrast"),
            v("brightness"), v("blackPoint", "black_point"), v("saturation"), v("vibrance"),
            v("warmth", "temperature"), v("tint"), v("sharpness", "sharpen"),
            v("definition", "clarity"), v("noiseReduction", "noise_reduction"), v("vignette")
        )
        if (fields.all { it == null }) return null
        // Values written on a -1..1 scale are scaled to the app's -100..100.
        val maxAbs = fields.filterNotNull().maxOfOrNull { kotlin.math.abs(it) } ?: 0f
        val scale = if (maxAbs in 0.0001f..1f) 100f else 1f
        fun f(i: Int, lo: Float, hi: Float) = ((fields[i] ?: 0f) * scale).coerceIn(lo, hi)
        return AdjustParams(
            exposure = f(0, -100f, 100f), brilliance = f(1, -100f, 100f),
            highlights = f(2, -100f, 100f), shadows = f(3, -100f, 100f),
            contrast = f(4, -100f, 100f), brightness = f(5, -100f, 100f),
            blackPoint = f(6, -100f, 100f), saturation = f(7, -100f, 100f),
            vibrance = f(8, -100f, 100f), warmth = f(9, -100f, 100f),
            tint = f(10, -100f, 100f), sharpness = f(11, 0f, 100f),
            definition = f(12, 0f, 100f), noiseReduction = f(13, 0f, 100f),
            vignette = f(14, 0f, 100f)
        )
    }

    // ---- .cube LUT ----

    private fun isCube(name: String, text: String): Boolean =
        name.lowercase().endsWith(".cube") || text.contains("LUT_3D_SIZE")

    /**
     * A .cube 3D LUT as the closest colour matrix (least-squares fit over every LUT entry).
     * The matrix runs in the same preview/export colour path as the built-in filters and the
     * Intensity slider blends it, exactly like a preset filter.
     */
    private fun cubeToMatrix(text: String): List<Float>? {
        var size = 0
        val entries = ArrayList<FloatArray>()
        for (line in text.lineSequence()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (t.startsWith("LUT_3D_SIZE")) {
                size = t.substringAfterLast(' ').toIntOrNull() ?: 0
                continue
            }
            if (t[0].isLetter()) continue // TITLE / DOMAIN_* / LUT_1D_SIZE ...
            val parts = t.split(Regex("\\s+")).mapNotNull { it.toFloatOrNull() }
            if (parts.size >= 3) entries += floatArrayOf(parts[0], parts[1], parts[2])
        }
        if (size < 2 || entries.size < size * size * size) return null
        // Normal equations for out = a*r + b*g + c*b + d, per channel.
        val ata = Array(4) { DoubleArray(4) }
        val atb = Array(3) { DoubleArray(4) }
        val denom = (size - 1).toDouble()
        var idx = 0
        for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
            val e = entries[idx++]
            val x = doubleArrayOf(r / denom, g / denom, b / denom, 1.0)
            for (i in 0..3) {
                for (j in 0..3) ata[i][j] += x[i] * x[j]
                for (c in 0..2) atb[c][i] += x[i] * e[c]
            }
        }
        val rows = (0..2).map { c -> solve4(ata, atb[c]) ?: return null }
        return listOf(
            rows[0][0].toFloat(), rows[0][1].toFloat(), rows[0][2].toFloat(), 0f, (rows[0][3] * 255).toFloat(),
            rows[1][0].toFloat(), rows[1][1].toFloat(), rows[1][2].toFloat(), 0f, (rows[1][3] * 255).toFloat(),
            rows[2][0].toFloat(), rows[2][1].toFloat(), rows[2][2].toFloat(), 0f, (rows[2][3] * 255).toFloat(),
            0f, 0f, 0f, 1f, 0f
        )
    }

    private fun solve4(aIn: Array<DoubleArray>, bIn: DoubleArray): DoubleArray? {
        val a = Array(4) { i -> DoubleArray(5) { j -> if (j < 4) aIn[i][j] else bIn[i] } }
        for (col in 0..3) {
            var pivot = col
            for (r in col + 1..3) if (kotlin.math.abs(a[r][col]) > kotlin.math.abs(a[pivot][col])) pivot = r
            if (kotlin.math.abs(a[pivot][col]) < 1e-12) return null
            if (pivot != col) { val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp }
            for (r in 0..3) {
                if (r == col) continue
                val factor = a[r][col] / a[col][col]
                for (j in col..4) a[r][j] -= factor * a[col][j]
            }
        }
        return DoubleArray(4) { a[it][4] / a[it][it] }
    }

    // ---- shader files ----

    private data class ParsedShader(
        val title: String, val category: String, val glsl: String, val entry: String,
        val power: Float, val speed: Float, val size: Float, val blend: Float, val sizeLabel: String,
        val params: List<UploadedParam> = emptyList()
    )

    private fun parseShaderFile(name: String, text: String): ParsedShader? {
        // Kotlin effect file: metadata consts + const val GLSL = """..."""
        val triple = Regex("const\\s+val\\s+(?:GLSL|SHADER)\\s*=\\s*\"{3}([\\s\\S]*?)\"{3}").find(text)
        if (triple != null) {
            val glsl = normalizeShader(triple.groupValues[1]) ?: return null
            val entry = CustomEffects.findEntry(glsl) ?: return null
            fun meta(key: String): String? =
                Regex("""const\s+val\s+$key\s*=\s*"([^"]*)"""").find(text)?.groupValues?.get(1)
            fun metaNum(key: String): Float? =
                Regex("""const\s+val\s+$key\s*=\s*([0-9]*\.?[0-9]+)f?""").find(text)?.groupValues?.get(1)?.toFloatOrNull()
            val power = metaNum("POWER") ?: metaNum("DEFAULT_POWER")
            val speed = metaNum("SPEED") ?: metaNum("DEFAULT_SPEED")
            val size = metaNum("SIZE") ?: metaNum("DEFAULT_SIZE")
            val blend = metaNum("BLEND") ?: metaNum("DEFAULT_BLEND")
            return ParsedShader(
                title = (meta("TITLE") ?: meta("LABEL") ?: titleOf(name)).take(40),
                category = (meta("CATEGORY") ?: "Uploaded").take(24),
                glsl = glsl, entry = entry,
                power = power ?: 0.7f, speed = speed ?: 1f,
                size = size ?: 1f, blend = blend ?: 1f,
                sizeLabel = (meta("SIZE_LABEL") ?: "").take(24),
                params = knobParams(power, speed, size, blend) +
                    shaderParams(triple.groupValues[1], glsl) + kotlinConstParams(text, glsl)
            )
        }
        val glsl = normalizeShader(text) ?: return null
        val entry = CustomEffects.findEntry(glsl) ?: return null
        return ParsedShader(
            titleOf(name).take(40), "Uploaded", glsl, entry, 0.8f, 1f, 1f, 1f, "",
            params = shaderParams(text, glsl)
        )
    }

    /**
     * Brings common shader shapes into the app's entry form `vec3 f(vec2 uv, float t, float pw)`:
     * the app's own files pass through, Shadertoy mainImage and plain void main() fragment
     * shaders are wrapped, declarations the app already provides are removed.
     */
    private fun normalizeShader(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty() || s.length > CustomEffects.MAX_GLSL + 4000) {
            if (s.length > CustomEffects.MAX_GLSL) return null
            if (s.isEmpty()) return null
        }
        s = s.replace(Regex("""(?m)^\s*#\s*(version|extension|pragma).*$"""), "")
        s = s.replace(Regex("""(?m)^\s*precision\s+\w+\s+\w+\s*;"""), "")
        // Uniform / varying declarations: the app supplies its own; foreign ones would be refused.
        s = s.replace(Regex("""(?m)^\s*(uniform|varying|attribute)\s+[^;{]*;"""), "")
        s = s.trim()

        if (CustomEffects.findEntry(s) != null) {
            val entry = CustomEffects.findEntry(s)!!
            return if (CustomEffects.isSafe(s, entry)) s else null
        }

        // Shadertoy: void mainImage(out vec4 fragColor, in vec2 fragCoord) { ... }
        val mainImage = Regex("""void\s+mainImage\s*\(\s*out\s+vec4\s+(\w+)\s*,\s*(?:in\s+)?vec2\s+(\w+)\s*\)\s*\{""").find(s)
        if (mainImage != null) {
            val colorVar = mainImage.groupValues[1]
            val coordVar = mainImage.groupValues[2]
            val open = s.indexOf('{', mainImage.range.first)
            val close = matchingBrace(s, open) ?: return null
            val helpers = s.substring(0, mainImage.range.first).trim()
            var body = s.substring(open + 1, close)
            body = adaptBody(body, colorVar, coordVar)
            val entry = "fxUploaded"
            val wrapped = (if (helpers.isNotBlank()) helpers + "\n" else "") +
                "vec3 $entry(vec2 uv, float t, float pw) {\n" +
                "vec4 $colorVar = vec4(0.0);\nvec2 $coordVar = uv * uRes;\n" +
                body + "\nreturn $colorVar.rgb;\n}"
            return if (CustomEffects.isSafe(wrapped, entry)) wrapped else null
        }

        // Plain fragment shader: void main() { gl_FragColor = ...; }
        val main = Regex("""void\s+main\s*\(\s*\)\s*\{""").find(s)
        if (main != null && s.contains("gl_FragColor")) {
            val open = s.indexOf('{', main.range.first)
            val close = matchingBrace(s, open) ?: return null
            val helpers = s.substring(0, main.range.first).trim()
            var body = s.substring(open + 1, close)
            body = body.replace("gl_FragColor", "fragColor")
            body = adaptBody(body, "fragColor", null)
            val entry = "fxUploaded"
            val wrapped = (if (helpers.isNotBlank()) helpers + "\n" else "") +
                "vec3 $entry(vec2 uv, float t, float pw) {\n" +
                "vec4 fragColor = vec4(0.0);\n" +
                body + "\nreturn fragColor.rgb;\n}"
            return if (CustomEffects.isSafe(wrapped, entry)) wrapped else null
        }
        return null
    }

    private fun adaptBody(body: String, colorVar: String, coordVar: String?): String {
        var b = body
        b = b.replace(Regex("""\biResolution\.xy\b"""), "uRes")
        b = b.replace(Regex("""\biResolution\b"""), "vec3(uRes, 1.0)")
        b = b.replace(Regex("""\biTime\b"""), "t")
        b = b.replace(Regex("""\biMouse\b"""), "vec4(0.0)")
        // texture(iChannel0, p) / texture2D(uTex, p) -> src(p)
        b = b.replace(Regex("""\btexture(?:2D)?\s*\(\s*\w+\s*,"""), "src(")
        // Common varying names for the picture coordinates.
        b = b.replace(Regex("""\b(vUv|vTexCoord|v_texcoord|texCoord|vUV|ISF_FragNormCoord)\b"""), "uv")
        b = b.replace(Regex("""\bIMG_THIS_PIXEL\s*\(\s*\w*\s*\)"""), "src(uv)")
        b = b.replace(Regex("""\bIMG_PIXEL\s*\(\s*\w+\s*,"""), "src(")
        b = b.replace(Regex("""\bRENDERSIZE\b"""), "uRes")
        b = b.replace(Regex("""\bTIME\b"""), "t")
        return b
    }

    private fun matchingBrace(s: String, open: Int): Int? {
        var depth = 0
        for (i in open until s.length) {
            when (s[i]) {
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return i }
            }
        }
        return null
    }

    private fun entryOfMatrix(): String = "fxUploadedMatrix"

    /** A colour matrix as a shader, for matrix/LUT files uploaded into Effects / Visualizer. */
    private fun matrixShader(m: List<Float>): String {
        fun f(v: Float): String {
            val s = String.format(java.util.Locale.US, "%.5f", v)
            return if (s.contains('.')) s else "$s.0"
        }
        return """
            vec3 fxUploadedMatrix(vec2 uv, float t, float pw) {
                vec3 c = src(uv).rgb;
                vec3 o;
                o.r = ${f(m[0])} * c.r + ${f(m[1])} * c.g + ${f(m[2])} * c.b + ${f(m[4] / 255f)};
                o.g = ${f(m[5])} * c.r + ${f(m[6])} * c.g + ${f(m[7])} * c.b + ${f(m[9] / 255f)};
                o.b = ${f(m[10])} * c.r + ${f(m[11])} * c.g + ${f(m[12])} * c.b + ${f(m[14] / 255f)};
                return clamp(mix(c, o, pw), 0.0, 1.0);
            }
        """.trimIndent()
    }

    // ---- storage ----

    private fun storeItem(context: Context, rawItem: CatalogItem) {
        val item = if (rawItem.kind == KIND_FONT_TEMPLATE) refreshFontParams(rawItem) else rawItem
        // Compatibility test before the file is published as usable: its shader must
        // actually compile in the preview runtime, with its own parameters baked in.
        if (item.isCustom) compileTest(item.shader, item.entry, item.params)
        val file = File(dir(context, item.kind), item.id + ".json")
        writeAtomic(file, json.encodeToString(CatalogItem.serializer(), item))
        synchronized(lastStoredIds) { lastStoredIds += item.id }
        // Re-uploading a file the user already configured keeps their saved settings
        // in the list too, exactly as on app start; the file keeps the originals.
        val user = userConfig(context, item.id).user
        val shown = if (user.isEmpty()) item else withValues(item, user)
        registerItemShader(context, shown)
        when (shown.kind) {
            KIND_EFFECT -> _effects.value = listOf(shown) + _effects.value.filter { it.id != shown.id }
            KIND_VISUALIZER -> _visualizers.value = listOf(shown) + _visualizers.value.filter { it.id != shown.id }
            KIND_FONT_TEMPLATE -> _fontTemplates.value = listOf(shown) + _fontTemplates.value.filter { it.id != shown.id }
        }
    }

    private fun storeFilter(context: Context, filter: UploadedFilter) {
        if (filter.isShader) compileTest(filter.shader, filter.entry, filter.params)
        val file = File(dir(context, KIND_FILTER), filter.id + ".json")
        writeAtomic(file, json.encodeToString(UploadedFilter.serializer(), filter))
        synchronized(lastStoredIds) { lastStoredIds += filter.id }
        val user = userConfig(context, filter.id).user
        val shown = if (user.isEmpty()) filter else withValues(filter, user)
        if (shown.isShader) registerFilterShader(context, shown)
        _filters.value = listOf(shown) + _filters.value.filter { it.id != shown.id }
    }

    private fun writeAtomic(dest: File, text: String) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(dest)) { dest.delete(); tmp.renameTo(dest) }
    }

    // ---- small helpers ----

    private fun newId(kind: String, seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest((kind + "|" + seed).toByteArray(Charsets.UTF_8))
        return PREFIX + digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    private fun titleOf(name: String): String {
        val base = name.substringAfterLast('/').substringBeforeLast('.')
            .replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ")
            .replace('_', ' ').replace('-', ' ')
            .replace(Regex("\\s+"), " ").trim()
        return base.ifBlank { "Uploaded" }
            .split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    }

    private fun looksLikeJson(text: String): Boolean =
        text.startsWith("{") || text.startsWith("[")

    /**
     * Every definition object in a JSON text: itself, array elements, or a
     * wrapper list ({"items":[...]}, {"templates":[...]}, {"data":[...]} ...).
     */
    private fun jsonObjects(text: String): List<JsonObject> {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        fun objectsOf(el: kotlinx.serialization.json.JsonElement?): List<JsonObject> =
            when (el) {
                is JsonArray -> el.flatMap { item ->
                    (item as? JsonObject)?.let { listOf(it) }
                        ?: (item as? JsonArray)?.let { objectsOf(it) }
                        ?: emptyList()
                }
                is JsonObject -> listOf(el)
                else -> emptyList()
            }
        return when (root) {
            is JsonArray -> objectsOf(root)
            is JsonObject -> {
                val wrapperKeys = listOf(
                    "items", "templates", "fontTemplates", "font_templates",
                    "data", "designs", "results", "entries", "list"
                )
                val wrapped = wrapperKeys.firstNotNullOfOrNull { k ->
                    (root[k] as? JsonArray)?.takeIf { it.isNotEmpty() }
                }
                if (wrapped != null) objectsOf(wrapped) else listOf(root)
            }
            else -> emptyList()
        }
    }

    private fun str(obj: JsonObject, key: String): String? =
        (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    private fun num(obj: JsonObject, key: String): Float? =
        (obj[key] as? JsonPrimitive)?.doubleOrNull?.toFloat()

    // ---- per-file configuration: original defaults vs the user's saved values ----

    private fun configFile(context: Context, id: String) =
        File(File(context.applicationContext.filesDir, "uploads/config").apply { mkdirs() }, "$id.json")

    /** The user's saved configuration for [id] (empty = the file's original settings). */
    fun userConfig(context: Context, id: String): UploadedUserConfig {
        val f = configFile(context, id)
        if (!f.exists()) return UploadedUserConfig()
        return runCatching { json.decodeFromString(UploadedUserConfig.serializer(), f.readText()) }
            .getOrNull() ?: UploadedUserConfig()
    }

    private fun writeConfig(context: Context, id: String, cfg: UploadedUserConfig) {
        writeAtomic(configFile(context, id), json.encodeToString(UploadedUserConfig.serializer(), cfg))
    }

    private val KNOB_NAMES = setOf("power", "speed", "size", "blend")

    private fun bakedShader(glsl: String, params: List<UploadedParam>, values: Map<String, List<Float>>): String =
        bakeParams(glsl, params.filter { p ->
            p.name !in KNOB_NAMES && !p.name.startsWith("adjust_") && !p.name.startsWith("font_") &&
                Regex("""\b${Regex.escape(p.name)}\b""").containsMatchIn(glsl)
        }, values)

    private fun registerItemShader(context: Context, item: CatalogItem) {
        if (!item.isCustom) return
        val values = effectiveValues(item.params, userConfig(context, item.id).user)
        CustomEffects.register(
            CustomEffectDef(item.id, item.title, bakedShader(item.shader, item.params, values),
                item.entry, item.sizeLabel.ifBlank { null })
        )
    }

    private fun registerFilterShader(context: Context, filter: UploadedFilter) {
        if (!filter.isShader) return
        val values = effectiveValues(filter.params, userConfig(context, filter.id).user)
        CustomEffects.register(
            CustomEffectDef(filter.id, filter.title, bakedShader(filter.shader, filter.params, values), filter.entry)
        )
    }

    /** Live preview of unsaved settings: re-register the shader with [values] baked in. */
    fun previewParams(context: Context, id: String, values: Map<String, List<Float>>) {
        val item = (_effects.value + _visualizers.value).firstOrNull { it.id == id }
        if (item != null && item.isCustom) {
            CustomEffects.register(
                CustomEffectDef(item.id, item.title, bakedShader(item.shader, item.params, values),
                    item.entry, item.sizeLabel.ifBlank { null })
            )
            return
        }
        val filter = _filters.value.firstOrNull { it.id == id }
        if (filter != null && filter.isShader) {
            CustomEffects.register(
                CustomEffectDef(filter.id, filter.title, bakedShader(filter.shader, filter.params, values), filter.entry)
            )
        }
    }

    /** Discard an unsaved preview: the shader goes back to the saved / original values. */
    fun revertPreview(context: Context, id: String) {
        (_effects.value + _visualizers.value).firstOrNull { it.id == id }?.let { registerItemShader(context, it) }
        _filters.value.firstOrNull { it.id == id }?.let { registerFilterShader(context, it) }
    }

    /**
     * Saves [values] as this file's own user configuration (the original defaults in its
     * parameter list are untouched). Knob / font / adjust parameters also update the stored
     * item so applying it uses the saved settings; shader parameters are baked in.
     */
    fun saveConfig(context: Context, id: String, values: Map<String, List<Float>>) {
        val app = context.applicationContext
        val before = userConfig(app, id)
        // Only values that differ from THIS file's own defaults are stored as
        // user settings. Saving the defaults (e.g. Reset to Original + Save)
        // clears the user configuration instead of freezing yesterday's
        // defaults over a re-uploaded file's new defaults.
        val defaults = (_effects.value + _visualizers.value + _fontTemplates.value)
            .firstOrNull { it.id == id }?.params
            ?: _filters.value.firstOrNull { it.id == id }?.params
        val diff = if (defaults == null) values else values.filter { (name, v) ->
            val d = defaults.firstOrNull { it.name == name }?.values
            d == null || v.size != d.size ||
                v.indices.any { kotlin.math.abs(v[it] - d[it]) > 0.0001f }
        }
        writeConfig(app, id, UploadedUserConfig(user = diff, previous = before.user))
        applyConfigToItem(app, id, diff)
    }

    /** The configuration saved before the last save, or null when there is none. */
    fun previousConfig(context: Context, id: String): Map<String, List<Float>>? =
        userConfig(context, id).previous.takeIf { it.isNotEmpty() }

    private fun applyConfigToItem(context: Context, id: String, values: Map<String, List<Float>>) {
        val item = (_effects.value + _visualizers.value + _fontTemplates.value).firstOrNull { it.id == id }
        if (item != null) {
            // Re-apply from the ORIGINAL item values, so Reset truly restores the file.
            val original = readItems(context, item.kind).firstOrNull { it.id == id } ?: item
            val updated = withValues(original, values)
            when (updated.kind) {
                KIND_EFFECT -> _effects.value = _effects.value.map { if (it.id == id) updated else it }
                KIND_VISUALIZER -> _visualizers.value = _visualizers.value.map { if (it.id == id) updated else it }
                KIND_FONT_TEMPLATE -> _fontTemplates.value = _fontTemplates.value.map { if (it.id == id) updated else it }
            }
            registerItemShader(context, updated)
            return
        }
        val filter = _filters.value.firstOrNull { it.id == id } ?: return
        val original = readFilters(context).firstOrNull { it.id == id } ?: filter
        val updated = withValues(original, values)
        _filters.value = _filters.value.map { if (it.id == id) updated else it }
        registerFilterShader(context, updated)
    }

    // ---- parameter detection: the file's own configuration, in its own words ----

    private val APP_UNIFORMS = setOf(
        "uRes", "uTime", "uPower", "uMode", "uSpeed", "uSize", "uBlend", "uMusicSync",
        "uBeat", "uBass", "uMid", "uTreble", "uLevel", "uVizHue", "uReact", "uVizPos",
        "iTime", "iResolution", "iMouse", "iChannel0", "iChannel1", "iChannel2", "iChannel3",
        "iFrame", "iDate", "iSampleRate", "RENDERSIZE", "TIME", "PASSINDEX", "FRAMEINDEX"
    )

    private fun validParamName(name: String): Boolean =
        name.matches(Regex("[A-Za-z_]\\w*")) && name !in APP_UNIFORMS && name.length <= 40

    private fun knobParams(power: Float?, speed: Float?, size: Float?, blend: Float?): List<UploadedParam> =
        listOfNotNull(
            power?.let { UploadedParam("power", "Power", UploadedParamType.FLOAT, listOf(it.coerceIn(0.1f, 1f)), 0.1f, 1f) },
            speed?.let { UploadedParam("speed", "Speed", UploadedParamType.FLOAT, listOf(it.coerceIn(0.25f, 3f)), 0.25f, 3f) },
            size?.let { UploadedParam("size", "Size", UploadedParamType.FLOAT, listOf(it.coerceIn(0.5f, 2f)), 0.5f, 2f) },
            blend?.let { UploadedParam("blend", "Blend", UploadedParamType.FLOAT, listOf(it.coerceIn(0f, 1f)), 0f, 1f) }
        )

    /** Parameters declared as shader uniforms, `// @param` comments, or an ISF INPUTS header. */
    private fun shaderParams(raw: String, glsl: String): List<UploadedParam> {
        val out = ArrayList<UploadedParam>()
        // ISF: /*{ "INPUTS": [ {"NAME":"amount","TYPE":"float","DEFAULT":0.5,"MIN":0,"MAX":1}, ... ] }*/
        val isf = Regex("""/\*\s*(\{[\s\S]*?\})\s*\*/""").find(raw)?.groupValues?.get(1)
        if (isf != null) {
            val obj = runCatching { json.parseToJsonElement(isf).jsonObject }.getOrNull()
            (obj?.get("INPUTS") as? JsonArray)?.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val name = str(o, "NAME") ?: return@forEach
                if (!validParamName(name)) return@forEach
                when ((str(o, "TYPE") ?: "float").lowercase()) {
                    "float" -> out += UploadedParam(name, str(o, "LABEL") ?: name, UploadedParamType.FLOAT,
                        listOf(num(o, "DEFAULT") ?: 0.5f), num(o, "MIN") ?: 0f, num(o, "MAX") ?: 1f)
                    "bool" -> out += UploadedParam(name, str(o, "LABEL") ?: name, UploadedParamType.BOOL,
                        listOf(if ((o["DEFAULT"] as? JsonPrimitive)?.content == "true") 1f else 0f))
                    "color" -> {
                        val d = (o["DEFAULT"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toFloat() }
                        out += UploadedParam(name, str(o, "LABEL") ?: name, UploadedParamType.COLOR,
                            if (d != null && d.size >= 3) d.take(3) else listOf(1f, 1f, 1f))
                    }
                    "point2d" -> {
                        val d = (o["DEFAULT"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toFloat() }
                        out += UploadedParam(name, str(o, "LABEL") ?: name, UploadedParamType.VEC2,
                            if (d != null && d.size >= 2) d.take(2) else listOf(0.5f, 0.5f), 0f, 1f)
                    }
                    "long" -> {
                        val labels = (o["LABELS"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                        out += UploadedParam(name, str(o, "LABEL") ?: name,
                            if (!labels.isNullOrEmpty()) UploadedParamType.ENUM else UploadedParamType.INT,
                            listOf(num(o, "DEFAULT") ?: 0f), num(o, "MIN") ?: 0f, num(o, "MAX") ?: 10f,
                            labels ?: emptyList())
                    }
                }
            }
        }
        // // @param name Label min max default
        Regex("""@param\s+(\w+)(?:\s+("[^"]*"|\S+))?(?:\s+(-?[\d.]+)\s+(-?[\d.]+)\s+(-?[\d.]+))?""")
            .findAll(raw).forEach { m ->
                val name = m.groupValues[1]
                if (!validParamName(name) || out.any { it.name == name }) return@forEach
                out += UploadedParam(
                    name, m.groupValues[2].trim('"').ifBlank { name }, UploadedParamType.FLOAT,
                    listOf(m.groupValues[5].toFloatOrNull() ?: 0.5f),
                    m.groupValues[3].toFloatOrNull() ?: 0f,
                    m.groupValues[4].toFloatOrNull() ?: 1f
                )
            }
        // uniform float uAmount; / uniform vec3 uTint; / uniform bool uOn; ...
        Regex("""(?m)^\s*uniform\s+(float|int|bool|vec2|vec3|vec4)\s+(\w+)\s*(?:=\s*([^;]+))?;""")
            .findAll(raw).forEach { m ->
                val type = m.groupValues[1]
                val name = m.groupValues[2]
                if (!validParamName(name) || out.any { it.name == name }) return@forEach
                if (!Regex("""\b${Regex.escape(name)}\b""").containsMatchIn(glsl)) return@forEach
                val init = m.groupValues[3]
                val nums = Regex("""-?\d+\.?\d*""").findAll(init).mapNotNull { it.value.toFloatOrNull() }.toList()
                out += when (type) {
                    "float" -> UploadedParam(name, name, UploadedParamType.FLOAT,
                        listOf(nums.firstOrNull() ?: 0.5f), 0f, 1f)
                    "int" -> UploadedParam(name, name, UploadedParamType.INT,
                        listOf(nums.firstOrNull() ?: 0f), 0f, 10f)
                    "bool" -> UploadedParam(name, name, UploadedParamType.BOOL,
                        listOf(if (init.contains("true")) 1f else 0f))
                    "vec2" -> UploadedParam(name, name, UploadedParamType.VEC2,
                        if (nums.size >= 2) nums.take(2) else listOf(0.5f, 0.5f), 0f, 1f)
                    else -> UploadedParam(name, name, UploadedParamType.COLOR,
                        if (nums.size >= 3) nums.take(3) else listOf(1f, 1f, 1f))
                }
            }
        return out.take(32)
    }

    /** Numeric / boolean `const val` settings of a .kt effect file that its shader uses. */
    private fun kotlinConstParams(text: String, glsl: String): List<UploadedParam> {
        val skip = setOf("TITLE", "LABEL", "CATEGORY", "SIZE_LABEL", "POWER", "SPEED", "SIZE", "BLEND",
            "DEFAULT_POWER", "DEFAULT_SPEED", "DEFAULT_SIZE", "DEFAULT_BLEND", "GLSL", "SHADER")
        val out = ArrayList<UploadedParam>()
        Regex("""const\s+val\s+(\w+)\s*(?::\s*\w+\s*)?=\s*(-?\d+\.?\d*)f?\b""").findAll(text).forEach { m ->
            val name = m.groupValues[1]
            if (name in skip || !validParamName(name)) return@forEach
            if (!Regex("""\b${Regex.escape(name)}\b""").containsMatchIn(glsl)) return@forEach
            val v = m.groupValues[2].toFloatOrNull() ?: return@forEach
            out += UploadedParam(name, name, UploadedParamType.FLOAT, listOf(v),
                minOf(0f, v * 2), maxOf(1f, v * 2))
        }
        return out.take(16)
    }

    /** Parameters from a JSON configuration schema (array, object map, or three.js uniforms). */
    private fun jsonParams(obj: JsonObject): List<UploadedParam> {
        val out = ArrayList<UploadedParam>()
        fun addParam(name: String, label: String, typeName: String?, defaultEl: kotlinx.serialization.json.JsonElement?,
                     min: Float?, max: Float?, options: List<String>) {
            if (!validParamName(name) || out.any { it.name == name }) return
            val prim = defaultEl as? JsonPrimitive
            val arr = (defaultEl as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toFloat() }
            val type = when (typeName?.lowercase()) {
                "bool", "boolean", "toggle" -> UploadedParamType.BOOL
                "int", "integer", "long" -> UploadedParamType.INT
                "color", "colour", "rgb" -> UploadedParamType.COLOR
                "vec2", "vector2", "point", "position", "point2d" -> UploadedParamType.VEC2
                "enum", "select", "dropdown" -> UploadedParamType.ENUM
                else -> when {
                    prim?.content in listOf("true", "false") -> UploadedParamType.BOOL
                    arr != null && arr.size >= 3 -> UploadedParamType.COLOR
                    arr != null && arr.size == 2 -> UploadedParamType.VEC2
                    options.isNotEmpty() -> UploadedParamType.ENUM
                    else -> UploadedParamType.FLOAT
                }
            }
            val values = when (type) {
                UploadedParamType.BOOL -> listOf(if (prim?.content == "true") 1f else 0f)
                UploadedParamType.COLOR -> {
                    val hex = prim?.takeIf { it.isString }?.content
                    when {
                        arr != null && arr.size >= 3 -> arr.take(3)
                        hex != null && hex.startsWith("#") && hex.length >= 7 -> listOf(
                            hex.substring(1, 3).toIntOrNull(16)?.div(255f) ?: 1f,
                            hex.substring(3, 5).toIntOrNull(16)?.div(255f) ?: 1f,
                            hex.substring(5, 7).toIntOrNull(16)?.div(255f) ?: 1f
                        )
                        else -> listOf(1f, 1f, 1f)
                    }
                }
                UploadedParamType.VEC2 -> if (arr != null && arr.size >= 2) arr.take(2) else listOf(0.5f, 0.5f)
                UploadedParamType.ENUM -> listOf(
                    prim?.doubleOrNull?.toFloat()
                        ?: options.indexOf(prim?.content).takeIf { it >= 0 }?.toFloat() ?: 0f
                )
                else -> listOf(prim?.doubleOrNull?.toFloat() ?: 0.5f)
            }
            out += UploadedParam(name, label.ifBlank { name }, type, values,
                min ?: 0f, max ?: if (type == UploadedParamType.INT) 10f else 1f, options)
        }
        for (key in listOf("parameters", "params", "controls", "settings", "inputs", "INPUTS")) {
            when (val el = obj[key]) {
                is JsonArray -> el.forEach { item ->
                    val o = item as? JsonObject ?: return@forEach
                    val name = str(o, "name") ?: str(o, "key") ?: str(o, "NAME") ?: return@forEach
                    addParam(name, str(o, "label") ?: str(o, "LABEL") ?: name,
                        str(o, "type") ?: str(o, "TYPE"),
                        o["default"] ?: o["value"] ?: o["DEFAULT"],
                        num(o, "min") ?: num(o, "MIN"), num(o, "max") ?: num(o, "MAX"),
                        ((o["options"] ?: o["LABELS"]) as? JsonArray)
                            ?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList())
                }
                is JsonObject -> el.forEach { (name, v) ->
                    when (v) {
                        is JsonObject -> addParam(name, str(v, "label") ?: name, str(v, "type"),
                            v["default"] ?: v["value"], num(v, "min"), num(v, "max"),
                            (v["options"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                                ?: emptyList())
                        else -> addParam(name, name, null, v, null, null, emptyList())
                    }
                }
                else -> Unit
            }
        }
        // three.js style: "uniforms": { "uAmount": {"value": 0.5}, ... }
        (obj["uniforms"] as? JsonObject)?.forEach { (name, v) ->
            val o = v as? JsonObject
            addParam(name, name, null, o?.get("value") ?: v, null, null, emptyList())
        }
        return out.take(32)
    }

    /** Font choices for a template's own Font setting (its custom font included when it has one). */
    private fun fontOptionsFor(style: FontTemplateStyle): List<String> {
        val base = listOf("jakarta", "space", "bebas", "playfair", "pacifico", "mono")
        val own = FontTemplates.fontKeyOf(style.font)
        return if (own != null && own !in base) base + own else base
    }

    private fun rgbOf(hex: String, fallback: Long): List<Float> {
        val argb = FontTemplates.argb(hex, fallback)
        return listOf(
            ((argb shr 16) and 0xFF) / 255f,
            ((argb shr 8) and 0xFF) / 255f,
            (argb and 0xFF) / 255f
        )
    }

    private fun alphaOfHex(hex: String, fallback: Long): Float =
        ((FontTemplates.argb(hex, fallback) ushr 24) and 0xFF) / 255f

    /**
     * EVERY element of this template as its own setting, with the template's own
     * starting values: font, size, colour, opacity, bold/italic/underline,
     * alignment, letter spacing, line height, background (style, colour,
     * opacity, padding, corner, gradient stops), shadow, border, glow and the
     * entrance / exit animation (type, duration, delay, intensity, easing).
     * Nothing the template declares is missing from its Settings / Adjust panel.
     */
    private fun fontParams(style: FontTemplateStyle): List<UploadedParam> {
        fun f(name: String, label: String, v: Float, lo: Float, hi: Float) =
            UploadedParam(name, label, UploadedParamType.FLOAT, listOf(v.coerceIn(lo, hi)), lo, hi)
        fun i(name: String, label: String, v: Long, lo: Float, hi: Float) =
            UploadedParam(
                name, label, UploadedParamType.INT,
                listOf(v.toFloat().coerceIn(lo, hi)), lo, hi
            )
        fun b(name: String, label: String, v: Boolean) =
            UploadedParam(name, label, UploadedParamType.BOOL, listOf(if (v) 1f else 0f))
        fun c(name: String, label: String, hex: String, fallback: Long) =
            UploadedParam(name, label, UploadedParamType.COLOR, rgbOf(hex, fallback))
        fun e(name: String, label: String, index: Int, options: List<String>) =
            UploadedParam(
                name, label, UploadedParamType.ENUM,
                listOf(index.coerceIn(0, options.lastIndex).toFloat()),
                0f, options.lastIndex.toFloat(), options
            )

        val fontOptions = fontOptionsFor(style)
        val fontIndex = fontOptions.indexOf(FontTemplates.fontKeyOf(style.font))
            .takeIf { it >= 0 } ?: 0
        val alignOptions = listOf("Left", "Center", "Right", "Justify")
        val alignIndex = listOf("left", "center", "right", "justify")
            .indexOf(style.align.lowercase()).takeIf { it >= 0 } ?: 0
        val bgOptions = TextBgStyle.entries.map { it.label }
        val bgIndex = TextBgStyle.entries.indexOf(FontTemplates.bgStyleOf(style.bg.style))
        val animOptions = AnimationType.entries.map { it.label }
        val easingOptions = listOf("Linear", "Ease In", "Ease Out", "Ease In Out")
        fun easingIndex(easing: String): Int = when (FontTemplates.easingOf(easing)) {
            "EASE_IN" -> 1
            "EASE_OUT" -> 2
            "EASE_IN_OUT" -> 3
            else -> 0
        }
        val hasGradient = style.bg.gradientMid != null || style.bg.gradientEnd != null
        val sh = style.shadow
        val bo = style.border
        val gl = style.glow
        return listOf(
            e("font_font", "Font", fontIndex,
                fontOptions.map { if (it.startsWith("custom:")) "Uploaded Font" else it.replaceFirstChar { ch -> ch.uppercase() } }),
            f("font_size", "Text Size", style.size, 8f, 96f),
            c("font_color", "Text Colour", style.color, 0xFFFFFFFFL),
            f("font_opacity", "Text Opacity",
                style.opacity * alphaOfHex(style.color, 0xFFFFFFFFL), 0f, 1f),
            b("font_bold", "Bold", style.bold),
            b("font_italic", "Italic", style.italic),
            b("font_underline", "Underline", style.underline),
            e("font_align", "Alignment", alignIndex, alignOptions),
            f("font_letter_spacing", "Letter Spacing", style.letterSpacing, -10f, 40f),
            f("font_line_height", "Line Height (0 = Auto)", style.lineHeight, 0f, 140f),
            e("font_bg_style", "Background Style", bgIndex, bgOptions),
            c("font_bg_color", "Background Colour", style.bg.color, 0xFF000000L),
            f("font_bg_color_opacity", "Background Colour Opacity",
                alphaOfHex(style.bg.color, 0xFF000000L), 0f, 1f),
            // The colour's own alpha is font_bg_color_opacity above, so this
            // is the plain background opacity (never alpha counted twice).
            f("font_bg_opacity", "Background Opacity", style.bg.opacity, 0f, 1f),
            f("font_bg_padding", "Background Padding", style.bg.padding, 0f, 60f),
            f("font_bg_corner", "Background Corner", style.bg.corner, 0f, 80f),
            b("font_bg_gradient", "Gradient Background", hasGradient),
            c("font_bg_gradient_mid", "Gradient Middle",
                style.bg.gradientMid ?: style.bg.color, 0xFF000000L),
            f("font_bg_gradient_mid_opacity", "Gradient Middle Opacity",
                alphaOfHex(style.bg.gradientMid ?: style.bg.color, 0xFF000000L), 0f, 1f),
            c("font_bg_gradient_end", "Gradient End",
                style.bg.gradientEnd ?: style.bg.color, 0xFF000000L),
            f("font_bg_gradient_end_opacity", "Gradient End Opacity",
                alphaOfHex(style.bg.gradientEnd ?: style.bg.color, 0xFF000000L), 0f, 1f),
            b("font_shadow", "Shadow", sh != null),
            c("font_shadow_color", "Shadow Colour", sh?.color ?: "#000000", 0xFF000000L),
            f("font_shadow_blur", "Shadow Blur", sh?.blur ?: 6f, 0f, 60f),
            f("font_shadow_opacity", "Shadow Opacity",
                (sh?.opacity ?: 0.7f) * alphaOfHex(sh?.color ?: "#000000", 0xFF000000L), 0f, 1f),
            f("font_shadow_dx", "Shadow Position X", sh?.dx ?: 2f, -60f, 60f),
            f("font_shadow_dy", "Shadow Position Y", sh?.dy ?: 3f, -60f, 60f),
            b("font_border", "Border", bo != null),
            c("font_border_color", "Border Colour", bo?.color ?: "#000000", 0xFF000000L),
            f("font_border_width", "Border Width", bo?.width ?: 2f, 0f, 30f),
            f("font_border_opacity", "Border Opacity",
                (bo?.opacity ?: 1f) * alphaOfHex(bo?.color ?: "#000000", 0xFF000000L), 0f, 1f),
            b("font_glow", "Glow", gl != null),
            c("font_glow_color", "Glow Colour", gl?.color ?: "#1BE3DA", 0xFF1BE3DAL),
            f("font_glow_blur", "Glow Blur", gl?.blur ?: 12f, 0f, 80f),
            f("font_glow_opacity", "Glow Opacity",
                (gl?.opacity ?: 0.9f) * alphaOfHex(gl?.color ?: "#1BE3DA", 0xFF1BE3DAL), 0f, 1f),
            f("font_position_x", "Position X", style.layout?.offsetX ?: 0f, -1f, 1f),
            f("font_position_y", "Position Y", style.layout?.offsetY ?: 0.2f, -1f, 1f),
            f("font_scale", "Scale", style.layout?.scale ?: 1f, 0.1f, 10f),
            f("font_rotation", "Rotation", style.layout?.rotation ?: 0f, -180f, 180f),
            f("font_box_width", "Box Width (0 = Auto)", style.layout?.boxWidth ?: 0f, 0f, 2000f),
            e("font_anim_in", "Animation In",
                AnimationType.entries.indexOf(FontTemplates.animationOf(style.anim.inType)),
                animOptions),
            i("font_anim_duration", "Animation In Duration (ms)",
                style.anim.inSetting.durationMs, 50f, 10000f),
            i("font_anim_delay", "Animation In Delay (ms)",
                style.anim.inSetting.delayMs, 0f, 5000f),
            f("font_anim_intensity", "Animation In Intensity",
                style.anim.inSetting.intensity, 0f, 2f),
            e("font_anim_easing", "Animation In Easing",
                easingIndex(style.anim.inSetting.easing), easingOptions),
            e("font_anim_out", "Animation Out",
                AnimationType.entries.indexOf(FontTemplates.animationOf(style.anim.outType)),
                animOptions),
            i("font_anim_out_duration", "Animation Out Duration (ms)",
                style.anim.outSetting.durationMs, 50f, 10000f),
            i("font_anim_out_delay", "Animation Out Delay (ms)",
                style.anim.outSetting.delayMs, 0f, 5000f),
            f("font_anim_out_intensity", "Animation Out Intensity",
                style.anim.outSetting.intensity, 0f, 2f),
            e("font_anim_out_easing", "Animation Out Easing",
                easingIndex(style.anim.outSetting.easing), easingOptions)
        )
    }

    /** This template's settings: every design field, plus any free extra parameters the file declared. */
    fun fontParamsFor(
        style: FontTemplateStyle,
        extra: List<UploadedParam> = emptyList()
    ): List<UploadedParam> {
        val generated = fontParams(style)
        val generatedNames = generated.map { it.name }.toSet()
        return generated + extra.filter { it.name !in generatedNames }
            .distinctBy { it.name }
    }

    /** An older stored template with its settings rebuilt from its own design (nothing missing). */
    fun refreshFontParams(item: CatalogItem): CatalogItem {
        val style = FontTemplates.parse(item.style) ?: return item
        val extra = item.params.filter { !it.name.startsWith("font_") }
        return item.copy(params = fontParamsFor(style, extra))
    }

    /** The current values of every design setting of [style], by parameter name. */
    fun fontValuesOf(style: FontTemplateStyle): Map<String, List<Float>> =
        fontParams(style).associate { it.name to it.values }

    /** The design a text layer currently shows, as setting values (for saving an Adjust session). */
    fun fontValuesOfLayer(
        layer: com.example.model.TextLayer,
        original: FontTemplateStyle
    ): Map<String, List<Float>> {
        val style = FontTemplateStyle(
            font = layer.fontKey,
            color = FontTemplates.hexOf(layer.colorArgb),
            bold = layer.boldEnabled,
            italic = layer.isItalic,
            underline = layer.isUnderline,
            size = layer.fontSizeSp,
            align = layer.textAlign.name.lowercase(),
            opacity = layer.opacity,
            letterSpacing = layer.letterSpacingSp,
            lineHeight = layer.lineHeightSp,
            bg = FontTemplateBg(
                style = layer.bgStyle.name,
                color = FontTemplates.hexOf(layer.bgColorArgb),
                opacity = layer.bgOpacity,
                padding = layer.bgPadding,
                corner = layer.bgCorner,
                gradientMid = layer.bgGradientMidArgb?.let { FontTemplates.hexOf(it) },
                gradientEnd = layer.bgGradientEndArgb?.let { FontTemplates.hexOf(it) }
            ),
            shadow = if (!layer.shadowEnabled) null else FontTemplateShadow(
                FontTemplates.hexOf(layer.shadowColorArgb), layer.shadowBlur,
                layer.shadowOpacity, layer.shadowOffsetX, layer.shadowOffsetY
            ),
            border = if (!layer.borderEnabled) null else FontTemplateBorder(
                FontTemplates.hexOf(layer.strokeColorArgb), layer.borderWidth,
                layer.borderOpacity
            ),
            glow = if (!layer.glowEnabled) null else FontTemplateGlow(
                FontTemplates.hexOf(layer.glowColorArgb), layer.glowBlur, layer.glowOpacity
            ),
            anim = FontTemplateAnim(
                inType = layer.animation.inType.name,
                outType = layer.animation.outType.name,
                durationMs = layer.animation.inSetting.durationMs,
                delayMs = layer.animation.inSetting.delayMs,
                intensity = layer.animation.inSetting.intensity,
                easing = layer.animation.inSetting.easing,
                outDurationMs = layer.animation.outSetting.durationMs,
                outDelayMs = layer.animation.outSetting.delayMs,
                outIntensity = layer.animation.outSetting.intensity,
                outEasing = layer.animation.outSetting.easing
            ),
            sample = original.sample,
            layout = com.example.model.FontTemplateLayout(
                offsetX = layer.offsetX, offsetY = layer.offsetY,
                scale = layer.scale, rotation = layer.rotationDegrees,
                boxWidth = layer.boxWidthDp
            ),
            fontFile = original.fontFile
        )
        return fontValuesOf(style)
    }

    /** The original design of an uploaded template, before the user's saved settings. */
    fun originalFontStyle(context: Context, id: String): FontTemplateStyle? {
        init(context)
        return readItems(context.applicationContext, KIND_FONT_TEMPLATE)
            .firstOrNull { it.id == id }
            ?.let { FontTemplates.parse(it.style) }
    }

    /**
     * [style] with setting [values] applied — the exact inverse of [fontParams],
     * so every slider in Settings / Adjust changes the template it belongs to
     * and no other. Missing values keep the template's own.
     */
    fun applyFontValues(
        style: FontTemplateStyle,
        values: Map<String, List<Float>>
    ): FontTemplateStyle {
        fun v(name: String): Float? = values[name]?.firstOrNull()
        fun bool(name: String, fallback: Boolean): Boolean =
            v(name)?.let { it > 0.5f } ?: fallback
        fun hex(name: String, fallbackHex: String, fallback: Long): String {
            val c = values[name]?.takeIf { it.size >= 3 } ?: return fallbackHex
            return FontTemplates.hexOf(
                0xFF000000L or
                    ((c[0].coerceIn(0f, 1f) * 255).toInt().toLong() shl 16) or
                    ((c[1].coerceIn(0f, 1f) * 255).toInt().toLong() shl 8) or
                    (c[2].coerceIn(0f, 1f) * 255).toInt().toLong()
            )
        }
        fun hexWithAlpha(
            name: String, opacityName: String, fallbackHex: String, fallback: Long
        ): String {
            val base = FontTemplates.argb(hex(name, fallbackHex, fallback), fallback)
            val a = v(opacityName)?.coerceIn(0f, 1f)
                ?: alphaOfHex(fallbackHex, fallback)
            return FontTemplates.hexOf(
                ((a * 255).toInt().toLong() shl 24) or (base and 0x00FFFFFFL)
            )
        }
        val fontOptions = fontOptionsFor(style)
        val easings = listOf("LINEAR", "EASE_IN", "EASE_OUT", "EASE_IN_OUT")
        val hasGradient = bool(
            "font_bg_gradient",
            style.bg.gradientMid != null || style.bg.gradientEnd != null
        )
        return style.copy(
            font = v("font_font")?.toInt()?.let { fontOptions.getOrNull(it) } ?: style.font,
            size = v("font_size")?.coerceIn(8f, 96f) ?: style.size,
            color = hex("font_color", style.color, 0xFFFFFFFFL),
            opacity = v("font_opacity")?.coerceIn(0f, 1f) ?: style.opacity,
            bold = bool("font_bold", style.bold),
            italic = bool("font_italic", style.italic),
            underline = bool("font_underline", style.underline),
            align = v("font_align")?.toInt()
                ?.let { listOf("left", "center", "right", "justify").getOrNull(it) }
                ?: style.align,
            letterSpacing = v("font_letter_spacing")?.coerceIn(-10f, 40f)
                ?: style.letterSpacing,
            lineHeight = v("font_line_height")?.coerceIn(0f, 140f) ?: style.lineHeight,
            bg = FontTemplateBg(
                style = v("font_bg_style")?.toInt()
                    ?.let { TextBgStyle.entries.getOrNull(it)?.name } ?: style.bg.style,
                color = hexWithAlpha(
                    "font_bg_color", "font_bg_color_opacity",
                    style.bg.color, 0xFF000000L
                ),
                opacity = v("font_bg_opacity")?.coerceIn(0f, 1f) ?: style.bg.opacity,
                padding = v("font_bg_padding")?.coerceIn(0f, 60f) ?: style.bg.padding,
                corner = v("font_bg_corner")?.coerceIn(0f, 80f) ?: style.bg.corner,
                gradientMid = if (!hasGradient) null else hexWithAlpha(
                    "font_bg_gradient_mid", "font_bg_gradient_mid_opacity",
                    style.bg.gradientMid ?: style.bg.color, 0xFF000000L
                ),
                gradientEnd = if (!hasGradient) null else hexWithAlpha(
                    "font_bg_gradient_end", "font_bg_gradient_end_opacity",
                    style.bg.gradientEnd ?: style.bg.color, 0xFF000000L
                )
            ),
            shadow = if (!bool("font_shadow", style.shadow != null)) null
            else FontTemplateShadow(
                color = hex("font_shadow_color", style.shadow?.color ?: "#000000", 0xFF000000L),
                blur = v("font_shadow_blur")?.coerceIn(0f, 60f) ?: style.shadow?.blur ?: 6f,
                opacity = v("font_shadow_opacity")?.coerceIn(0f, 1f)
                    ?: style.shadow?.opacity ?: 0.7f,
                dx = v("font_shadow_dx")?.coerceIn(-60f, 60f) ?: style.shadow?.dx ?: 2f,
                dy = v("font_shadow_dy")?.coerceIn(-60f, 60f) ?: style.shadow?.dy ?: 3f
            ),
            border = if (!bool("font_border", style.border != null)) null
            else FontTemplateBorder(
                color = hex("font_border_color", style.border?.color ?: "#000000", 0xFF000000L),
                width = v("font_border_width")?.coerceIn(0f, 30f) ?: style.border?.width ?: 2f,
                opacity = v("font_border_opacity")?.coerceIn(0f, 1f)
                    ?: style.border?.opacity ?: 1f
            ),
            glow = if (!bool("font_glow", style.glow != null)) null
            else FontTemplateGlow(
                color = hex("font_glow_color", style.glow?.color ?: "#1BE3DA", 0xFF1BE3DAL),
                blur = v("font_glow_blur")?.coerceIn(0f, 80f) ?: style.glow?.blur ?: 12f,
                opacity = v("font_glow_opacity")?.coerceIn(0f, 1f)
                    ?: style.glow?.opacity ?: 0.9f
            ),
            layout = if (
                listOf(
                    "font_position_x", "font_position_y", "font_scale",
                    "font_rotation", "font_box_width"
                ).any { values.containsKey(it) }
            ) com.example.model.FontTemplateLayout(
                offsetX = v("font_position_x")?.coerceIn(-1f, 1f) ?: style.layout?.offsetX,
                offsetY = v("font_position_y")?.coerceIn(-1f, 1f) ?: style.layout?.offsetY,
                scale = v("font_scale")?.coerceIn(0.1f, 10f) ?: style.layout?.scale,
                rotation = v("font_rotation") ?: style.layout?.rotation,
                boxWidth = v("font_box_width")?.coerceIn(0f, 2000f) ?: style.layout?.boxWidth
            ) else style.layout,
            anim = FontTemplateAnim(
                inType = v("font_anim_in")?.toInt()
                    ?.let { AnimationType.entries.getOrNull(it)?.name } ?: style.anim.inType,
                outType = v("font_anim_out")?.toInt()
                    ?.let { AnimationType.entries.getOrNull(it)?.name } ?: style.anim.outType,
                durationMs = v("font_anim_duration")?.toLong()?.coerceIn(50L, 10000L)
                    ?: style.anim.durationMs,
                delayMs = v("font_anim_delay")?.toLong()?.coerceIn(0L, 5000L)
                    ?: style.anim.delayMs,
                intensity = v("font_anim_intensity")?.coerceIn(0f, 2f)
                    ?: style.anim.intensity,
                easing = v("font_anim_easing")?.toInt()
                    ?.let { easings.getOrNull(it) } ?: style.anim.easing,
                outDurationMs = v("font_anim_out_duration")?.toLong()
                    ?.coerceIn(50L, 10000L) ?: style.anim.outDurationMs,
                outDelayMs = v("font_anim_out_delay")?.toLong()?.coerceIn(0L, 5000L)
                    ?: style.anim.outDelayMs,
                outIntensity = v("font_anim_out_intensity")?.coerceIn(0f, 2f)
                    ?: style.anim.outIntensity,
                outEasing = v("font_anim_out_easing")?.toInt()
                    ?.let { easings.getOrNull(it) } ?: style.anim.outEasing
            )
        )
    }

    private fun adjustParams(obj: JsonObject, adjust: AdjustParams): List<UploadedParam> {
        val fields = listOf(
            "exposure" to adjust.exposure, "brilliance" to adjust.brilliance,
            "highlights" to adjust.highlights, "shadows" to adjust.shadows,
            "contrast" to adjust.contrast, "brightness" to adjust.brightness,
            "blackPoint" to adjust.blackPoint, "saturation" to adjust.saturation,
            "vibrance" to adjust.vibrance, "warmth" to adjust.warmth, "tint" to adjust.tint,
            "sharpness" to adjust.sharpness, "definition" to adjust.definition,
            "noiseReduction" to adjust.noiseReduction, "vignette" to adjust.vignette
        )
        return fields.filter { (name, _) ->
            obj.containsKey(name) || obj.containsKey(name.replace(Regex("([A-Z])"), "_$1").lowercase())
        }.map { (name, value) ->
            val lo = if (name in setOf("sharpness", "definition", "noiseReduction", "vignette")) 0f else -100f
            UploadedParam("adjust_$name", name.replaceFirstChar { it.uppercase() },
                UploadedParamType.FLOAT, listOf(value), lo, 100f)
        }
    }

    // ---- more formats & validation ----

    private fun isExecutable(b: ByteArray): Boolean {
        if (b.size < 4) return false
        val elf = b[0] == 0x7F.toByte() && b[1] == 'E'.code.toByte() &&
            b[2] == 'L'.code.toByte() && b[3] == 'F'.code.toByte()
        val mz = b[0] == 'M'.code.toByte() && b[1] == 'Z'.code.toByte()
        val macho = (b[0] == 0xFE.toByte() && b[1] == 0xED.toByte()) ||
            (b[0] == 0xCF.toByte() && b[1] == 0xFA.toByte())
        val dex = String(b, 0, 3, Charsets.ISO_8859_1) == "dex"
        return elf || mz || macho || dex
    }

    /** The real content of an XML-wrapped file: CDATA, or a shader / design element. */
    private fun xmlInner(text: String): String? {
        Regex("""<!\[CDATA\[([\s\S]*?)\]\]>""").find(text)?.groupValues?.get(1)
            ?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        for (tag in listOf(
            "shader", "glsl", "code", "fragment",
            "style", "template", "design", "fonttemplate", "font-template", "text"
        )) {
            Regex("""<$tag[^>]*>([\s\S]*?)</$tag>""", RegexOption.IGNORE_CASE)
                .find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        // Design fields as XML elements: <font>bebas</font><color>#fff</color>...
        val fields = Regex("""<(\w+)>([^<]+)</\1>""").findAll(text)
            .map { it.groupValues[1] to it.groupValues[2].trim() }
            .filter { it.second.isNotEmpty() }
            .toList()
        if (fields.isNotEmpty()) {
            return fields.joinToString(",", "{", "}") { (k, v) ->
                val value = when {
                    v.toDoubleOrNull() != null || v in listOf("true", "false") -> v
                    v.startsWith("[") || v.startsWith("{") -> v
                    else -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
                }
                "\"$k\":$value"
            }
        }
        return null
    }

    /**
     * YAML as JSON text: nested maps by indentation (bg: / anim: / shadow: keep
     * their own fields instead of flattening into each other), lists, scalars
     * and `shader: |` block scalars.
     */
    private fun yamlToJson(text: String): String? {
        data class Line(val indent: Int, val content: String)
        val lines = ArrayList<Line>()
        for (raw in text.lines()) {
            if (raw.isBlank() || raw.trimStart().startsWith("#")) continue
            val expanded = raw.replace("\t", "  ")
            lines += Line(expanded.length - expanded.trimStart().length, expanded.trim())
        }
        if (lines.isEmpty()) return null
        var pos = 0

        fun scalarJson(value: String): String {
            val v = value.trim()
            return when {
                v.isEmpty() || v == "null" || v == "~" -> "null"
                v.toDoubleOrNull() != null || v in listOf("true", "false") -> v
                v.startsWith("[") || v.startsWith("{") -> v
                else -> "\"" + v.trim('"', '\'')
                    .replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\n", "\\n") + "\""
            }
        }

        fun parseBlock(indent: Int): String {
            if (pos >= lines.size) return "null"
            // A list: "- item" lines at this indent.
            if (lines[pos].indent == indent && lines[pos].content.startsWith("-")) {
                val items = ArrayList<String>()
                while (pos < lines.size && lines[pos].indent == indent &&
                    lines[pos].content.startsWith("-")
                ) {
                    val rest = lines[pos].content.removePrefix("-").trim()
                    pos++
                    if (rest.isEmpty()) {
                        items += if (pos < lines.size) parseBlock(lines[pos].indent) else "null"
                    } else if (Regex("""^[\w ]+:""").containsMatchIn(rest)) {
                        // "- key: value" opens a map whose other keys follow indented.
                        val m = Regex("""^([\w ]+):\s*(.*)$""").find(rest)!!
                        val entries = ArrayList<String>()
                        val firstValue = m.groupValues[2].trim()
                        entries += "\"${m.groupValues[1].trim()}\":" +
                            if (firstValue.isEmpty() && pos < lines.size &&
                                lines[pos].indent > indent
                            ) parseBlock(lines[pos].indent) else scalarJson(firstValue)
                        if (pos < lines.size && lines[pos].indent > indent &&
                            !lines[pos].content.startsWith("-")
                        ) {
                            val restMap = parseBlock(lines[pos].indent)
                            entries += restMap.removePrefix("{").removeSuffix("}")
                        }
                        items += entries.filter { it.isNotBlank() }
                            .joinToString(",", "{", "}")
                    } else {
                        items += scalarJson(rest)
                    }
                }
                return items.joinToString(",", "[", "]")
            }
            // A map: "key: value" lines at this indent.
            val entries = ArrayList<String>()
            while (pos < lines.size && lines[pos].indent == indent &&
                !lines[pos].content.startsWith("-")
            ) {
                val m = Regex("""^([\w][\w ]*):\s*(.*)$""").find(lines[pos].content)
                if (m == null) {
                    pos++
                    continue
                }
                val key = m.groupValues[1].trim()
                val value = m.groupValues[2].trim()
                pos++
                val jsonValue = when {
                    value == "|" || value == ">" -> {
                        val block = StringBuilder()
                        while (pos < lines.size && lines[pos].indent > indent) {
                            block.append(lines[pos].content).append('\n')
                            pos++
                        }
                        scalarJson(block.toString().trimEnd('\n'))
                            .let { if (it.startsWith("\"")) it else "\"$it\"" }
                    }
                    value.isEmpty() && pos < lines.size && lines[pos].indent > indent ->
                        parseBlock(lines[pos].indent)
                    value.isEmpty() -> "null"
                    else -> scalarJson(value)
                }
                entries += "\"$key\":$jsonValue"
            }
            return entries.joinToString(",", "{", "}")
        }

        val result = parseBlock(lines[0].indent)
        return result.takeIf { it != "{}" && it != "[]" && it != "null" }
    }

    private fun is3dl(name: String, text: String): Boolean =
        name.lowercase().endsWith(".3dl") ||
            (text.lineSequence().take(4).any { it.trim().matches(Regex("""\d+\s+\d+\s+\d+""")) } &&
                !text.contains("LUT_3D_SIZE"))

    /** A .3dl LUT (integer entries) as the closest colour matrix, like .cube. */
    private fun lut3dlToMatrix(text: String): List<Float>? {
        val entries = ArrayList<FloatArray>()
        var maxV = 0f
        for (line in text.lineSequence()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#") || t[0].isLetter()) continue
            val parts = t.split(Regex("""\s+""")).mapNotNull { it.toFloatOrNull() }
            if (parts.size >= 3) {
                entries += floatArrayOf(parts[0], parts[1], parts[2])
                maxV = maxOf(maxV, parts[0], parts[1], parts[2])
            }
        }
        val size = Math.round(Math.cbrt(entries.size.toDouble())).toInt()
        if (size < 2 || size * size * size > entries.size || maxV <= 0f) return null
        val normalized = entries.map { floatArrayOf(it[0] / maxV, it[1] / maxV, it[2] / maxV) }
        return lutEntriesToMatrix(size, normalized)
    }

    private fun lutEntriesToMatrix(size: Int, entries: List<FloatArray>): List<Float>? {
        val ata = Array(4) { DoubleArray(4) }
        val atb = Array(3) { DoubleArray(4) }
        val denom = (size - 1).toDouble()
        var idx = 0
        for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
            if (idx >= entries.size) return null
            val e = entries[idx++]
            val x = doubleArrayOf(r / denom, g / denom, b / denom, 1.0)
            for (i in 0..3) {
                for (j in 0..3) ata[i][j] += x[i] * x[j]
                for (c in 0..2) atb[c][i] += x[i] * e[c]
            }
        }
        val rows = (0..2).map { c -> solve4(ata, atb[c]) ?: return null }
        return listOf(
            rows[0][0].toFloat(), rows[0][1].toFloat(), rows[0][2].toFloat(), 0f, (rows[0][3] * 255).toFloat(),
            rows[1][0].toFloat(), rows[1][1].toFloat(), rows[1][2].toFloat(), 0f, (rows[1][3] * 255).toFloat(),
            rows[2][0].toFloat(), rows[2][1].toFloat(), rows[2][2].toFloat(), 0f, (rows[2][3] * 255).toFloat(),
            0f, 0f, 0f, 1f, 0f
        )
    }

    /**
     * Compatibility test: the shader (with its own parameters baked in) must compile in the
     * preview runtime. A file that cannot run is refused with the compiler's reason instead
     * of being shown as successfully loaded. On older Android the safety checks already ran.
     */
    private fun compileTest(glsl: String, entry: String, params: List<UploadedParam>) {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val baked = bakedShader(glsl, params, effectiveValues(params, emptyMap()))
        try {
            android.graphics.RuntimeShader(EffectShader.agslProgram(baked to entry))
        } catch (e: Exception) {
            throw IllegalStateException(
                "shader does not compile: ${(e.message ?: "unknown error").take(160)}"
            )
        }
    }

    /** Applies the saved user settings in memory; the item file keeps the original configuration. */
    private fun applyUser(context: Context, item: CatalogItem): CatalogItem {
        val user = userConfig(context, item.id).user
        return if (user.isEmpty()) item else withValues(item, user)
    }

    private fun applyUserFilter(context: Context, filter: UploadedFilter): UploadedFilter {
        val user = userConfig(context, filter.id).user
        return if (user.isEmpty()) filter else withValues(filter, user)
    }

    /** [item] with user [values] applied (knobs and the whole font design); original file untouched. */
    private fun withValues(item: CatalogItem, values: Map<String, List<Float>>): CatalogItem {
        fun v(name: String): Float? = values[name]?.firstOrNull()
        var updated = item.copy(
            power = v("power")?.coerceIn(0.1f, 1f) ?: item.power,
            speed = v("speed")?.coerceIn(0.25f, 3f) ?: item.speed,
            size = v("size")?.coerceIn(0.5f, 2f) ?: item.size,
            blend = v("blend")?.coerceIn(0f, 1f) ?: item.blend
        )
        if (item.kind == KIND_FONT_TEMPLATE) {
            FontTemplates.parse(item.style)?.let { style ->
                // Every design setting of THIS template, nothing from any other.
                val adjusted = applyFontValues(style, values)
                updated = updated.copy(
                    style = FontTemplates.encode(adjusted),
                    params = fontParamsFor(
                        style,
                        item.params.filter { !it.name.startsWith("font_") }
                    )
                )
            }
        }
        return updated
    }

    /** [filter] with user [values] applied (knobs and adjust fields). */
    private fun withValues(filter: UploadedFilter, values: Map<String, List<Float>>): UploadedFilter {
        fun v(name: String): Float? = values[name]?.firstOrNull()
        var adjust = filter.adjust
        fun adj(name: String, set: (AdjustParams, Float) -> AdjustParams) {
            v("adjust_$name")?.let { adjust = set(adjust, it) }
        }
        adj("exposure") { a, x -> a.copy(exposure = x) }
        adj("brilliance") { a, x -> a.copy(brilliance = x) }
        adj("highlights") { a, x -> a.copy(highlights = x) }
        adj("shadows") { a, x -> a.copy(shadows = x) }
        adj("contrast") { a, x -> a.copy(contrast = x) }
        adj("brightness") { a, x -> a.copy(brightness = x) }
        adj("blackPoint") { a, x -> a.copy(blackPoint = x) }
        adj("saturation") { a, x -> a.copy(saturation = x) }
        adj("vibrance") { a, x -> a.copy(vibrance = x) }
        adj("warmth") { a, x -> a.copy(warmth = x) }
        adj("tint") { a, x -> a.copy(tint = x) }
        adj("sharpness") { a, x -> a.copy(sharpness = x) }
        adj("definition") { a, x -> a.copy(definition = x) }
        adj("noiseReduction") { a, x -> a.copy(noiseReduction = x) }
        adj("vignette") { a, x -> a.copy(vignette = x) }
        return filter.copy(
            adjust = adjust,
            power = v("power")?.coerceIn(0.1f, 1f) ?: filter.power,
            speed = v("speed")?.coerceIn(0.25f, 3f) ?: filter.speed,
            size = v("size")?.coerceIn(0.5f, 2f) ?: filter.size,
            blend = v("blend")?.coerceIn(0f, 1f) ?: filter.blend
        )
    }

}
