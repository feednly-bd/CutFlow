package com.example.viewmodel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import com.example.model.EffectRange
import com.example.model.MIN_EFFECT_MS
import com.example.model.mainEffects
import com.example.model.effectRange
import com.example.model.withoutEffect
import com.example.model.EffectLayer
import com.example.model.objectKeys
import com.example.model.withObjects
import com.example.model.timelineRange
import android.app.Application
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.ProjectRepository
import com.example.data.StickerAsset
import com.example.media.ExportCapability
import com.example.media.MediaUtils
import com.example.media.PreviewStageInfo
import com.example.media.VideoExportEngine
import com.example.model.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/** Longest wait for picture and sound to start rolling after Play. Audio output can take a moment on a cold start. */
private const val PLAY_START_CAP_MS = 900L

data class ExportUiState(
    val isDialogVisible: Boolean = false,
    val isExporting: Boolean = false,
    val progress: Int = 0,
    val resolution: ExportResolution = ExportResolution.FHD_1080P,
    val fps: ExportFps = ExportFps.FPS_30,
    /**
     * The options shown: ALWAYS every resolution (720p, 1080p, 2K, AI UHD 4K) and
     * every frame rate (24, 25, 30, 50, 60 fps). Neither the edited video's own
     * resolution / frame rate nor this device's encoder capability ever hides an
     * option — there is no Auto option; a pick beyond the device is exported
     * exactly as picked (see ExportOptions).
     */
    val availableResolutions: List<ExportResolution> = ExportResolution.entries,
    val availableFps: List<ExportFps> = ExportFps.entries,
    /** True while the initial device check runs; options stay visible and pickable. */
    val isCheckingOptions: Boolean = false,
    /** Exact pixel size the selected option will export at (0 = not sized yet). */
    val outputWidth: Int = 0,
    val outputHeight: Int = 0,
    /** The project has at least one main clip to export. */
    val hasClips: Boolean = false,
    /** Long-press cover analysis is running. */
    val isAnalysingCover: Boolean = false,
    /** The frame being analysed right now; flips like a video while analysis runs. */
    val analysingFrame: android.graphics.Bitmap? = null,
    /** Long-press opened the Precut range picker (choose up to one minute to analyse). */
    val coverPrecutVisible: Boolean = false,
    val exportedUri: String? = null,
    val exportedPath: String? = null,
    /** The project exactly as it was rendered: publishing a template uses THIS, so recipe and video always match. */
    val exportedProject: EditorProject? = null,
    /** Informational (not an error): e.g. the sound could not be added on this device. */
    val notice: String? = null,
    val error: String? = null
) {
    val canExport: Boolean
        get() = hasClips && !isExporting && outputWidth > 0 && outputHeight > 0
}

class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProjectRepository(AppDatabase.getInstance(application).projectDao())
    private val exportEngine = VideoExportEngine(application)

    private val _project = MutableStateFlow(EditorProject())
    val project: StateFlow<EditorProject> = _project.asStateFlow()

    /** Catalog ids of every downloaded-shader effect a project uses (clips, overlays, effect-lane items). */
    private fun customEffectRefs(p: EditorProject): Set<String> =
        (p.clips.filter { it.effect == VideoEffectPreset.CUSTOM }.map { it.effectRef } +
            p.pipLayers.filter { it.effect == VideoEffectPreset.CUSTOM }.map { it.effectRef } +
            p.effectLayers.filter { it.effect == VideoEffectPreset.CUSTOM }.map { it.ref }).filter { it.isNotBlank() }.toSet()

    /** Brings the shader code of the project's downloaded effects onto this device whenever the set of them changes. */
    private fun watchCustomEffects() {
        viewModelScope.launch {
            var last: Set<String> = emptySet()
            _project.collect { p ->
                val refs = customEffectRefs(p)
                if (refs != last) {
                    last = refs
                    if (refs.any { !com.example.model.CustomEffects.has(it) }) {
                        withContext(Dispatchers.IO) { com.example.catalog.CatalogStore.get(getApplication<Application>()).ensureCustomEffects(refs) }
                    }
                }
            }
        }
    }

    init {
        watchCustomEffects()
        com.example.model.BuiltinVisualizers.register()
        // NOTE: watchMusic() is started from the init block below _playheadMs: starting it
        // here read _playheadMs before it was initialised and crashed the editor on open
        // (new project -> add photo/video -> app exited).
    }

    /**
     * Keeps the music frame at the playhead current for the preview, analysing the
     * project's music in the background whenever a visualizer / music-synced effect
     * is present (the BeatVisualizer decode + FFT, cached after the first run).
     */
    private fun watchMusic() {
        viewModelScope.launch {
            var analysedFor: String? = null
            kotlinx.coroutines.flow.combine(
                _project, _playheadMs, com.example.media.MusicAnalyzer.revision
            ) { p, ph, _ -> p to ph }
                .collect { (p, ph) ->
                    // STRICTLY on demand: music analysis runs only while a Visualizer /
                    // music-synced effect is actually active at the playhead. Adding
                    // audio, opening a project or editing anything else never starts it.
                    val activeSync = p.effectLayers.any {
                        it.musicSync && it.effect != VideoEffectPreset.NONE && ph >= it.startMs && ph < it.endMs
                    } || p.clips.any { it.effectMusicSync && it.effect != VideoEffectPreset.NONE } ||
                        p.pipLayers.any { it.effectMusicSync && it.effect != VideoEffectPreset.NONE }
                    if (!activeSync) {
                        com.example.media.MusicAnalyzer.currentFrame = com.example.model.MusicFrame.SILENT
                        return@collect
                    }
                    if (!p.hasMusicSync()) {
                        com.example.media.MusicAnalyzer.currentFrame = com.example.model.MusicFrame.SILENT
                        return@collect
                    }
                    val ctx = getApplication<Application>()
                    com.example.media.MusicAnalyzer.currentFrame =
                        com.example.media.MusicAnalyzer.cachedFrame(ctx, p, ph)
                    val src = p.musicSourceAt(ph)
                    if (src != null && analysedFor != src.uri &&
                        com.example.media.MusicAnalyzer.cached(src.uri) == null
                    ) {
                        analysedFor = src.uri
                        // every partial and final result raises `revision`, which redraws the frame above
                        launch { analyseMusic(src.uri) }
                    }
                }
        }
    }

    /** Starts music analysis now (Visualizer panel opened), so the beat is ready on pick. */
    fun ensureMusicAnalysis() {
        val p = _project.value
        // The music may start later than the playhead: fall back to the first music
        // layer, then the first video clip with sound, so analysis still starts.
        val uri = p.musicSourceAt(_playheadMs.value)?.uri
            ?: p.audioLayers.firstOrNull { !it.isMuted }?.uri
            ?: p.clips.firstOrNull { it.type == com.example.model.ClipMediaType.VIDEO && !it.isMuted }?.activeUri
        if (uri == null) {
            _statusBanner.value = "Add music or a video with sound so the effect can move"
            return
        }
        viewModelScope.launch { analyseMusic(uri) }
    }

    private suspend fun analyseMusic(uri: String) {
        if (com.example.media.MusicAnalyzer.ensure(getApplication<Application>(), uri) == null) {
            _statusBanner.value = "Could not read this sound, so the effect cannot follow it"
        }
    }

    private val _selection = MutableStateFlow<SelectionTarget>(SelectionTarget.None)
    val selection: StateFlow<SelectionTarget> = _selection.asStateFlow()

    private val _activeTool = MutableStateFlow<EditorTool?>(null)
    val activeTool: StateFlow<EditorTool?> = _activeTool.asStateFlow()

    private val _playheadMs = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadMs.asStateFlow()

    /** Playhead glued to the player's real position while playing (see PlayheadSync). */
    private val playheadSync = com.example.model.PlayheadSync()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isFullscreenPreview = MutableStateFlow(false)
    val isFullscreenPreview: StateFlow<Boolean> = _isFullscreenPreview.asStateFlow()

    private val _compareOriginal = MutableStateFlow(false)
    val compareOriginal: StateFlow<Boolean> = _compareOriginal.asStateFlow()

    /**
     * True while the Background Eraser workspace is open. The editor canvas is
     * locked then: the picture/layer cannot be moved and no other element can
     * be clicked or selected until the eraser closes.
     */
    private val _backgroundEraserActive = MutableStateFlow(false)
    val backgroundEraserActive: StateFlow<Boolean> = _backgroundEraserActive.asStateFlow()

    fun setBackgroundEraserActive(active: Boolean) {
        _backgroundEraserActive.value = active
    }

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    /** What the editor is working on right now (import, audio, proxy ...). Null = idle; shown as a spinner pill. */
    private val _processing = MutableStateFlow<String?>(null)
    val processingLabel: StateFlow<String?> = _processing.asStateFlow()
    private val processingStack = ArrayList<String>()

    /** True from Play until the sound is really out: the playhead waits, the Play button shows a spinner. */
    private val _isPreparingPlayback = MutableStateFlow(false)
    val isPreparingPlayback: StateFlow<Boolean> = _isPreparingPlayback.asStateFlow()
    private var playStartToken = 0

    private val _reverseProgress = MutableStateFlow<Float?>(null)
    val reverseProgress: StateFlow<Float?> = _reverseProgress.asStateFlow()

    private val _isRecordingVoiceover = MutableStateFlow(false)
    val isRecordingVoiceover: StateFlow<Boolean> = _isRecordingVoiceover.asStateFlow()

    private val _exportState = MutableStateFlow(ExportUiState())
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val undoStack = ArrayDeque<EditorProject>()
    private val redoStack = ArrayDeque<EditorProject>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    /** Project state captured at the start of a continuous gesture; becomes ONE undo step. */
    private var gestureBase: EditorProject? = null
    /** True once this gesture pushed its undo step; cleared with [gestureBase] at gesture end. */
    private var gestureUndoRecorded = false
    /** Redo stack as it was when the gesture began (restored if the gesture ends where it started). */
    private var gestureRedoBase: List<EditorProject> = emptyList()

    private var playbackJob: Job? = null

    /**
     * Autosave is debounced and coalesced: a slider drag commits dozens of edits a second, and saving
     * (JSON + Room) on every one of them competed with the preview and made it stutter. Only the last
     * state of a burst is written, shortly after the finger rests; [flushSave] writes at once.
     */
    private var saveJob: Job? = null
    private fun scheduleSave(project: EditorProject) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(500L)
            repository.saveProject(project)
        }
    }
    /** Writes the current project now (end of a drag, leaving the editor). */
    fun flushSave() {
        saveJob?.cancel()
        val project = _project.value
        viewModelScope.launch { repository.saveProject(project) }
    }
    private var voiceRecorder: MediaRecorder? = null
    private var voiceOutputFile: File? = null
    private var voiceStartPlayheadMs: Long = 0L
    private var voiceRecordStartWallMs: Long = 0L

    /** Bottom toolbar scroll positions. Kept here so they outlive the toolbar itself. */
    val toolbarScroll = ToolbarScrollMemory()
    private var toolbarScrollProjectId: String? = null

    private val _missingMedia = MutableStateFlow(0)
    /** Clips / overlays of the open project whose source file can no longer be read. */
    val missingMedia: StateFlow<Int> = _missingMedia.asStateFlow()

    /** Called after the gallery permission is granted. */
    fun recoverMissingMedia() {
        viewModelScope.launch {
            val before = _project.value
            val (fixed, missing) = withContext(Dispatchers.IO) {
                com.example.media.MediaAccess.relink(getApplication<Application>(), before)
            }
            // Edited meanwhile: keep the edit, the next open relinks again.
            if (_project.value != before) return@launch
            _project.value = fixed
            _missingMedia.value = missing
            scheduleSave(fixed)
            ensureProxiesForLoadedProject(fixed)
        }
    }

    /**
     * Set by the preview: the timeline time the main video player is really showing, or null when there is no
     * usable player clock (photo, gap, keyframed speed ...). Keeps timeline and picture in step.
     */
    var mediaClock: (() -> Long?)? = null
    /** False while a preview player that should be running has not started yet. */
    var mediaReady: (() -> Boolean)? = null

    fun loadProject(projectId: String, initialToolName: String? = null) {
        // Another project starts with fresh toolbars; reloading the same one keeps them.
        if (toolbarScrollProjectId != projectId) {
            toolbarScrollProjectId = projectId
            toolbarScroll.reset()
        }
        viewModelScope.launch {
            val stored = repository.getProject(projectId)
            if (stored != null) {
                val (relinked, missing) = withContext(Dispatchers.IO) {
                    com.example.media.MediaAccess.relink(getApplication<Application>(), stored)
                }
                val loaded = relinked
                _missingMedia.value = missing
                if (loaded != stored) scheduleSave(loaded)
                _project.value = loaded
                undoStack.clear()
                redoStack.clear()
                syncHistoryFlags()
                ensureProxiesForLoadedProject(loaded)
                ensurePreviewFrames(loaded)
                // Only what is missing, silently in the background: filmstrip pictures
                // and waveform pictures. No other processing starts on project open.
                loaded.clips.filter { it.thumbnailUris.isEmpty() }.forEach { c ->
                    fillThumbnailsSilently(c.id, c.uri, c.type == ClipMediaType.VIDEO, c.sourceDurationMs)
                }
                if (!initialToolName.isNullOrBlank()) {
                    val tool = EditorTool.entries.firstOrNull { it.name == initialToolName }
                    if (tool != null) {
                        val firstClip = loaded.clips.firstOrNull()
                        if (firstClip != null && tool !in EditorTool.rootTools) {
                            _selection.value = SelectionTarget.MainClip(
                                firstClip.id,
                                firstClip.type == ClipMediaType.VIDEO
                            )
                        }
                        _activeTool.value = tool
                    }
                }
            }
        }
    }

    /**
     * Shows [label] as a spinner pill in the editor while [block] runs. Nested work keeps the pill until the last
     * piece ends. Always clears the pill again, also when the work fails or is cancelled.
     */
    private suspend fun <T> withProcessing(label: String, block: suspend () -> T): T {
        processingStack.add(label)
        _processing.value = label
        try {
            return block()
        } finally {
            processingStack.remove(label)
            _processing.value = processingStack.lastOrNull()
        }
    }

    /** Starts [block] in the ViewModel scope with the processing pill shown for its whole run. */
    private fun processing(label: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withProcessing(label) { block() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                // A failed import / conversion must never close the app.
                android.util.Log.e("CutFlow", "processing \"$label\" failed", e)
            }
        }
    }

    private fun commitProject(recordUndo: Boolean = true, transform: (EditorProject) -> EditorProject) {
        val current = _project.value
        val next = transform(current)
        if (next == current) return
        if (recordUndo) {
            if (undoStack.size >= 30) undoStack.removeFirst()
            undoStack.addLast(current)
            redoStack.clear()
            syncHistoryFlags()
        } else {
            val base = gestureBase
            if (base != null && !gestureUndoRecorded) {
                gestureUndoRecorded = true
                if (undoStack.size >= 30) undoStack.removeFirst()
                undoStack.addLast(base)
                redoStack.clear()
                syncHistoryFlags()
            }
        }
        _project.value = next
        clampPlayhead()
        scheduleSave(next)
        ensurePreviewFrames(next)
    }

    /**
     * Preview frames are generated once per SOURCE, when a clip using it is added.
     * FilmstripCache.ensure is a no-op for every source already known, so calling this after
     * every commit is safe: Split / Trim / duplicate / move create no new source and therefore
     * regenerate nothing - their strips re-slice the stored frames. Only a genuinely new
     * video source starts its one sequential start-to-end generation pass.
     */
    private fun ensurePreviewFrames(project: EditorProject) {
        val ctx = getApplication<Application>()
        project.clips
            .filter { it.type == ClipMediaType.VIDEO && !it.isFreezeFrame }
            .distinctBy { it.uri to it.sourceDurationMs }
            .forEach { clip ->
                com.example.media.FilmstripCache.ensure(ctx, clip.uri, clip.playbackUri, clip.sourceDurationMs)
            }
        project.pipLayers
            .filter { it.isVideo }
            .distinctBy { it.uri to it.sourceDurationMs }
            .forEach { layer ->
                com.example.media.FilmstripCache.ensure(ctx, layer.uri, layer.playbackUri, layer.sourceDurationMs)
            }
    }

    /** A commit that adds or copies something: the toolbars go back to their start. */
    private fun commitAddition(transform: (EditorProject) -> EditorProject) {
        val before = _project.value
        commitProject(transform = transform)
        if (_project.value != before) toolbarScroll.reset()
    }

    private fun syncHistoryFlags() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    /** An older / newer timeline state, with the cover that is set now. */
    private fun EditorProject.keepingCover(): EditorProject =
        copy(
            coverUri = _project.value.coverUri,
            coverLocked = _project.value.coverLocked,
            coverMomentKeys = _project.value.coverMomentKeys
        )

    fun undo() {
        val prev = undoStack.removeLastOrNull()?.keepingCover() ?: return
        redoStack.addLast(_project.value)
        _project.value = prev
        ensurePreviewFrames(prev)
        clampPlayhead()
        syncHistoryFlags()
        scheduleSave(prev)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull()?.keepingCover() ?: return
        undoStack.addLast(_project.value)
        _project.value = next
        ensurePreviewFrames(next)
        clampPlayhead()
        syncHistoryFlags()
        scheduleSave(next)
    }

    fun selectTarget(target: SelectionTarget) {
        _selection.value = target
        _selectedEffectId.value = null
        _activeTool.value = null
        _adjustOnlyPanel.value = false
    }

    // --- Effects: lane effect (nothing selected) vs. effect sitting ON the selected clip ---

    /** True while the Effect panel was opened with no clip selected: the new effect goes to the Effect lane. */
    private var effectToLane = false

    private val _selectedEffectId = MutableStateFlow<String?>(null)
    /** Id of the clip / overlay whose on-clip effect is selected (the effect itself, not the clip). */
    val selectedEffectId: StateFlow<String?> = _selectedEffectId.asStateFlow()

    /** Tap on an effect sitting on a clip: selects just the effect (the clip is NOT selected). */
    fun selectEffect(ownerId: String?) {
        _selectedEffectId.value = if (_selectedEffectId.value == ownerId) null else ownerId
        val id = _selectedEffectId.value
        if (id != null) {
            _selection.value = SelectionTarget.None
            _activeTool.value = null
            _adjustOnlyPanel.value = false
            // A selected Detail becomes the one the canvas handles and the Detail panel work on (the last one).
            if (_project.value.details.any { it.id == id }) {
                commitProject(false) { p ->
                    val d = p.details.first { it.id == id }
                    p.copy(details = p.details.filter { it.id != id } + d)
                }
            }
        }
    }

    /** Tap on a Detail inside the canvas: it becomes the selected one (its handles + panel). Never toggles off. */
    fun selectDetailOnCanvas(id: String) {
        if (_project.value.details.none { it.id == id }) return
        _selection.value = SelectionTarget.None
        _selectedEffectId.value = id
        commitProject(false) { p ->
            val d = p.details.first { it.id == id }
            p.copy(details = p.details.filter { it.id != id } + d)
        }
    }

    /** Id of the Effect-lane item the open Effect panel is editing (null = the panel adds a new effect). */
    private val _editingFxLayerId = MutableStateFlow<String?>(null)
    val editingFxLayerId: StateFlow<String?> = _editingFxLayerId.asStateFlow()

    /** True while the Effect panel edits the effect that already sits on the selected clip / overlay. */
    private val _ownerFxEdit = MutableStateFlow(false)
    val ownerFxEdit: StateFlow<Boolean> = _ownerFxEdit.asStateFlow()

    /**
     * The Effect / Visualizer / Filter panel mode, mutually exclusive by construction:
     * true = ONLY that item's Adjust controls; false = ONLY the Selection Panel (Preset
     * Gallery) (adding a new item, or toolbar "Change"). The gallery and the Adjust
     * controls are never shown together, in any entry path.
     *
     * Adjust opens ONLY from the timeline item's toolbar "Adjust"
     * ([adjustSelectedEffect] is the one place that sets this true). Picking an effect /
     * visualizer / filter / animation in a gallery applies it and STAYS in the gallery;
     * the check icon then goes straight back to the timeline ([closeToolPanel]).
     */
    private val _adjustOnlyPanel = MutableStateFlow(false)
    val adjustOnlyPanel: StateFlow<Boolean> = _adjustOnlyPanel.asStateFlow()

    /** True while the Stickers panel shows the controls of the selected Detail. */
    private val _detailPanel = MutableStateFlow(false)
    val detailPanel: StateFlow<Boolean> = _detailPanel.asStateFlow()

    // --- Doodle (Stickers > Doodle): freehand drawing straight on the canvas -------------------------------------

    /** Brush settings and the strokes drawn so far. Null = Doodle is not open. */
    data class DoodleSession(
        val brush: DoodleBrush = DoodleBrush.PEN,
        val shape: DoodleShape = DoodleShape.FREE,
        val eraser: Boolean = false,
        val color: Long = 0xFFFFFFFF,
        val widthDp: Float = 6f,
        val opacity: Float = 1f,
        val strokes: List<DoodleStroke> = emptyList(),
        val redo: List<DoodleStroke> = emptyList()
    )

    // Declared BEFORE the init block below: that block reads it as soon as the ViewModel is created.
    private val _editingLookId = MutableStateFlow<String?>(null)
    /** Id of the Filter / Adjust timeline item the open Filters / Adjust panel is editing (null = nothing made yet). */
    val editingLookId: StateFlow<String?> = _editingLookId.asStateFlow()

    private val _doodle = MutableStateFlow<DoodleSession?>(null)
    val doodle: StateFlow<DoodleSession?> = _doodle.asStateFlow()

    init {
        watchMusic()
        // Whatever closes the Stickers panel (another tool, back, a layer tap), the open drawing is kept as a layer.
        viewModelScope.launch {
            _activeTool.collect { tool ->
                if (tool != EditorTool.STICKER && _doodle.value != null) finishDoodle(closeTool = false)
                if (tool != EditorTool.FILTER && tool != EditorTool.ENHANCE) finishLookEdit()
            }
        }
    }

    /** Doodle chip: opens the drawing mode (a fresh page; brush settings of the last doodle are kept). */
    fun startDoodle() {
        pausePlayback()
        _selection.value = SelectionTarget.None
        _selectedEffectId.value = null
        _detailPanel.value = false
        val last = lastDoodleSettings
        _doodle.value = last?.copy(strokes = emptyList(), redo = emptyList()) ?: DoodleSession()
        _activeTool.value = EditorTool.STICKER
    }

    private var lastDoodleSettings: DoodleSession? = null

    fun updateDoodle(transform: (DoodleSession) -> DoodleSession) {
        _doodle.value = _doodle.value?.let(transform)
    }

    /** A finished stroke from the canvas (points in layout units). */
    fun addDoodleStroke(stroke: DoodleStroke) {
        updateDoodle { it.copy(strokes = it.strokes + stroke, redo = emptyList()) }
    }

    /** Eraser at (x, y): removes every stroke the circle touches. */
    fun eraseDoodleAt(x: Float, y: Float, radiusDp: Float) {
        updateDoodle { d ->
            val hit = DoodleDraw.hit(d.strokes, x, y, radiusDp).toSet()
            if (hit.isEmpty()) d else d.copy(strokes = d.strokes.filterIndexed { i, _ -> i !in hit }, redo = emptyList())
        }
    }

    fun undoDoodle() = updateDoodle { d ->
        val last = d.strokes.lastOrNull() ?: return@updateDoodle d
        d.copy(strokes = d.strokes.dropLast(1), redo = d.redo + last)
    }

    fun redoDoodle() = updateDoodle { d ->
        val next = d.redo.lastOrNull() ?: return@updateDoodle d
        d.copy(strokes = d.strokes + next, redo = d.redo.dropLast(1))
    }

    fun clearDoodle() = updateDoodle { it.copy(strokes = emptyList(), redo = emptyList()) }

    /**
     * Done: the strokes become one sticker layer at the playhead, sitting exactly where they were drawn.
     * Nothing drawn = nothing added. The layer is then moved / resized / animated like any other sticker.
     */
    fun finishDoodle(closeTool: Boolean = true) {
        val d = _doodle.value ?: return
        _doodle.value = null
        lastDoodleSettings = d
        val box = DoodleDraw.bounds(d.strokes)
        if (box == null) { if (closeTool) _activeTool.value = null; return }
        val stage = previewStage
        val stageW = (stage.widthPx / stage.density).coerceAtLeast(1f)
        val stageH = (stage.heightPx / stage.density).coerceAtLeast(1f)
        val l = box[0].coerceAtLeast(-stageW); val t = box[1].coerceAtLeast(-stageH)
        val r = box[2].coerceAtMost(2f * stageW); val b = box[3].coerceAtMost(2f * stageH)
        val w = (r - l).coerceAtLeast(4f); val h = (b - t).coerceAtLeast(4f)
        val shifted = d.strokes.map { st ->
            st.copy(pts = st.pts.mapIndexed { i, v -> if (i % 2 == 0) v - l else v - t })
        }
        val layer = StickerLayer(
            stickerId = "doodle",
            glyph = "✏️",
            label = "Doodle",
            startTimeMs = _playheadMs.value,
            durationMs = com.example.model.NewItemDuration.DEFAULT_MS,
            offsetX = ((l + w / 2f) - stageW / 2f) / stageW,
            offsetY = ((t + h / 2f) - stageH / 2f) / stageH,
            doodle = DoodleData(widthDp = w, heightDp = h, strokes = shifted)
        )
        commitAddition { it.copy(stickerLayers = it.stickerLayers + layer) }
        _selection.value = SelectionTarget.Sticker(layer.id)
        if (closeTool) _activeTool.value = null
        _statusBanner.value = "Doodle added"
    }

    /** Detail button: a NEW Detail is added at the playhead as its own timeline item (existing ones stay). */
    fun addDetail() {
        val total = _project.value.mainTrackDurationMs
        val (start, end) = com.example.model.NewItemDuration.laneWindow(_playheadMs.value, total, MIN_EFFECT_MS)
        val d = com.example.model.DetailRegion(startMs = start, endMs = if (end > start) end else 0L)
        commitAddition { it.copy(details = it.details + d) }
        // The new item is selected, like a newly added text or sticker.
        _selection.value = SelectionTarget.None
        _selectedEffectId.value = d.id
        _detailPanel.value = true
    }

    /** Copy of the selected Detail: right after it when there is room, otherwise on the same time (own line). */
    fun duplicateSelectedDetail() {
        val id = _selectedEffectId.value ?: return
        val proj = _project.value
        val d = proj.details.firstOrNull { it.id == id } ?: return
        val total = proj.mainTrackDurationMs
        val r = d.timelineRange(total)
        val len = r.endMs - r.startMs
        val start = if (r.endMs + len <= total) r.endMs else r.startMs
        val copy = d.copy(id = java.util.UUID.randomUUID().toString(), startMs = start, endMs = start + len)
        commitAddition { it.copy(details = it.details + copy) }
        _selectedEffectId.value = copy.id
        _statusBanner.value = "Layer duplicated"
    }

    /** Cuts the selected Detail in two at the playhead. */
    fun splitSelectedDetail() {
        val id = _selectedEffectId.value ?: return
        val proj = _project.value
        val d = proj.details.firstOrNull { it.id == id } ?: return
        val r = d.timelineRange(proj.mainTrackDurationMs)
        val at = _playheadMs.value
        if (!EditorTimelineHelpers.canSplitAt(at - r.startMs, r.endMs - r.startMs)) {
            _statusBanner.value = "Move the playhead inside the Detail to split"
            return
        }
        val cutLocal = at - r.startMs
        val left = d.copy(
            startMs = r.startMs, endMs = at,
            keyframes = d.keyframes.filter { it.timeMs <= cutLocal }
        )
        val right = d.copy(
            id = java.util.UUID.randomUUID().toString(), startMs = at, endMs = r.endMs,
            opacity = d.opacityAt(at),
            keyframes = listOf(
                com.example.model.DetailKeyframe(timeMs = 0L, opacity = d.opacityAt(at))
            ) + d.keyframes.filter { it.timeMs > cutLocal }
                .map { it.copy(timeMs = it.timeMs - cutLocal) }
        )
        commitProject { p -> p.copy(details = p.details.flatMap { if (it.id == id) listOf(left, right) else listOf(it) }) }
        _selectedEffectId.value = right.id
        _statusBanner.value = "Split at playhead"
    }

    /** Cuts the selected Effect-lane item (effect, Filter or Adjust) in two at the playhead. */
    fun splitSelectedEffect() {
        val id = _selectedEffectId.value ?: return
        val proj = _project.value
        val layer = proj.effectLayers.firstOrNull { it.id == id } ?: return
        val at = _playheadMs.value
        if (!EditorTimelineHelpers.canSplitAt(at - layer.startMs, layer.endMs - layer.startMs)) {
            _statusBanner.value = "Move the playhead inside the item to split"
            return
        }
        val left = layer.copy(endMs = at)
        val right = layer.copy(id = java.util.UUID.randomUUID().toString(), startMs = at)
        commitProject { p ->
            p.copy(effectLayers = p.effectLayers.flatMap { if (it.id == id) listOf(left, right) else listOf(it) })
        }
        _selectedEffectId.value = right.id
        _statusBanner.value = "Split at playhead"
    }

    /** Move an Effect-lane effect or a Detail as a whole (press-and-hold drag); its length stays. */
    fun moveTimedItem(id: String, newStartMs: Long) {
        commitProject(false) { proj ->
            val total = proj.mainTrackDurationMs
            val layer = proj.effectLayers.firstOrNull { it.id == id }
            val detail = proj.details.firstOrNull { it.id == id }
            if (layer != null) {
                val len = layer.endMs - layer.startMs
                val lo = pipBounds(proj, layer)?.first ?: 0L
                val hi = pipBounds(proj, layer)?.second ?: total
                val s = newStartMs.coerceIn(lo, (hi - len).coerceAtLeast(lo))
                proj.copy(effectLayers = proj.effectLayers.map { if (it.id == id) it.copy(startMs = s, endMs = s + len) else it })
            } else if (detail != null) {
                val r = detail.timelineRange(total)
                val len = r.endMs - r.startMs
                val s = newStartMs.coerceIn(0L, (total - len).coerceAtLeast(0L))
                proj.copy(details = proj.details.map { if (it.id == id) it.copy(startMs = s, endMs = s + len) else it })
            } else proj
        }
    }

    /** Time window of the overlay an Effect-lane item belongs to (null for main-canvas items). */
    private fun pipBounds(proj: EditorProject, l: EffectLayer): Pair<Long, Long>? =
        l.pipId?.let { id -> proj.pipLayers.firstOrNull { it.id == id }?.let { it.startTimeMs to it.endTimeMs } }

    /** Trim handles of an Effect-lane effect or a Detail: only its own window changes, never a clip. */
    fun trimTimedItem(id: String, deltaStartMs: Long, deltaEndMs: Long) {
        commitProject(false) { proj ->
            val total = proj.mainTrackDurationMs
            val layer = proj.effectLayers.firstOrNull { it.id == id }
            val lo = layer?.let { pipBounds(proj, it)?.first } ?: 0L
            val hi = layer?.let { pipBounds(proj, it)?.second } ?: total
            fun moved(r: EffectRange): EffectRange {
                val start = (r.startMs + deltaStartMs).coerceIn(lo, (r.endMs - 1L).coerceAtLeast(lo))
                val end = (r.endMs + deltaEndMs).coerceIn((start + 1L).coerceAtMost(hi), hi)
                return EffectRange(start, end)
            }
            val detail = proj.details.firstOrNull { it.id == id }
            if (layer != null) {
                val r = moved(EffectRange(layer.startMs, layer.endMs))
                proj.copy(effectLayers = proj.effectLayers.map { if (it.id == id) it.copy(startMs = r.startMs, endMs = r.endMs) else it })
            } else if (detail != null) {
                val r = moved(detail.timelineRange(total))
                proj.copy(details = proj.details.map { if (it.id == id) it.copy(startMs = r.startMs, endMs = r.endMs) else it })
            } else proj
        }
    }

    /**
     * Change the selected Effect / Visualizer / Filter item: opens its Preset Gallery
     * (Selection Panel) alone — never the Adjust controls — so another preset can be
     * picked for that same item. Picking one applies it and stays in the gallery; the
     * check icon goes straight back to the timeline.
     */
    fun changeSelectedEffect() {
        val id = _selectedEffectId.value ?: return
        // Gallery mode, whatever mode the panel was in before (openTool also resets it).
        _adjustOnlyPanel.value = false
        val proj = _project.value
        val clip = proj.clips.firstOrNull { it.id == id }
        val pip = proj.pipLayers.firstOrNull { it.id == id }
        _selectedEffectId.value = null
        when {
            proj.effectLayers.any { it.id == id && it.isColorItem } -> {
                val layer = proj.effectLayers.first { it.id == id }
                _selection.value = SelectionTarget.None
                openTool(if (layer.isFilter) EditorTool.FILTER else EditorTool.ENHANCE)
                _editingLookId.value = id
                _selectedEffectId.value = id
                // The panel shows the item's own moment, so the picture on the canvas is the one being coloured.
                seekIntoLook(layer)
                return
            }
            proj.effectLayers.any { it.id == id && it.isVisualizerItem } -> {
                _selection.value = SelectionTarget.None
                openTool(EditorTool.VISUALIZER)
                _editingFxLayerId.value = id
                _selectedEffectId.value = id
                return
            }
            proj.effectLayers.any { it.id == id } -> {
                _selection.value = SelectionTarget.None
                openTool(EditorTool.EFFECT)
                _editingFxLayerId.value = id
                return
            }
            proj.details.any { it.id == id } -> {
                _selection.value = SelectionTarget.None
                openTool(EditorTool.STICKER)
                _detailPanel.value = true
                _selectedEffectId.value = id
                return
            }
            clip != null -> _selection.value = SelectionTarget.MainClip(clip.id, clip.type == ClipMediaType.VIDEO)
            pip != null -> _selection.value = SelectionTarget.Pip(pip.id, pip.isVideo)
            else -> return
        }
        openTool(EditorTool.EFFECT)
        // The effect that was selected on the timeline is the one that gets changed.
        _ownerFxEdit.value = true
    }

    /**
     * Toolbar "Adjust": re-edit the selected item's own settings ONLY. The panel opens in
     * adjust-only mode ([adjustOnlyPanel]): no effect / visualizer / filter previews above the
     * controls, so the canvas preview stays fully visible while editing. "Change"
     * ([changeSelectedEffect]) is the action that swaps the item itself, previews and all.
     */
    fun adjustSelectedEffect() {
        val id = _selectedEffectId.value ?: return
        val proj = _project.value
        val layer = proj.effectLayers.firstOrNull { it.id == id }
        when {
            layer != null && !layer.isColorItem -> {
                _selectedEffectId.value = null
                _selection.value = SelectionTarget.None
                // A Visualizer's Adjust is its own settings; other lane effects use the Effect controls.
                openTool(if (layer.isVisualizerItem) EditorTool.VISUALIZER else EditorTool.EFFECT)
                _editingFxLayerId.value = id
                _adjustOnlyPanel.value = true
            }
            layer != null -> {
                // Filter item: intensity only. Adjust item: its sliders (already preview-free).
                _selection.value = SelectionTarget.None
                openTool(if (layer.isFilter) EditorTool.FILTER else EditorTool.ENHANCE)
                _editingLookId.value = id
                _selectedEffectId.value = id
                _adjustOnlyPanel.value = true
                // The panel shows the item's own moment, so the picture on the canvas is the one being coloured.
                seekIntoLook(layer)
            }
            // Detail controls have no preview grid, so Adjust and Change are the same panel there.
            proj.details.any { it.id == id } -> changeSelectedEffect()
            else -> {
                // An effect sitting on a clip / overlay: adjust that effect's controls only.
                val clip = proj.clips.firstOrNull { it.id == id }
                val pip = proj.pipLayers.firstOrNull { it.id == id }
                when {
                    clip != null -> _selection.value =
                        SelectionTarget.MainClip(clip.id, clip.type == ClipMediaType.VIDEO)
                    pip != null -> _selection.value = SelectionTarget.Pip(pip.id, pip.isVideo)
                    else -> return
                }
                _selectedEffectId.value = null
                openTool(EditorTool.EFFECT)
                _ownerFxEdit.value = true
                _adjustOnlyPanel.value = true
            }
        }
    }

    /** Puts the playhead inside [layer] (when it is outside) so its look can be seen while it is edited. */
    private fun seekIntoLook(layer: EffectLayer) {
        val t = _playheadMs.value
        if (t < layer.startMs || t >= layer.endMs) seekTo(layer.startMs)
    }

    /** Object picker: aim the selected effect at videos / overlays. An on-clip effect first becomes a lane item. */
    fun toggleSelectedEffectObject(key: String) {
        val id = _selectedEffectId.value ?: return
        val proj = _project.value
        var layer = proj.effectLayers.firstOrNull { it.id == id }
        val wasLayer = layer != null
        if (layer == null) {
            val main = proj.mainEffects().firstOrNull { it.owner.id == id }
            val pip = proj.pipLayers.firstOrNull { it.id == id && it.effect != VideoEffectPreset.NONE }
            layer = if (main != null) com.example.model.EffectLayer(
                effect = main.owner.effect, intensity = main.owner.effectIntensity, speed = main.owner.effectSpeed,
                size = main.owner.effectSize, blend = main.owner.effectBlend, ref = main.owner.effectRef,
                startMs = main.range.startMs, endMs = main.range.endMs
            ) else if (pip != null) pip.effectRange().let { r -> com.example.model.EffectLayer(
                effect = pip.effect, intensity = pip.effectIntensity, speed = pip.effectSpeed,
                size = pip.effectSize, blend = pip.effectBlend, ref = pip.effectRef, startMs = r.startMs, endMs = r.endMs, pipId = pip.id
            ) } else return
        }
        val keys = com.example.model.toggleFxObject(layer.objectKeys, key)
        if (keys == layer.objectKeys) return
        val next = layer.withObjects(keys, proj.pipLayers)
        commitProject { p ->
            if (wasLayer) p.copy(effectLayers = p.effectLayers.map { if (it.id == id) next else it })
            else p.copy(
                clips = p.clips.map { if (it.id == id) it.withoutEffect() else it },
                pipLayers = p.pipLayers.map { if (it.id == id) it.withoutEffect() else it },
                effectLayers = p.effectLayers + next
            )
        }
        _selectedEffectId.value = next.id
    }

    /** Delete the selected on-clip effect. Only the effect goes; the clip stays untouched. */
    fun deleteSelectedEffect() {
        val id = _selectedEffectId.value ?: return
        _selectedEffectId.value = null
        commitProject { proj ->
            proj.copy(
                clips = proj.clips.map { if (it.id == id) it.withoutEffect() else it },
                pipLayers = proj.pipLayers.map { if (it.id == id) it.withoutEffect() else it },
                effectLayers = proj.effectLayers.filter { it.id != id },
                details = proj.details.filter { it.id != id }
            )
        }
    }

    /** One of the effect sliders (Power / Speed / Size / Blend) of the selected clip or overlay; live, no undo spam. */
    fun setEffectKnob(knob: EffectKnob, rawValue: Float) {
        // 0.01 steps: identical ticks of a drag then commit nothing at all (no recompose, no save),
        // instead of a stream of near-identical edits competing with the preview.
        val value = kotlin.math.round(rawValue * 100f) / 100f
        val layerId = _editingFxLayerId.value
        if (layerId != null) {
            commitProject(false) { proj ->
                proj.copy(effectLayers = proj.effectLayers.map { l ->
                    if (l.id != layerId) l else (when (knob) {
                        EffectKnob.POWER -> l.copy(intensity = value.coerceIn(0.1f, 1f))
                        EffectKnob.SPEED -> l.copy(speed = value.coerceIn(0.25f, 3f))
                        EffectKnob.SIZE -> l.copy(size = value.coerceIn(0.5f, 2f))
                        EffectKnob.BLEND -> l.copy(blend = value.coerceIn(0f, 1f))
                    }).withKeyframeAtPlayhead(_playheadMs.value)
                })
            }
            return
        }
        if (_selection.value is SelectionTarget.Pip) {
            updateSelectedPip(false) {
                (when (knob) {
                    EffectKnob.POWER -> it.copy(effectIntensity = value.coerceIn(0.1f, 1f))
                    EffectKnob.SPEED -> it.copy(effectSpeed = value.coerceIn(0.25f, 3f))
                    EffectKnob.SIZE -> it.copy(effectSize = value.coerceIn(0.5f, 2f))
                    EffectKnob.BLEND -> it.copy(effectBlend = value.coerceIn(0f, 1f))
                }).withEffectKeyframeAtPlayhead(_playheadMs.value)
            }
        } else {
            val clipStart = (_selection.value as? SelectionTarget.MainClip)
                ?.let { _project.value.mainClipStartMs(it.clipId) } ?: 0L
            updateSelectedMainClip(false) {
                (when (knob) {
                    EffectKnob.POWER -> it.copy(effectIntensity = value.coerceIn(0.1f, 1f))
                    EffectKnob.SPEED -> it.copy(effectSpeed = value.coerceIn(0.25f, 3f))
                    EffectKnob.SIZE -> it.copy(effectSize = value.coerceIn(0.5f, 2f))
                    EffectKnob.BLEND -> it.copy(effectBlend = value.coerceIn(0f, 1f))
                }).withEffectKeyframeAtPlayhead(_playheadMs.value, clipStart)
            }
        }
    }

    /**
     * Effect panel pick. Added with a clip / overlay selected -> the effect sits on it; added with nothing selected
     * -> it goes to the Effect lane, exactly as before. Changing an existing effect keeps where it lives.
     */
    fun applyEffect(fx: VideoEffectPreset, intensity: Float, knobs: com.example.model.EffectKnobs? = null, ref: String = "") {
        // [knobs] (downloaded effects): the effect's OWN original values replace every value on the target, even when the
        // target already carries the same shader, so nothing is inherited from a previous effect or the app's defaults.
        val k = knobs?.clamped()
        val inten = k?.power ?: intensity
        // 1) An Effect-lane item is being edited (selected on the timeline, or just created by this panel): change it.
        val layerId = _editingFxLayerId.value
        if (layerId != null) {
            applyEffectToLayer(layerId, fx, inten, k, ref)
            return
        }
        // 2) Otherwise a pick ADDS a new effect; it replaces an old one only when that old effect was selected.
        val proj0 = _project.value
        val sel0 = _selection.value
        val ownerHasFx = when (sel0) {
            is SelectionTarget.Pip -> (proj0.pipLayers.firstOrNull { it.id == sel0.layerId }?.effect ?: VideoEffectPreset.NONE) != VideoEffectPreset.NONE
            else -> (resolveEffectiveMainClip()?.effect ?: VideoEffectPreset.NONE) != VideoEffectPreset.NONE
        }
        val addNew = !_ownerFxEdit.value && (effectToLane || ownerHasFx)
        if (addNew) {
            if (fx == VideoEffectPreset.NONE) return
            if (sel0 is SelectionTarget.Pip) {
                // A second effect on an overlay is its own timeline item, limited to that overlay.
                val pip = proj0.pipLayers.firstOrNull { it.id == sel0.layerId } ?: return
                val pl = EffectLayer(
                    effect = fx, ref = ref, intensity = inten,
                    speed = k?.speed ?: 1f, size = k?.size ?: 1f, blend = k?.blend ?: 1f,
                    startMs = pip.startTimeMs, endMs = pip.endTimeMs, pipId = pip.id
                )
                commitAddition { it.copy(effectLayers = it.effectLayers + pl) }
                _editingFxLayerId.value = pl.id
                _selectedEffectId.value = pl.id
                playEffectSpan()
                return
            }
            val total = proj0.mainTrackDurationMs
            if (total <= 0L) return
            val owner = if (effectToLane) null else resolveEffectiveMainClip()
            val win = owner?.let { c -> EditorTimelineHelpers.computeClipWindows(proj0.clips).firstOrNull { it.clip.id == c.id } }
            val start: Long
            val end: Long
            if (win != null) {
                start = win.startMs; end = win.endMs
            } else {
                val w = com.example.model.NewItemDuration.laneWindow(_playheadMs.value, total, MIN_EFFECT_MS)
                start = w.first
                end = w.second
            }
            val layer = EffectLayer(
                effect = fx, ref = ref, intensity = inten,
                speed = k?.speed ?: 1f, size = k?.size ?: 1f, blend = k?.blend ?: 1f,
                startMs = start, endMs = end
            )
            commitAddition { it.copy(effectLayers = it.effectLayers + layer) }
            _editingFxLayerId.value = layer.id
            // The new timeline clip is selected at once, like every other added item.
            _selectedEffectId.value = layer.id
            playEffectSpan()
            return
        }
        if (!_ownerFxEdit.value && fx != VideoEffectPreset.NONE) _ownerFxEdit.value = true
        val onClip = !effectToLane
        val sel = _selection.value
        val before = if (sel is SelectionTarget.Pip) _project.value.pipLayers.firstOrNull { it.id == sel.layerId }?.effect
        else resolveEffectiveMainClip()?.effect
        val changed = fx != before || k != null
        if (sel is SelectionTarget.Pip) {
            updateSelectedPip(false) {
                if (fx == VideoEffectPreset.NONE) it.withoutEffect().copy(effectIntensity = intensity)
                else if (k != null) {
                    // Downloaded effect: its own original values, all four, whatever was on the target before.
                    val base = if (it.effect == VideoEffectPreset.NONE)
                        it.copy(effectOffsetMs = 0L, effectDurationMs = -1L, effectOnClip = onClip, effectLeadMs = 0L) else it
                    base.copy(effect = fx, effectRef = ref, effectIntensity = k.power, effectSpeed = k.speed, effectSize = k.size, effectBlend = k.blend)
                }
                else if (it.effect == VideoEffectPreset.NONE)
                    it.copy(effect = fx, effectRef = ref, effectIntensity = intensity, effectOffsetMs = 0L, effectDurationMs = -1L,
                        effectOnClip = onClip, effectLeadMs = 0L, effectSpeed = 1f, effectSize = 1f, effectBlend = 1f)
                else if (fx != it.effect)
                    // A different effect has different knobs: they start from their defaults.
                    it.copy(effect = fx, effectRef = ref, effectIntensity = intensity, effectSpeed = 1f, effectSize = 1f, effectBlend = 1f)
                else it.copy(effect = fx, effectRef = ref, effectIntensity = intensity)
            }
        } else {
            updateSelectedMainClip(false) {
                if (fx == VideoEffectPreset.NONE) it.withoutEffect().copy(effectIntensity = intensity)
                else if (k != null) {
                    // Downloaded effect: its own original values, all four, whatever was on the target before.
                    val base = if (it.effect == VideoEffectPreset.NONE)
                        it.copy(effectOffsetMs = 0L, effectDurationMs = -1L, effectOnClip = onClip, effectLeadMs = 0L) else it
                    base.copy(effect = fx, effectRef = ref, effectIntensity = k.power, effectSpeed = k.speed, effectSize = k.size, effectBlend = k.blend)
                }
                else if (it.effect == VideoEffectPreset.NONE)
                    it.copy(effect = fx, effectRef = ref, effectIntensity = intensity, effectOffsetMs = 0L, effectDurationMs = -1L,
                        effectOnClip = onClip, effectLeadMs = 0L, effectSpeed = 1f, effectSize = 1f, effectBlend = 1f)
                else if (fx != it.effect)
                    // A different effect has different knobs: they start from their defaults.
                    it.copy(effect = fx, effectRef = ref, effectIntensity = intensity, effectSpeed = 1f, effectSize = 1f, effectBlend = 1f)
                else it.copy(effect = fx, effectRef = ref, effectIntensity = intensity)
            }
        }
        if (fx != VideoEffectPreset.NONE) {
            _selectedEffectId.value = when (val sel2 = _selection.value) {
                is SelectionTarget.Pip -> sel2.layerId
                is SelectionTarget.MainClip -> sel2.clipId
                else -> resolveEffectiveMainClip()?.id
            }
        }
        if (changed && fx != VideoEffectPreset.NONE) playEffectSpan()
    }

    /**
     * Uses an effect of the catalog: it is one of the built-in shaders with its own start values, so it goes through the
     * normal [applyEffect] path (same timeline item, same preview and export) and the values are set right after.
     */
    fun applyRemoteEffect(item: com.example.catalog.CatalogItem) {
        // A built-in shader preset, or the effect's OWN downloaded shader (preset CUSTOM + the item id as reference).
        val base = item.basePreset ?: (if (item.isCustom) VideoEffectPreset.CUSTOM else return)
        // One atomic step with ALL of the effect's own original values (no follow-up slider calls that could be skipped
        // or land on a different target).
        applyEffect(base, item.power, item.originalKnobs, if (base == VideoEffectPreset.CUSTOM) item.id else "")
    }

    /**
     * Visualizer pick (built-in or from the database): adds it as an Effect-lane item over
     * the music (or at the playhead) with music sync on, so it moves with the beat at once.
     * Picking another visualizer while one is being edited changes that item instead.
     */
    fun applyVisualizer(ref: String, knobs: com.example.model.EffectKnobs? = null, preset: VideoEffectPreset = VideoEffectPreset.CUSTOM) {
        com.example.model.BuiltinVisualizers.register()
        val k = knobs?.clamped()
        val editing = _editingFxLayerId.value
        if (editing != null && _project.value.effectLayers.any { it.id == editing && it.musicSync }) {
            commitProject(false) { proj ->
                proj.copy(effectLayers = proj.effectLayers.map { l ->
                    if (l.id != editing) l else l.copy(
                        effect = preset, ref = ref, musicSync = true, isVisualizer = true,
                        intensity = k?.power ?: l.intensity,
                        speed = k?.speed ?: l.speed, size = k?.size ?: l.size, blend = k?.blend ?: l.blend
                    )
                })
            }
            playEffectSpan()
            return
        }
        val proj = _project.value
        val total = proj.mainTrackDurationMs
        if (total <= 0L) { _statusBanner.value = "Add a clip to the main timeline first"; return }
        val music = proj.audioLayers.firstOrNull { !it.isMuted }
        val start: Long
        val end: Long
        if (music != null) {
            // Keep a minimum-length window inside the timeline even when the music
            // starts (or the whole timeline is) within MIN_EFFECT_MS of the end:
            // coerceIn(start + MIN, total) would throw when start + MIN > total.
            start = music.startTimeMs.coerceIn(0L, (total - MIN_EFFECT_MS).coerceAtLeast(0L))
            end = (music.startTimeMs + music.timelineDurationMs)
                .coerceIn((start + MIN_EFFECT_MS).coerceAtMost(total), total)
        } else {
            val w = com.example.model.NewItemDuration.laneWindow(_playheadMs.value, total, MIN_EFFECT_MS)
            start = w.first; end = w.second
        }
        val layer = EffectLayer(
            effect = preset, ref = ref, musicSync = true, isVisualizer = true,
            // BEAT is the first reaction button and the visualizer's start value.
            musicReaction = com.example.model.MusicReaction.BEAT,
            intensity = k?.power ?: 0.9f, speed = k?.speed ?: 1f,
            size = k?.size ?: 1f, blend = k?.blend ?: 1f,
            startMs = start, endMs = end
        )
        commitAddition { it.copy(effectLayers = it.effectLayers + layer) }
        _editingFxLayerId.value = layer.id
        // Selected on its Visualizer timeline lane at once, like every other timeline item.
        _selectedEffectId.value = layer.id
        ensureMusicAnalysis()
        playEffectSpan()
    }

    /** Database visualizer pick: its downloaded shader, applied like a built-in visualizer. */
    fun applyRemoteVisualizer(item: com.example.catalog.CatalogItem) {
        // A definition reusing a built-in shader carries that preset; only a custom
        // shader is referenced by the item id (same rule as applyRemoteEffect).
        val base = item.basePreset ?: (if (item.isCustom) VideoEffectPreset.CUSTOM else return)
        applyVisualizer(if (base == VideoEffectPreset.CUSTOM) item.id else "", item.originalKnobs, base)
    }

    /** Music Sync on/off for the effect being edited (lane item, overlay or clip effect). */
    /** One Visualizer setting of the item being edited (sensitivity / hue / position / size / opacity / speed). */
    fun setVisualizerSetting(key: String, value: Float) {
        val id = _editingFxLayerId.value ?: _selectedEffectId.value ?: return
        commitProject(false) { proj ->
            proj.copy(effectLayers = proj.effectLayers.map { l ->
                if (l.id != id) l else (when (key) {
                    "sensitivity" -> l.copy(vizSensitivity = value.coerceIn(0.2f, 2.5f))
                    "hue" -> l.copy(vizHue = value.coerceIn(-180f, 180f))
                    "posX" -> l.copy(vizPosX = value.coerceIn(-0.5f, 0.5f))
                    "posY" -> l.copy(vizPosY = value.coerceIn(-0.5f, 0.5f))
                    "size" -> l.copy(size = value.coerceIn(0.5f, 2f))
                    "opacity" -> l.copy(blend = value.coerceIn(0f, 1f))
                    "speed" -> l.copy(speed = value.coerceIn(0.25f, 3f))
                    "power" -> l.copy(intensity = value.coerceIn(0.1f, 1f))
                    else -> l
                }).withKeyframeAtPlayhead(_playheadMs.value)
            })
        }
    }

    /** Visualizer settings back to their start values. */
    fun resetVisualizerSettings() {
        val id = _editingFxLayerId.value ?: _selectedEffectId.value ?: return
        commitProject { proj ->
            proj.copy(effectLayers = proj.effectLayers.map { l ->
                if (l.id != id) l else l.copy(
                    vizSensitivity = 1f, vizHue = 0f, vizPosX = 0f, vizPosY = 0f,
                    size = 1f, blend = 1f, speed = 1f, intensity = 0.9f, musicSync = true,
                    musicReaction = com.example.model.MusicReaction.BEAT
                )
            })
        }
        _statusBanner.value = "Visualizer settings reset"
    }

    fun setEffectMusicSync(on: Boolean) {
        // Turning Music Sync on shows BEAT -> BASS -> LEVEL -> MID -> TREBLE at the
        // top of the Adjust section; BEAT is the starting reaction when none was
        // chosen yet, so one button is always selected and adjustable separately.
        val layerId = _editingFxLayerId.value
        if (layerId != null) {
            commitProject(false) { proj ->
                proj.copy(effectLayers = proj.effectLayers.map {
                    if (it.id == layerId) it.copy(
                        musicSync = on,
                        musicReaction = if (on && it.musicReaction == com.example.model.MusicReaction.ALL)
                            com.example.model.MusicReaction.BEAT else it.musicReaction
                    ) else it
                })
            }
        } else if (_selection.value is SelectionTarget.Pip) {
            updateSelectedPip(false) {
                it.copy(
                    effectMusicSync = on,
                    effectMusicReaction = if (on && it.effectMusicReaction == com.example.model.MusicReaction.ALL)
                        com.example.model.MusicReaction.BEAT else it.effectMusicReaction
                )
            }
        } else {
            updateSelectedMainClip(false) {
                it.copy(
                    effectMusicSync = on,
                    effectMusicReaction = if (on && it.effectMusicReaction == com.example.model.MusicReaction.ALL)
                        com.example.model.MusicReaction.BEAT else it.effectMusicReaction
                )
            }
        }
        if (on) ensureMusicAnalysis()
    }

    /** Which part of the music drives the item being edited (Visualizer / RGB Split reaction buttons: BEAT/BASS/LEVEL/MID/TREBLE). Tapping one also turns Music Sync on. */
    fun setMusicReaction(reaction: com.example.model.MusicReaction) {
        val layerId = _editingFxLayerId.value
        if (layerId != null) {
            commitProject(false) { proj ->
                proj.copy(effectLayers = proj.effectLayers.map {
                    if (it.id == layerId) it.copy(musicReaction = reaction, musicSync = true) else it
                })
            }
        } else if (_selection.value is SelectionTarget.Pip) {
            updateSelectedPip(false) { it.copy(effectMusicReaction = reaction, effectMusicSync = true) }
        } else {
            updateSelectedMainClip(false) { it.copy(effectMusicReaction = reaction, effectMusicSync = true) }
        }
        ensureMusicAnalysis()
    }

    /** Canvas drag / resize of the selected Visualizer (like a sticker): position + size. */
    fun setVisualizerCanvasTransform(posX: Float, posY: Float, size: Float) {
        val id = _selectedEffectId.value ?: _editingFxLayerId.value ?: return
        commitProject(false) { proj ->
            proj.copy(effectLayers = proj.effectLayers.map { l ->
                if (l.id != id) l else l.copy(
                    vizPosX = posX.coerceIn(-0.5f, 0.5f), vizPosY = posY.coerceIn(-0.5f, 0.5f),
                    size = size.coerceIn(0.5f, 2f)
                ).withKeyframeAtPlayhead(_playheadMs.value)
            })
        }
    }

    /**
     * When the playhead sits on a keyframe of this item, an edit also writes that keyframe,
     * so the value at that moment is exactly what the user just set.
     */
    private fun com.example.model.EffectLayer.withKeyframeAtPlayhead(playheadMs: Long): com.example.model.EffectLayer {
        val local = playheadMs - startMs
        val kf = keyframeAtLocal(local) ?: return this
        return copy(keyframes = keyframes.map { if (it.id == kf.id) snapshotAt(kf.timeMs).copy(id = kf.id) else it })
    }

    /** On-item effect edit at the playhead also writes its opacity keyframe there, if one sits there. */
    private fun com.example.model.MediaClip.withEffectKeyframeAtPlayhead(
        playheadMs: Long, clipStartMs: Long
    ): com.example.model.MediaClip {
        val local = playheadMs - clipStartMs - effectOffsetMs + effectLeadMs
        val kf = effectKeyframes.firstOrNull { kotlin.math.abs(it.timeMs - local) <= 40L } ?: return this
        return copy(effectKeyframes = effectKeyframes.map {
            if (it.id == kf.id) it.copy(
                intensity = effectIntensity, speed = effectSpeed, size = effectSize, blend = effectBlend
            ) else it
        })
    }

    private fun com.example.model.PipLayer.withEffectKeyframeAtPlayhead(
        playheadMs: Long
    ): com.example.model.PipLayer {
        val local = effectTimeAt(playheadMs)
        val kf = effectKeyframes.firstOrNull { kotlin.math.abs(it.timeMs - local) <= 40L } ?: return this
        return copy(effectKeyframes = effectKeyframes.map {
            if (it.id == kf.id) it.copy(
                intensity = effectIntensity, speed = effectSpeed, size = effectSize, blend = effectBlend
            ) else it
        })
    }

    /**
     * Adds/removes an opacity keyframe at the playhead on the selected timeline item:
     * an Effect / Filter / Adjust / Visualizer item, a Detail, or an effect sitting on
     * a clip / overlay. Every timeline supports keyframes, always tied to Opacity
     * (the effect's blend, the Detail's opacity).
     */
    fun toggleEffectKeyframe() {
        val id = _selectedEffectId.value ?: _editingFxLayerId.value
        val proj = _project.value
        val ph = _playheadMs.value
        val layer = id?.let { i -> proj.effectLayers.firstOrNull { it.id == i } }
        if (layer != null) {
            if (ph < layer.startMs || ph >= layer.endMs) {
                _statusBanner.value = "Move the playhead inside the item to add a keyframe"
                return
            }
            val local = ph - layer.startMs
            val existing = layer.keyframeAtLocal(local)
            commitProject { p ->
                p.copy(effectLayers = p.effectLayers.map { l ->
                    if (l.id != layer.id) l else if (existing != null) {
                        l.copy(keyframes = l.keyframes.filterNot { it.id == existing.id })
                    } else {
                        // Snapshot the RESOLVED settings, so the new keyframe changes nothing yet.
                        val snap = l.resolvedAt(ph).snapshotAt(local)
                        l.copy(keyframes = (l.keyframes + snap).sortedBy { it.timeMs })
                    }
                })
            }
            _statusBanner.value = if (existing != null) "Keyframe removed" else "Keyframe added"
            return
        }
        val detail = id?.let { i -> proj.details.firstOrNull { it.id == i } }
        if (detail != null) {
            val range = detail.timelineRange(proj.mainTrackDurationMs)
            if (ph < range.startMs || ph >= range.endMs) {
                _statusBanner.value = "Move the playhead inside the item to add a keyframe"
                return
            }
            val local = ph - range.startMs
            val existing = detail.keyframeAtLocal(local)
            commitProject { p ->
                p.copy(details = p.details.map { d ->
                    if (d.id != detail.id) d else if (existing != null) {
                        val next = d.keyframes.filterNot { it.id == existing.id }
                        // Last keyframe gone: keep the current opacity so nothing jumps.
                        d.copy(opacity = d.opacityAt(ph), keyframes = next)
                    } else {
                        d.copy(
                            keyframes = (d.keyframes + com.example.model.DetailKeyframe(
                                timeMs = local, opacity = d.opacityAt(ph)
                            )).sortedBy { it.timeMs }
                        )
                    }
                })
            }
            _statusBanner.value = if (existing != null) "Keyframe removed" else "Keyframe added"
            return
        }
        // Effect sitting on a main clip.
        val mainFx = id?.let { i ->
            proj.mainEffects().firstOrNull { it.layer == null && it.owner.id == i }
        }
        if (mainFx != null) {
            if (ph < mainFx.range.startMs || ph >= mainFx.range.endMs) {
                _statusBanner.value = "Move the playhead inside the item to add a keyframe"
                return
            }
            val local = mainFx.timeAt(ph)
            val owner = mainFx.owner
            val existing = owner.effectKeyframes.firstOrNull { kotlin.math.abs(it.timeMs - local) <= 40L }
            commitProject { p ->
                p.copy(clips = p.clips.map { c ->
                    if (c.id != owner.id) c else if (existing != null) {
                        c.copy(effectKeyframes = c.effectKeyframes.filterNot { it.id == existing.id })
                    } else {
                        val r = c.effectResolvedAt(local)
                        val snap = com.example.model.EffectKeyframe(
                            timeMs = local, intensity = r.effectIntensity, speed = r.effectSpeed,
                            size = r.effectSize, blend = r.effectBlend
                        )
                        c.copy(effectKeyframes = (c.effectKeyframes + snap).sortedBy { it.timeMs })
                    }
                })
            }
            _statusBanner.value = if (existing != null) "Keyframe removed" else "Keyframe added"
            return
        }
        // Effect sitting on an overlay.
        val pip = id?.let { i -> proj.pipLayers.firstOrNull { it.id == i && it.effect != VideoEffectPreset.NONE } }
        if (pip != null) {
            val range = pip.effectRange()
            if (ph < range.startMs || ph >= range.endMs) {
                _statusBanner.value = "Move the playhead inside the item to add a keyframe"
                return
            }
            val local = pip.effectTimeAt(ph)
            val existing = pip.effectKeyframes.firstOrNull { kotlin.math.abs(it.timeMs - local) <= 40L }
            commitProject { p ->
                p.copy(pipLayers = p.pipLayers.map { l ->
                    if (l.id != pip.id) l else if (existing != null) {
                        l.copy(effectKeyframes = l.effectKeyframes.filterNot { it.id == existing.id })
                    } else {
                        val r = l.effectResolvedAt(local)
                        val snap = com.example.model.EffectKeyframe(
                            timeMs = local, intensity = r.effectIntensity, speed = r.effectSpeed,
                            size = r.effectSize, blend = r.effectBlend
                        )
                        l.copy(effectKeyframes = (l.effectKeyframes + snap).sortedBy { it.timeMs })
                    }
                })
            }
            _statusBanner.value = if (existing != null) "Keyframe removed" else "Keyframe added"
            return
        }
        _statusBanner.value = "Select an Effect, Filter, Adjust, Visualizer or Detail item first"
    }

    /** Change / remove / re-pick the effect of an Effect-lane item. */
    private fun applyEffectToLayer(id: String, fx: VideoEffectPreset, intensity: Float, knobs: com.example.model.EffectKnobs? = null, ref: String = "") {
        val before = _project.value.effectLayers.firstOrNull { it.id == id } ?: return
        if (fx == VideoEffectPreset.NONE) {
            commitProject { proj -> proj.copy(effectLayers = proj.effectLayers.filter { it.id != id }) }
            _editingFxLayerId.value = null
            return
        }
        commitProject(false) { proj ->
            proj.copy(effectLayers = proj.effectLayers.map { l ->
                when {
                    l.id != id -> l
                    knobs != null -> l.copy(effect = fx, ref = ref, intensity = knobs.power, speed = knobs.speed, size = knobs.size, blend = knobs.blend)
                    // A different effect has different knobs: they start from their defaults.
                    fx != l.effect -> l.copy(effect = fx, ref = ref, intensity = intensity, speed = 1f, size = 1f, blend = 1f)
                    else -> l.copy(intensity = intensity)
                }
            })
        }
        if (fx != before.effect || knobs != null) playEffectSpan()
    }

    // --- Filters / Adjust: timed items of the timeline (like Effects) --------------------------------------------

    private fun lookLayer(id: String?): EffectLayer? =
        id?.let { i -> _project.value.effectLayers.firstOrNull { it.id == i && it.isColorItem } }

    /**
     * A NEW Filter / Adjust item. With an overlay selected it covers exactly that overlay; with a main clip selected it
     * covers exactly that clip (and only that clip is changed); with nothing selected it starts at the playhead.
     */
    private fun newLookLayer(kind: LookKind): EffectLayer? {
        val proj = _project.value
        val sel = _selection.value
        if (sel is SelectionTarget.Pip) {
            val pip = proj.pipLayers.firstOrNull { it.id == sel.layerId } ?: return null
            return EffectLayer(kind = kind, startMs = pip.startTimeMs, endMs = pip.endTimeMs, pipId = pip.id)
        }
        val total = proj.mainTrackDurationMs
        if (total <= 0L) { _statusBanner.value = "Add a clip to the main timeline first"; return null }
        if (sel is SelectionTarget.MainClip) {
            val win = EditorTimelineHelpers.computeClipWindows(proj.clips).firstOrNull { it.clip.id == sel.clipId }
            if (win != null) return EffectLayer(kind = kind, startMs = win.startMs, endMs = win.endMs)
        }
        val w = com.example.model.NewItemDuration.laneWindow(_playheadMs.value, total, MIN_EFFECT_MS)
        return EffectLayer(kind = kind, startMs = w.first, endMs = w.second)
    }

    /** Filters panel pick / intensity change: edits the open item, or adds a new Filter item on the timeline. */
    fun setLookFilter(filter: FilterPreset, rawIntensity: Float) {
        val intensity = kotlin.math.round(rawIntensity * 100f) / 100f
        val id = _editingLookId.value
        val cur = lookLayer(id)
        if (cur != null) {
            if (filter == FilterPreset.NONE) {
                commitProject { p -> p.copy(effectLayers = p.effectLayers.filter { it.id != cur.id }) }
                _editingLookId.value = null
                if (_selectedEffectId.value == cur.id) _selectedEffectId.value = null
                return
            }
            commitProject(false) { p ->
                p.copy(effectLayers = p.effectLayers.map {
                    if (it.id == cur.id) it.copy(
                        filter = filter, filterIntensity = intensity,
                        filterRef = "", filterTitle = "", filterMatrix = emptyList(),
                        effect = VideoEffectPreset.NONE, ref = "", adjust = AdjustParams()
                    ).withKeyframeAtPlayhead(_playheadMs.value) else it
                })
            }
            return
        }
        if (filter == FilterPreset.NONE) return
        val layer = newLookLayer(LookKind.FILTER)?.copy(filter = filter, filterIntensity = intensity) ?: return
        commitAddition { it.copy(effectLayers = it.effectLayers + layer) }
        _editingLookId.value = layer.id
        // The new item is selected on the timeline at once, like any other newly added item.
        _selectedEffectId.value = layer.id
    }

    /**
     * Filters panel pick of an UPLOADED filter (.cube / JSON matrix or adjust / shader file):
     * edits the open Filter item, or adds a new one on the timeline, exactly like a preset.
     * A shader filter runs through the custom-effect shader path on the same timeline item.
     */
    fun setLookUploadedFilter(uploaded: com.example.catalog.UploadedFilter, rawIntensity: Float) {
        val intensity = kotlin.math.round(rawIntensity * 100f) / 100f
        fun EffectLayer.withUploaded(): EffectLayer = copy(
            filter = FilterPreset.NONE, filterIntensity = intensity,
            filterRef = uploaded.id, filterTitle = uploaded.title,
            filterMatrix = uploaded.matrix, adjust = uploaded.adjust,
            effect = if (uploaded.isShader) VideoEffectPreset.CUSTOM else VideoEffectPreset.NONE,
            ref = if (uploaded.isShader) uploaded.id else "",
            intensity = (uploaded.power * intensity).coerceIn(0f, 1f), speed = uploaded.speed,
            size = uploaded.size, blend = uploaded.blend
        )
        val cur = lookLayer(_editingLookId.value)
        if (cur != null) {
            commitProject(false) { p ->
                p.copy(effectLayers = p.effectLayers.map {
                    if (it.id == cur.id) it.withUploaded().withKeyframeAtPlayhead(_playheadMs.value) else it
                })
            }
            return
        }
        val layer = newLookLayer(LookKind.FILTER)?.withUploaded() ?: return
        commitAddition { it.copy(effectLayers = it.effectLayers + layer) }
        _editingLookId.value = layer.id
        _selectedEffectId.value = layer.id
    }

    /** "Apply to all clips" for an uploaded filter: its item covers the whole main video. */
    fun applyUploadedFilterToAll(uploaded: com.example.catalog.UploadedFilter, intensity: Float) {
        if (lookLayer(_editingLookId.value) == null) setLookUploadedFilter(uploaded, intensity)
        stretchLookToWholeVideo(LookKind.FILTER)
    }

    /** Adjust panel change: edits the open item, or adds a new Adjust item on the timeline. */
    fun setLookAdjust(adjust: AdjustParams) {
        val cur = lookLayer(_editingLookId.value)
        if (cur != null) {
            commitProject(false) { p ->
                p.copy(effectLayers = p.effectLayers.map { if (it.id == cur.id) it.copy(adjust = adjust).withKeyframeAtPlayhead(_playheadMs.value) else it })
            }
            return
        }
        if (adjust.isNeutral && adjust.autoIntensity <= 0f) return
        val layer = newLookLayer(LookKind.ADJUST)?.copy(adjust = adjust) ?: return
        // A drag in progress must not turn the creation into a second undo step.
        gestureBase = null
        commitAddition { it.copy(effectLayers = it.effectLayers + layer) }
        _editingLookId.value = layer.id
        _selectedEffectId.value = layer.id
    }

    /** "Apply to all clips": the open item (or a new one) now covers the whole main track. */
    fun stretchLookToWholeVideo(kind: LookKind) {
        val total = _project.value.mainTrackDurationMs
        if (total <= 0L) return
        val cur = lookLayer(_editingLookId.value) ?: return
        commitProject { p ->
            p.copy(effectLayers = p.effectLayers.map {
                if (it.id == cur.id) it.copy(startMs = 0L, endMs = total, pipId = null, objects = null) else it
            })
        }
    }

    /** Leaves the Filters / Adjust panel: an Adjust item with nothing changed is not kept on the timeline. */
    private fun finishLookEdit() {
        val cur = lookLayer(_editingLookId.value)
        _editingLookId.value = null
        if (cur != null && cur.isAdjust && cur.adjust.isNeutral && cur.adjust.autoIntensity <= 0f) {
            commitProject(false) { p -> p.copy(effectLayers = p.effectLayers.filter { it.id != cur.id }) }
        }
    }

    private val _cropRatio = MutableStateFlow(CropRatio.FREE)
    val cropRatio: StateFlow<CropRatio> = _cropRatio.asStateFlow()
    fun setCropRatio(ratio: CropRatio) { _cropRatio.value = ratio }

    /**
     * Adding an effect from the Effect section toolbar, with nothing selected.
     * The main clip is NEVER auto-selected for this: the selection stays exactly
     * as it was (nothing selected), and an effect picked now is added to the
     * Effect lane, as it always was. The panel still opens on the clip under the
     * playhead (see [resolveEffectiveMainClip]), it just does not select it.
     */
    fun openToolOnClipAtPlayhead(tool: EditorTool) {
        if (_selection.value is SelectionTarget.None) {
            if (_project.value.clips.isEmpty()) {
                _statusBanner.value = "Add a clip to the main timeline first"
                return
            }
            openTool(tool)
            // Nothing was selected: an effect added now goes to the Effect lane (as it always did).
            if (tool == EditorTool.EFFECT) effectToLane = true
            return
        }
        openTool(tool)
    }

    /**
     * Edit button with nothing selected: the main clip under the playhead (else the first one) gets selected, so the
     * Edit toolbar never opens empty. Does nothing when a layer is already selected or there is no clip.
     */
    fun selectMainClipAtPlayhead() {
        if (_selection.value !is SelectionTarget.None) return
        val clip = EditorTimelineHelpers.findActiveClipAt(_project.value.clips, _playheadMs.value)?.clip
            ?: _project.value.clips.firstOrNull()
            ?: return
        selectTarget(SelectionTarget.MainClip(clip.id, clip.type == ClipMediaType.VIDEO))
    }

    /** Clip whose transition panel was opened from the timeline's transition button (no clip gets selected). */
    private var transitionClipId: String? = null

    /** Transition button on the cut: opens the Transition panel for [clipId] WITHOUT selecting any clip. */
    fun openTransitionForClip(clipId: String) {
        _selection.value = SelectionTarget.None
        openTool(EditorTool.TRANSITION)
        transitionClipId = clipId
    }

    fun openTool(tool: EditorTool) {
        if (_doodle.value != null) finishDoodle(closeTool = false)
        transitionClipId = null
        _editingFxLayerId.value = null
        finishLookEdit()
        _ownerFxEdit.value = false
        _adjustOnlyPanel.value = false
        _detailPanel.value = false
        if (tool == EditorTool.EFFECT) effectToLane = false
        if (tool == EditorTool.VISUALIZER) ensureMusicAnalysis()
        if (tool.isPlaceholder) {
            _statusBanner.value = "${tool.label} is coming soon"
            return
        }
        when (tool) {
            EditorTool.TRANSFORM -> openTool(EditorTool.ROTATE)
            EditorTool.CROP -> { _cropRatio.value = CropRatio.FREE; _activeTool.value = tool }
            EditorTool.SPLIT -> applySplit()
            EditorTool.DUPLICATE -> applyDuplicate()
            EditorTool.COPY -> applyCopy()
            EditorTool.DELETE -> applyDelete()
            EditorTool.SWITCH -> applySwitch()
            EditorTool.FREEZE -> applyFreezeFrame()
            EditorTool.CAPTURE -> requestCanvasCapture()
            EditorTool.REVERSE -> applyReverseClip()
            EditorTool.VOICE_ENHANCE -> toggleVoiceEnhanceOnSelection()
            EditorTool.KEYFRAME -> toggleKeyframeAtPlayhead()
            EditorTool.FIT_FILL -> toggleOverlayFitFill()
            else -> _activeTool.value = tool
        }
    }

    /**
     * Keyframe icon (top bar and layer toolbar). No panel: it acts directly on the selected layer.
     * - no keyframe at the playhead -> adds one exactly at the playhead (plus icon)
     * - a keyframe sits at the playhead (= it is selected) -> removes it (minus icon)
     */
    fun openKeyframeTool() {
        // An Effect / Filter / Adjust / Visualizer / Detail item (or an on-item effect)
        // is selected: its opacity keyframe toggles; otherwise the selected layer's.
        val fxId = _selectedEffectId.value ?: _editingFxLayerId.value
        val proj = _project.value
        val fxSelected = fxId != null && (
            proj.effectLayers.any { it.id == fxId } || proj.details.any { it.id == fxId } ||
                proj.clips.any { it.id == fxId && it.effect != VideoEffectPreset.NONE } ||
                proj.pipLayers.any { it.id == fxId && it.effect != VideoEffectPreset.NONE }
            )
        if (fxSelected) toggleEffectKeyframe() else toggleKeyframeAtPlayhead()
    }

    /** Toolbar Opacity for the selected timeline clip, whatever its type. */
    fun openOpacityTool() {
        _adjustOnlyPanel.value = false
        _activeTool.value = EditorTool.OPACITY
    }

    /** Opacity of the selected timeline clip at the playhead (keyframe-resolved). */
    fun selectedTimelineOpacity(): Float? {
        val proj = _project.value
        val ph = _playheadMs.value
        val fxId = _selectedEffectId.value
        if (fxId != null) {
            proj.details.firstOrNull { it.id == fxId }?.let { return it.opacityAt(ph) }
            proj.effectLayers.firstOrNull { it.id == fxId }?.let {
                return it.resolvedAt(ph).blend
            }
            proj.clips.firstOrNull { it.id == fxId }?.let { c ->
                val local = ph - proj.mainClipStartMs(c.id) - c.effectOffsetMs + c.effectLeadMs
                return c.effectResolvedAt(local).effectBlend
            }
            proj.pipLayers.firstOrNull { it.id == fxId }?.let {
                return it.effectResolvedAt(it.effectTimeAt(ph)).effectBlend
            }
        }
        return currentOverlayTransform(_selection.value)?.opacity
    }

    /**
     * Sets the selected timeline clip's Opacity at the playhead, fully keyframe-linked:
     * with keyframes present the value is written into the keyframe at the playhead
     * (auto-added there when needed), so Keyframe + Opacity control the fade together.
     */
    fun setSelectedTimelineOpacity(raw: Float) {
        val value = raw.coerceIn(0f, 1f)
        val proj = _project.value
        val ph = _playheadMs.value
        val fxId = _selectedEffectId.value
        if (fxId != null) {
            when {
                proj.details.any { it.id == fxId } -> commitProject(false) { p ->
                    p.copy(details = p.details.map {
                        if (it.id == fxId) it.withOpacityEdit(value, ph) else it
                    })
                }
                proj.effectLayers.any { it.id == fxId } -> commitProject(false) { p ->
                    p.copy(effectLayers = p.effectLayers.map {
                        if (it.id == fxId) it.copy(blend = value).withKeyframeAtPlayhead(ph) else it
                    })
                }
                proj.clips.any { it.id == fxId } -> commitProject(false) { p ->
                    p.copy(clips = p.clips.map { c ->
                        if (c.id == fxId) c.copy(effectBlend = value)
                            .withEffectKeyframeAtPlayhead(ph, p.mainClipStartMs(c.id)) else c
                    })
                }
                proj.pipLayers.any { it.id == fxId } -> commitProject(false) { p ->
                    p.copy(pipLayers = p.pipLayers.map {
                        if (it.id == fxId) it.copy(effectBlend = value).withEffectKeyframeAtPlayhead(ph) else it
                    })
                }
                else -> Unit
            }
            return
        }
        // Main / Overlay / Text / Sticker: transform opacity. Audio: volume is its opacity.
        updateSelectedOverlayTransform { it.copy(opacity = value, volume = value) }
    }

    fun closeToolPanel() {
        if (_doodle.value != null) { finishDoodle(); return }
        // The check icon confirms the gallery: the timeline clip that was added /
        // edited there stays selected on its timeline, shown in its own workspace.
        val tool = _activeTool.value
        if (tool == EditorTool.EFFECT || tool == EditorTool.VISUALIZER ||
            tool == EditorTool.FILTER || tool == EditorTool.ENHANCE
        ) {
            val id = _editingFxLayerId.value ?: _editingLookId.value ?: _selectedEffectId.value
            if (id != null && _project.value.effectLayers.any { it.id == id }) {
                _selectedEffectId.value = id
            }
        }
        _activeTool.value = null
        _adjustOnlyPanel.value = false
    }

    fun toggleFullscreenPreview() {
        _isFullscreenPreview.value = !_isFullscreenPreview.value
    }

    fun setCompareOriginal(value: Boolean) {
        _compareOriginal.value = value
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun seekTo(ms: Long) {
        val maxMs = _project.value.seekLimitMs
        val next = ms.coerceIn(0L, maxMs)
        if (next != _playheadMs.value) {
            _playheadMs.value = next
            // Immediate exact position; while playing, stale pre-seek player samples are
            // ignored briefly so they cannot drag the playhead back (see PlayheadSync).
            playheadSync.reset(next, monotonicMs(), seek = _isPlaying.value)
        }
    }

    /** Keeps the playhead inside the timelines after edits (trim, delete, undo ...). */
    private fun clampPlayhead() {
        val maxMs = _project.value.seekLimitMs
        if (_playheadMs.value > maxMs) _playheadMs.value = maxMs
    }

    /** When set, playback parks and stops here (used to preview exactly the span an effect covers). */
    private var playStopAtMs: Long? = null

    /**
     * Effect added / changed: plays the video from the start of the effect's span to its end, then stops there.
     * The span is the selected PIP layer, or else the main clip being edited.
     */
    fun playEffectSpan() {
        val layerId = _editingFxLayerId.value
        if (layerId != null) {
            val l = _project.value.effectLayers.firstOrNull { it.id == layerId } ?: return
            pausePlayback()
            seekTo(l.startMs)
            playStopAtMs = l.endMs
            startPlayback()
            return
        }
        val sel = _selection.value
        val pip = (sel as? SelectionTarget.Pip)?.let { s -> _project.value.pipLayers.firstOrNull { it.id == s.layerId } }
        val start: Long
        val end: Long
        if (pip != null) {
            start = pip.effectRange().startMs
            end = pip.effectRange().endMs
        } else {
            val clip = resolveEffectiveMainClip() ?: return
            val fx = _project.value.mainEffects().firstOrNull { it.owner.id == clip.id } ?: return
            start = fx.range.startMs
            end = fx.range.endMs
        }
        pausePlayback()
        seekTo(start)
        playStopAtMs = end
        startPlayback()
    }

    /**
     * Animation picked in the gallery: plays the layer from [startMs] to [endMs] so the
     * entrance / exit is seen at once, exactly as the gallery tile shows it, instead of
     * nothing visibly happening because the playhead was somewhere else.
     */
    fun previewAnimation(startMs: Long, endMs: Long) {
        pausePlayback()
        seekTo(startMs)
        playStopAtMs = endMs.coerceAtLeast(startMs + 1L)
        startPlayback()
    }

    fun togglePlayPause() {
        if (_isPlaying.value) {
            pausePlayback()
        } else {
            playStopAtMs = null
            startPlayback()
        }
    }

    /**
     * Parks the playhead at the very start of the selected clip's transition (half a transition before the cut)
     * and, when [play] is true, plays from there. No-op when the clip has no transition or no next clip.
     */
    fun goToTransitionStart(play: Boolean) {
        val proj = _project.value
        val clip = resolveEffectiveMainClip() ?: return
        val idx = proj.clips.indexOfFirst { it.id == clip.id }
        val next = proj.clips.getOrNull(idx + 1) ?: return
        if (clip.transition.type == TransitionType.NONE) return
        val half = ClipTransition.halfMs(clip.transition, clip.timelineDurationMs, next.timelineDurationMs)
        val start = ClipTransition.windowStartMs(proj.mainClipStartMs(clip.id), clip.timelineDurationMs, half)
        pausePlayback()
        seekTo(start)
        if (play) startPlayback()
    }

    fun pausePlayback() {
        playStopAtMs = null
        if (_isPlaying.value) {
            // Settle exactly where the picture really is, not where the last tick left it.
            val sample = runCatching { mediaClock?.invoke() }.getOrNull()
            val settled = playheadSync.settle(
                sample?.takeIf { it >= 0L && kotlin.math.abs(it - _playheadMs.value) <= 100L },
                monotonicMs()
            )
            _playheadMs.value = settled.coerceIn(0L, _project.value.seekLimitMs)
        }
        _isPlaying.value = false
        playStartToken++
        _isPreparingPlayback.value = false
        playbackJob?.cancel()
        playbackJob = null
    }

    /** Same time base as Choreographer's frame time. */
    private fun monotonicMs() = System.nanoTime() / 1_000_000L

    private suspend fun awaitFrameMs(): Long = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val choreographer = android.view.Choreographer.getInstance()
        val callback = android.view.Choreographer.FrameCallback { nanos ->
            if (cont.isActive) cont.resumeWith(Result.success(nanos / 1_000_000L))
        }
        choreographer.postFrameCallback(callback)
        cont.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
    }

    private fun startPlayback() {
        val proj0 = _project.value
        val mainEnd = proj0.playheadLimitMs
        if (mainEnd <= 0L) return
        // Last item on ANY timeline. Without clips (or when nothing sticks out past the main layer) it is the main end.
        val allEnd = if (proj0.clips.isEmpty()) mainEnd else maxOf(mainEnd, proj0.playbackEndMs)
        val spanPlay = playStopAtMs != null // effect-span preview keeps its own start / stop
        val atMainEnd = _playheadMs.value >= mainEnd - 50L
        // Play pressed after the main layer ended while other timelines (overlay / audio / text ...) still have
        // content: carry on from the parked position until the last item ends. If nothing remains, restart below.
        var extended = !spanPlay && atMainEnd && allEnd > mainEnd + 50L
        if (extended) {
            if (_playheadMs.value >= allEnd - 50L) { _playheadMs.value = 0L; extended = false }
        } else if (_playheadMs.value >= mainEnd - 50L) {
            // Pressing play at the very end (nothing left anywhere) starts again from the beginning (manual only).
            _playheadMs.value = 0L
        }
        _isPlaying.value = true
        playbackJob?.cancel()
        playStartToken++
        playbackJob = viewModelScope.launch {
            // Hold the playhead until picture AND sound are really rolling. The sound starts a moment after the decoder
            // is ready, so this waits for the audio output itself. Capped, so a broken file cannot freeze the playhead.
            val token = playStartToken
            val pressedAt = System.currentTimeMillis()
            _isPreparingPlayback.value = true
            try {
                do {
                    delay(16L)
                } while (mediaReady?.invoke() == false && System.currentTimeMillis() - pressedAt < PLAY_START_CAP_MS)
            } finally {
                if (token == playStartToken) _isPreparingPlayback.value = false
            }
            // Anchor to the playhead the picture is starting from; the first true player
            // sample re-anchors it, so the playhead can never drift away from the picture.
            playheadSync.reset(_playheadMs.value, monotonicMs())
            while (_isPlaying.value) {
                // Exactly one update per display frame, timed by the frame itself (delay(16) drifted against
                // vsync, so some frames got two steps and others none = visible timeline shake).
                val now = awaitFrameMs()
                val proj = _project.value
                val mainLimit = proj.playheadLimitMs
                val current = _playheadMs.value
                // Seeked back into the main layer: the normal "stop at the end of the main layer" rule applies again.
                if (extended && current < mainLimit - 50L) extended = false
                val limit = when {
                    playStopAtMs != null -> playStopAtMs!!.coerceAtMost(mainLimit)
                    extended -> maxOf(mainLimit, proj.playbackEndMs)
                    else -> mainLimit
                }
                // The playhead keeps an even real-time pace; the player's position only steers it gently (the
                // preview player follows it). Buffering holds it with the picture. See PlayheadSync.
                val clock = runCatching { mediaClock?.invoke() }.getOrNull()
                val next = when {
                    clock == null -> playheadSync.advance(now)
                    clock == com.example.model.PlayheadSync.HOLD -> playheadSync.hold(now)
                    else -> playheadSync.onTrueSample(clock, now)
                }
                if (next >= limit) {
                    // End of the main layer (first run) or of the last timeline item (continued run): park on the
                    // last frame and stop. No auto-restart; the next Play press decides (see above).
                    _playheadMs.value = limit
                    playheadSync.reset(limit, now)
                    _isPlaying.value = false
                    break
                }
                if (next != current) _playheadMs.value = next
            }
        }
    }

    // --- Background proxy media (preview only; export always relinks to the originals) ---

    private val proxyJobs = HashSet<String>()

    /** Starts proxy generation for a video source in the background. No UI, no dialogs; failure = keep the original. */
    private fun scheduleProxy(sourceUri: String, info: com.example.media.InspectedMedia) {
        if (!com.example.media.ProxyMediaManager.needsProxy(info)) return
        if (!proxyJobs.add(sourceUri)) return
        viewModelScope.launch {
            try {
                // A transcode competes with playback for the hardware video codecs, so it only runs while the
                // preview is NOT playing. Pressing play stops it; it restarts from scratch when playback pauses.
                var proxy: String? = null
                while (proxy == null) {
                    _isPlaying.first { !it }
                    // The timeline pictures come first: the transcode must not slow their decoder down.
                    com.example.media.FilmstripCache.awaitGeneration(sourceUri, info.durationMs)
                    // Wait for a quiet moment (no play, no scrubbing): a transcode must never run under the
                    // person's finger, it takes the hardware decoders the preview needs.
                    val phBefore = _playheadMs.value
                    delay(1500L)
                    if (_isPlaying.value || _playheadMs.value != phBefore) continue
                    var interrupted = false
                    kotlinx.coroutines.coroutineScope {
                        val work = async {
                            // Silent background work: no loading pill, nothing blocks the user.
                            com.example.media.ProxyMediaManager.ensureProxy(getApplication<Application>(), sourceUri, info)
                        }
                        val watcher = launch {
                            _isPlaying.first { it }
                            interrupted = true
                            work.cancel()
                        }
                        proxy = try { work.await() } catch (e: kotlinx.coroutines.CancellationException) {
                            if (!interrupted) throw e
                            null
                        }
                        watcher.cancel()
                    }
                    if (!interrupted) break // finished (or failed): keep the original on failure
                }
                proxy?.let { applyProxy(sourceUri, it) }
            } finally {
                proxyJobs.remove(sourceUri)
            }
        }
    }

    /**
     * Links [proxyUri] to every clip / PIP layer that uses [sourceUri] - in the live project AND in the undo/redo
     * snapshots, so undo never drops the link. Not an edit: it creates no undo step and changes no timeline data.
     */
    private fun applyProxy(sourceUri: String, proxyUri: String) {
        fun link(p: EditorProject): EditorProject = p.copy(
            clips = p.clips.map { if (it.uri == sourceUri && it.proxyUri != proxyUri) it.copy(proxyUri = proxyUri) else it },
            pipLayers = p.pipLayers.map { if (it.uri == sourceUri && it.proxyUri != proxyUri) it.copy(proxyUri = proxyUri) else it }
        )
        val linked = link(_project.value)
        if (linked != _project.value) {
            _project.value = linked
            scheduleSave(linked)
        }
        for (i in undoStack.indices) undoStack[i] = link(undoStack[i])
        for (i in redoStack.indices) redoStack[i] = link(redoStack[i])
    }

    /** Re-checks projects opened from storage: missing proxy files are regenerated, existing ones relinked. */
    private fun ensureProxiesForLoadedProject(p: EditorProject) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val sources = (p.clips.filter { it.type == ClipMediaType.VIDEO }.map { it.uri } +
                p.pipLayers.filter { it.isVideo }.map { it.uri }).distinct()
            for (src in sources) {
                val existing = com.example.media.ProxyMediaManager.existingProxy(ctx, src)
                if (existing != null) { applyProxy(src, existing); continue }
                val info = MediaUtils.inspectMedia(ctx, Uri.parse(src), true)
                scheduleProxy(src, info)
            }
        }
    }

    // --- Media Import / Append / Replace ---

    /** Adds clips to the main timeline at the playhead: at the start, between the two nearest clips, or at the end. */
    fun appendMainClips(uris: List<Pair<Uri, Boolean>>) {
        if (uris.isEmpty()) return
        val playheadAtPick = _playheadMs.value
        processing("Importing clips…") {
            val ctx = getApplication<Application>()
            var firstInfo: com.example.media.InspectedMedia? = null
            val newClips = uris.mapNotNull { (uri, isVideo) ->
              try {
                val info = MediaUtils.inspectMedia(ctx, uri, isVideo)
                if (firstInfo == null) firstInfo = info
                val id = UUID.randomUUID().toString()
                // Filmstrip pictures are drawn silently in the background after the
                // clip is on the timeline; importing never waits for them.
                val thumbs = emptyList<String>()
                MediaClip(
                    id = id,
                    uri = uri.toString(),
                    type = if (isVideo) ClipMediaType.VIDEO else ClipMediaType.IMAGE,
                    title = info.title,
                    sourceDurationMs = if (isVideo) info.durationMs else com.example.model.NewItemDuration.stillSourceMs(),
                    trimStartMs = 0L,
                    // Video: its full original length. Only a photo (no length of its own) gets 3 s.
                    trimEndMs = if (isVideo) info.durationMs else com.example.model.NewItemDuration.DEFAULT_MS,
                    thumbnailUris = thumbs,
                    sourceWidth = info.width,
                    sourceHeight = info.height,
                    sourceFps = info.frameRate,
                    proxyUri = if (isVideo) com.example.media.ProxyMediaManager.existingProxy(ctx, uri.toString()) else null
                ).also { if (isVideo) scheduleProxy(uri.toString(), info) }
              } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
              } catch (e: Throwable) {
                null   // an unreadable file is skipped, the rest are still added
              }
            }
            if (newClips.isEmpty()) return@processing
            newClips.forEach { c ->
                fillThumbnailsSilently(c.id, c.uri, c.type == ClipMediaType.VIDEO, c.sourceDurationMs)
            }
            commitAddition { proj ->
                val at = EditorTimelineHelpers.insertionIndexForPlayhead(proj.clips, playheadAtPick)
                val withClips = proj.copy(clips = proj.clips.toMutableList().apply { addAll(at, newClips) })
                val first = firstInfo
                // The FIRST media put on an EMPTY project decides the canvas size & ratio (its real, rotation-corrected
                // pixel size, never a preset). Later uploads and a canvas the user picked by hand are never replaced.
                if (proj.clips.isEmpty() && !proj.canvasUserChosen && first != null && first.hasValidSize) {
                    withClips.copy(customCanvasW = first.width, customCanvasH = first.height)
                } else withClips
            }
        }
    }

    /** Files from an Upload button, already identified: each goes to its own kind of track. */
    fun addImported(items: List<com.example.media.Imported>) {
        val captions = items.filterIsInstance<com.example.media.Imported.Caption>()
        if (captions.isNotEmpty()) {
            val layers = captions.map {
                TextLayer(text = it.text, startTimeMs = it.startMs ?: _playheadMs.value, durationMs = it.durationMs)
            }
            commitAddition { it.copy(textLayers = it.textLayers + layers) }
        }
        items.forEach {
            when (it) {
                is com.example.media.Imported.Visual -> addPipLayer(it.uri, it.isVideo)
                is com.example.media.Imported.Audio -> addExternalAudio(it.uri)
                is com.example.media.Imported.Caption -> Unit
            }
        }
    }

    fun addPipLayer(uri: Uri, isVideo: Boolean) {
        processing("Importing overlay…") {
            val ctx = getApplication<Application>()
            val info = MediaUtils.inspectMedia(ctx, uri, isVideo)
            // New overlays start at 75% of the canvas (not a tiny fixed scale), whatever their ratio / resolution.
            val ratio = if (info.hasValidSize) info.width.toFloat() / info.height.toFloat() else 0f
            val pip = PipLayer(
                uri = uri.toString(),
                isVideo = isVideo,
                title = info.title,
                scale = OverlayFit.defaultScale(_project.value.canvasSpec, ratio),
                startTimeMs = _playheadMs.value,
                sourceDurationMs = if (isVideo) info.durationMs else com.example.model.NewItemDuration.stillSourceMs(),
                trimStartMs = 0L,
                trimEndMs = if (isVideo) info.durationMs else com.example.model.NewItemDuration.DEFAULT_MS,
                sourceFps = info.frameRate,
                proxyUri = if (isVideo) com.example.media.ProxyMediaManager.existingProxy(ctx, uri.toString()) else null,
                sourceWidth = info.width,
                sourceHeight = info.height
            )
            if (isVideo) scheduleProxy(uri.toString(), info)
            // commitAddition -> ensurePreviewFrames starts this source's one full
            // start-to-end frame generation immediately (no-op if already cached).
            commitAddition { it.copy(pipLayers = it.pipLayers + pip) }
            _selection.value = SelectionTarget.Pip(pip.id, isVideo)
        }
    }

    fun replaceSelectedMedia(uri: Uri, isVideo: Boolean) {
        val target = _selection.value
        processing("Replacing media…") {
            val ctx = getApplication<Application>()
            val info = MediaUtils.inspectMedia(ctx, uri, isVideo)
            when (target) {
                is SelectionTarget.MainClip -> {
                    val thumbs = MediaUtils.extractFilmstripThumbnails(
                        ctx, target.clipId, uri.toString(), isVideo, 0L, info.durationMs, 6
                    )
                    commitProject { proj ->
                        proj.copy(clips = proj.clips.map {
                            if (it.id == target.clipId) {
                                it.copy(
                                    uri = uri.toString(),
                                    type = if (isVideo) ClipMediaType.VIDEO else ClipMediaType.IMAGE,
                                    title = info.title,
                                    sourceDurationMs = info.durationMs,
                                    trimStartMs = 0L,
                                    trimEndMs = info.durationMs,
                                    isReversed = false,
                                    reversedUri = null,
                                    originalUri = null,
                                    reverseSrcStartMs = 0L,
                                    reverseSrcEndMs = 0L,
                                    isFreezeFrame = false,
                                    thumbnailUris = thumbs,
                                    sourceWidth = info.width,
                                    sourceHeight = info.height,
                                    sourceFps = info.frameRate,
                                    proxyUri = if (isVideo) com.example.media.ProxyMediaManager.existingProxy(ctx, uri.toString()) else null
                                )
                            } else it
                        })
                    }
                    if (isVideo) scheduleProxy(uri.toString(), info)
                    _selection.value = SelectionTarget.MainClip(target.clipId, isVideo)
                }
                is SelectionTarget.Pip -> {
                    commitProject { proj ->
                        proj.copy(pipLayers = proj.pipLayers.map {
                            if (it.id == target.layerId) {
                                it.copy(
                                    uri = uri.toString(),
                                    isVideo = isVideo,
                                    title = info.title,
                                    sourceDurationMs = info.durationMs,
                                    trimStartMs = 0L,
                                    trimEndMs = info.durationMs,
                                    sourceFps = info.frameRate,
                                    proxyUri = if (isVideo) com.example.media.ProxyMediaManager.existingProxy(ctx, uri.toString()) else null,
                                    sourceWidth = info.width,
                                    sourceHeight = info.height
                                )
                            } else it
                        })
                    }
                    if (isVideo) scheduleProxy(uri.toString(), info)
                    _selection.value = SelectionTarget.Pip(target.layerId, isVideo)
                }
                is SelectionTarget.Audio -> {
                    val probe = MediaUtils.probeAudio(ctx, uri)
                    val dur = probe.durationMs.takeIf { probe.hasAudio && it > 0L } ?: info.durationMs
                    commitProject { proj ->
                        proj.copy(audioLayers = proj.audioLayers.map {
                            if (it.id == target.layerId) {
                                it.copy(
                                    uri = uri.toString(),
                                    title = info.title,
                                    sourceDurationMs = dur,
                                    trimStartMs = 0L,
                                    trimEndMs = dur
                                )
                            } else it
                        })
                    }
                    MediaUtils.warmWaveformInBackground(ctx, uri)
                }
                else -> Unit
            }
            _statusBanner.value = "Media replaced"
        }
    }

    // --- Audio / Text / Sticker ---

    fun addExternalAudio(uri: Uri) {
        // Instant add, like other editors: only a header probe (title / duration / has an
        // audio track) is awaited, then the clip is on the timeline, selected and playable
        // from its original uri (permission persisted by the probe). No file copy and no
        // waveform decode stand in the way - the peaks are read in the background and the
        // waveform fills in progressively. (This used to await a full decode of the whole
        // file before the layer appeared, which is why adding a song took so long.)
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val probe = MediaUtils.probeAudio(ctx, uri)
            if (!probe.hasAudio || probe.durationMs <= 0L) {
                _statusBanner.value = "This file has no playable audio"
                return@launch
            }
            val layer = AudioLayer(
                uri = uri.toString(),
                title = probe.title,
                startTimeMs = _playheadMs.value,
                sourceDurationMs = probe.durationMs,
                trimStartMs = 0L,
                trimEndMs = probe.durationMs
            )
            commitAddition { it.copy(audioLayers = it.audioLayers + layer) }
            _selection.value = SelectionTarget.Audio(layer.id)
            _activeTool.value = null
            MediaUtils.warmWaveformInBackground(ctx, uri)
        }
    }

    /** Filmstrip pictures for one clip, drawn in the background with no loading UI. */
    private fun fillThumbnailsSilently(clipId: String, uri: String, isVideo: Boolean, durationMs: Long) {
        viewModelScope.launch {
            val thumbs = runCatching {
                MediaUtils.extractFilmstripThumbnails(
                    getApplication<Application>(), clipId, uri, isVideo, 0L, durationMs, 6
                )
            }.getOrNull().orEmpty()
            if (thumbs.isEmpty()) return@launch
            commitProject(recordUndo = false) { p ->
                p.copy(clips = p.clips.map {
                    if (it.id == clipId && it.uri == uri) it.copy(thumbnailUris = thumbs) else it
                })
            }
        }
    }

    /** Waveform picture for one audio layer, drawn in the background with no loading UI. */
    /**
     * Audio > Extract: the person picks a video from the gallery; its audio lands on the
     * audio timeline at the playhead, instantly. The layer references the source video
     * itself (trim = the whole file): preview, waveform, music analysis and export all
     * select the audio track of whatever uri a layer points at, so copying the track out
     * into a separate .m4a first - and then fully decoding that copy for its waveform,
     * as this used to do before the clip appeared - was pure delay. The video itself is
     * not added to the picture timeline.
     */
    fun extractAudioFromVideo(videoUri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val probe = MediaUtils.probeAudio(ctx, videoUri)
            if (!probe.hasAudio || probe.durationMs <= 0L) {
                _statusBanner.value = "This video has no audio to extract"
                return@launch
            }
            val layer = AudioLayer(
                uri = videoUri.toString(),
                title = "Extracted - ${probe.title}",
                startTimeMs = _playheadMs.value,
                sourceDurationMs = probe.durationMs,
                trimStartMs = 0L,
                trimEndMs = probe.durationMs
            )
            commitAddition { it.copy(audioLayers = it.audioLayers + layer) }
            _selection.value = SelectionTarget.Audio(layer.id)
            _activeTool.value = null
            _statusBanner.value = "Audio extracted"
            MediaUtils.warmWaveformInBackground(ctx, videoUri)
        }
    }

    /**
     * Extract Audio on a selected main-timeline or overlay video clip: the clip's own audio
     * (exactly its trimmed span) becomes a separate audio layer on the audio timeline at the
     * clip's position, with the clip's speed and volume, and the clip itself is muted so the
     * sound now lives only on the audio timeline, where it can be controlled on its own.
     * One undo step brings the clip's sound back and removes the extracted layer.
     *
     * Instant: the layer references the clip's source uri with the clip's trim - preview,
     * waveform, music analysis and export all select the audio track of a layer's uri, so
     * no track copy (and no full waveform decode of that copy) is awaited before the layer
     * appears, as it was before. Only a header probe runs first, so a clip with no audio
     * track is reported at once and nothing is muted or added.
     */
    fun extractAudioFromSelectedClip() {
        val proj = _project.value
        val sel = _selection.value
        // (source uri, title, trim start, trim end, source duration, timeline start, speed,
        //  volume, voice enhance, voice effect)
        data class Src(
            val uri: String, val title: String, val trimStartMs: Long, val trimEndMs: Long,
            val sourceDurationMs: Long,
            val startMs: Long, val speed: Float, val volume: Float,
            val voiceEnhance: Boolean, val voiceEffect: VoiceEffectType
        )
        val src: Src? = when (sel) {
            is SelectionTarget.MainClip -> proj.clips.firstOrNull { it.id == sel.clipId }
                ?.takeIf { it.type == ClipMediaType.VIDEO && !it.isFreezeFrame }
                ?.let { clip ->
                    val win = EditorTimelineHelpers.computeClipWindows(proj.clips)
                        .firstOrNull { it.clip.id == clip.id }
                    Src(
                        clip.activeUri, clip.title, clip.trimStartMs, clip.trimEndMs,
                        clip.sourceDurationMs,
                        win?.startMs ?: _playheadMs.value, clip.speed, clip.volume,
                        clip.voiceEnhance, clip.voiceEffect
                    )
                }
            is SelectionTarget.Pip -> proj.pipLayers.firstOrNull { it.id == sel.layerId }
                ?.takeIf { it.isVideo }
                ?.let { pip ->
                    Src(
                        pip.uri, pip.title, pip.trimStartMs, pip.trimEndMs,
                        pip.sourceDurationMs,
                        pip.startTimeMs, pip.speed, pip.volume, false, VoiceEffectType.NONE
                    )
                }
            else -> null
        }
        if (src == null) {
            _statusBanner.value = "Select a video clip to extract its audio"
            return
        }
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val probe = MediaUtils.probeAudio(ctx, Uri.parse(src.uri))
            if (!probe.hasAudio) {
                _statusBanner.value = "This clip has no audio to extract"
                return@launch
            }
            val layer = AudioLayer(
                uri = src.uri,
                title = "Extracted - ${src.title}",
                startTimeMs = src.startMs,
                sourceDurationMs = maxOf(src.sourceDurationMs, src.trimEndMs),
                trimStartMs = src.trimStartMs,
                trimEndMs = src.trimEndMs,
                volume = src.volume,
                speed = src.speed.coerceIn(0.25f, 4f),
                voiceEnhance = src.voiceEnhance,
                voiceEffect = src.voiceEffect
            )
            // The extracted layer and muting the source clip are ONE step.
            commitAddition { p ->
                when (sel) {
                    is SelectionTarget.MainClip -> p.copy(
                        clips = p.clips.map { if (it.id == sel.clipId) it.copy(isMuted = true) else it },
                        audioLayers = p.audioLayers + layer
                    )
                    is SelectionTarget.Pip -> p.copy(
                        pipLayers = p.pipLayers.map { if (it.id == sel.layerId) it.copy(isMuted = true) else it },
                        audioLayers = p.audioLayers + layer
                    )
                    else -> p.copy(audioLayers = p.audioLayers + layer)
                }
            }
            _selection.value = SelectionTarget.Audio(layer.id)
            _activeTool.value = null
            _statusBanner.value = "Audio extracted to the audio timeline"
            MediaUtils.warmWaveformInBackground(ctx, Uri.parse(src.uri))
        }
    }

    fun toggleVoiceoverRecording() {
        if (_isRecordingVoiceover.value) {
            stopVoiceoverRecording()
        } else {
            startVoiceoverRecording()
        }
    }

    private fun startVoiceoverRecording() {
        val ctx = getApplication<Application>()
        val dir = File(ctx.filesDir, "voiceovers").apply { mkdirs() }
        val file = File(dir, "vo_${System.currentTimeMillis()}.m4a")
        voiceOutputFile = file
        voiceStartPlayheadMs = _playheadMs.value
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(ctx)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        runCatching {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioSamplingRate(44100)
            recorder.setAudioEncodingBitRate(128000)
            recorder.setOutputFile(file.absolutePath)
            recorder.prepare()
            recorder.start()
            voiceRecordStartWallMs = System.currentTimeMillis()
            voiceRecorder = recorder
            _isRecordingVoiceover.value = true
        }.onFailure {
            _statusBanner.value = "Microphone unavailable on this device"
            runCatching { recorder.release() }
            runCatching { file.delete() }
        }
    }

    private fun stopVoiceoverRecording() {
        val recorder = voiceRecorder ?: return
        val file = voiceOutputFile ?: return
        voiceRecorder = null
        _isRecordingVoiceover.value = false

        processing("Saving voiceover…") {
            val elapsed = System.currentTimeMillis() - voiceRecordStartWallMs
            if (elapsed < 650L) {
                delay(650L - elapsed)
            }
            val stoppedOk = runCatching {
                recorder.stop()
            }.isSuccess
            runCatching { recorder.release() }

            if (stoppedOk && file.exists() && file.length() > 0L) {
                val uri = Uri.fromFile(file)
                val ctx = getApplication<Application>()
                val info = MediaUtils.inspectMedia(ctx, uri, true)
                val layer = AudioLayer(
                    uri = uri.toString(),
                    title = "Voiceover",
                    startTimeMs = voiceStartPlayheadMs,
                    sourceDurationMs = info.durationMs,
                    trimStartMs = 0L,
                    trimEndMs = info.durationMs,
                    voiceEnhance = true
                )
                commitAddition { it.copy(audioLayers = it.audioLayers + layer) }
                _selection.value = SelectionTarget.Audio(layer.id)
                _activeTool.value = null
                _statusBanner.value = "Voiceover added"
                MediaUtils.warmWaveformInBackground(ctx, uri)
            } else {
                runCatching { file.delete() }
                _statusBanner.value = "Hold slightly longer to record voiceover"
            }
        }
    }

    fun addTextLayer(initialText: String = "") {
        val layer = TextLayer(
            text = initialText,
            startTimeMs = _playheadMs.value,
            durationMs = com.example.model.NewItemDuration.DEFAULT_MS
        )
        commitAddition { it.copy(textLayers = it.textLayers + layer) }
        _selection.value = SelectionTarget.Text(layer.id)
        _activeTool.value = EditorTool.EDIT_TEXT
    }

    /** Undo step only when a region is added or removed, not on every drag. */
    fun setDetails(list: List<com.example.model.DetailRegion>) =
        commitProject(list.size != _project.value.details.size) { it.copy(details = list) }

    fun addStickerLayer(asset: StickerAsset) {
        val existing = _selection.value as? SelectionTarget.Sticker
        if (existing != null && _activeTool.value == EditorTool.CHANGE_STICKER) {
            commitProject { proj ->
                proj.copy(stickerLayers = proj.stickerLayers.map {
                    if (it.id == existing.layerId) {
                        it.copy(stickerId = asset.id, glyph = asset.glyph, label = asset.label, imagePath = asset.imagePath, doodle = null)
                    } else it
                })
            }
            _activeTool.value = null
            return
        }
        val layer = StickerLayer(
            stickerId = asset.id,
            glyph = asset.glyph,
            label = asset.label,
            imagePath = asset.imagePath,
            startTimeMs = _playheadMs.value,
            durationMs = com.example.model.NewItemDuration.DEFAULT_MS
        )
        commitAddition { it.copy(stickerLayers = it.stickerLayers + layer) }
        _selection.value = SelectionTarget.Sticker(layer.id)
        _activeTool.value = null
    }

    // --- Direct Actions (Split, Delete, Duplicate, Freeze, Capture, Reverse, Mute) ---

    fun applySplit() {
        val target = resolveEffectiveTarget() ?: return
        val before = _project.value
        commitProject { EditorTimelineHelpers.splitClipAt(it, target, _playheadMs.value) }
        // A selected item that was cut leaves its RIGHT (later) half selected.
        if (_selection.value != SelectionTarget.None) {
            EditorTimelineHelpers.rightHalfOf(before, _project.value, target)?.let { _selection.value = it }
        }
        _statusBanner.value =
            if (_project.value != before) "Split at playhead"
            else "Move the playhead inside the clip to split"
    }

    fun applyDuplicate() {
        val target = _selection.value
        if (target is SelectionTarget.None) return
        commitAddition { EditorTimelineHelpers.duplicateTarget(it, target) }
        _statusBanner.value = "Layer duplicated"
    }

    /** Copy: the same item at the same time and canvas place, one timeline line lower. The copy gets selected. */
    fun applyCopy() {
        val target = _selection.value
        val id = LayerCopy.newId()
        val before = _project.value
        commitAddition { LayerCopy.copy(it, target, id) }
        if (_project.value == before) return
        _selection.value = when (target) {
            is SelectionTarget.Pip -> target.copy(layerId = id)
            is SelectionTarget.Audio -> target.copy(layerId = id)
            is SelectionTarget.Text -> target.copy(layerId = id)
            is SelectionTarget.Sticker -> target.copy(layerId = id)
            else -> target
        }
        _statusBanner.value = "Layer copied"
    }

    /** Copy for a selected Detail / Effect-lane item. */
    fun copySelectedEffect() {
        val source = _selectedEffectId.value ?: return
        val id = LayerCopy.newId()
        val before = _project.value
        commitAddition { LayerCopy.copyEffect(it, source, id) }
        if (_project.value == before) return
        _selectedEffectId.value = id
        _statusBanner.value = "Layer copied"
    }

    fun applyDelete() {
        val target = _selection.value
        if (target is SelectionTarget.None) return
        commitProject { EditorTimelineHelpers.deleteTarget(it, target) }
        _selection.value = SelectionTarget.None
        _activeTool.value = null
        _statusBanner.value = "Deleted"
    }

    /** True while a Switch is reading the media, so a double tap cannot run it twice. */
    private var switching = false

    /** Switch: main clip -> overlay timeline, overlay -> main timeline, at once (no panel). One undo step. */
    fun applySwitch() {
        val target = _selection.value
        if (switching || (target !is SelectionTarget.MainClip && target !is SelectionTarget.Pip)) return
        switching = true
        _activeTool.value = null
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                if (target is SelectionTarget.MainClip) {
                    val clip = _project.value.clips.firstOrNull { it.id == target.clipId } ?: return@launch
                    val ratio = clip.sourceRatio.takeIf { it > 0f } ?: withContext(Dispatchers.IO) {
                        com.example.media.OverlayBox.sourceRatio(ctx, clip.uri, clip.type == ClipMediaType.VIDEO && !clip.isFreezeFrame)
                    }
                    commitProject { ClipSwitch.toOverlay(it, clip.id, ratio) }
                    if (_project.value.pipLayers.none { it.id == clip.id }) return@launch
                    _selection.value = SelectionTarget.Pip(clip.id, clip.type == ClipMediaType.VIDEO && !clip.isFreezeFrame)
                    _statusBanner.value = "Moved to Overlay"
                } else if (target is SelectionTarget.Pip) {
                    val layer = _project.value.pipLayers.firstOrNull { it.id == target.layerId } ?: return@launch
                    val ratio = withContext(Dispatchers.IO) {
                        com.example.media.OverlayBox.sourceRatio(ctx, layer.uri, layer.isVideo)
                    }
                    val thumbs = if (layer.mainClip?.uri == layer.uri) emptyList() else MediaUtils.extractFilmstripThumbnails(
                        ctx, layer.id, layer.uri, layer.isVideo, 0L, layer.sourceDurationMs, 6
                    )
                    commitProject { ClipSwitch.toMain(it, layer.id, ratio, thumbs) }
                    val moved = _project.value.clips.firstOrNull { it.id == layer.id } ?: return@launch
                    _selection.value = SelectionTarget.MainClip(moved.id, moved.type == ClipMediaType.VIDEO)
                    _statusBanner.value = "Moved to Main"
                }
            } finally {
                switching = false
            }
        }
    }

    fun toggleMuteActiveOrAll() {
        val target = _selection.value
        if (target is SelectionTarget.MainClip) {
            commitProject { proj ->
                proj.copy(clips = proj.clips.map {
                    if (it.id == target.clipId) it.copy(isMuted = !it.isMuted) else it
                })
            }
        } else {
            val allMuted = _project.value.clips.all { it.isMuted }
            commitProject { proj ->
                proj.copy(clips = proj.clips.map { it.copy(isMuted = !allMuted) })
            }
        }
    }

    /** Length of the still that "Freeze" puts on the timeline. */
    private val freezeDurationMs = com.example.model.NewItemDuration.DEFAULT_MS

    /**
     * Freeze: takes the picture of the main layer at the playhead and puts it on the main timeline as a 3 s image
     * clip exactly there (the clip under the playhead is cut in two, the still sits between the halves; at a cut
     * it goes on that cut).
     */
    fun applyFreezeFrame() {
        // An overlay is selected: freeze THAT overlay (not the main layer under it).
        (_selection.value as? SelectionTarget.Pip)?.let { applyOverlayFreeze(it); return }
        pausePlayback()
        val playhead = _playheadMs.value
        val win = EditorTimelineHelpers.findActiveClipAt(_project.value.clips, playhead)
        if (win == null) {
            _statusBanner.value = "Move the playhead onto a clip to freeze a frame"
            return
        }
        processing("Capturing frame…") {
            val ctx = getApplication<Application>()
            val offsetMs = (playhead - win.startMs).coerceAtLeast(0L)
            val frozenUri = MediaUtils.captureClipFrame(ctx, win.clip, offsetMs, saveToGallery = false, bakeTransforms = false)
            if (frozenUri == null) {
                _statusBanner.value = "Could not capture freeze frame"
                return@processing
            }
            // The still is the SAME clip, frozen: it copies the source clip's crop, rotation,
            // flip, scale, offset, filter, adjust, mask, background and opacity (resolved at
            // the playhead), so it looks exactly like the frame it was taken from - never
            // flipped, turned or reframed. Only time / sound / motion are reset.
            val freezeClip = win.clip.withBase(win.clip.resolvedTransform(offsetMs)).copy(
                id = UUID.randomUUID().toString(),
                uri = frozenUri.toString(),
                type = ClipMediaType.IMAGE,
                title = "${win.clip.title} Freeze",
                sourceDurationMs = freezeDurationMs,
                trimStartMs = 0L,
                trimEndMs = freezeDurationMs,
                isFreezeFrame = true,
                isReversed = false,
                reversedUri = null,
                originalUri = null,
                originalSourceDurationMs = 0L,
                originalProxyUri = null,
                reverseSrcStartMs = 0L,
                reverseSrcEndMs = 0L,
                volume = 0f,
                isMuted = true,
                speed = 1f,
                speedCurve = null,
                voiceEnhance = false,
                voiceEffect = com.example.model.VoiceEffectType.NONE,
                cutout = com.example.model.CutoutParams(),
                animation = com.example.model.AnimationParams(),
                transition = com.example.model.TransitionParams(),
                keyframes = emptyList(),
                proxyUri = null,
                sourceFps = 0f,
                templateSpeed = 0f,
                templateLocked = false,
                thumbnailUris = List(4) { frozenUri.toString() }
            )
            commitAddition { proj ->
                val target = SelectionTarget.MainClip(win.clip.id, win.clip.type == ClipMediaType.VIDEO)
                val split = EditorTimelineHelpers.splitClipAt(proj, target, playhead)
                val list = split.clips.toMutableList()
                val idx = if (split.clips.size > proj.clips.size) {
                    // Cut at the playhead: the still goes between the two halves.
                    (list.indexOfFirst { it.id == win.clip.id } + 1).coerceAtLeast(0)
                } else {
                    // Playhead on (or right next to) a cut: the still goes on that cut.
                    EditorTimelineHelpers.insertionIndexForPlayhead(proj.clips, playhead)
                }
                list.add(idx.coerceIn(0, list.size), freezeClip)
                split.copy(clips = list)
            }
            _statusBanner.value = "3.0s freeze frame added"
        }
    }

    /**
     * Freeze on a selected video overlay: the frame at the playhead becomes a 3 s still overlay (same look, same row)
     * between the two halves of the overlay (it is cut at the playhead); the second half and everything after it on
     * that row move 3 s later. At the very start / end of the overlay the still goes in front of / behind it.
     */
    private fun applyOverlayFreeze(sel: SelectionTarget.Pip) {
        pausePlayback()
        val playhead = _playheadMs.value
        val layer = _project.value.pipLayers.firstOrNull { it.id == sel.layerId } ?: return
        if (!layer.isVideo) {
            _statusBanner.value = "Freeze needs a video overlay"
            return
        }
        if (playhead < layer.startTimeMs || playhead > layer.endTimeMs) {
            _statusBanner.value = "Move the playhead onto the overlay to freeze a frame"
            return
        }
        processing("Capturing frame…") {
            val ctx = getApplication<Application>()
            val localMs = (playhead - layer.startTimeMs).coerceIn(0L, layer.timelineDurationMs)
            val srcMs = layer.trimStartMs +
                KeyframeEngine.mediaOffsetMs(layer.baseTransform(), layer.keyframes, layer.loopedLocalMs(localMs))
            // A plain copy of the source (no crop / flip / look): the still gets the overlay's own look instead.
            val raw = MediaClip(
                id = UUID.randomUUID().toString(),
                uri = layer.uri,
                type = ClipMediaType.VIDEO,
                title = layer.title,
                sourceDurationMs = layer.sourceDurationMs,
                trimStartMs = 0L,
                trimEndMs = maxOf(layer.sourceDurationMs, srcMs + 1L)
            )
            val frameUri = MediaUtils.captureClipFrame(ctx, raw, srcMs, saveToGallery = false, bakeTransforms = false)
            if (frameUri == null) {
                _statusBanner.value = "Could not capture freeze frame"
                return@processing
            }
            val stillId = UUID.randomUUID().toString()
            commitAddition { proj ->
                val split = EditorTimelineHelpers.splitClipAt(proj, sel, playhead)
                val didSplit = split.pipLayers.size > proj.pipLayers.size
                val oldIds = proj.pipLayers.map { it.id }.toSet()
                val halves = split.pipLayers.filter { it.id !in oldIds }.sortedBy { it.startTimeMs }
                val normalized = OverlayTracks.normalized(split.pipLayers)
                val anchorId = if (didSplit) halves.first().id else layer.id
                val row = normalized.firstOrNull { it.id == anchorId }?.trackIndex ?: 0
                val at = when {
                    didSplit -> halves.last().startTimeMs
                    playhead - layer.startTimeMs < 250L -> layer.startTimeMs
                    else -> layer.endTimeMs
                }
                val moved = normalized.map {
                    if (it.trackIndex == row && it.startTimeMs >= at) it.copy(startTimeMs = it.startTimeMs + freezeDurationMs) else it
                }
                val still = layer.withBase(layer.resolvedTransform(localMs)).copy(
                    id = stillId,
                    uri = frameUri.toString(),
                    isVideo = false,
                    title = "${layer.title} Freeze",
                    startTimeMs = at,
                    sourceDurationMs = freezeDurationMs,
                    trimStartMs = 0L,
                    trimEndMs = freezeDurationMs,
                    speed = 1f,
                    keyframes = emptyList(),
                    proxyUri = null,
                    sourceFps = 0f,
                    animation = AnimationParams(),
                    effectOffsetMs = 0L,
                    effectDurationMs = -1L,
                    effectLeadMs = 0L,
                    mainClip = null,
                    templateSpeed = 0f,
                    templateLocked = false,
                    anchorClipIndex = -1,
                    anchorOffsetMs = 0L,
                    trackIndex = row
                )
                split.copy(pipLayers = moved + still)
            }
            _selection.value = SelectionTarget.Pip(stillId, false)
            _statusBanner.value = "3.0s freeze frame added"
        }
    }

    // --- Capture: a picture of the canvas, straight into the gallery ---

    private val _canvasCaptureRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The editor screen answers each request by grabbing the canvas pixels and calling [onCanvasGrabbed]. */
    val canvasCaptureRequests: kotlinx.coroutines.flow.SharedFlow<Unit> = _canvasCaptureRequests

    /** Capture button: freezes playback at the playhead and asks the screen for the canvas picture. */
    fun requestCanvasCapture() {
        pausePlayback()
        if (_project.value.clips.isEmpty()) {
            _statusBanner.value = "Add media first"
            return
        }
        _canvasCaptureRequests.tryEmit(Unit)
    }

    /** [bitmap] = the canvas exactly as displayed, or null when the pixels could not be read (old Android, ...). */
    fun onCanvasGrabbed(bitmap: android.graphics.Bitmap?) {
        if (bitmap == null) {
            // Fallback: the clip frame under the playhead (without overlays) still reaches the gallery.
            applyCaptureFrame(saveToGallery = true)
            return
        }
        viewModelScope.launch {
            val uri = com.example.media.CanvasCapture.saveToGallery(getApplication<Application>(), bitmap)
            bitmap.recycle()
            _statusBanner.value = if (uri != null) "Canvas saved to gallery (Pictures/CutFlow)" else "Could not save the picture"
        }
    }

    /** Precut preview: show the canvas at a source time of the clip being precut. */
    fun previewPrecut(clipId: String, sourceMs: Long) {
        val proj = _project.value
        val clip = proj.clips.firstOrNull { it.id == clipId } ?: return
        val local = ((sourceMs - clip.trimStartMs).coerceAtLeast(0L) / clip.speed.coerceAtLeast(0.1f)).toLong()
        seekTo(proj.mainClipStartMs(clipId) + local.coerceAtMost(clip.timelineDurationMs))
    }

    /** Cover interface (like Precut, over the whole main timeline). */
    fun openCoverTool() {
        _adjustOnlyPanel.value = false
        _activeTool.value = EditorTool.COVER
    }

    /** Save a gallery image as the project cover. */
    fun saveCoverFromGallery(uri: String) {
        processing("Saving cover…") { setPermanentCover(Uri.parse(uri)) }
        closeToolPanel()
    }

    private suspend fun setPermanentCover(source: Uri) {
        val id = _project.value.id
        val stored = withContext(Dispatchers.IO) {
            com.example.media.CoverArt.store(getApplication<Application>(), id, source)
        }
        if (stored == null) {
            _statusBanner.value = "Could not save the cover"
            return
        }
        // Not an undo step: the cover is a project setting, not a timeline edit.
        commitProject(recordUndo = false) { it.copy(coverUri = stored.toString(), coverLocked = true) }
        _statusBanner.value = "Project cover updated"
    }

    /**
     * Save the frame under the playhead as the project cover — rendered with
     * EVERYTHING the preview shows there (text, overlays, effects, stickers,
     * background), exactly as in the preview. Nothing is left out.
     */
    fun saveCoverAtPlayhead() {
        val snapshot = _project.value
        val atMs = _playheadMs.value
        closeToolPanel()
        processing("Saving cover…") {
            val ctx = getApplication<Application>()
            val rendered = com.example.media.CoverFrameRenderer.renderAt(ctx, snapshot, atMs)
            if (rendered != null) {
                val stored = withContext(Dispatchers.IO) {
                    com.example.media.CoverArt.storeBitmap(ctx, snapshot.id, rendered)
                }
                rendered.recycle()
                if (stored != null && _project.value.id == snapshot.id) {
                    commitProject(recordUndo = false) {
                        it.copy(coverUri = stored.toString(), coverLocked = true)
                    }
                    _statusBanner.value = "Project cover updated"
                    return@processing
                }
            }
            // Last resort only, if composition rendering failed on this device.
            applyCaptureFrame(saveToGallery = false, setAsCover = true)
        }
    }

    fun applyCaptureFrame(saveToGallery: Boolean = true, setAsCover: Boolean = false) {
        val win = EditorTimelineHelpers.findActiveClipAt(_project.value.clips, _playheadMs.value) ?: return
        processing("Saving frame…") {
            val ctx = getApplication<Application>()
            val offsetMs = (_playheadMs.value - win.startMs).coerceAtLeast(0L)
            val uri = MediaUtils.captureClipFrame(ctx, win.clip, offsetMs, saveToGallery = saveToGallery)
            if (uri != null) {
                if (setAsCover) {
                    setPermanentCover(uri)
                } else {
                    _statusBanner.value = "Frame captured to Pictures/CutFlow"
                }
            }
        }
    }

    /**
     * Reverse: the WHOLE clip span plays backwards, picture and sound together (see VideoReverser).
     * Tap again to go back to the original. A finished render is cached, so toggling is instant.
     */
    fun applyReverseClip() {
        val target = resolveEffectiveMainClip() ?: return
        if (target.type != ClipMediaType.VIDEO || target.isFreezeFrame) return
        if (_reverseProgress.value != null) return   // a render is already running
        val ctx = getApplication<Application>()

        if (target.isReversed) {
            commitProject { proj ->
                proj.copy(clips = proj.clips.map { if (it.id == target.id) it.asOriginal() else it })
            }
            refreshClipThumbs(target.id)
            _statusBanner.value = "Original playback restored"
            return
        }

        // Reuse the cached render while it still covers the current trim.
        val cached = target.reversedUri
        val coversTrim = target.reverseSrcEndMs > target.reverseSrcStartMs &&
            target.trimStartMs >= target.reverseSrcStartMs - 1L && target.trimEndMs <= target.reverseSrcEndMs + 1L
        if (!cached.isNullOrBlank() && coversTrim && cachedFileExists(cached)) {
            commitProject { proj ->
                proj.copy(clips = proj.clips.map {
                    if (it.id == target.id) it.asReversed(cached, target.reverseSrcStartMs, target.reverseSrcEndMs) else it
                })
            }
            refreshClipThumbs(target.id)
            _statusBanner.value = "Video reversed"
            return
        }

        val srcStart = target.trimStartMs
        val srcEnd = target.trimEndMs
        reverseJob = viewModelScope.launch {
            _reverseProgress.value = 0.01f
            val res = try {
                MediaUtils.createReversedVideoClip(
                    context = ctx,
                    sourceUri = target.uri,
                    startMs = srcStart,
                    endMs = srcEnd,
                    onProgress = { p -> _reverseProgress.value = p.coerceIn(0f, 1f) }
                )
            } finally {
                _reverseProgress.value = null
            }
            if (res != null) {
                commitProject { proj ->
                    proj.copy(clips = proj.clips.map { c ->
                        // The clip may have been edited while rendering: only switch if it is still the same source.
                        if (c.id == target.id && !c.isReversed && c.uri == target.uri) c.asReversed(res.uri, srcStart, srcEnd) else c
                    })
                }
                refreshClipThumbs(target.id)
                _statusBanner.value = if (res.hasAudio) "Video and sound reversed" else "Video reversed (no audio track)"
            } else {
                _statusBanner.value = when (com.example.media.VideoReverser.lastFailure) {
                    "storage" -> "Not enough free storage to reverse this video"
                    "unsupported" -> "This video's format can't be reversed on this device"
                    else -> "Reverse failed for this video"
                }
            }
        }
    }

    private var reverseJob: kotlinx.coroutines.Job? = null

    /** Stops a running reverse render; the clip stays untouched and temp files are removed. */
    fun cancelReverse() {
        val j = reverseJob ?: return
        j.cancel()
        reverseJob = null
        _reverseProgress.value = null
        _statusBanner.value = "Reverse cancelled"
    }

    private fun cachedFileExists(uriString: String): Boolean {
        val p = android.net.Uri.parse(uriString).path ?: return false
        return java.io.File(p).let { it.exists() && it.length() > 0L }
    }

    /** New filmstrip pictures for a main clip after its media file changed (reverse / un-reverse). */
    private fun refreshClipThumbs(clipId: String) {
        val clip = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        viewModelScope.launch {
            val thumbs = MediaUtils.extractFilmstripThumbnails(
                getApplication<Application>(), clip.id, clip.uri, true, 0L, clip.sourceDurationMs, 6
            )
            if (thumbs.isNotEmpty()) {
                commitProject { proj ->
                    proj.copy(clips = proj.clips.map { if (it.id == clipId) it.copy(thumbnailUris = thumbs) else it })
                }
            }
        }
    }

    fun toggleVoiceEnhanceOnSelection() {
        when (val sel = _selection.value) {
            is SelectionTarget.MainClip -> commitProject { proj ->
                proj.copy(clips = proj.clips.map {
                    if (it.id == sel.clipId) it.copy(voiceEnhance = !it.voiceEnhance) else it
                })
            }
            is SelectionTarget.Audio -> commitProject { proj ->
                proj.copy(audioLayers = proj.audioLayers.map {
                    if (it.id == sel.layerId) it.copy(voiceEnhance = !it.voiceEnhance) else it
                })
            }
            else -> Unit
        }
        _activeTool.value = EditorTool.VOICE_ENHANCE
    }

    // --- Granular Layer Mutators for Tool Sub-Panels & Interactive Gestures ---

    fun updateProjectCanvas(ratio: AspectRatioPreset, fitFill: Boolean) {
        commitProject {
            it.copy(
                aspectRatio = ratio, fitModeFill = fitFill,
                customCanvasW = 0, customCanvasH = 0, canvasUserChosen = true
            )
        }
    }

    fun setFrameFit(fill: Boolean) {
        commitProject { it.copy(fitModeFill = fill) }
    }

    /**
     * The canvas size the Fit option would set right now: the size of the main clip under the
     * playhead (or the selected one), using its cropped size when it is already cropped.
     * Null when there is no such clip or its pixel size is not known yet.
     */
    fun fitCanvasSpec(): CanvasSpec? = resolveEffectiveMainClip()?.fitCanvasSpec

    /**
     * Canvas > Fit: size the canvas exactly to the current main clip - its own size, or its
     * cropped size when it is already cropped. The exact pixel size is stored with the project,
     * so preview and export keep that size until another canvas option is picked.
     */
    fun fitCanvasToVideo() {
        val target = resolveEffectiveMainClip() ?: return
        target.fitCanvasSpec?.let { spec ->
            commitProject {
                it.copy(customCanvasW = spec.width, customCanvasH = spec.height, canvasUserChosen = true)
            }
            return
        }
        // Clip saved before sizes were stored: read the file once, remember its size on the
        // clip, then fit to it (with whatever crop the clip has when the read finishes).
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val info = MediaUtils.inspectMedia(ctx, Uri.parse(target.uri), target.type == ClipMediaType.VIDEO)
            if (info.width <= 0 || info.height <= 0) return@launch // unknown size: keep the current canvas
            commitProject { proj ->
                val latest = proj.clips.firstOrNull { it.id == target.id } ?: return@commitProject proj
                val spec = CanvasSpec.fitToMedia(info.width, info.height, latest.cropRect)
                    ?: return@commitProject proj
                proj.copy(
                    clips = proj.clips.map {
                        if (it.id == target.id) it.copy(sourceWidth = info.width, sourceHeight = info.height) else it
                    },
                    customCanvasW = spec.width, customCanvasH = spec.height, canvasUserChosen = true
                )
            }
        }
    }

    /** The clip a background change belongs to: the one under the playhead (else the selected / transition clip). */
    fun backgroundTargetClip(): MediaClip? =
        EditorTimelineHelpers.findActiveClipAt(_project.value.clips, _playheadMs.value)?.clip
            ?: resolveEffectiveMainClip()

    /**
     * Background change.
     *  - [applyToAll] = false: ONLY the clip under the playhead changes; every other clip keeps its own background.
     *  - [applyToAll] = true : every clip (and the project default) gets [bg].
     */
    fun updateBackground(bg: BackgroundConfig, applyToAll: Boolean = false) {
        if (applyToAll) {
            commitProject { proj ->
                proj.copy(
                    globalBackground = bg,
                    clips = proj.clips.map { it.copy(background = bg) }
                )
            }
            return
        }
        val targetId = backgroundTargetClip()?.id ?: return
        commitProject { proj ->
            val global = proj.globalBackground
            // A clip without a background of its own shows the project default. Give those clips the default as their
            // own before it is touched, so changing one clip can never change the others.
            val bakeGlobal = global.mode != BackgroundMode.NONE
            proj.copy(
                // "None" on one clip must really show no background there, so the default is cleared.
                globalBackground = if (bg.mode == BackgroundMode.NONE) BackgroundConfig() else global,
                clips = proj.clips.map { c ->
                    when {
                        c.id == targetId -> c.copy(background = bg)
                        bakeGlobal && bg.mode == BackgroundMode.NONE && c.background.mode == BackgroundMode.NONE ->
                            c.copy(background = global)
                        else -> c
                    }
                }
            )
        }
    }

    fun updateSelectedMainClip(recordUndo: Boolean = true, transform: (MediaClip) -> MediaClip) {
        val targetId = (resolveEffectiveMainClip())?.id ?: return
        commitProject(recordUndo) { proj ->
            proj.copy(clips = proj.clips.map { if (it.id == targetId) transform(it) else it })
        }
    }

    /**
     * Speed slider (main clip, PIP or audio). The SAME source frame stays under the playhead: for a
     * main clip only the playhead's time is remapped (the player is not seeked, so the preview keeps
     * rolling); a PIP / audio layer is shifted around the unchanged playhead.
     */
    private var lastSpeedApplyMs = 0L
    private var pendingSpeed: Float? = null
    private var speedJob: Job? = null

    /**
     * Speed slider entry point, throttled: committing every slider tick rebuilt the whole editor
     * (timeline, filmstrip, canvas) and re-set the player's playback rate dozens of times a
     * second, which is what made the preview lag while dragging and right after pressing Play.
     * At most one commit per 90 ms goes through; the last value is always applied (on release
     * via [flushSpeedChange], or by the trailing job).
     */
    fun setSelectedSpeed(speed: Float) {
        val s = speed.coerceIn(0.25f, 4f)
        val now = System.currentTimeMillis()
        if (now - lastSpeedApplyMs >= 90L) {
            speedJob?.cancel()
            pendingSpeed = null
            lastSpeedApplyMs = now
            applySelectedSpeed(s)
        } else {
            pendingSpeed = s
            if (speedJob?.isActive != true) {
                speedJob = viewModelScope.launch {
                    delay(90L - (System.currentTimeMillis() - lastSpeedApplyMs).coerceAtLeast(0L))
                    val p = pendingSpeed
                    pendingSpeed = null
                    if (p != null) {
                        lastSpeedApplyMs = System.currentTimeMillis()
                        applySelectedSpeed(p)
                    }
                }
            }
        }
    }

    /** Slider released: apply the final speed at once and write the project. */
    fun flushSpeedChange() {
        speedJob?.cancel()
        val p = pendingSpeed
        pendingSpeed = null
        if (p != null) {
            lastSpeedApplyMs = System.currentTimeMillis()
            applySelectedSpeed(p)
        }
        speedAnchor = null
        flushSave()
    }

    /**
     * State at the start of one slider drag. Every tick is worked out from it (not from the previous
     * tick), so rounding never accumulates. [written] / [playheadMs] = what the last tick left: any
     * other change (playback, scroll, undo ...) makes the anchor stale.
     */
    private class SpeedAnchor(
        val original: Any,
        val originalPlayheadMs: Long,
        var written: Any,
        var playheadMs: Long,
        var undoRecorded: Boolean = false
    )
    private var speedAnchor: SpeedAnchor? = null

    private fun speedAnchorFor(current: Any): SpeedAnchor {
        val a = speedAnchor
        if (a != null && a.written == current && a.playheadMs == _playheadMs.value) return a
        return SpeedAnchor(current, _playheadMs.value, current, _playheadMs.value).also { speedAnchor = it }
    }

    private fun commitSpeed(anchor: SpeedAnchor, result: Any, transform: (EditorProject) -> EditorProject) {
        val before = _project.value
        commitProject(!anchor.undoRecorded, transform)
        if (_project.value != before) anchor.undoRecorded = true
        anchor.written = result
    }

    /**
     * The playhead line never moves on screen: the frame under it stays there and the layer grows /
     * shrinks on both sides of it. No keyframe is ever added here.
     */
    private fun applySelectedSpeed(speed: Float) {
        val s = speed.coerceIn(0.25f, 4f)
        val proj = _project.value
        when (val sel = _selection.value) {
            is SelectionTarget.Pip -> {
                val cur = proj.pipLayers.firstOrNull { it.id == sel.layerId } ?: return
                val anchor = speedAnchorFor(cur)
                val o = anchor.original as? PipLayer ?: return
                val next = com.example.model.SpeedChange.apply(cur.copy(keyframes = o.keyframes, speed = o.speed), s).let {
                    // Photos have no speed-dependent length, so they stay where they are.
                    if (o.isVideo) it.copy(startTimeMs = speedStartMs(o.startTimeMs, o.timelineDurationMs, anchor.originalPlayheadMs, o.baseTransform(), o.keyframes, s)) else it
                }
                commitSpeed(anchor, next) { p -> p.copy(pipLayers = p.pipLayers.map { if (it.id == next.id) next else it }) }
            }
            is SelectionTarget.Audio -> {
                val cur = proj.audioLayers.firstOrNull { it.id == sel.layerId } ?: return
                val anchor = speedAnchorFor(cur)
                val o = anchor.original as? com.example.model.AudioLayer ?: return
                val next = com.example.model.SpeedChange.apply(cur.copy(keyframes = o.keyframes, speed = o.speed), s).copy(
                    startTimeMs = speedStartMs(o.startTimeMs, o.timelineDurationMs, anchor.originalPlayheadMs, o.baseTransform(), o.keyframes, s)
                )
                commitSpeed(anchor, next) { p -> p.copy(audioLayers = p.audioLayers.map { if (it.id == next.id) next else it }) }
            }
            else -> {
                val cur = resolveEffectiveMainClip() ?: return
                val anchor = speedAnchorFor(cur)
                val o = anchor.original as? MediaClip ?: return
                val next = com.example.model.SpeedChange.apply(
                    cur.copy(keyframes = o.keyframes, speed = o.speed, speedCurve = o.speedCurve), s
                )
                val startMs = proj.mainClipStartMs(cur.id)
                val localMs = anchor.originalPlayheadMs - startMs
                commitSpeed(anchor, next) { p -> p.copy(clips = p.clips.map { if (it.id == next.id) next else it }) }
                val target = when {
                    localMs < 0L -> anchor.originalPlayheadMs
                    // Playhead on a later clip: move with it, so the same picture stays under the line.
                    localMs > o.timelineDurationMs -> anchor.originalPlayheadMs + next.timelineDurationMs - o.timelineDurationMs
                    else -> startMs + com.example.model.SpeedChange.localMs(o.baseTransform(), o.keyframes, localMs, s)
                }
                _playheadMs.value = target.coerceIn(0L, _project.value.seekLimitMs)
            }
        }
        speedAnchor?.playheadMs = _playheadMs.value
    }

    /**
     * New start of an overlay / audio layer: the playhead stays at its time, so the layer is shifted to
     * keep the same frame under it (it cannot start before 0).
     */
    private fun speedStartMs(
        startMs: Long, durationMs: Long, playheadMs: Long,
        base: LayerTransform, keyframes: List<Keyframe>, speed: Float
    ): Long {
        val local = playheadMs - startMs
        if (local !in 0L..durationMs) return startMs
        return (playheadMs - com.example.model.SpeedChange.localMs(base, keyframes, local, speed)).coerceAtLeast(0L)
    }

    /** Moves the playhead to where source offset [srcMs] of clip [clipId] now sits on the timeline. */
    private fun remapPlayheadToSource(clipId: String, srcMs: Long) {
        val proj = _project.value
        val clip = proj.clips.firstOrNull { it.id == clipId } ?: return
        val local = SpeedCurves.localTimelineForSourceMs(clip, srcMs)
        _playheadMs.value = (proj.mainClipStartMs(clipId) + local)
            .coerceIn(0L, proj.seekLimitMs)
    }

    /**
     * Speed > Curve: puts [curve] (null = none) on the selected main clip. The curve becomes speed keyframes, so the
     * preview, the timeline length and the export all follow it at once. The playhead keeps the same
     * source frame (see [setSelectedSpeed]), so applying / changing a curve never seeks the preview.
     */
    fun applyMainSpeedCurve(curve: SpeedCurve?, recordUndo: Boolean) {
        val clip = resolveEffectiveMainClip() ?: return
        val targetId = clip.id
        val localMs = _playheadMs.value - _project.value.mainClipStartMs(targetId)
        val srcMs = if (localMs in 0L..clip.timelineDurationMs) {
            KeyframeEngine.mediaOffsetMs(clip.baseTransform(), clip.keyframes, localMs)
        } else null
        commitProject(recordUndo) { proj ->
            proj.copy(clips = proj.clips.map { if (it.id == targetId) SpeedCurves.apply(it, curve) else it })
        }
        if (srcMs != null) remapPlayheadToSource(targetId, srcMs)
    }

    fun updateSelectedPip(recordUndo: Boolean = true, transform: (PipLayer) -> PipLayer) {
        val id = (_selection.value as? SelectionTarget.Pip)?.layerId ?: return
        commitProject(recordUndo) { proj ->
            proj.copy(pipLayers = proj.pipLayers.map { if (it.id == id) transform(it) else it })
        }
    }

    /** Original picture + cutout params of the selected image, for the Background Eraser workspace. */
    fun selectedImageCutoutSource(): Pair<String, CutoutParams>? {
        val proj = _project.value
        val pip = (_selection.value as? SelectionTarget.Pip)?.let { s ->
            proj.pipLayers.firstOrNull { it.id == s.layerId }
        }
        if (pip != null) {
            if (pip.isVideo) return null
            return pip.cutout.originalUri.ifBlank { pip.uri } to pip.cutout
        }
        val clip = resolveEffectiveMainClip() ?: return null
        if (clip.type != ClipMediaType.IMAGE) return null
        return clip.cutout.originalUri.ifBlank { clip.uri } to clip.cutout
    }

    /** Applies the alpha mask erased in the Background Eraser workspace to the selected image. */
    fun applyEditedCutout(
        alpha: FloatArray, alphaW: Int, alphaH: Int, saveToGallery: Boolean = false
    ) {
        val (source, cutout) = selectedImageCutoutSource() ?: return
        val proj = _project.value
        val pip = (_selection.value as? SelectionTarget.Pip)?.let { s ->
            proj.pipLayers.firstOrNull { it.id == s.layerId }
        }
        val clip = if (pip == null) resolveEffectiveMainClip() else null
        processing("Applying mask…") {
            val file = withContext(Dispatchers.Default) {
                // Manual brush mask: no colour decontamination - the feathered
                // edge pixels are exactly what the user brushed, keep their colour.
                com.example.media.BackgroundRemover.applyAlphaToPng(
                    getApplication<Application>(), source, alpha, alphaW, alphaH,
                    decontaminate = false
                )
            }
            if (file == null) {
                _statusBanner.value = "Could not apply the mask"
                return@processing
            }
            val resultUri = android.net.Uri.fromFile(file).toString()
            val next = cutout.copy(
                mode = CutoutMode.SMART_SUBJECT, originalUri = source, resultUri = resultUri
            )
            if (pip != null) {
                commitProject { p ->
                    p.copy(pipLayers = p.pipLayers.map {
                        if (it.id == pip.id) it.copy(uri = resultUri, cutout = next) else it
                    })
                }
            } else if (clip != null) {
                commitProject { p ->
                    p.copy(clips = p.clips.map {
                        if (it.id == clip.id) it.copy(uri = resultUri, cutout = next) else it
                    })
                }
            }
            if (saveToGallery) {
                val bmp = withContext(Dispatchers.IO) {
                    android.graphics.BitmapFactory.decodeFile(file.path)
                }
                if (bmp != null) {
                    com.example.media.CanvasCapture.saveToGallery(getApplication<Application>(), bmp)
                    bmp.recycle()
                    _statusBanner.value = "Transparent PNG saved to Pictures/CutFlow"
                }
            } else {
                _statusBanner.value = "Background removed"
            }
        }
    }

    /** Puts the original picture back after background removal. */
    fun restoreBackgroundSelected() {
        val proj = _project.value
        val pip = (_selection.value as? SelectionTarget.Pip)?.let { s ->
            proj.pipLayers.firstOrNull { it.id == s.layerId }
        }
        if (pip != null) {
            val original = pip.cutout.originalUri
            if (original.isBlank()) return
            commitProject { p ->
                p.copy(pipLayers = p.pipLayers.map {
                    if (it.id == pip.id) it.copy(
                        uri = original,
                        cutout = it.cutout.copy(mode = CutoutMode.OFF, resultUri = "")
                    ) else it
                })
            }
            return
        }
        val clip = resolveEffectiveMainClip() ?: return
        val original = clip.cutout.originalUri
        if (original.isBlank()) return
        commitProject { p ->
            p.copy(clips = p.clips.map {
                if (it.id == clip.id) it.copy(
                    uri = original,
                    cutout = it.cutout.copy(mode = CutoutMode.OFF, resultUri = "")
                ) else it
            })
        }
    }

    /**
     * Mask edit from the on-screen handles / panel. Without keyframes it changes the mask; with keyframes the move /
     * turn / size / feather becomes a keyframe at the playhead, so the mask animates when the video plays.
     */
    fun updateSelectedMask(m: MaskParams, recordUndo: Boolean = false) {
        val ph = _playheadMs.value
        val sel = _selection.value
        if (sel is SelectionTarget.Pip) {
            commitProject(recordUndo) { proj ->
                proj.copy(pipLayers = proj.pipLayers.map { l ->
                    if (l.id != sel.layerId) l
                    else l.withMaskEdit(m, (ph - l.startTimeMs).coerceIn(0L, l.timelineDurationMs))
                })
            }
        } else {
            val targetId = resolveEffectiveMainClip()?.id ?: return
            commitProject(recordUndo) { proj ->
                val start = proj.mainClipStartMs(targetId)
                proj.copy(clips = proj.clips.map { c ->
                    if (c.id != targetId) c
                    else c.withMaskEdit(m, (ph - start).coerceIn(0L, c.timelineDurationMs))
                })
            }
        }
    }

    fun updateSelectedAudio(recordUndo: Boolean = true, transform: (AudioLayer) -> AudioLayer) {
        val id = (_selection.value as? SelectionTarget.Audio)?.layerId ?: return
        commitProject(recordUndo) { proj ->
            proj.copy(audioLayers = proj.audioLayers.map { if (it.id == id) transform(it) else it })
        }
    }

    fun updateSelectedText(recordUndo: Boolean = true, transform: (TextLayer) -> TextLayer) {
        val id = (_selection.value as? SelectionTarget.Text)?.layerId ?: return
        commitProject(recordUndo) { proj ->
            proj.copy(textLayers = proj.textLayers.map { if (it.id == id) transform(it) else it })
        }
    }

    /** Tracking tool state: analysing progress, and the last result message. */
    data class TextTrackingState(
        val running: Boolean = false,
        val progress: Float = 0f,
        val message: String? = null
    )

    private val _textTrackingState = MutableStateFlow(TextTrackingState())
    val textTrackingState: StateFlow<TextTrackingState> = _textTrackingState.asStateFlow()

    /**
     * Start Tracking: analyse the video under the selected text and store the object's
     * path on the layer, so the text moves with it in the preview and the export.
     * The text must start over the object (its centre is the tracked spot).
     */
    fun startTextTracking() {
        if (_textTrackingState.value.running) return
        val id = (_selection.value as? SelectionTarget.Text)?.layerId ?: return
        val project = _project.value
        val layer = project.textLayers.firstOrNull { it.id == id } ?: return
        pausePlayback()
        _textTrackingState.value = TextTrackingState(running = true, progress = 0f)
        viewModelScope.launch {
            val points = withContext(Dispatchers.IO) {
                runCatching {
                    com.example.media.TextTracker.track(
                        getApplication<Application>(), project, layer
                    ) { progress ->
                        _textTrackingState.value =
                            TextTrackingState(running = true, progress = progress)
                    }
                }.getOrNull()
            }
            if (points.isNullOrEmpty()) {
                _textTrackingState.value = TextTrackingState(
                    running = false,
                    message = "No video under this text to track in. " +
                        "Put the text over a video clip and try again."
                )
                return@launch
            }
            commitProject { proj ->
                proj.copy(textLayers = proj.textLayers.map {
                    if (it.id == id) it.copy(trackPoints = points) else it
                })
            }
            _textTrackingState.value = TextTrackingState(
                running = false, progress = 1f,
                message = "Tracking done — the text now moves with the object."
            )
            // Show it at once: play the text's span.
            previewAnimation(layer.startTimeMs, layer.endTimeMs)
        }
    }

    fun removeTextTracking() {
        val id = (_selection.value as? SelectionTarget.Text)?.layerId ?: return
        commitProject { proj ->
            proj.copy(textLayers = proj.textLayers.map {
                if (it.id == id) it.copy(trackPoints = emptyList()) else it
            })
        }
        _textTrackingState.value = TextTrackingState(message = "Tracking removed.")
    }

    fun updateSelectedSticker(recordUndo: Boolean = true, transform: (StickerLayer) -> StickerLayer) {
        val id = (_selection.value as? SelectionTarget.Sticker)?.layerId ?: return
        commitProject(recordUndo) { proj ->
            proj.copy(stickerLayers = proj.stickerLayers.map { if (it.id == id) transform(it) else it })
        }
    }

    fun swapMainClips(fromIndex: Int, toIndex: Int) {
        val clips = _project.value.clips
        if (fromIndex !in clips.indices || toIndex !in clips.indices || fromIndex == toIndex) return
        commitProject { proj ->
            val list = proj.clips.toMutableList()
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            proj.copy(clips = list)
        }
    }


    // --- Gesture undo boundary (drags on preview / timeline = one undo step) ---

    fun beginGesture() {
        gestureBase = _project.value
        gestureUndoRecorded = false
        gestureRedoBase = redoStack.toList()
    }

    fun endGesture() {
        val base = gestureBase
        // A gesture that ends exactly where it started (e.g. a clip dragged into
        // a collision and returned to its previous place) is NO change: drop
        // the undo step it pushed and restore the redo stack it cleared.
        if (base != null && gestureUndoRecorded && _project.value == base) {
            if (undoStack.lastOrNull() == base) undoStack.removeLast()
            redoStack.clear()
            redoStack.addAll(gestureRedoBase)
            syncHistoryFlags()
        }
        gestureBase = null
        gestureUndoRecorded = false
        gestureRedoBase = emptyList()
        flushSave()
    }

    // --- Transform controls (Delete / Edit / Flip / Resize & 3D) + Keyframes ---

    /** How far (in stage widths / heights) a layer may be moved from the centre: well past the canvas edge, in any direction. */
    private val OFFSET_LIMIT = 4f

    private fun LayerTransform.sanitized() = copy(
        offsetX = offsetX.coerceIn(-OFFSET_LIMIT, OFFSET_LIMIT),
        offsetY = offsetY.coerceIn(-OFFSET_LIMIT, OFFSET_LIMIT),
        scale = scale.coerceIn(ZoomRange.MIN, ZoomRange.MAX),
        rotationX = rotationX.coerceIn(-80f, 80f),
        rotationY = rotationY.coerceIn(-80f, 80f),
        opacity = opacity.coerceIn(0f, 1f),
        volume = if (volume < 0f) volume else volume.coerceIn(0f, 2f),
        speed = if (speed <= 0f) speed else speed.coerceIn(0.25f, 4f)
    )

    private fun overlayWindow(proj: EditorProject, target: SelectionTarget): LongRange? = when (target) {
        is SelectionTarget.MainClip -> proj.clips.firstOrNull { it.id == target.clipId }
            ?.let { c -> val st = proj.mainClipStartMs(c.id); st..(st + c.timelineDurationMs) }
        is SelectionTarget.Pip -> proj.pipLayers.firstOrNull { it.id == target.layerId }
            ?.let { it.startTimeMs..it.endTimeMs }
        is SelectionTarget.Text -> proj.textLayers.firstOrNull { it.id == target.layerId }
            ?.let { it.startTimeMs..it.endTimeMs }
        is SelectionTarget.Sticker -> proj.stickerLayers.firstOrNull { it.id == target.layerId }
            ?.let { it.startTimeMs..it.endTimeMs }
        is SelectionTarget.Audio -> proj.audioLayers.firstOrNull { it.id == target.layerId }
            ?.let { it.startTimeMs..it.endTimeMs }
        else -> null
    }

    /** Transform of an overlay at the current playhead (keyframes applied). */
    fun currentOverlayTransform(target: SelectionTarget): LayerTransform? {
        val proj = _project.value
        val ph = _playheadMs.value
        return when (target) {
            is SelectionTarget.MainClip -> proj.clips.firstOrNull { it.id == target.clipId }
                ?.let { it.resolvedTransform(ph - proj.mainClipStartMs(it.id)) }
            is SelectionTarget.Pip -> proj.pipLayers.firstOrNull { it.id == target.layerId }
                ?.let { it.resolvedTransform(ph - it.startTimeMs) }
            is SelectionTarget.Text -> proj.textLayers.firstOrNull { it.id == target.layerId }
                ?.let { it.resolvedTransform(ph - it.startTimeMs) }
            is SelectionTarget.Sticker -> proj.stickerLayers.firstOrNull { it.id == target.layerId }
                ?.let { it.resolvedTransform(ph - it.startTimeMs) }
            is SelectionTarget.Audio -> proj.audioLayers.firstOrNull { it.id == target.layerId }
                ?.let { it.resolvedTransform(ph - it.startTimeMs) }
            else -> null
        }
    }

    /**
     * Text box left / right handle: sets the box width (the text reflows into fewer / more lines
     * at the same font size) together with the centre shift that keeps the opposite edge put.
     * The layer scale is never touched by this.
     */
    fun setTextBoxWidth(target: SelectionTarget, widthDp: Float, transform: LayerTransform) {
        if (target !is SelectionTarget.Text) return
        val t = transform.sanitized()
        val ph = _playheadMs.value
        commitProject(false) { proj ->
            proj.copy(textLayers = proj.textLayers.map { l ->
                if (l.id != target.layerId) l else {
                    // 1dp steps: identical drag ticks commit nothing (no full-editor recompose).
                    val sized = l.copy(
                        boxWidthDp = kotlin.math.round(widthDp.coerceIn(36f, 720f)).toFloat()
                    )
                    val local = (ph - l.startTimeMs).coerceIn(0L, l.durationMs)
                    if (l.keyframes.isEmpty()) sized.withBase(t)
                    else sized.copy(keyframes = KeyframeEngine.upsert(l.keyframes, local, t))
                }
            })
        }
    }

    /**
     * Writes a new transform for an overlay. If the layer has keyframes the change is stored
     * as a keyframe at the playhead (auto-key); otherwise the static properties are updated.
     */
    fun updateLayerTransform(target: SelectionTarget, transform: LayerTransform, recordUndo: Boolean = false) {
        val t = transform.sanitized()
        val ph = _playheadMs.value
        commitProject(recordUndo) { proj ->
            when (target) {
                is SelectionTarget.MainClip -> proj.copy(clips = proj.clips.map { c ->
                    if (c.id != target.clipId) c else {
                        val local = (ph - proj.mainClipStartMs(c.id)).coerceIn(0L, c.timelineDurationMs)
                        if (c.keyframes.isEmpty()) c.withBase(t)
                        else c.copy(keyframes = KeyframeEngine.upsert(c.keyframes, local, t))
                    }
                })
                is SelectionTarget.Pip -> proj.copy(pipLayers = proj.pipLayers.map { l ->
                    if (l.id != target.layerId) l else {
                        val local = (ph - l.startTimeMs).coerceIn(0L, l.timelineDurationMs)
                        if (l.keyframes.isEmpty()) l.withBase(t)
                        else l.copy(keyframes = KeyframeEngine.upsert(l.keyframes, local, t))
                    }
                })
                is SelectionTarget.Text -> proj.copy(textLayers = proj.textLayers.map { l ->
                    if (l.id != target.layerId) l else {
                        val local = (ph - l.startTimeMs).coerceIn(0L, l.durationMs)
                        val moved = if (l.keyframes.isEmpty()) l.withBase(t)
                            else l.copy(keyframes = KeyframeEngine.upsert(l.keyframes, local, t))
                        // Dragging a tracked text shifts the whole track with it, so it
                        // keeps following the object from its new place beside it.
                        if (l.trackPoints.isEmpty()) moved else {
                            val now = l.resolvedTransform(local)
                            val dx = t.offsetX - now.offsetX
                            val dy = t.offsetY - now.offsetY
                            moved.copy(trackPoints = l.trackPoints.map { p ->
                                p.copy(offsetX = p.offsetX + dx, offsetY = p.offsetY + dy)
                            })
                        }
                    }
                })
                is SelectionTarget.Sticker -> proj.copy(stickerLayers = proj.stickerLayers.map { l ->
                    if (l.id != target.layerId) l else {
                        val local = (ph - l.startTimeMs).coerceIn(0L, l.durationMs)
                        if (l.keyframes.isEmpty()) l.withBase(t)
                        else l.copy(keyframes = KeyframeEngine.upsert(l.keyframes, local, t))
                    }
                })
                is SelectionTarget.Audio -> proj.copy(audioLayers = proj.audioLayers.map { l ->
                    if (l.id != target.layerId) l else {
                        val local = (ph - l.startTimeMs).coerceIn(0L, l.timelineDurationMs)
                        if (l.keyframes.isEmpty()) l.withBase(t)
                        else l.copy(keyframes = KeyframeEngine.upsert(l.keyframes, local, t))
                    }
                })
                else -> proj
            }
        }
    }

    /** Applies [change] to the selected overlay's transform at the playhead (used by Opacity / Rotate panels). */
    fun updateSelectedOverlayTransform(recordUndo: Boolean = false, change: (LayerTransform) -> LayerTransform) {
        val target = _selection.value
        val cur = currentOverlayTransform(target) ?: return
        updateLayerTransform(target, change(cur), recordUndo)
    }

    fun setOverlayFlip(target: SelectionTarget, flipH: Boolean, flipV: Boolean, recordUndo: Boolean = true) {
        commitProject(recordUndo) { proj ->
            when (target) {
                is SelectionTarget.MainClip -> proj.copy(clips = proj.clips.map {
                    if (it.id == target.clipId) it.copy(flipH = flipH, flipV = flipV) else it
                })
                is SelectionTarget.Pip -> proj.copy(pipLayers = proj.pipLayers.map {
                    if (it.id == target.layerId) it.copy(flipH = flipH, flipV = flipV) else it
                })
                is SelectionTarget.Text -> proj.copy(textLayers = proj.textLayers.map {
                    if (it.id == target.layerId) it.copy(flipH = flipH, flipV = flipV) else it
                })
                is SelectionTarget.Sticker -> proj.copy(stickerLayers = proj.stickerLayers.map {
                    if (it.id == target.layerId) it.copy(flipH = flipH, flipV = flipV) else it
                })
                else -> proj
            }
        }
    }

    /** Rotate panel: rotation is keyframe-aware, flips are static per layer. */
    fun setOverlayRotateFlip(target: SelectionTarget, rotationZ: Float, flipH: Boolean, flipV: Boolean) {
        val cur = currentOverlayTransform(target) ?: return
        setOverlayFlip(target, flipH, flipV, recordUndo = false)
        updateLayerTransform(target, cur.copy(rotationZ = rotationZ), recordUndo = false)
    }

    /**
     * "Fit / Fill" on the selected overlay (no panel, acts directly): Fit shows the whole picture as large as the
     * canvas allows, Fill covers the whole canvas. Proportions are kept; size, position and rotation are set
     * automatically (centred, upright). Each tap switches: Fit -> Fill, anything else -> Fit. One undo step.
     */
    fun toggleOverlayFitFill(layerId: String? = null) {
        val id = layerId ?: (_selection.value as? SelectionTarget.Pip)?.layerId ?: return
        val pip = _project.value.pipLayers.firstOrNull { it.id == id } ?: return
        val sel = SelectionTarget.Pip(pip.id, pip.isVideo)
        val canvas = _project.value.canvasSpec
        viewModelScope.launch {
            val ratio = overlayRatio(pip)
            // The layer may have been deleted / deselected while the file size was read.
            val live = _project.value.pipLayers.firstOrNull { it.id == pip.id } ?: return@launch
            val cur = currentOverlayTransform(sel) ?: return@launch
            val mode = OverlayFit.next(OverlayFit.currentMode(cur, canvas, ratio, live.cropRect))
            val scale = OverlayFit.scaleFor(mode, canvas, ratio, live.cropRect)
            updateLayerTransform(
                sel,
                cur.copy(offsetX = 0f, offsetY = 0f, scale = scale, rotationZ = 0f, rotationX = 0f, rotationY = 0f),
                recordUndo = true
            )
            _statusBanner.value = if (mode == OverlayFitMode.FILL) "Fill: picture covers the canvas" else "Fit: whole picture visible"
        }
    }

    private val overlayRatioCache = HashMap<String, Float>()

    private suspend fun overlayRatio(pip: PipLayer): Float {
        val key = pip.uri + "|" + pip.isVideo
        overlayRatioCache[key]?.let { return it }
        val r = withContext(Dispatchers.IO) {
            com.example.media.OverlayBox.sourceRatio(getApplication<Application>(), pip.uri, pip.isVideo)
        }
        overlayRatioCache[key] = r
        return r
    }

    /** What the selected overlay is in right now (Fit / Fill / free = null); drives the canvas Fit / Fill icon. */
    suspend fun selectedOverlayFitMode(layerId: String? = null): OverlayFitMode? {
        val id = layerId ?: (_selection.value as? SelectionTarget.Pip)?.layerId ?: return null
        val pip = _project.value.pipLayers.firstOrNull { it.id == id } ?: return null
        val sel = SelectionTarget.Pip(pip.id, pip.isVideo)
        val cur = currentOverlayTransform(sel) ?: return null
        return OverlayFit.currentMode(cur, _project.value.canvasSpec, overlayRatio(pip), pip.cropRect)
    }

    /** Mirrors the layer left <-> right (Flip handle). */
    fun flipLayerHorizontally(target: SelectionTarget) {
        val proj = _project.value
        val current = when (target) {
            is SelectionTarget.Pip -> proj.pipLayers.firstOrNull { it.id == target.layerId }?.let { it.flipH to it.flipV }
            is SelectionTarget.Text -> proj.textLayers.firstOrNull { it.id == target.layerId }?.let { it.flipH to it.flipV }
            is SelectionTarget.Sticker -> proj.stickerLayers.firstOrNull { it.id == target.layerId }?.let { it.flipH to it.flipV }
            else -> null
        } ?: return
        setOverlayFlip(target, !current.first, current.second)
    }

    /** Delete handle: removes the given overlay, regardless of what is currently selected. */
    fun deleteLayer(target: SelectionTarget) {
        if (target is SelectionTarget.None) return
        commitProject { EditorTimelineHelpers.deleteTarget(it, target) }
        if (_selection.value == target) _selection.value = SelectionTarget.None
        _activeTool.value = null
        _statusBanner.value = "Deleted"
    }

    /** Edit handle: select the layer and open the matching editing tool. */
    fun editLayer(target: SelectionTarget, tool: EditorTool) {
        _selection.value = target
        _activeTool.value = tool
        _adjustOnlyPanel.value = false
    }

    /** Adds a keyframe at the playhead, or removes the one that is already there (never two at one spot). */
    fun toggleKeyframeAtPlayhead(allowRemove: Boolean = true) {
        val target = _selection.value
        val ph = _playheadMs.value
        val window = overlayWindow(_project.value, target)
        if (window == null) {
            _statusBanner.value = "Select a layer first"
            return
        }
        if (ph !in window) {
            _statusBanner.value = "Move the playhead inside the layer to add a keyframe"
            return
        }
        val info = _project.value.overlayKeyframeInfo(target) ?: return
        val local = ph - window.first
        val existing = KeyframeEngine.keyframeAt(info.first, local)
        if (existing != null) {
            if (allowRemove) {
                removeKeyframe(existing.id)
                _statusBanner.value = "Keyframe removed"
            }
            return
        }
        val current = currentOverlayTransform(target) ?: return
        commitProject { proj ->
            when (target) {
                is SelectionTarget.MainClip -> proj.copy(clips = proj.clips.map {
                    if (it.id == target.clipId) it.copy(
                        keyframes = KeyframeEngine.upsert(it.keyframes, local, current) { k ->
                            !com.example.model.SpeedCurves.isCurveKeyframe(k)
                        }
                    ) else it
                })
                is SelectionTarget.Pip -> proj.copy(pipLayers = proj.pipLayers.map {
                    if (it.id == target.layerId) it.copy(keyframes = KeyframeEngine.upsert(it.keyframes, local, current)) else it
                })
                is SelectionTarget.Text -> proj.copy(textLayers = proj.textLayers.map {
                    if (it.id == target.layerId) it.copy(keyframes = KeyframeEngine.upsert(it.keyframes, local, current)) else it
                })
                is SelectionTarget.Sticker -> proj.copy(stickerLayers = proj.stickerLayers.map {
                    if (it.id == target.layerId) it.copy(keyframes = KeyframeEngine.upsert(it.keyframes, local, current)) else it
                })
                is SelectionTarget.Audio -> proj.copy(audioLayers = proj.audioLayers.map {
                    if (it.id == target.layerId) it.copy(keyframes = KeyframeEngine.upsert(it.keyframes, local, current)) else it
                })
                else -> proj
            }
        }
        _statusBanner.value = "Keyframe added"
    }

    fun removeKeyframe(keyframeId: String) {
        val target = _selection.value
        // When the last keyframe goes, keep the layer's current look so nothing jumps.
        val current = currentOverlayTransform(target)
        fun <T> prune(list: List<Keyframe>, last: (List<Keyframe>) -> T, rest: (List<Keyframe>) -> T): T {
            val next = list.filterNot { it.id == keyframeId }
            return if (next.isEmpty()) last(next) else rest(next)
        }
        commitProject { proj ->
            when (target) {
                is SelectionTarget.MainClip -> proj.copy(clips = proj.clips.map {
                    if (it.id != target.clipId) it else prune(it.keyframes,
                        { n -> (if (current != null) it.withBase(current) else it).copy(keyframes = n) },
                        { n -> it.copy(keyframes = n) })
                })
                is SelectionTarget.Pip -> proj.copy(pipLayers = proj.pipLayers.map {
                    if (it.id != target.layerId) it else prune(it.keyframes,
                        { n -> (if (current != null) it.withBase(current) else it).copy(keyframes = n) },
                        { n -> it.copy(keyframes = n) })
                })
                is SelectionTarget.Text -> proj.copy(textLayers = proj.textLayers.map {
                    if (it.id != target.layerId) it else prune(it.keyframes,
                        { n -> (if (current != null) it.withBase(current) else it).copy(keyframes = n) },
                        { n -> it.copy(keyframes = n) })
                })
                is SelectionTarget.Sticker -> proj.copy(stickerLayers = proj.stickerLayers.map {
                    if (it.id != target.layerId) it else prune(it.keyframes,
                        { n -> (if (current != null) it.withBase(current) else it).copy(keyframes = n) },
                        { n -> it.copy(keyframes = n) })
                })
                is SelectionTarget.Audio -> proj.copy(audioLayers = proj.audioLayers.map {
                    if (it.id != target.layerId) it else prune(it.keyframes,
                        { n -> (if (current != null) it.withBase(current) else it).copy(keyframes = n) },
                        { n -> it.copy(keyframes = n) })
                })
                else -> proj
            }
        }
    }

    // --- Timeline track ordering ---

    /**
     * Drags an overlay up / down in the overlay timeline: [pos] is the half-step position it was dropped on
     * (odd = that line, even = a NEW line at that gap, see [com.example.model.OverlayTracks.moveToPos]). The line is
     * the layer order, so the preview and the export follow. One undo step.
     */
    fun moveOverlayTrack(layerId: String, pos: Int) {
        commitProject(false) { proj ->
            val moved = com.example.model.OverlayTracks.moveToPos(proj.pipLayers, layerId, pos)
            if (moved == proj.pipLayers) proj else proj.copy(pipLayers = moved)
        }
    }

    /**
     * Drags an Audio / Text / Sticker / Effect item up / down: [rows] is the new line map computed by
     * [com.example.model.LaneTracks.moveToSlot]. Entries of items that no longer exist are dropped. One undo step.
     */
    fun setLaneRows(rows: Map<String, Int>) {
        commitProject(false) { proj ->
            val alive = HashSet<String>().apply {
                proj.clips.forEach { add(it.id) }
                proj.pipLayers.forEach { add(it.id) }
                proj.audioLayers.forEach { add(it.id) }
                proj.textLayers.forEach { add(it.id) }
                proj.stickerLayers.forEach { add(it.id) }
                proj.effectLayers.forEach { add(it.id) }
                proj.details.forEach { add(it.id) }
            }
            val clean = rows.filterKeys { it in alive }
            if (clean == proj.laneRows) proj else proj.copy(laneRows = clean)
        }
    }

    fun moveOverlayTime(target: SelectionTarget, newStartMs: Long) {
        val clamped = newStartMs.coerceAtLeast(0L)
        when (target) {
            is SelectionTarget.Pip -> commitProject(false) { proj ->
                val old = proj.pipLayers.firstOrNull { it.id == target.layerId }?.startTimeMs ?: clamped
                val delta = clamped - old
                proj.copy(
                    pipLayers = proj.pipLayers.map {
                        if (it.id == target.layerId) it.copy(startTimeMs = clamped) else it
                    },
                    // The overlay's own Effect-lane items move with it.
                    effectLayers = proj.effectLayers.map {
                        if (it.pipId == target.layerId) it.copy(startMs = it.startMs + delta, endMs = it.endMs + delta) else it
                    }
                )
            }
            is SelectionTarget.Audio -> commitProject(false) { proj ->
                proj.copy(audioLayers = proj.audioLayers.map {
                    if (it.id == target.layerId) it.copy(startTimeMs = clamped) else it
                })
            }
            is SelectionTarget.Text -> commitProject(false) { proj ->
                proj.copy(textLayers = proj.textLayers.map {
                    if (it.id == target.layerId) it.copy(startTimeMs = clamped) else it
                })
            }
            is SelectionTarget.Sticker -> commitProject(false) { proj ->
                proj.copy(stickerLayers = proj.stickerLayers.map {
                    if (it.id == target.layerId) it.copy(startTimeMs = clamped) else it
                })
            }
            else -> Unit
        }
    }

    /**
     * Trim handles of a main-track clip. Deltas are in TIMELINE ms (what the finger travelled);
     * they are converted to source ms with the clip speed so the clip edge follows the finger.
     */
    fun trimMainClipEdge(clipId: String, deltaStartMs: Long, deltaEndMs: Long) {
        commitProject(false) { proj ->
            proj.copy(clips = proj.clips.map { clip ->
                if (clip.id != clipId) return@map clip
                val isStill = clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame
                // With speed keyframes / a curve the speed differs along the clip: use the one at the dragged edge.
                val edgeLocalMs = if (deltaStartMs != 0L) 0L else clip.timelineDurationMs
                val stretch = if (isStill) 1f
                else clip.resolvedTransform(edgeLocalMs).speed.coerceIn(0.1f, 10f)
                val minRaw = kotlin.math.ceil(stretch.toDouble()).toLong().coerceAtLeast(1L)
                val newStart = (clip.trimStartMs + (deltaStartMs * stretch).toLong())
                    .coerceIn(0L, clip.trimEndMs - minRaw)
                val maxEnd = if (clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame) 60_000L else clip.sourceDurationMs
                val newEnd = (clip.trimEndMs + (deltaEndMs * stretch).toLong())
                    .coerceIn(newStart + minRaw, maxEnd.coerceAtLeast(newStart + minRaw))
                // Timeline properties (trim window, duration) and transform properties (scale / offset / rotation /
                // crop / keyframed look) are stored separately: ONLY the trim window is written here. Keyframes are
                // measured from the clip START, so a left-edge trim re-bases them; otherwise the keyframed zoom
                // would slide along the clip and the preview would visibly zoom while the handle is dragged.
                val startShiftMs = ((newStart - clip.trimStartMs) / stretch).toLong()
                clip.copy(
                    trimStartMs = newStart,
                    trimEndMs = newEnd,
                    keyframes = if (!isStill && newStart > clip.trimStartMs &&
                        KeyframeEngine.variesSpeed(clip.baseTransform(), clip.keyframes)
                    ) {
                        // Cut the ramp where the new in-point really is, so the rest keeps its own speed.
                        val cut = com.example.model.SpeedCurves.localTimelineForSourceMs(clip, newStart - clip.trimStartMs)
                        KeyframeEngine.split(clip.baseTransform(), clip.keyframes, cut).second
                    } else clip.keyframes.shiftedBy(startShiftMs)
                )
            })
        }
    }

    /** Press-and-hold drag of an effect bar: the window moves as a whole and keeps its length. */
    fun moveEffect(target: SelectionTarget, newStartMs: Long) {
        commitProject(false) { proj ->
            fun startWithin(r: EffectRange, min: Long, max: Long): Long =
                newStartMs.coerceIn(min, (max - (r.endMs - r.startMs)).coerceAtLeast(min))
            when (target) {
                is SelectionTarget.MainClip -> {
                    val fx = proj.mainEffects().firstOrNull { it.owner.id == target.clipId } ?: return@commitProject proj
                    if (fx.onClip) return@commitProject proj
                    val base = proj.mainClipStartMs(target.clipId)
                    val start = startWithin(fx.range, 0L, proj.mainTrackDurationMs)
                    proj.copy(clips = proj.clips.map {
                        if (it.id != target.clipId) it
                        else it.copy(effectOffsetMs = start - base, effectDurationMs = fx.range.endMs - fx.range.startMs)
                    })
                }
                is SelectionTarget.Pip -> proj.copy(pipLayers = proj.pipLayers.map {
                    if (it.id != target.layerId || it.effectOnClip) it else {
                        val r = it.effectRange()
                        val start = startWithin(r, it.startTimeMs, it.endTimeMs)
                        it.copy(effectOffsetMs = start - it.startTimeMs, effectDurationMs = r.endMs - r.startMs)
                    }
                })
                else -> proj
            }
        }
    }

    /** Handles / CLIP END / VIDEO END of an effect bar. Only the effect window changes. */
    fun trimEffect(target: SelectionTarget, deltaStartMs: Long, deltaEndMs: Long) {
        commitProject(false) { proj ->
            fun moved(r: EffectRange, min: Long, max: Long): EffectRange {
                val start = (r.startMs + deltaStartMs).coerceIn(min, (r.endMs - 1L).coerceAtLeast(min))
                val end = (r.endMs + deltaEndMs).coerceIn((start + 1L).coerceAtMost(max), max)
                return EffectRange(start, end)
            }
            when (target) {
                is SelectionTarget.MainClip -> {
                    val fx = proj.mainEffects().firstOrNull { it.owner.id == target.clipId } ?: return@commitProject proj
                    if (fx.onClip) return@commitProject proj // an effect on a clip always covers exactly that clip
                    val base = proj.mainClipStartMs(target.clipId)
                    val r = moved(fx.range, 0L, proj.mainTrackDurationMs)
                    proj.copy(clips = proj.clips.map {
                        if (it.id != target.clipId) it
                        else it.copy(effectOffsetMs = r.startMs - base, effectDurationMs = r.endMs - r.startMs)
                    })
                }
                is SelectionTarget.Pip -> proj.copy(pipLayers = proj.pipLayers.map {
                    if (it.id != target.layerId || it.effectOnClip) it else {
                        val r = moved(it.effectRange(), it.startTimeMs, it.endTimeMs)
                        it.copy(effectOffsetMs = r.startMs - it.startTimeMs, effectDurationMs = r.endMs - r.startMs)
                    }
                })
                else -> proj
            }
        }
    }

    /** Result of trimming one timeline item: new start time, source trim window, applied start shift. */
    private data class TrimResult(val startMs: Long, val trimStartMs: Long, val trimEndMs: Long, val shiftMs: Long)

    private fun trimMedia(
        startMs: Long, trimStartMs: Long, trimEndMs: Long, maxEndMs: Long,
        stretch: Float, dStart: Long, dEnd: Long
    ): TrimResult {
        val minRaw = kotlin.math.ceil(stretch.toDouble()).toLong().coerceAtLeast(1L)
        // Left handle: start time and source in-point move together; never before t=0 or source start.
        val rawMin = maxOf(-trimStartMs, -(startMs * stretch).toLong())
        val rawMax = (trimEndMs - minRaw - trimStartMs).coerceAtLeast(rawMin)
        val raw = (dStart * stretch).toLong().coerceIn(rawMin, rawMax)
        val newTrimStart = trimStartMs + raw
        val shift = (raw / stretch).toLong()
        val newStart = (startMs + shift).coerceAtLeast(0L)
        // Right handle: only the out-point moves.
        val newTrimEnd = (trimEndMs + (dEnd * stretch).toLong())
            .coerceIn(newTrimStart + minRaw, maxEndMs.coerceAtLeast(newTrimStart + minRaw))
        return TrimResult(newStart, newTrimStart, newTrimEnd, shift)
    }

    private fun List<Keyframe>.shiftedBy(shiftMs: Long): List<Keyframe> =
        if (shiftMs == 0L) this else map { it.copy(timeMs = (it.timeMs - shiftMs).coerceAtLeast(0L)) }

    /**
     * Trim handles of PIP / Audio / Text / Sticker items. Deltas are TIMELINE ms:
     * [deltaStartMs] moves the left edge, [deltaEndMs] the right edge.
     */
    fun trimOverlayEdge(target: SelectionTarget, deltaStartMs: Long, deltaEndMs: Long) {
        commitProject(false) { proj ->
            when (target) {
                is SelectionTarget.Pip -> proj.copy(pipLayers = proj.pipLayers.map { l ->
                    if (l.id != target.layerId) return@map l
                    val stretch = if (l.isVideo) l.speed.coerceIn(0.25f, 4.0f) else 1f
                    val maxEnd = if (l.isVideo) l.sourceDurationMs else 60_000L
                    val r = trimMedia(l.startTimeMs, l.trimStartMs, l.trimEndMs, maxEnd, stretch, deltaStartMs, deltaEndMs)
                    l.copy(
                        startTimeMs = r.startMs, trimStartMs = r.trimStartMs, trimEndMs = r.trimEndMs,
                        // Overlays never repeat their media any more: the old loop length is cleared.
                        keyframes = l.keyframes.shiftedBy(r.shiftMs)
                    )
                })
                is SelectionTarget.Audio -> proj.copy(audioLayers = proj.audioLayers.map { l ->
                    if (l.id != target.layerId) return@map l
                    val r = trimMedia(
                        l.startTimeMs, l.trimStartMs, l.trimEndMs, l.sourceDurationMs,
                        l.speed.coerceIn(0.25f, 4.0f), deltaStartMs, deltaEndMs
                    )
                    l.copy(
                        startTimeMs = r.startMs, trimStartMs = r.trimStartMs, trimEndMs = r.trimEndMs,
                        keyframes = l.keyframes.shiftedBy(r.shiftMs)
                    )
                })
                is SelectionTarget.Text -> proj.copy(textLayers = proj.textLayers.map { l ->
                    if (l.id != target.layerId) return@map l
                    val (start, dur, shift) = trimSpan(l.startTimeMs, l.durationMs, deltaStartMs, deltaEndMs)
                    l.copy(startTimeMs = start, durationMs = dur, keyframes = l.keyframes.shiftedBy(shift))
                })
                is SelectionTarget.Sticker -> proj.copy(stickerLayers = proj.stickerLayers.map { l ->
                    if (l.id != target.layerId) return@map l
                    val (start, dur, shift) = trimSpan(l.startTimeMs, l.durationMs, deltaStartMs, deltaEndMs)
                    l.copy(startTimeMs = start, durationMs = dur, keyframes = l.keyframes.shiftedBy(shift))
                })
                else -> proj
            }
        }
    }

    /** Trim for items that are a plain time span (text / sticker). Returns start, duration, start shift. */
    private fun trimSpan(startMs: Long, durationMs: Long, dStart: Long, dEnd: Long): Triple<Long, Long, Long> {
        val minDur = 1L
        val shift = dStart.coerceIn(-startMs, (durationMs - minDur).coerceAtLeast(-startMs))
        val newStart = startMs + shift
        val newDur = (durationMs - shift + dEnd).coerceIn(minDur, 600_000L)
        return Triple(newStart, newDur, shift)
    }

    /** "Apply to all clips" of the Filters panel: the Filter item covers the whole main video. */
    fun applyFilterToAll(filter: FilterPreset, intensity: Float) {
        if (filter == FilterPreset.NONE) return
        if (lookLayer(_editingLookId.value) == null) setLookFilter(filter, intensity)
        stretchLookToWholeVideo(LookKind.FILTER)
    }

    private val _adjustBusy = MutableStateFlow(false)
    /** True while Auto Adjust is looking at the picture (the panel shows a progress indicator). */
    val adjustBusy: StateFlow<Boolean> = _adjustBusy.asStateFlow()

    /** Auto: analyses the selected clip / overlay, stores what it found and switches Auto on at 100 %. */
    fun runAutoAdjust() {
        if (_adjustBusy.value) return
        val sel = _selection.value
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _adjustBusy.value = true
            try {
                if (sel is SelectionTarget.Pip) {
                    val pip = _project.value.pipLayers.firstOrNull { it.id == sel.layerId } ?: return@launch
                    val found = withContext(Dispatchers.IO) {
                        com.example.media.AdjustAnalyzer.analyze(ctx, pip.uri, pip.isVideo, pip.trimStartMs, pip.trimEndMs)
                    }
                    if (found == null) { _statusBanner.value = "Auto could not read this picture"; return@launch }
                    beginGesture()
                    setLookAdjust((lookLayer(_editingLookId.value)?.adjust ?: AdjustParams()).withAuto(found))
                    endGesture()
                } else {
                    val clip = resolveEffectiveMainClip() ?: return@launch
                    val found = withContext(Dispatchers.IO) {
                        com.example.media.AdjustAnalyzer.analyze(
                            ctx, clip.activeUri, clip.type == ClipMediaType.VIDEO && !clip.isFreezeFrame,
                            clip.trimStartMs, clip.trimEndMs
                        )
                    }
                    if (found == null) { _statusBanner.value = "Auto could not read this picture"; return@launch }
                    beginGesture()
                    setLookAdjust((lookLayer(_editingLookId.value)?.adjust ?: AdjustParams()).withAuto(found))
                    endGesture()
                }
            } finally {
                _adjustBusy.value = false
            }
        }
    }

    /** "Apply to all clips" of the Adjust panel: the Adjust item covers the whole main video. */
    fun applyAdjustToAll(adjust: AdjustParams) {
        if (lookLayer(_editingLookId.value) == null) setLookAdjust(adjust)
        stretchLookToWholeVideo(LookKind.ADJUST)
    }

    fun resolveEffectiveTarget(): SelectionTarget? {
        val current = _selection.value
        if (current !is SelectionTarget.None) return current
        val active = EditorTimelineHelpers.findActiveClipAt(_project.value.clips, _playheadMs.value)?.clip
            ?: return null
        return SelectionTarget.MainClip(active.id, active.type == ClipMediaType.VIDEO)
    }

    fun resolveEffectiveMainClip(): MediaClip? {
        val sel = _selection.value
        if (sel is SelectionTarget.MainClip) {
            return _project.value.clips.firstOrNull { it.id == sel.clipId }
        }
        val tid = transitionClipId
        if (tid != null && _activeTool.value == EditorTool.TRANSITION) {
            _project.value.clips.firstOrNull { it.id == tid }?.let { return it }
        }
        return EditorTimelineHelpers.findActiveClipAt(_project.value.clips, _playheadMs.value)?.clip
    }

    // --- Template mode (a project made from an online template) ---

    private val _templateSlot = MutableStateFlow(0)
    /** Index of the selected template slot: main clips first, then overlays (same order as the clip picker). */
    val templateSlot: StateFlow<Int> = _templateSlot.asStateFlow()

    /** Start of a slot on the timeline: main clips run one after another, overlays carry their own start. */
    fun templateSlotStartMs(p: EditorProject, index: Int): Long =
        if (index < p.clips.size) p.clips.take(index).sumOf { it.timelineDurationMs }
        else p.pipLayers.getOrNull(index - p.clips.size)?.startTimeMs ?: 0L

    /** True when the template's creator Disabled this slot: it can't be replaced, trimmed, adjusted or muted. */
    fun templateSlotLocked(p: EditorProject, index: Int): Boolean =
        if (index < p.clips.size) p.clips.getOrNull(index)?.templateLocked == true
        else p.pipLayers.getOrNull(index - p.clips.size)?.templateLocked == true

    fun templateSelectSlot(index: Int) {
        val p = _project.value
        val total = p.clips.size + p.pipLayers.size
        if (total == 0) return
        val i = index.coerceIn(0, total - 1)
        _templateSlot.value = i
        pausePlayback()
        seekTo(templateSlotStartMs(p, i))
    }

    /**
     * Replaces the media of one slot. The slot keeps its place and its length on the timeline (the template's
     * music, overlays and text are timed against it): a long video uses its first part, a short one is slowed
     * to fill the slot, a photo lasts as long as the slot. Effects, filters, transitions etc. stay.
     */
    fun templateReplaceSlot(index: Int, uri: Uri, isVideo: Boolean) {
        if (templateSlotLocked(_project.value, index)) return
        processing("Importing clip…") {
            val ctx = getApplication<Application>()
            val info = MediaUtils.inspectMedia(ctx, uri, isVideo)
            val p0 = _project.value
            if (index < p0.clips.size) {
                val slot = p0.clips[index]
                val base = if (slot.templateSpeed > 0f) slot.templateSpeed else slot.speed
                val target = slot.timelineDurationMs
                val fit = com.example.templates.TemplateFit.fit(
                    isVideo, info.durationMs, (target * base).toLong().coerceAtLeast(1L), base, target,
                    slot.keyframes.isNotEmpty(), 1L
                )
                val thumbs = MediaUtils.extractFilmstripThumbnails(ctx, slot.id, uri.toString(), isVideo, 0L, fit.trimEndMs, 6)
                commitProject { proj ->
                    com.example.templates.TemplateRecipe.reanchor(proj.copy(clips = proj.clips.mapIndexed { i, c ->
                        if (i != index) c else c.copy(
                            uri = uri.toString(),
                            type = if (isVideo) ClipMediaType.VIDEO else ClipMediaType.IMAGE,
                            title = info.title,
                            sourceDurationMs = fit.sourceMs,
                            trimStartMs = 0L,
                            trimEndMs = fit.trimEndMs,
                            speed = fit.speed,
                            templateSpeed = base,
                            isReversed = false, reversedUri = null, originalUri = null, reverseSrcStartMs = 0L, reverseSrcEndMs = 0L, isFreezeFrame = false,
                            thumbnailUris = thumbs,
                            sourceWidth = info.width, sourceHeight = info.height, sourceFps = info.frameRate,
                            proxyUri = if (isVideo) com.example.media.ProxyMediaManager.existingProxy(ctx, uri.toString()) else null
                        )
                    }))
                }
            } else {
                val j = index - p0.clips.size
                val slot = p0.pipLayers.getOrNull(j) ?: return@processing
                val base = if (slot.templateSpeed > 0f) slot.templateSpeed else slot.speed
                val target = slot.timelineDurationMs
                val fit = com.example.templates.TemplateFit.fit(
                    isVideo, info.durationMs, (target * base).toLong().coerceAtLeast(1L), base, target,
                    slot.keyframes.isNotEmpty(), 1L
                )
                commitProject { proj ->
                    proj.copy(pipLayers = proj.pipLayers.mapIndexed { k, l ->
                        if (k != j) l else l.copy(
                            uri = uri.toString(), isVideo = isVideo, title = info.title,
                            sourceDurationMs = fit.sourceMs, trimStartMs = 0L, trimEndMs = fit.trimEndMs,
                            speed = fit.speed, templateSpeed = base, sourceFps = info.frameRate,
                            proxyUri = if (isVideo) com.example.media.ProxyMediaManager.existingProxy(ctx, uri.toString()) else null
                        )
                    })
                }
            }
            if (isVideo) scheduleProxy(uri.toString(), info)
            templateSelectSlot(index)
        }
    }

    /** Moves the slot's window inside its (longer) source video: which part of the clip the template shows. */
    fun templateTrimSlot(index: Int, startMs: Long) {
        if (templateSlotLocked(_project.value, index)) return
        commitProject { p ->
            if (index < p.clips.size) {
                p.copy(clips = p.clips.mapIndexed { i, c ->
                    if (i != index || c.type != ClipMediaType.VIDEO) c else {
                        val span = c.trimEndMs - c.trimStartMs
                        val s = startMs.coerceIn(0L, (c.sourceDurationMs - span).coerceAtLeast(0L))
                        c.copy(trimStartMs = s, trimEndMs = s + span)
                    }
                })
            } else {
                val j = index - p.clips.size
                p.copy(pipLayers = p.pipLayers.mapIndexed { k, l ->
                    if (k != j || !l.isVideo) l else {
                        val span = l.trimEndMs - l.trimStartMs
                        val s = startMs.coerceIn(0L, (l.sourceDurationMs - span).coerceAtLeast(0L))
                        l.copy(trimStartMs = s, trimEndMs = s + span)
                    }
                })
            }
        }
    }

    /** Called when the user lets go of the trim slider: refreshes the slot's thumbnail for the new window. */
    fun templateRefreshSlotThumbs(index: Int) {
        val c = _project.value.clips.getOrNull(index) ?: return
        if (c.templateLocked) return
        if (c.type != ClipMediaType.VIDEO) return
        viewModelScope.launch {
            val thumbs = MediaUtils.extractFilmstripThumbnails(
                getApplication<Application>(), c.id, c.uri, true, c.trimStartMs, c.trimEndMs, 6
            )
            commitProject(recordUndo = false) { p ->
                p.copy(clips = p.clips.map { if (it.id == c.id) it.copy(thumbnailUris = thumbs) else it })
            }
        }
    }

    /** Zoom / position of the media inside its slot (the slot's frame itself never changes). */
    fun templateAdjustSlot(index: Int, scale: Float, offsetX: Float, offsetY: Float) {
        if (templateSlotLocked(_project.value, index)) return
        commitProject(recordUndo = false) { p ->
            if (index < p.clips.size) {
                p.copy(clips = p.clips.mapIndexed { i, c ->
                    if (i == index) c.copy(scale = scale, offsetX = offsetX, offsetY = offsetY) else c
                })
            } else {
                val j = index - p.clips.size
                p.copy(pipLayers = p.pipLayers.mapIndexed { k, l ->
                    if (k == j) l.copy(scale = scale, offsetX = offsetX, offsetY = offsetY) else l
                })
            }
        }
    }

    // --- Template music: the original music of the template plays automatically; the user may swap it ---

    /** True when this template project has its original music file (so "Original music" can be restored). */
    fun templateHasOriginalMusic(): Boolean =
        com.example.templates.TemplateMusic.file(getApplication(), _project.value.id).exists()

    /** Volume of the template's music (all its audio layers move together). */
    fun templateSetMusicVolume(volume: Float) {
        commitProject(recordUndo = false) { p ->
            p.copy(audioLayers = p.audioLayers.map { it.copy(volume = volume, isMuted = volume <= 0.001f) })
        }
    }

    /** Replaces the template's music with the user's own audio file. It starts at 0 and never runs past the video. */
    fun templateUseOwnMusic(uri: Uri) {
        // Instant, like adding Sounds: header probe only, then the music is in place and
        // playing from its original uri; its waveform is read in the background.
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val probe = MediaUtils.probeAudio(ctx, uri)
            if (!probe.hasAudio || probe.durationMs <= 0L) {
                _statusBanner.value = "This file has no playable audio"
                return@launch
            }
            val limit = _project.value.playheadLimitMs.coerceAtLeast(1L)
            val end = minOf(probe.durationMs, limit)
            val layer = AudioLayer(
                uri = uri.toString(), title = probe.title, startTimeMs = 0L,
                sourceDurationMs = probe.durationMs, trimStartMs = 0L, trimEndMs = end
            )
            commitProject(recordUndo = false) { it.copy(audioLayers = listOf(layer)) }
            seekTo(0L)
            _statusBanner.value = "Your music is added"
            MediaUtils.warmWaveformInBackground(ctx, uri)
        }
    }

    /** Puts the template's original music back (the sound of the template's exported video). */
    fun templateUseOriginalMusic() {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val layer = com.example.templates.TemplateMusic.layerFrom(
                ctx, com.example.templates.TemplateMusic.file(ctx, _project.value.id)
            )
            if (layer == null) {
                _statusBanner.value = "The original music is not available"
                return@launch
            }
            commitProject(recordUndo = false) { it.copy(audioLayers = listOf(layer)) }
            seekTo(0L)
            _statusBanner.value = "Original music restored"
        }
    }

    fun templateSetSlotVolume(index: Int, volume: Float) {
        if (templateSlotLocked(_project.value, index)) return
        commitProject(recordUndo = false) { p ->
            if (index < p.clips.size) {
                p.copy(clips = p.clips.mapIndexed { i, c ->
                    if (i == index) c.copy(volume = volume, isMuted = volume <= 0.001f) else c
                })
            } else {
                val j = index - p.clips.size
                p.copy(pipLayers = p.pipLayers.mapIndexed { k, l ->
                    if (k == j) l.copy(volume = volume, isMuted = volume <= 0.001f) else l
                })
            }
        }
    }

    // --- Export via Media3 Transformer ---

    /** Combinations this device's encoder really supports (automatic default + step-downs). */
    private var exportCombinations: List<ExportCombination> = emptyList()
    /** What the last device check was run against; a different canvas needs a fresh check. */
    private var exportCheckedSignature: String? = null
    private var exportCheckJob: Job? = null
    private var exportCheckId = 0
    /** True once the person picks a resolution / frame rate by hand (there is no Auto
     *  option; before any pick the best combination this device supports is simply
     *  the initial selection). A pick is exported exactly as picked, even beyond the
     *  device's encoder capability. */
    private var exportManuallySelected = false
    /** Export was tapped while the initial selection was still being checked: start as
     *  soon as it is known, instead of making the person tap again. */
    private var exportPendingAfterCheck = false

    /** What the device check was run against: the canvas (the options themselves are
     *  always all shown; only the initial selection depends on the device). */
    private fun exportSignature(project: EditorProject): String =
        "${project.canvasSpec.width}x${project.canvasSpec.height}"

    fun showExportDialog() {
        pausePlayback()
        val snapshot = _project.value
        _exportState.value = _exportState.value.copy(
            isDialogVisible = true,
            error = null,
            exportedUri = null,
            exportedPath = null,
            notice = null,
            hasClips = snapshot.clips.isNotEmpty(),
            availableResolutions = ExportResolution.entries,
            availableFps = ExportFps.entries
        ).withCombination(
            exportCombination(snapshot.canvasSpec, _exportState.value.resolution, _exportState.value.fps)
        )
        checkExportOptions()
    }

    /**
     * Long-press on the Export preview: FIRST the Precut range picker opens, so
     * the part of the video to analyse can be chosen by dragging either side
     * (at most one minute, so analysis stays fast). Confirming analyses only
     * that part and permanently sets the best-quality frame found as the cover;
     * every further long-press excludes the moments already chosen, so each one
     * sets a NEW best cover. Without a long-press nothing is analysed: the
     * first clip's first frame simply shows for display.
     */
    fun analyseCoverOnLongPress() {
        if (_project.value.clips.isEmpty() || _exportState.value.isAnalysingCover ||
            _exportState.value.isExporting
        ) return
        _exportState.value = _exportState.value.copy(coverPrecutVisible = true, error = null)
    }

    fun cancelCoverPrecut() {
        _exportState.value = _exportState.value.copy(coverPrecutVisible = false)
    }

    /** Precut confirmed: analyse only [rangeStartMs, rangeEndMs] (max one minute). */
    fun analyseCoverRange(rangeStartMs: Long, rangeEndMs: Long) {
        val snapshot = _project.value
        if (snapshot.clips.isEmpty() || _exportState.value.isAnalysingCover ||
            _exportState.value.isExporting
        ) return
        _exportState.value = _exportState.value.copy(
            coverPrecutVisible = false,
            isAnalysingCover = true, analysingFrame = null, error = null
        )
        viewModelScope.launch {
            val result = com.example.media.CoverAnalyzer.analyse(
                getApplication<Application>(), snapshot, rangeStartMs, rangeEndMs
            ) { frame ->
                // The frames being analysed, changing as fast as analysis runs.
                _exportState.value = _exportState.value.copy(analysingFrame = frame)
            }
            _exportState.value = _exportState.value.copy(
                isAnalysingCover = false, analysingFrame = null
            )
            if (result == null) {
                _exportState.value = _exportState.value.copy(
                    error = "Could not analyse a cover from this part."
                )
                return@launch
            }
            val current = _project.value
            if (current.id != snapshot.id) return@launch
            val moments = if (result.restartedCycle) listOf(result.momentKey)
            else (current.coverMomentKeys + result.momentKey).distinct()
            commitProject(recordUndo = false) {
                it.copy(
                    coverUri = result.coverUri.toString(),
                    coverLocked = true,
                    coverMomentKeys = moments
                )
            }
        }
    }

    fun dismissExportDialog() {
        if (_exportState.value.isExporting) {
            exportEngine.cancelExport()
        }
        exportCheckJob?.cancel()
        exportPendingAfterCheck = false
        _exportState.value = _exportState.value.copy(
            isDialogVisible = false,
            isExporting = false,
            isCheckingOptions = false
        )
    }

    /**
     * Checks THIS DEVICE's encoder for the initial selection only (there is no Auto
     * option). Every resolution and frame-rate option stays visible the whole time,
     * whatever the source video is and whatever the device supports.
     */
    private fun checkExportOptions() {
        val snapshot = _project.value
        val checkId = ++exportCheckId
        exportCheckJob?.cancel()
        _exportState.value = _exportState.value.copy(
            isCheckingOptions = true,
            hasClips = snapshot.clips.isNotEmpty(),
            availableResolutions = ExportResolution.entries,
            availableFps = ExportFps.entries
        )
        exportCheckJob = viewModelScope.launch {
            val combinations = withContext(Dispatchers.IO) {
                ExportCapability.supportedCombinations(snapshot.canvasSpec)
            }
            if (checkId != exportCheckId) return@launch
            exportCombinations = combinations
            exportCheckedSignature = exportSignature(snapshot)
            val current = _exportState.value
            val chosen = when {
                // A manual pick is honoured exactly, even beyond this device.
                exportManuallySelected -> exportCombination(
                    snapshot.canvasSpec, current.resolution, current.fps
                )
                else -> autoExportCombination(combinations)
                    ?: exportCombination(snapshot.canvasSpec, current.resolution, current.fps)
            }
            _exportState.value = current.copy(
                isCheckingOptions = false,
                hasClips = snapshot.clips.isNotEmpty(),
                error = if (snapshot.clips.isEmpty())
                    "Add at least one video or photo clip before exporting." else null
            ).withCombination(chosen)
            if (exportPendingAfterCheck) {
                exportPendingAfterCheck = false
                if (snapshot.clips.isNotEmpty()) startExportNow()
            }
        }
    }

    /** This state showing [combination] as the selection. All options stay available. */
    private fun ExportUiState.withCombination(
        combination: ExportCombination
    ): ExportUiState = copy(
        resolution = combination.resolution,
        fps = combination.fps,
        availableResolutions = ExportResolution.entries,
        availableFps = ExportFps.entries,
        outputWidth = combination.width,
        outputHeight = combination.height
    )

    /**
     * A manual resolution / frame-rate pick: taken exactly as picked. The other axis
     * is never adapted and the pick is never stepped down to what the device or the
     * source supports — exporting beyond the device's capability is allowed.
     */
    fun setExportConfig(resolution: ExportResolution, fps: ExportFps) {
        exportManuallySelected = true
        val combination = exportCombination(_project.value.canvasSpec, resolution, fps)
        _exportState.value = _exportState.value.copy(error = null)
            .withCombination(combination)
    }

    /** The editor top bar's resolution chip: cycles through ALL resolutions. */
    fun cycleExportResolution() {
        if (exportCheckedSignature != exportSignature(_project.value)) {
            // Nothing checked yet: open Export, which runs the initial device check.
            showExportDialog()
            return
        }
        val all = ExportResolution.entries
        val next = all[(all.indexOf(_exportState.value.resolution) + 1) % all.size]
        setExportConfig(next, _exportState.value.fps)
    }

    /** Size / density of the live preview stage, so Export can reproduce overlay proportions exactly. */
    @Volatile private var previewStage: PreviewStageInfo = PreviewStageInfo.DEFAULT

    fun setPreviewStage(widthPx: Int, heightPx: Int, density: Float, fontScale: Float) {
        if (widthPx > 0 && heightPx > 0 && density > 0f) {
            previewStage = PreviewStageInfo(widthPx.toFloat(), heightPx.toFloat(), density, fontScale)
        }
    }

    fun startExport() {
        // The shader code of downloaded effects must be on the device before the file is rendered.
        viewModelScope.launch {
            val refs = customEffectRefs(_project.value)
            if (refs.any { !com.example.model.CustomEffects.has(it) }) {
                withContext(Dispatchers.IO) { com.example.catalog.CatalogStore.get(getApplication<Application>()).ensureCustomEffects(refs) }
            }
            startExportNow()
        }
    }

    private fun startExportNow() {
        val state = _exportState.value
        val snapshot = _project.value
        if (snapshot.clips.isEmpty()) {
            _exportState.value = state.copy(
                isExporting = false, hasClips = false,
                error = "Add at least one video or photo clip before exporting."
            )
            return
        }
        // A pick exports exactly as picked, even beyond this device's encoder
        // capability — no approval check. Only the untouched initial selection waits
        // for the device check that decides it (then exports by itself).
        if (!exportManuallySelected &&
            (state.isCheckingOptions || exportCheckedSignature != exportSignature(snapshot))
        ) {
            exportPendingAfterCheck = true
            _exportState.value = state.copy(isExporting = false, error = null)
            checkExportOptions()
            return
        }
        _exportState.value = state.copy(isExporting = true, progress = 0, error = null, notice = null, exportedUri = null, exportedProject = null)
        exportEngine.startExport(
            project = snapshot,
            resolution = state.resolution,
            fps = state.fps,
            stage = previewStage,
            onProgress = { pct ->
                _exportState.value = _exportState.value.copy(progress = pct)
            },
            onNotice = { msg -> _exportState.value = _exportState.value.copy(notice = msg) },
            onCompleted = { uri, path ->
                _exportState.value = _exportState.value.copy(
                    isExporting = false,
                    progress = 100,
                    exportedUri = uri.toString(),
                    exportedPath = path,
                    exportedProject = snapshot
                )
            },
            onError = { err ->
                _exportState.value = _exportState.value.copy(
                    isExporting = false,
                    error = err
                )
            }
        )
    }

    override fun onCleared() {
        super.onCleared()
        pausePlayback()
        exportEngine.cancelExport()
        runCatching { voiceRecorder?.release() }
    }
}
