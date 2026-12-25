package com.example.catalog

import android.content.Context
import android.graphics.BitmapFactory
import com.example.BuildConfig
import com.example.auth.ApiResult
import com.example.auth.AuthApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Effects and stickers of the server catalog, on this device.
 *
 *  - LIST: only descriptions + preview addresses are loaded ([refresh]); nothing is downloaded automatically.
 *    The last list is kept on disk, so the catalog also shows without a connection.
 *  - DOWNLOAD: [ensureDownloaded] fetches exactly one item (the one the user tapped) into the app's PRIVATE storage
 *    (filesDir/catalog: no other app, no gallery, no backup of foreign files). Files are written to a temporary name,
 *    checked (size, picture header / decodable, expected JSON) and only then renamed, so a half-finished or hostile file
 *    is never used. A downloaded item stays and works offline.
 *  - SAVED: [toggleSaved] (long press) keeps a separate list of stickers and a separate list of effects.
 *
 * All work runs in its own scope, so closing a panel never aborts a running download.
 */
class CatalogStore private constructor(appContext: Context) {

    private val root = File(appContext.filesDir, "catalog")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val base: String = BuildConfig.AUTH_BASE_URL.trim().trimEnd('/')
    private val api = AuthApi(base)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _stickers = MutableStateFlow<List<CatalogItem>>(emptyList())
    private val _effects = MutableStateFlow<List<CatalogItem>>(emptyList())
    val stickers: StateFlow<List<CatalogItem>> = _stickers.asStateFlow()
    val effects: StateFlow<List<CatalogItem>> = _effects.asStateFlow()
    private val _fontTemplates = MutableStateFlow<List<CatalogItem>>(emptyList())
    private val _visualizers = MutableStateFlow<List<CatalogItem>>(emptyList())
    /** Visualizer effects of the database (kind "visualizer"), listed in the Visualizer panel. */
    val visualizers: StateFlow<List<CatalogItem>> = _visualizers.asStateFlow()
    /** Animated text designs of the database, listed after the built-in ones in the text panel. */
    val fontTemplates: StateFlow<List<CatalogItem>> = _fontTemplates.asStateFlow()

    /** Kinds whose list is being loaded right now. */
    private val _loading = MutableStateFlow<Set<String>>(emptySet())
    val loading: StateFlow<Set<String>> = _loading.asStateFlow()

    /** Kind -> message of the last failed list load (cleared by the next success). */
    private val _errors = MutableStateFlow<Map<String, String>>(emptyMap())
    val errors: StateFlow<Map<String, String>> = _errors.asStateFlow()

    /** [CatalogItem.key] of every item that is fully downloaded / being downloaded. */
    private val _downloaded = MutableStateFlow<Set<String>>(emptySet())
    val downloaded: StateFlow<Set<String>> = _downloaded.asStateFlow()
    private val _downloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading: StateFlow<Set<String>> = _downloading.asStateFlow()

    private val _saved = MutableStateFlow<List<SavedEntry>>(emptyList())
    val saved: StateFlow<List<SavedEntry>> = _saved.asStateFlow()

    /**
     * Engagement of gallery items on this device: how often each one was actually
     * applied, by gallery item key ("builtin:<preset>" / "remote:<id>"). Orders the
     * Effect gallery's Trending tab (most used first, see [trendingOrder]).
     */
    private val _usageCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val usageCounts: StateFlow<Map<String, Int>> = _usageCounts.asStateFlow()

    private val inflight = HashMap<String, Deferred<Boolean>>()

    /** Kinds whose list was already loaded/validated in this session: never requested again. */
    private val loadedKinds = HashSet<String>()
    /** Last ETag per kind, kept on disk with the index for cheap revalidation. */
    private val indexEtags = HashMap<String, String?>()

    /** The server answered, but with a status code that says "no" (404 = removed / file missing, 5xx = server problem). */
    private class HttpFail(val code: Int) : IOException("HTTP $code")

    /** The server's file arrived, but it is not something this app may use (incomplete definition, missing shader ...). */
    private class BadFile(msg: String) : IOException(msg)

    /** Why the last download of an item failed ([CatalogItem.key] -> reason); cleared by the next success. */
    private val failures = ConcurrentHashMap<String, Throwable>()
    private val ioLock = Any()

    init {
        // Shader code of already-downloaded custom effects is registered right now (a few small files), so a project that
        // uses one renders correctly from its very first frame.
        // Uploaded effects / visualizers / shader filters register their code too.
        UploadedItems.init(appContext)
        registerDownloadedCustom()
        // Engagement counts (Trending order): one small file, read now so the first
        // gallery opened already shows the most used effects at the top.
        _usageCounts.value = readUsage()
        // Indexes and Saved are small files: read them now, so a refresh or a
        // Save tap in the first moments can never be overwritten by a late
        // disk read landing afterwards.
        _stickers.value = readIndex(KIND_STICKER)
        _effects.value = readIndex(KIND_EFFECT)
        _fontTemplates.value = readIndex(KIND_FONT_TEMPLATE)
        _visualizers.value = readIndex(KIND_VISUALIZER)
        _saved.value = readSaved()
        scope.launch {
            val scanned = scanDownloaded()
            _downloaded.update { it + scanned }
        }
    }

    // ---------------------------------------------------------------- list

    /**
     * Loads the preview list of [kind] from the server — at most once per kind
     * in an app session. Reopening a panel shows the list that is already
     * here (the last list is also kept on disk, so it shows offline and on
     * cold start); the first load of a session revalidates it with its ETag,
     * so an unchanged list answers 304 with no body and no database work.
     * Only an explicit [force] (the Retry tap) asks again. Keeps the old
     * list when the server cannot be reached.
     */
    fun refresh(kind: String, force: Boolean = false) {
        if (kind in _loading.value) return
        if (!force && kind in loadedKinds) return
        _loading.update { it + kind }
        scope.launch {
            try {
                val all = ArrayList<CatalogItem>()
                var cursor: String? = null
                var pages = 0
                var failure: String? = null
                var notModified = false
                var firstEtag: String? = null
                do {
                    val c = cursor?.let { "&cursor=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
                    when (val r = api.call(
                        "GET", "/catalog?kind=$kind&limit=50$c",
                        forceRefresh = force || pages == 0,
                        ifNoneMatch = if (pages == 0) indexEtags[kind] else null
                    )) {
                        is ApiResult.Ok -> {
                            if (r.notModified) {
                                notModified = true
                                firstEtag = r.etag ?: indexEtags[kind]
                                cursor = null
                            } else {
                                if (pages == 0) firstEtag = r.etag
                                val arr: JsonArray = r.body["items"]?.jsonArray ?: JsonArray(emptyList())
                                arr.forEach { el -> parseItem(el.jsonObject, kind)?.let { all += it } }
                                cursor = r.body["nextCursor"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                            }
                        }
                        is ApiResult.Http -> { failure = r.message; cursor = null }
                        is ApiResult.Network -> { failure = r.message; cursor = null }
                    }
                    pages++
                } while (cursor != null && pages < 20)
                if (notModified) {
                    // The list on disk/screen is still current.
                    loadedKinds += kind
                    indexEtags[kind] = firstEtag
                    _errors.update { it - kind }
                } else if (failure == null) {
                    loadedKinds += kind
                    publish(kind, all.filter { it.usable }.distinctBy { it.id })
                    writeIndex(kind, all, firstEtag)
                    _errors.update { it - kind }
                } else {
                    _errors.update { it + (kind to failure) }
                }
            } catch (e: Exception) {
                _errors.update { it + (kind to (e.message ?: "Could not load")) }
            } finally {
                _loading.update { it - kind }
            }
        }
    }

    private fun publish(kind: String, items: List<CatalogItem>) {
        when (kind) {
            KIND_STICKER -> _stickers.value = items
            KIND_FONT_TEMPLATE -> _fontTemplates.value = items
            KIND_VISUALIZER -> _visualizers.value = items
            else -> _effects.value = items
        }
    }

    /** A list entry as the server sent it; addresses that do not point at our own server are dropped. */
    private fun parseItem(o: JsonObject, kind: String): CatalogItem? = try {
        val it = json.decodeFromJsonElement(CatalogItem.serializer(), o)
        if (it.kind != kind || !safeId(it.id) || it.style.length > 20000) null
        else it.copy(
            title = it.title.take(80),
            glyph = it.glyph.take(16),
            category = it.category.take(40),
            power = it.power.coerceIn(0.1f, 1f), speed = it.speed.coerceIn(0.25f, 3f),
            size = it.size.coerceIn(0.5f, 2f), blend = it.blend.coerceIn(0f, 1f),
            shader = it.shader.take(com.example.model.CustomEffects.MAX_GLSL), entry = it.entry.take(80), sizeLabel = it.sizeLabel.take(24),
            // Addresses are built from OUR server address + the item id, never taken from the reply: the Worker only knows
            // its own origin as seen by the request (custom domain / workers.dev / http), which may differ from the
            // address this app was built with.
            previewUrl = if (it.previewUrl.isNullOrBlank()) null else "$base/catalog/${it.id}/preview",
            fileUrl = "$base/catalog/${it.id}/file"
        )
    } catch (_: Exception) { null }

    private fun safeId(id: String) = Regex("[a-z0-9][a-z0-9_-]{1,39}").matches(id)

    /** [item] with its addresses rebuilt from our server address. */
    private fun canon(item: CatalogItem): CatalogItem = item.copy(
        previewUrl = if (item.previewUrl.isNullOrBlank()) null else "$base/catalog/${item.id}/preview",
        fileUrl = "$base/catalog/${item.id}/file"
    )

    private fun ownUrl(u: String): Boolean = try {
        val a = URL(u); val b = URL(base)
        (a.protocol == "https" || a.protocol == "http") && a.host.equals(b.host, ignoreCase = true)
    } catch (_: Exception) { false }

    // ---------------------------------------------------------------- download

    fun isDownloaded(item: CatalogItem): Boolean = item.key in _downloaded.value

    /**
     * Text for the message shown when [ensureDownloaded] returned false. It names the real reason instead of always
     * blaming the connection (a removed item or an incomplete file on the server is not a connection problem).
     */
    fun failureMessage(item: CatalogItem): String {
        val what = if (item.isSticker) "sticker" else "effect"
        return when (val e = failures[item.key]) {
            is HttpFail ->
                if (e.code == 404 || e.code == 410) "This $what was removed or its file is missing on the server."
                else if (e.code >= 500) "The server had a problem (HTTP ${e.code}). Please try again in a moment."
                else "The server refused the download (HTTP ${e.code})."
            is BadFile -> "This $what's file on the server is incomplete or not supported by this app version (${e.message})."
            else -> "Could not download this $what. Check your connection and try again."
        }
    }

    /**
     * Makes sure THIS item is on the device (downloads it if it is not). Returns true when it can be used.
     * Calling it again while the same item is downloading joins the running download.
     */
    suspend fun ensureDownloaded(item: CatalogItem): Boolean {
        if (item.key in _downloaded.value && localReady(item)) return true
        val d = synchronized(inflight) {
            inflight.getOrPut(item.key) {
                scope.async {
                    try { download(item) } finally { synchronized(inflight) { inflight.remove(item.key) } }
                }
            }
        }
        return d.await()
    }

    private fun download(listed: CatalogItem): Boolean {
        if (!safeId(listed.id)) return false
        val item = canon(listed)
        if (!ownUrl(item.fileUrl)) { failures[item.key] = BadFile("bad server address"); return false }
        failures.remove(item.key)
        _downloading.update { it + item.key }
        val dir = itemDir(item)
        try {
            dir.mkdirs()
            if (item.isSticker && item.assetType == "image") {
                val tmp = File(dir, "asset.part")
                fetchRetry(item.fileUrl, tmp, MAX_PICTURE)
                val ext = pictureExt(tmp) ?: throw BadFile("not a picture")
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tmp.path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 4096 || bounds.outHeight > 4096) {
                    throw BadFile("unusable picture")
                }
                dir.listFiles { f -> f.name.startsWith("asset.") && f.name != "asset.part" }?.forEach { it.delete() }
                if (!tmp.renameTo(File(dir, "asset.$ext"))) throw IOException("Could not store the file")
                writeAtomic(File(dir, "meta.json"), json.encodeToString(CatalogItem.serializer(), item))
            } else {
                // glyph sticker / effect: the file is a small JSON definition; the server's copy of the values wins
                val tmp = File(dir, "def.part")
                fetchRetry(item.fileUrl, tmp, MAX_DEFINITION)
                val def = parseItem(json.parseToJsonElement(tmp.readText()).jsonObject, item.kind)
                    ?.takeIf { it.id == item.id && it.usable } ?: throw BadFile("bad definition")
                tmp.delete()
                // An effect with its own shader must bring code this app accepts, otherwise it is refused here
                // (never silently replaced by some other look).
                if (def.isCustom && def.customDef() == null) throw BadFile("the effect's shader code is missing")
                def.customDef()?.let { com.example.model.CustomEffects.register(it) }
                writeAtomic(File(dir, "meta.json"), json.encodeToString(CatalogItem.serializer(), def.copy(previewUrl = item.previewUrl)))
            }
            _downloaded.update { it + item.key }
            return true
        } catch (e: Exception) {
            failures[item.key] = e
            File(dir, "asset.part").delete(); File(dir, "def.part").delete()
            if (!localReady(item)) dir.deleteRecursively()
            return false
        } finally {
            _downloading.update { it - item.key }
        }
    }

    /** One more try after a short pause for a dropped connection or a server hiccup; a definite "no" is not retried. */
    private fun fetchRetry(url: String, dest: File, maxBytes: Long) {
        try {
            fetch(url, dest, maxBytes)
        } catch (e: IOException) {
            if ((e is HttpFail && e.code < 500) || e is BadFile) throw e
            Thread.sleep(700)
            fetch(url, dest, maxBytes)
        }
    }

    private fun fetch(url: String, dest: File, maxBytes: Long) {
        var open: HttpURLConnection? = null
        try {
            var target = url
            var hops = 0
            var c: HttpURLConnection
            while (true) {
                c = URL(target).openConnection() as HttpURLConnection
                open = c
                c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false
                val code = c.responseCode
                if (code == 301 || code == 302 || code == 307 || code == 308) {
                    // follow a redirect only inside our own server (http -> https, trailing slash ...)
                    val loc = c.getHeaderField("Location")
                    val next = loc?.let { URL(URL(target), it).toString() }
                    c.disconnect()
                    if (next == null || !ownUrl(next) || ++hops > 3) throw IOException("Redirect refused")
                    target = next
                    continue
                }
                break
            }
            if (c.responseCode !in 200..299) throw HttpFail(c.responseCode)
            if (c.contentLengthLong > maxBytes) throw IOException("Too large")
            var total = 0L
            c.inputStream.use { ins ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) throw IOException("Too large")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (total <= 0L) throw IOException("Empty")
        } catch (e: Exception) {
            dest.delete()
            throw e
        } finally {
            open?.disconnect()
        }
    }

    private fun pictureExt(f: File): String? {
        val b = ByteArray(12)
        val n = f.inputStream().use { it.read(b) }
        if (n < 12) return null
        val u = { i: Int -> b[i].toInt() and 0xFF }
        return when {
            u(0) == 0x89 && u(1) == 0x50 && u(2) == 0x4E && u(3) == 0x47 -> "png"
            u(0) == 0xFF && u(1) == 0xD8 && u(2) == 0xFF -> "jpg"
            u(0) == 0x52 && u(1) == 0x49 && u(2) == 0x46 && u(3) == 0x46 && u(8) == 0x57 && u(9) == 0x45 && u(10) == 0x42 && u(11) == 0x50 -> "webp"
            else -> null
        }
    }

    // ---------------------------------------------------------------- downloaded files

    /** The sticker picture of a downloaded picture sticker (null for glyph stickers / not downloaded). */
    fun stickerFile(item: CatalogItem): File? =
        itemDir(item).listFiles { f -> f.name.startsWith("asset.") && f.name != "asset.part" }?.firstOrNull()

    /** The definition this device stored when the effect was downloaded: it keeps working without a connection. */
    fun localDefinition(item: CatalogItem): CatalogItem =
        runCatching { json.decodeFromString(CatalogItem.serializer(), File(itemDir(item), "meta.json").readText()) }
            .getOrNull()?.takeIf { it.id == item.id && it.usable }?.also { it.customDef()?.let { d -> com.example.model.CustomEffects.register(d) } }
            ?.let { canon(it) } ?: item

    private fun registerDownloadedCustom() {
        try {
            listOf(KIND_EFFECT, KIND_VISUALIZER).flatMap { kind ->
                File(root, kind).listFiles()?.toList() ?: emptyList()
            }.forEach { d ->
                val meta = File(d, "meta.json")
                if (!meta.isFile) return@forEach
                val it = runCatching { json.decodeFromString(CatalogItem.serializer(), meta.readText()) }.getOrNull() ?: return@forEach
                if (it.id == d.name) it.customDef()?.let { def -> com.example.model.CustomEffects.register(def) }
            }
        } catch (_: Exception) { /* nothing downloaded yet */ }
    }

    /**
     * Makes sure the shader code of every custom effect in [refs] is on this device (a project made on another phone, or
     * after the app data was cleared, only remembers the effect's id). Returns the refs that are still missing.
     */
    suspend fun ensureCustomEffects(refs: Set<String>): Set<String> {
        val missing = HashSet<String>()
        for (ref in refs) {
            if (com.example.model.CustomEffects.has(ref)) continue
            if (!safeId(ref)) { missing += ref; continue }
            var stub = CatalogItem(id = ref, kind = KIND_EFFECT, title = ref, baseEffect = com.example.model.VideoEffectPreset.CUSTOM.name)
            if (!ensureDownloaded(stub)) {
                stub = stub.copy(kind = KIND_VISUALIZER)
                if (!ensureDownloaded(stub)) { missing += ref; continue }
            }
            localDefinition(stub)
            if (!com.example.model.CustomEffects.has(ref)) missing += ref
        }
        return missing
    }

    private fun localReady(item: CatalogItem): Boolean {
        val dir = itemDir(item)
        if (!File(dir, "meta.json").isFile) return false
        return if (item.isSticker && item.assetType == "image") stickerFile(item) != null else true
    }

    private fun itemDir(item: CatalogItem) = File(root, "${item.kind}/${item.id}")

    private fun scanDownloaded(): Set<String> {
        val out = HashSet<String>()
        for (kind in listOf(KIND_STICKER, KIND_EFFECT, KIND_VISUALIZER)) {
            File(root, kind).listFiles()?.forEach { d ->
                val meta = File(d, "meta.json")
                if (!meta.isFile) return@forEach
                val it = runCatching { json.decodeFromString(CatalogItem.serializer(), meta.readText()) }.getOrNull() ?: return@forEach
                if (it.kind == kind && it.id == d.name && localReady(it)) out += it.key
            }
        }
        return out
    }

    // ---------------------------------------------------------------- saved

    fun isSaved(source: String, kind: String, id: String): Boolean =
        _saved.value.any { it.source == source && it.kind == kind && it.id == id }

    /** Long press: saves the item, or removes it from Saved when it already is. Returns true when it is saved now. */
    fun toggleSaved(entry: SavedEntry): Boolean {
        val exists = _saved.value.any { it.key == entry.key }
        val next = if (exists) _saved.value.filter { it.key != entry.key } else listOf(entry) + _saved.value
        _saved.value = next
        scope.launch {
            writeAtomic(
                File(root, "saved.json"),
                json.encodeToString(SavedFile.serializer(), SavedFile(_saved.value))
            )
            // keep the small preview picture so the Saved list also shows offline (preview only, never the item itself)
            entry.item?.takeIf { !exists && it.previewUrl != null }?.let { cachePreview(it) }
        }
        return !exists
    }

    // ---------------------------------------------------------------- trending (engagement)

    /**
     * One more use of the gallery item with this key ("builtin:<preset>" /
     * "remote:<id>"): it was actually applied. This engagement is what puts the most
     * used effects at the top of Trending; it is kept on this device only.
     */
    fun recordUse(key: String) {
        if (key.isBlank()) return
        val next = _usageCounts.value + (key to ((_usageCounts.value[key] ?: 0) + 1))
        _usageCounts.value = next
        scope.launch {
            writeAtomic(File(root, "usage.json"), json.encodeToString(UsageFile.serializer(), UsageFile(next)))
        }
    }

    /**
     * An uploaded item was deleted: its Saved entry and its engagement go with it, so
     * neither Saved nor Trending keeps listing a file that is no longer there.
     */
    fun forgetUploaded(kind: String, id: String) {
        val nextSaved = _saved.value.filter { !(it.kind == kind && it.id == id) }
        if (nextSaved.size != _saved.value.size) {
            _saved.value = nextSaved
            scope.launch {
                writeAtomic(
                    File(root, "saved.json"),
                    json.encodeToString(SavedFile.serializer(), SavedFile(_saved.value))
                )
            }
        }
        val key = "remote:$id"
        if (key in _usageCounts.value) {
            val next = _usageCounts.value - key
            _usageCounts.value = next
            scope.launch {
                writeAtomic(File(root, "usage.json"), json.encodeToString(UsageFile.serializer(), UsageFile(next)))
            }
        }
    }

    /** Preview picture kept for a saved item, or null. */
    fun cachedPreview(item: CatalogItem): File? = File(root, "previews/${item.kind}_${item.id}").takeIf { it.isFile }

    private fun cachePreview(item: CatalogItem) {
        val url = item.previewUrl ?: return
        if (!ownUrl(url) || cachedPreview(item) != null) return
        val dest = File(root, "previews/${item.kind}_${item.id}")
        try {
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, dest.name + ".part")
            fetch(url, tmp, MAX_PREVIEW)
            if (pictureExt(tmp) == null) { tmp.delete(); return }
            tmp.renameTo(dest)
        } catch (_: Exception) { /* the list falls back to the web address */ }
    }

    // ---------------------------------------------------------------- disk helpers

    private fun readIndex(kind: String): List<CatalogItem> = try {
        val f = File(root, "index_$kind.json")
        if (!f.isFile) emptyList()
        else {
            val index = json.decodeFromString(IndexFile.serializer(), f.readText())
            indexEtags[kind] = index.etag
            index.items.filter { it.kind == kind && safeId(it.id) }.map { canon(it) }.filter { it.usable }
        }
    } catch (_: Exception) { emptyList() }

    private fun writeIndex(kind: String, items: List<CatalogItem>, etag: String? = indexEtags[kind]) {
        indexEtags[kind] = etag
        writeAtomic(File(root, "index_$kind.json"), json.encodeToString(IndexFile.serializer(), IndexFile(items, etag)))
    }

    private fun readSaved(): List<SavedEntry> = try {
        val f = File(root, "saved.json")
        if (!f.isFile) emptyList() else json.decodeFromString(SavedFile.serializer(), f.readText()).entries
            .map { e -> if (e.item != null && safeId(e.id)) e.copy(item = canon(e.item)) else e }
    } catch (_: Exception) { emptyList() }

    private fun readUsage(): Map<String, Int> = try {
        val f = File(root, "usage.json")
        if (!f.isFile) emptyMap()
        else json.decodeFromString(UsageFile.serializer(), f.readText()).counts
            .filterValues { it > 0 }
    } catch (_: Exception) { emptyMap() }

    private fun writeAtomic(dest: File, text: String) = synchronized(ioLock) {
        try {
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, dest.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(dest)) { dest.delete(); tmp.renameTo(dest) }
        } catch (_: Exception) { /* best effort: the in-memory state is still right for this session */ }
    }

    companion object {
        private const val MAX_PICTURE = 1024L * 1024L
        private const val MAX_DEFINITION = 96L * 1024L
        private const val MAX_PREVIEW = 300L * 1024L

        @Volatile private var instance: CatalogStore? = null
        fun get(context: Context): CatalogStore =
            instance ?: synchronized(this) { instance ?: CatalogStore(context.applicationContext).also { instance = it } }

        /**
         * The store if it already exists, else null. Constructing it reads the
         * catalog indexes and every uploaded item from disk, so a gallery's
         * first frame must never call [get] in composition — it peeks, shows
         * its built-in items at once, and loads the store on IO (the editor
         * also prewarms it when it opens).
         */
        fun peek(): CatalogStore? = instance
    }
}
