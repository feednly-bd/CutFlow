package com.example.templates

import android.app.Application
import android.graphics.Bitmap
import android.util.Base64
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.auth.ApiResult
import com.example.auth.AuthApi
import com.example.data.AppDatabase
import com.example.data.ProjectRepository
import com.example.media.MediaUtils
import com.example.model.ClipMediaType
import com.example.model.BackgroundConfig
import com.example.model.BackgroundMode
import com.example.model.EditorProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

class TemplatesViewModel(application: Application) : AndroidViewModel(application) {

    private val api = TemplateApi(AuthApi(BuildConfig.AUTH_BASE_URL))
    private val repository = ProjectRepository(AppDatabase.getInstance(application).projectDao())
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private var nextCursor: String? = null

    private val _feed = MutableStateFlow(FeedState())
    val feed: StateFlow<FeedState> = _feed.asStateFlow()

    private val _upload = MutableStateFlow(UploadState())
    val upload: StateFlow<UploadState> = _upload.asStateFlow()

    /** True while a template is being turned into a project. */
    private val _preparing = MutableStateFlow(false)
    val preparing: StateFlow<Boolean> = _preparing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun consumeMessage() { _message.value = null }
    fun resetUpload() { _upload.value = UploadState() }

    // ---------------------------------------------------------------- feed

    fun refresh(token: String?) {
        nextCursor = null
        _feed.value = FeedState(loading = true)
        loadPage(token, reset = true)
    }

    fun loadMore(token: String?) {
        val s = _feed.value
        if (s.loading || s.endReached) return
        _feed.update { it.copy(loading = true, error = null) }
        loadPage(token, reset = false)
    }

    private fun loadPage(token: String?, reset: Boolean) {
        viewModelScope.launch {
            when (val r = api.feed(if (reset) null else nextCursor, PAGE_SIZE, token)) {
                is ApiResult.Ok -> {
                    val page = runCatching { json.decodeFromJsonElement(FeedPage.serializer(), r.body) }.getOrNull()
                    if (page == null) {
                        _feed.update { it.copy(loading = false, loadedOnce = true, error = "Unexpected server response.") }
                    } else {
                        nextCursor = page.nextCursor
                        _feed.update {
                            val merged = if (reset) page.items else (it.items + page.items).distinctBy { t -> t.id }
                            it.copy(items = merged, loading = false, loadedOnce = true,
                                endReached = page.nextCursor == null, error = null)
                        }
                    }
                }
                is ApiResult.Http -> _feed.update { it.copy(loading = false, loadedOnce = true, error = r.message) }
                is ApiResult.Network -> _feed.update {
                    it.copy(loading = false, loadedOnce = true, error = "No internet connection.")
                }
            }
        }
    }

    // ---------------------------------------------------------------- use template

    /** The template the user tapped "Use template" on: downloaded and waiting for the clip picker. */
    private val _prepared = MutableStateFlow<PreparedTemplate?>(null)
    val prepared: StateFlow<PreparedTemplate?> = _prepared.asStateFlow()
    fun cancelPrepared() { _prepared.value = null }

    /**
     * Step 1 of "Use template": downloads the recipe so the clip picker can show every slot with its exact
     * length (like the reference flow: Use template -> pick clips per slot -> edit -> export).
     */
    fun prepare(item: TemplateSummary) {
        if (_preparing.value) return
        _preparing.value = true
        viewModelScope.launch {
            try {
                // The template file is requested HERE, when the user taps "Use template", and never before.
                val ctx = getApplication<Application>()
                val tmp = File(ctx.cacheDir, "tpl_file_${item.id}.cftpl")
                val recipe = try {
                    if (!api.download("/templates/${item.id}/file", tmp))
                        return@launch fail("Could not load the template. Check your connection and try again.")
                    withContext(Dispatchers.IO) {
                        runCatching { TemplateFile.decode(tmp.readBytes()).recipe }
                    }.getOrElse { e -> return@launch fail(e.message ?: "The template file is damaged.") }
                } finally {
                    tmp.delete()
                }
                if (recipe == null || recipe.clips.isEmpty()) return@launch fail("This template has no usable data.")
                // lengths always come from the recipe itself (it is what the clips are built from)
                val slots = TemplateRecipe.slots(recipe)
                _prepared.value = PreparedTemplate(item, recipe, slots)
            } finally {
                _preparing.value = false
            }
        }
    }

    /**
     * Step 2: fills every slot with the user's media (several slots may use the same media) and saves a new
     * template project. Structure, timing, positions, effects, text and music stay exactly as the creator built
     * them; the user can only replace / trim / adjust / change the volume of each slot afterwards.
     */
    fun useTemplate(
        prepared: PreparedTemplate,
        picks: List<SlotPick>,
        onCreated: (String) -> Unit
    ) {
        if (_preparing.value) return
        val recipe = prepared.recipe
        val item = prepared.item
        // Only Enabled slots are filled by the user; Disabled slots come from the template itself.
        val userIdx = prepared.userSlotIndexes
        val slotTotal = userIdx.size
        if (picks.size != slotTotal) {
            fail("This template needs exactly $slotTotal clip${if (slotTotal == 1) "" else "s"}.")
            return
        }
        val pickOf = HashMap<Int, SlotPick>().also { m -> userIdx.forEachIndexed { k, slotIndex -> m[slotIndex] = picks[k] } }
        _preparing.value = true
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val projectId = UUID.randomUUID().toString()
                val mainCount = recipe.clips.size

                // Files stored WITH the template (Disabled clips, sticker pictures, picture backgrounds) are downloaded once each.
                val assetDir = File(ctx.filesDir, "templates/$projectId")
                val assetCache = HashMap<Int, File?>()
                suspend fun assetFile(ref: String?, ext: String): File? {
                    val n = TemplateRecipe.assetIndexOf(ref) ?: return null
                    return assetCache.getOrPut(n) {
                        val dest = File(assetDir, "asset_$n.$ext")
                        if (dest.exists() && dest.length() > 0L) dest
                        else if (api.download("/media/templates/${item.id}/asset/$n", dest)) dest else null
                    }
                }

                val clips = recipe.clips.mapIndexed { i, slot ->
                    if (slot.templateLocked) {
                        // Disabled slot: the creator's own clip, exactly as it was (trim, speed, everything).
                        val isVideo = slot.type == ClipMediaType.VIDEO
                        val f = assetFile(slot.uri, if (isVideo) "mp4" else "jpg") ?: run {
                            assetDir.deleteRecursively()
                            return@launch fail("Could not download the template's fixed clips. Check your connection and try again.")
                        }
                        val clipId = UUID.randomUUID().toString()
                        val fileUri = Uri.fromFile(f).toString()
                        val thumbs = MediaUtils.extractFilmstripThumbnails(
                            ctx, clipId, fileUri, isVideo, slot.trimStartMs, slot.trimEndMs, count = 6
                        )
                        return@mapIndexed slot.copy(id = clipId, uri = fileUri, thumbnailUris = thumbs, templateLocked = true)
                    }
                    val pick = pickOf.getValue(i)
                    val info = MediaUtils.inspectMedia(ctx, pick.uri, pick.isVideo)
                    val clipId = UUID.randomUUID().toString()
                    val fit = TemplateFit.fit(
                        isVideo = pick.isVideo, sourceMs = info.durationMs, spanMs = slot.rawSpanMs,
                        slotSpeed = slot.speed, slotTimelineMs = slot.timelineDurationMs,
                        hasKeyframes = slot.keyframes.isNotEmpty(), minSpan = 200L
                    )
                    val thumbs = MediaUtils.extractFilmstripThumbnails(
                        ctx, clipId, pick.uri.toString(), pick.isVideo, 0L, fit.trimEndMs, count = 6
                    )
                    slot.copy(
                        id = clipId,
                        uri = pick.uri.toString(),
                        type = if (pick.isVideo) ClipMediaType.VIDEO else ClipMediaType.IMAGE,
                        title = info.title,
                        sourceDurationMs = fit.sourceMs,
                        trimStartMs = 0L,
                        trimEndMs = fit.trimEndMs,
                        thumbnailUris = thumbs,
                        sourceWidth = info.width,
                        sourceHeight = info.height,
                        sourceFps = info.frameRate,
                        speed = fit.speed,
                        templateSpeed = slot.speed
                    )
                }

                // Overlay layers keep their position, size, timing, effects, animation and keyframes.
                // They get new ids, so everything that points at an overlay (effect layers) must follow.
                val overlayIdMap = HashMap<String, String>()
                val pips = recipe.pipLayers.mapIndexed { j, slot ->
                    val newId = UUID.randomUUID().toString()
                    overlayIdMap[slot.id] = newId
                    if (slot.templateLocked) {
                        val f = assetFile(slot.uri, if (slot.isVideo) "mp4" else "jpg") ?: run {
                            assetDir.deleteRecursively()
                            return@launch fail("Could not download the template's fixed clips. Check your connection and try again.")
                        }
                        return@mapIndexed slot.copy(id = newId, uri = Uri.fromFile(f).toString(), proxyUri = null, templateLocked = true)
                    }
                    val pick = pickOf.getValue(mainCount + j)
                    val info = MediaUtils.inspectMedia(ctx, pick.uri, pick.isVideo)
                    val fit = TemplateFit.fit(
                        isVideo = pick.isVideo, sourceMs = info.durationMs,
                        spanMs = (slot.trimEndMs - slot.trimStartMs).coerceAtLeast(300L),
                        slotSpeed = slot.speed, slotTimelineMs = slot.timelineDurationMs,
                        hasKeyframes = slot.keyframes.isNotEmpty(), minSpan = 300L
                    )
                    slot.copy(
                        id = newId,
                        uri = pick.uri.toString(),
                        isVideo = pick.isVideo,
                        title = info.title,
                        sourceDurationMs = fit.sourceMs,
                        trimStartMs = 0L,
                        trimEndMs = fit.trimEndMs,
                        sourceFps = info.frameRate,
                        proxyUri = null,
                        speed = fit.speed,
                        templateSpeed = slot.speed
                    )
                }

                // Music is NOT part of a template any more (no audio file is stored), so there is nothing to rebuild:
                // its tracks are described in the edit information only. Templates published by older app versions
                // did upload their music; that one is still downloaded so they keep sounding as before.
                val audio = recipe.audioLayers.mapIndexedNotNull { k, layer ->
                    val idx = TemplateRecipe.audioIndexOf(layer.uri) ?: return@mapIndexedNotNull null
                    if (idx >= item.audioCount) return@mapIndexedNotNull null
                    val dest = File(ctx.filesDir, "templates/$projectId/audio_$idx")
                    val ok = api.download("/media/templates/${item.id}/audio/$idx", dest)
                    if (!ok) {
                        File(ctx.filesDir, "templates/$projectId").deleteRecursively()
                        return@launch fail("Could not download the template's music. Check your connection and try again.")
                    }
                    layer.copy(uri = Uri.fromFile(dest).toString())
                }

                // The template's music = the sound of its exported MP4. It is copied into the project as "Original music"
                // so the template sounds like the preview. (Older templates that uploaded their own music files keep
                // using those instead.) A video without any sound simply gets no music layer.
                var originalMusic = false
                val musicLayers = if (item.audioCount == 0) {
                    val video = File(ctx.cacheDir, "tpl_music_${item.id}.mp4")
                    val got = api.download("/media/templates/${item.id}/video", video)
                    if (!got) {
                        File(ctx.filesDir, "templates/$projectId").deleteRecursively()
                        return@launch fail("Could not download the template's music. Check your connection and try again.")
                    }
                    val layer = try {
                        TemplateMusic.extract(ctx, video, TemplateMusic.file(ctx, projectId))
                    } finally {
                        video.delete()
                    }
                    originalMusic = layer != null
                    listOfNotNull(layer)
                } else emptyList()

                // Backgrounds: blur / colour / gradient come straight from the recipe. Only templates published by older
                // app versions carry an embedded picture; it is written into the project's own folder, and if it is
                // missing or damaged the background falls back to blur (never to nothing).
                val bgDir = File(ctx.filesDir, "templates/$projectId")
                var bgCounter = 0
                suspend fun bg(cfg: BackgroundConfig): BackgroundConfig {
                    if (cfg.mode != BackgroundMode.IMAGE) return cfg
                    // new templates store the picture as a file next to the template file; old ones embed it
                    val stored = if (TemplateRecipe.assetIndexOf(cfg.imageUri) != null) assetFile(cfg.imageUri, "jpg") else null
                    val f = stored ?: withContext(Dispatchers.IO) {
                        restoreBackground(cfg.imageUri, File(bgDir, "bg_${bgCounter++}.jpg"))
                    } ?: return cfg.copy(mode = BackgroundMode.BLUR, imageUri = null)
                    return cfg.copy(imageUri = Uri.fromFile(f).toString())
                }
                val clipsWithBg = clips.map { it.copy(background = bg(it.background)) }
                val globalBg = bg(recipe.globalBackground)
                // sticker pictures come back too; a picture that cannot be loaded simply falls back to the sticker's glyph
                val stickers = recipe.stickerLayers.map { st ->
                    if (TemplateRecipe.assetIndexOf(st.imagePath) == null) st
                    else st.copy(imagePath = assetFile(st.imagePath, "png")?.absolutePath)
                }

                val project: EditorProject = TemplateRecipe.reanchor(recipe.copy(
                    id = projectId,
                    name = item.title,
                    coverUri = clips.firstOrNull()?.thumbnailUris?.firstOrNull() ?: clips.firstOrNull()?.uri,
                    // With the original music attached, the creator's own clip sounds are already part of it, so the
                    // user's clips start silent (Volume brings any of them back).
                    clips = if (originalMusic) clipsWithBg.map { it.copy(isMuted = true) } else clipsWithBg,
                    pipLayers = if (originalMusic) pips.map { it.copy(isMuted = true) } else pips,
                    audioLayers = audio + musicLayers,
                    effectLayers = TemplateRecipe.remapOverlayIds(recipe.effectLayers, overlayIdMap),
                    stickerLayers = stickers,
                    globalBackground = globalBg,
                    canvasUserChosen = true,   // the template's canvas is a deliberate choice
                    isTemplateLocked = true
                ))
                repository.saveProject(project)
                _prepared.value = null
                launch { api.countUse(item.id) }
                onCreated(project.id)
            } finally {
                _preparing.value = false
            }
        }
    }

    private fun fail(msg: String) { _message.value = msg }

    // ---------------------------------------------------------------- report / delete

    fun report(item: TemplateSummary, token: String?) {
        if (token == null) { _message.value = "Sign in to report a template."; return }
        viewModelScope.launch {
            when (val r = api.report(token, item.id, "reported from app")) {
                is ApiResult.Ok -> {
                    _message.value = "Thanks, we will review it."
                    _feed.update { s -> s.copy(items = s.items.filterNot { it.id == item.id }) }
                }
                is ApiResult.Http -> _message.value = r.message
                is ApiResult.Network -> _message.value = "No internet connection."
            }
        }
    }

    fun delete(item: TemplateSummary, token: String?) {
        if (token == null) return
        viewModelScope.launch {
            when (val r = api.delete(token, item.id)) {
                is ApiResult.Ok -> {
                    _feed.update { s -> s.copy(items = s.items.filterNot { it.id == item.id }) }
                    _message.value = "Template deleted."
                }
                is ApiResult.Http -> _message.value = r.message
                is ApiResult.Network -> _message.value = "No internet connection."
            }
        }
    }

    // ---------------------------------------------------------------- publish

    /** The template file being prepared for the publish dialog. The user never sees it, only the exported MP4. */
    private val _pendingFile = MutableStateFlow<PendingTemplateFile?>(null)
    val pendingFile: StateFlow<PendingTemplateFile?> = _pendingFile.asStateFlow()

    /**
     * Called the moment the user taps "Publish as Template": the dialog opens with every clip slot of the project
     * ("Add Media Slots"). All of them start Enabled, except overlays that use a Blend effect: the system disables those
     * by itself. The creator can change every slot by hand. The template file is built when Publish is tapped.
     */
    fun buildTemplateFile(project: EditorProject) {
        discardTemplateFile()
        if (project.isTemplateLocked) {
            _pendingFile.value = PendingTemplateFile(building = false, error = "A project made from a template can't be published again.")
            return
        }
        if (project.clips.isEmpty()) {
            _pendingFile.value = PendingTemplateFile(building = false, error = "The project has no video clips.")
            return
        }
        val auto = TemplateRecipe.autoEnabled(project)
        _pendingFile.value = PendingTemplateFile(
            building = false, project = project, enabled = auto, autoEnabled = auto
        )
    }

    /**
     * Manual choice: flips one slot between Enabled (the user may replace it) and Disabled (fixed, stored with the
     * template). Returns false when that would leave no Enabled slot at all.
     */
    fun toggleSlot(index: Int): Boolean {
        val cur = _pendingFile.value ?: return false
        if (index !in cur.enabled.indices) return false
        val next = cur.enabled.toMutableList().also { it[index] = !it[index] }
        if (next.none { it }) return false
        _pendingFile.value = cur.copy(enabled = next)
        return true
    }

    /** Back to the system's own choice (what happens automatically when the dialog opens). */
    fun autoSelectSlots() {
        val cur = _pendingFile.value ?: return
        _pendingFile.value = cur.copy(enabled = cur.autoEnabled)
    }

    /** Every slot Enabled. */
    fun enableAllSlots() {
        val cur = _pendingFile.value ?: return
        _pendingFile.value = cur.copy(enabled = cur.enabled.map { true })
    }

    /** Forgets (and deletes) the pending template file, e.g. when the publish dialog is closed. */
    fun discardTemplateFile() {
        _pendingFile.value?.file?.let { runCatching { it.delete() } }
        _pendingFile.value = null
    }

    /**
     * Publishes: the template file, every file that has to stay with the template (Disabled clips, sticker pictures,
     * picture backgrounds) and the exported MP4 are uploaded together.
     * Steps: create draft -> upload template file -> upload stored files -> upload MP4 -> upload cover -> publish.
     */
    fun publish(token: String, videoUri: Uri, title: String, description: String) {
        if (_upload.value.active) return
        val pending = _pendingFile.value
        val project = pending?.project
        if (pending == null || project == null || pending.error != null) {
            _upload.value = UploadState(error = pending?.error ?: "The template is not ready yet. Please wait a moment.")
            return
        }
        val enabled = pending.enabled
        if (enabled.none { it }) {
            _upload.value = UploadState(error = "Keep at least one clip Enabled so users have something to replace.")
            return
        }
        _upload.value = UploadState(active = true, stage = "Preparing…")
        viewModelScope.launch {
            var draftId: String? = null
            var tplFile: File? = null
            try {
                val ctx = getApplication<Application>()
                val size = withContext(Dispatchers.IO) { fileSize(videoUri) }
                if (size <= 0L) return@launch uploadFail("Cannot read the exported video.")
                if (size > MAX_VIDEO_BYTES) return@launch uploadFail("Video is larger than 60 MB. Export at a lower resolution and try again.")

                val probe = withContext(Dispatchers.IO) { probeVideo(videoUri) }
                val durationMs = probe.durationMs
                val thumb = probe.cover
                if (durationMs <= 0L) return@launch uploadFail("This file does not look like a valid video.")

                // Only ONE complete exported MP4 is accepted: an MP4 container whose length fits the project.
                if (!withContext(Dispatchers.IO) { looksLikeMp4(videoUri) })
                    return@launch uploadFail("Only a complete exported MP4 video can be uploaded. Export the project again.")
                if (!TemplateRecipe.durationFitsProject(durationMs, project))
                    return@launch uploadFail("This video is not a complete export of the project (wrong length). Export the project again.")

                // The template file is built NOW, from the clips the creator left Enabled / Disabled.
                val built = try {
                    withContext(Dispatchers.IO) { TemplateFile.create(ctx, project, enabled) }
                } catch (e: Exception) {
                    return@launch uploadFail(e.message ?: "Could not prepare the template.")
                }
                tplFile = built.file
                // every stored file must be readable and not too big, otherwise the template would be unusable
                val assetSizes = HashMap<Int, Long>()
                for (a in built.assets) {
                    val len = withContext(Dispatchers.IO) { assetLength(a.source) }
                    if (len <= 0L) return@launch uploadFail("A fixed clip or picture of this project can't be read any more. Open the project and try again.")
                    if (len > TemplateFile.MAX_ASSET_BYTES)
                        return@launch uploadFail("A fixed (Disabled) clip is larger than 25 MB. Enable it or use a smaller clip.")
                    assetSizes[a.index] = len
                }

                _upload.update { it.copy(stage = "Creating template…") }
                val created = api.createDraft(
                    token, title.trim(), description.trim(), TemplateRecipe.aspectLabel(project),
                    durationMs, videoWidth = probe.width, videoHeight = probe.height
                )
                draftId = when (created) {
                    is ApiResult.Ok -> created.body["id"]?.jsonPrimitive?.content
                    is ApiResult.Http -> return@launch uploadFail(created.message)
                    is ApiResult.Network -> return@launch uploadFail("No internet connection.")
                } ?: return@launch uploadFail("Unexpected server response.")

                // template file, stored files and MP4 go up one after the other as ONE publish
                _upload.update { it.copy(stage = "Uploading…", progress = 0f) }
                val f = api.upload(token, draftId, "file", "application/octet-stream", built.file.length(),
                    open = { built.file.inputStream() })
                if (f !is ApiResult.Ok) return@launch uploadFail(errorOf(f))

                built.assets.forEachIndexed { k, a ->
                    _upload.update { it.copy(stage = "Saving clips ${k + 1}/${built.assets.size}…", progress = 0f) }
                    val r = api.upload(token, draftId, "asset/${a.index}", "application/octet-stream", assetSizes.getValue(a.index),
                        open = { openAsset(a.source) },
                        onProgress = { p -> _upload.update { it.copy(progress = p) } })
                    if (r !is ApiResult.Ok) return@launch uploadFail(errorOf(r))
                }

                _upload.update { it.copy(stage = "Uploading…", progress = 0f) }
                val v = api.upload(token, draftId, "video", "video/mp4", size,
                    open = { ctx.contentResolver.openInputStream(videoUri) },
                    onProgress = { p -> _upload.update { it.copy(progress = p) } })
                if (v !is ApiResult.Ok) return@launch uploadFail(errorOf(v))

                if (thumb != null) {
                    api.upload(token, draftId, "thumb", "image/jpeg", thumb.size.toLong(),
                        open = { thumb.inputStream() })   // cover is optional; failure is not fatal
                }

                _upload.update { it.copy(stage = "Publishing…", progress = 1f) }
                val pub = api.publish(token, draftId)
                if (pub !is ApiResult.Ok) return@launch uploadFail(errorOf(pub))

                draftId = null
                discardTemplateFile()
                _upload.value = UploadState(finished = true)
                refresh(token)
            } catch (e: Exception) {
                uploadFail(e.message ?: "Upload failed.")
            } finally {
                tplFile?.let { runCatching { it.delete() } }
                // never leave an unpublished draft (and its files) behind
                draftId?.let { api.delete(token, it) }
            }
        }
    }

    /** Size of a stored file: a content/file Uri or a plain path (sticker pictures). 0 / -1 = not readable. */
    private fun assetLength(source: String): Long = runCatching {
        if (source.startsWith("content:") || source.startsWith("file:")) fileSize(Uri.parse(source))
        else File(source).takeIf { it.isFile }?.length() ?: -1L
    }.getOrDefault(-1L)

    private fun openAsset(source: String): java.io.InputStream? = runCatching {
        if (source.startsWith("content:") || source.startsWith("file:"))
            getApplication<Application>().contentResolver.openInputStream(Uri.parse(source))
        else File(source).takeIf { it.isFile }?.inputStream()
    }.getOrNull()

    private fun uploadFail(msg: String) {
        _upload.value = UploadState(error = msg)
    }

    private fun errorOf(r: ApiResult) = when (r) {
        is ApiResult.Http -> r.message
        is ApiResult.Network -> "No internet connection."
        is ApiResult.Ok -> ""
    }

    private fun fileSize(uri: Uri): Long {
        val cr = getApplication<Application>().contentResolver
        runCatching {
            cr.openAssetFileDescriptor(uri, "r")?.use { if (it.length > 0) return it.length }
        }
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getLong(0)
            }
        }
        return -1L
    }

    private class Probe(val durationMs: Long, val width: Int, val height: Int, val cover: ByteArray?)

    /** Duration, pixel size (after rotation) + a ~540px JPEG cover taken near the start of the video. */
    private fun probeVideo(uri: Uri): Probe {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(getApplication<Application>(), uri)
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            val frame = mmr.getFrameAtTime(minOf(1_000L, dur / 2) * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            val bytes = frame?.let { bmp ->
                val scale = 540f / maxOf(bmp.width, bmp.height)
                val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
                    bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true
                ) else bmp
                ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
            }
            Probe(dur, w, h, bytes)
        } catch (_: Exception) {
            Probe(0L, 0, 0, null)
        } finally {
            runCatching { mmr.release() }
        }
    }

    /** True when the file starts like an MP4 / MOV container (an "ftyp" box at byte 4). */
    private fun looksLikeMp4(uri: Uri): Boolean = runCatching {
        val head = ByteArray(12)
        val n = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.read(head) } ?: -1
        n == 12 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
    }.getOrDefault(false)

    /** Legacy templates only: writes an embedded background picture to [dest]; null when there is none or it is damaged. */
    private fun restoreBackground(data: String?, dest: File): File? = runCatching {
        if (data == null || !data.startsWith(TemplateRecipe.BG_DATA_PREFIX)) return@runCatching null
        dest.parentFile?.mkdirs()
        dest.writeBytes(Base64.decode(data.removePrefix(TemplateRecipe.BG_DATA_PREFIX), Base64.DEFAULT))
        dest
    }.getOrNull()

    private companion object {
        const val PAGE_SIZE = 8
        const val MAX_VIDEO_BYTES = 60L * 1024 * 1024
    }
}
