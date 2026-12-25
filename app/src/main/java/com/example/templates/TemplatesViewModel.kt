package com.example.templates

import android.app.Application
import android.graphics.Bitmap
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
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

    /** Viewer the current feed was loaded for; re-entering the screen never refetches for the same viewer. */
    private var loadedViewerKey: String? = null
    /** Viewer whose on-disk snapshot was already revalidated in this session. */
    private var validatedViewerKey: String? = null
    private var feedEtag: String? = null

    private fun viewerKeyOf(token: String?): String =
        if (token.isNullOrEmpty()) "guest" else com.example.auth.sha256Hex(token)

    /**
     * Loads the feed. In one app session the same viewer's feed is requested
     * at most once: leaving and re-entering the screen, paging back and
     * recomposition all reuse what is already here. On a cold start the last
     * feed shows instantly from disk and is revalidated once with its ETag
     * (an unchanged feed answers 304, no body, no database work). Only an
     * explicit [force] refresh (Retry, after publishing) asks again.
     */
    fun refresh(token: String?, force: Boolean = false) {
        val viewer = viewerKeyOf(token)
        if (!force && loadedViewerKey == viewer && _feed.value.loadedOnce) return
        var snapshot: FeedSnapshot? = null
        if (_feed.value.items.isEmpty() || loadedViewerKey != viewer) {
            snapshot = loadSnapshot(viewer)
            if (snapshot != null) {
                nextCursor = snapshot.page.nextCursor
                feedEtag = snapshot.etag
                loadedViewerKey = viewer
                _feed.value = FeedState(
                    items = snapshot.page.items, loading = false, loadedOnce = true,
                    endReached = snapshot.page.nextCursor == null, error = null
                )
                if (!force && validatedViewerKey == viewer) return
            }
        }
        if (snapshot == null) {
            nextCursor = null
            if (!force || _feed.value.items.isEmpty()) {
                _feed.value = FeedState(loading = true)
            } else {
                _feed.update { it.copy(loading = true, error = null) }
            }
        }
        loadPage(
            token, reset = true, viewer = viewer,
            forceRefresh = force || snapshot != null,
            ifNoneMatch = if (snapshot != null) feedEtag else null,
            keepExisting = snapshot != null || _feed.value.items.isNotEmpty()
        )
    }

    fun loadMore(token: String?) {
        val s = _feed.value
        if (s.loading || s.endReached || !s.loadedOnce) return
        _feed.update { it.copy(loading = true, error = null) }
        loadPage(token, reset = false, viewer = viewerKeyOf(token))
    }

    private fun loadPage(
        token: String?, reset: Boolean, viewer: String,
        forceRefresh: Boolean = false, ifNoneMatch: String? = null,
        keepExisting: Boolean = false
    ) {
        viewModelScope.launch {
            when (val r = api.feed(
                if (reset) null else nextCursor, PAGE_SIZE, token,
                forceRefresh = forceRefresh, ifNoneMatch = ifNoneMatch
            )) {
                is ApiResult.Ok -> {
                    validatedViewerKey = viewer
                    loadedViewerKey = viewer
                    if (r.notModified) {
                        // The snapshot on screen is still current: nothing was re-sent.
                        feedEtag = r.etag ?: feedEtag
                        _feed.update { it.copy(loading = false, loadedOnce = true, error = null) }
                        return@launch
                    }
                    val page = runCatching { json.decodeFromJsonElement(FeedPage.serializer(), r.body) }.getOrNull()
                    if (page == null) {
                        _feed.update {
                            if (keepExisting && it.items.isNotEmpty())
                                it.copy(loading = false, loadedOnce = true, error = null)
                            else it.copy(loading = false, loadedOnce = true, error = "Unexpected server response.")
                        }
                    } else {
                        nextCursor = page.nextCursor
                        if (reset) {
                            feedEtag = r.etag
                            saveSnapshot(viewer, r.etag, page)
                        }
                        _feed.update {
                            val merged = if (reset) page.items else (it.items + page.items).distinctBy { t -> t.id }
                            it.copy(items = merged, loading = false, loadedOnce = true,
                                endReached = page.nextCursor == null, error = null)
                        }
                    }
                }
                is ApiResult.Http -> _feed.update {
                    if (keepExisting && it.items.isNotEmpty())
                        it.copy(loading = false, loadedOnce = true, error = null)
                    else it.copy(loading = false, loadedOnce = true, error = r.message)
                }
                is ApiResult.Network -> _feed.update {
                    if (keepExisting && it.items.isNotEmpty())
                        it.copy(loading = false, loadedOnce = true, error = null)
                    else it.copy(loading = false, loadedOnce = true, error = "No internet connection.")
                }
            }
        }
    }

    // ---- feed snapshot on disk: first page + ETag, per viewer ----

    @kotlinx.serialization.Serializable
    private data class FeedSnapshot(
        val viewerKey: String,
        val etag: String? = null,
        val page: FeedPage = FeedPage()
    )

    private fun snapshotFile(): File =
        File(getApplication<Application>().filesDir, "feed_snapshot.json")

    private fun loadSnapshot(viewer: String): FeedSnapshot? = runCatching {
        val f = snapshotFile()
        if (!f.isFile) null
        else json.decodeFromString(FeedSnapshot.serializer(), f.readText())
            .takeIf { it.viewerKey == viewer && it.page.items.isNotEmpty() }
    }.getOrNull()

    private fun saveSnapshot(viewer: String, etag: String?, page: FeedPage) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val f = snapshotFile()
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(json.encodeToString(FeedSnapshot.serializer(), FeedSnapshot(viewer, etag, page)))
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }
        }
    }

    /** Keeps the on-disk snapshot in step after a local removal (delete/report). */
    private fun persistSnapshot() {
        val viewer = loadedViewerKey ?: return
        saveSnapshot(viewer, feedEtag, FeedPage(_feed.value.items.take(PAGE_SIZE), nextCursor))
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
    /** Id of the template being downloaded for the clip picker (null while a project is being built). */
    private val _preparingItemId = MutableStateFlow<String?>(null)
    val preparingItemId: StateFlow<String?> = _preparingItemId.asStateFlow()
    private var prepareJob: Job? = null

    /** Cancels a stuck "Preparing template…" download; the feed stays usable. */
    fun cancelPrepare() {
        prepareJob?.cancel()
        prepareJob = null
        _preparingItemId.value = null
        _preparing.value = false
    }

    fun prepare(item: TemplateSummary) {
        if (_preparing.value) return
        _preparing.value = true
        _preparingItemId.value = item.id
        prepareJob = viewModelScope.launch {
            try {
                // The template file is requested HERE, when the user taps "Use template", and never
                // before — and only the first time: it is kept in the template cache afterwards
                // (a published template never changes), so using it again sends no request.
                val ctx = getApplication<Application>()
                val cached = File(templateCacheDir(ctx, item.id), "template.cftpl")
                suspend fun decodeCached(): EditorProject? = withContext(Dispatchers.IO) {
                    runCatching { TemplateFile.decode(cached.readBytes()).recipe }.getOrNull()
                }
                var recipe = if (cached.isFile && cached.length() > 0L) decodeCached() else null
                if (recipe == null) {
                    cached.delete()
                    if (!api.download("/templates/${item.id}/file", cached))
                        return@launch fail("Could not load the template. Check your connection and try again.")
                    recipe = decodeCached()
                        ?: return@launch fail("The template file is damaged.")
                }
                if (recipe == null || recipe.clips.isEmpty()) return@launch fail("This template has no usable data.")
                // lengths always come from the recipe itself (it is what the clips are built from)
                val slots = TemplateRecipe.slots(recipe)
                _prepared.value = PreparedTemplate(item, recipe, slots)
            } finally {
                _preparing.value = false
                _preparingItemId.value = null
                prepareJob = null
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
                        if (dest.exists() && dest.length() > 0L) return@getOrPut dest
                        // Download once into the shared template cache, then copy locally:
                        // using the same template again never re-downloads its fixed files.
                        val cached = File(templateCacheDir(ctx, item.id), "asset_$n.$ext")
                        if (!api.download("/media/templates/${item.id}/asset/$n", cached)) null
                        else withContext(Dispatchers.IO) {
                            runCatching {
                                dest.parentFile?.mkdirs()
                                cached.copyTo(dest, overwrite = true)
                                dest
                            }.getOrNull()
                        }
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
                        hasKeyframes = slot.keyframes.isNotEmpty(), minSpan = 1L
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
                        spanMs = (slot.trimEndMs - slot.trimStartMs).coerceAtLeast(1L),
                        slotSpeed = slot.speed, slotTimelineMs = slot.timelineDurationMs,
                        hasKeyframes = slot.keyframes.isNotEmpty(), minSpan = 1L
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
                // its tracks are described in the edit information only.

                // The template's music = the sound of its exported MP4. It is copied into the project as "Original music"
                // so the template sounds like the preview.
                // A video without any sound simply gets no music layer.
                var originalMusic = false
                val musicLayers = run {
                    // The template video is kept in the template cache: its music is
                    // extracted from the cached copy on every later use, no re-download.
                    val video = File(templateCacheDir(ctx, item.id), "video.mp4")
                    val got = api.download("/media/templates/${item.id}/video", video)
                    if (!got) {
                        File(ctx.filesDir, "templates/$projectId").deleteRecursively()
                        return@launch fail("Could not download the template's music. Check your connection and try again.")
                    }
                    val layer = TemplateMusic.extract(ctx, video, TemplateMusic.file(ctx, projectId))
                    originalMusic = layer != null
                    listOfNotNull(layer)
                }

                // Backgrounds: blur / colour / gradient come straight from the recipe. A picture background is a stored file; if it is
                // missing or damaged the background falls back to blur (never to nothing).
                suspend fun bg(cfg: BackgroundConfig): BackgroundConfig {
                    if (cfg.mode != BackgroundMode.IMAGE) return cfg
                    val f = (if (TemplateRecipe.assetIndexOf(cfg.imageUri) != null) assetFile(cfg.imageUri, "jpg") else null)
                        ?: return cfg.copy(mode = BackgroundMode.BLUR, imageUri = null)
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
                    coverUri = null, // first frame shows for display until a cover is picked by hand
                    // With the original music attached, the creator's own clip sounds are already part of it, so the
                    // user's clips start silent (Volume brings any of them back).
                    clips = if (originalMusic) clipsWithBg.map { it.copy(isMuted = true) } else clipsWithBg,
                    pipLayers = if (originalMusic) pips.map { it.copy(isMuted = true) } else pips,
                    audioLayers = musicLayers,
                    effectLayers = TemplateRecipe.remapOverlayIds(recipe.effectLayers, overlayIdMap),
                    stickerLayers = stickers,
                    globalBackground = globalBg,
                    canvasUserChosen = true,   // the template's canvas is a deliberate choice
                    isTemplateLocked = true
                ))
                repository.saveProject(project)
                pruneTemplateCache(ctx, keepId = item.id)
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
                    persistSnapshot()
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
                    persistSnapshot()
                    _message.value = "Template deleted."
                }
                is ApiResult.Http -> _message.value = r.message
                is ApiResult.Network -> _message.value = "No internet connection."
            }
        }
    }


    // ---------------------------------------------------------------- social (like / save / follow / share / comments)

    private val socialStore = TemplateSocialStore(application)

    /** This device's like/save/share/comment choices per template id (persisted, works for guests). */
    private val _social = MutableStateFlow(socialStore.loadAll())
    val social: StateFlow<Map<String, TemplateSocialState>> = _social.asStateFlow()

    /** This device's follow choices per author key (persisted). */
    private val _follows = MutableStateFlow(socialStore.loadFollows())
    val follows: StateFlow<Map<String, Boolean>> = _follows.asStateFlow()

    /** Server comments per template id, once loaded. */
    private val _serverComments = MutableStateFlow<Map<String, List<TemplateComment>>>(emptyMap())
    val serverComments: StateFlow<Map<String, List<TemplateComment>>> = _serverComments.asStateFlow()

    private fun updateSocial(item: TemplateSummary, change: (TemplateSocialState) -> TemplateSocialState) {
        val next = change(_social.value[item.id] ?: TemplateSocialState())
        _social.update { it + (item.id to next) }
        socialStore.save(item.id, next)
    }

    private fun patchFeedItem(id: String, change: (TemplateSummary) -> TemplateSummary) {
        _feed.update { s -> s.copy(items = s.items.map { if (it.id == id) change(it) else it }) }
    }

    /** Like toggle: instant on this device; synced to the server when signed in (failure keeps the local choice). */
    fun toggleLike(item: TemplateSummary, token: String?) {
        val mine = _social.value[item.id]?.liked ?: item.likedByMe
        updateSocial(item) { it.copy(liked = !mine) }
        if (token == null) return
        viewModelScope.launch {
            val r = api.toggleLike(token, item.id)
            if (r is ApiResult.Ok) {
                val liked = r.body["liked"]?.jsonPrimitive?.booleanOrNull
                val likes = r.body["likes"]?.jsonPrimitive?.intOrNull
                if (liked != null && likes != null) {
                    patchFeedItem(item.id) { it.copy(likes = likes, likedByMe = liked) }
                }
            }
        }
    }

    /** Save/bookmark toggle: instant on this device; synced to the server when signed in. */
    fun toggleSave(item: TemplateSummary, token: String?) {
        val mine = _social.value[item.id]?.saved ?: item.savedByMe
        updateSocial(item) { it.copy(saved = !mine) }
        if (token == null) return
        viewModelScope.launch {
            val r = api.toggleSave(token, item.id)
            if (r is ApiResult.Ok) {
                val saved = r.body["saved"]?.jsonPrimitive?.booleanOrNull
                val saves = r.body["saves"]?.jsonPrimitive?.intOrNull
                if (saved != null && saves != null) {
                    patchFeedItem(item.id) { it.copy(saves = saves, savedByMe = saved) }
                }
            }
        }
    }

    /** Follow/unfollow the template's author: instant on this device; synced when signed in. */
    fun toggleFollow(item: TemplateSummary, token: String?) {
        val key = authorKeyOf(item)
        val mine = _follows.value[key] ?: item.followingAuthor
        val next = _follows.value + (key to !mine)
        _follows.value = next
        socialStore.saveFollows(next)
        if (token == null) return
        viewModelScope.launch {
            val r = api.toggleFollow(token, item.id)
            if (r is ApiResult.Ok) {
                val following = r.body["following"]?.jsonPrimitive?.booleanOrNull
                if (following != null) {
                    patchFeedItem(item.id) { it.copy(followingAuthor = following) }
                }
            }
        }
    }

    /** Counts a share made from this device and tells the server (public counter, like "use"). */
    fun recordShare(item: TemplateSummary) {
        updateSocial(item) {
            if (it.extraShares == 0) it.copy(extraShares = 1, shareBase = item.shares)
            else it.copy(extraShares = it.extraShares + 1)
        }
        viewModelScope.launch {
            val r = api.countShare(item.id)
            if (r is ApiResult.Ok) {
                r.body["shares"]?.jsonPrimitive?.intOrNull?.let { shares ->
                    patchFeedItem(item.id) { it.copy(shares = shares) }
                }
            }
        }
    }

    /**
     * Loads the server comments for the sheet — once per template per session;
     * reopening the sheet shows what is already here. On failure the device's
     * own comments still show.
     */
    fun loadComments(item: TemplateSummary) {
        if (_serverComments.value.containsKey(item.id)) return
        viewModelScope.launch {
            val r = api.comments(item.id)
            if (r is ApiResult.Ok) {
                val list = runCatching {
                    r.body["comments"]?.jsonArray?.mapNotNull { el ->
                        runCatching { json.decodeFromJsonElement(TemplateComment.serializer(), el) }.getOrNull()
                    }
                }.getOrNull()
                if (list != null) {
                    _serverComments.update { it + (item.id to list) }
                    r.body["count"]?.jsonPrimitive?.intOrNull?.let { count ->
                        patchFeedItem(item.id) { it.copy(comments = count) }
                    }
                }
            }
        }
    }

    /** Posts a comment: shown and kept on this device at once; sent to the server when signed in. */
    fun postComment(item: TemplateSummary, body: String, authorName: String, token: String?) {
        val text = body.trim().take(300)
        if (text.isEmpty()) return
        val comment = LocalTemplateComment(
            id = UUID.randomUUID().toString(),
            authorName = authorName.ifBlank { "You" },
            body = text,
            createdAt = System.currentTimeMillis() / 1000
        )
        updateSocial(item) { it.copy(localComments = it.localComments + comment) }
        if (token == null) return
        viewModelScope.launch {
            val r = api.postComment(token, item.id, comment.id, text)
            if (r is ApiResult.Ok) {
                updateSocial(item) { st ->
                    st.copy(localComments = st.localComments.map {
                        if (it.id == comment.id) it.copy(synced = true) else it
                    })
                }
                // The local copy is now the server copy (same id): update the
                // count from the reply instead of downloading the list again.
                r.body["count"]?.jsonPrimitive?.intOrNull?.let { count ->
                    patchFeedItem(item.id) { it.copy(comments = count) }
                }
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
                refresh(token, force = true)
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
            // An export with a picked cover carries it as cover art: that is the template's picture too.
            val frame = mmr.embeddedPicture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
                ?: mmr.getFrameAtTime(minOf(1_000L, dur / 2) * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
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

    // ---- template file cache (recipe, fixed assets, music video) ----

    private fun templateCacheDir(ctx: Application, templateId: String): File =
        File(ctx.filesDir, "template_cache/$templateId").apply { mkdirs() }

    /**
     * Keeps the template cache bounded: oldest templates' cached files are
     * removed once the total passes the cap. The template just used stays.
     */
    private fun pruneTemplateCache(ctx: Application, keepId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val root = File(ctx.filesDir, "template_cache")
                val dirs = root.listFiles()?.filter { it.isDirectory } ?: return@runCatching
                fun sizeOf(f: File): Long =
                    if (f.isDirectory) f.listFiles()?.sumOf { sizeOf(it) } ?: 0L else f.length()
                var total = dirs.sumOf { sizeOf(it) }
                if (total <= TEMPLATE_CACHE_MAX_BYTES) return@runCatching
                for (dir in dirs.filter { it.name != keepId }.sortedBy { it.lastModified() }) {
                    if (total <= TEMPLATE_CACHE_MAX_BYTES) break
                    total -= sizeOf(dir)
                    dir.deleteRecursively()
                }
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 8
        const val TEMPLATE_CACHE_MAX_BYTES = 512L * 1024 * 1024
        const val MAX_VIDEO_BYTES = 60L * 1024 * 1024
    }
}
