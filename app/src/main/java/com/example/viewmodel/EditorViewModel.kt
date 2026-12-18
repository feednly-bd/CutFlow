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

data class ExportUiState(
    val isDialogVisible: Boolean = false,
    val isExporting: Boolean = false,
    val progress: Int = 0,
    val resolution: ExportResolution = ExportResolution.FHD_1080P,
    val fps: ExportFps = ExportFps.FPS_30,
    val exportedUri: String? = null,
    val exportedPath: String? = null,
    /** The project exactly as it was rendered: publishing a template uses THIS, so recipe and video always match. */
    val exportedProject: EditorProject? = null,
    /** Informational (not an error): e.g. the export was made at a smaller size on this device. */
    val notice: String? = null,
    val error: String? = null
)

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

    init { watchCustomEffects() }

    private val _selection = MutableStateFlow<SelectionTarget>(SelectionTarget.None)
    val selection: StateFlow<SelectionTarget> = _selection.asStateFlow()

    private val _activeTool = MutableStateFlow<EditorTool?>(null)
    val activeTool: StateFlow<EditorTool?> = _activeTool.asStateFlow()

    private val _playheadMs = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadMs.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isFullscreenPreview = MutableStateFlow(false)
    val isFullscreenPreview: StateFlow<Boolean> = _isFullscreenPreview.asStateFlow()

    private val _compareOriginal = MutableStateFlow(false)
    val compareOriginal: StateFlow<Boolean> = _compareOriginal.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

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

    private var playbackJob: Job? = null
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
            repository.saveProject(fixed)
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
                val (loaded, missing) = withContext(Dispatchers.IO) {
                    com.example.media.MediaAccess.relink(getApplication<Application>(), stored)
                }
                _missingMedia.value = missing
                if (loaded != stored) repository.saveProject(loaded)
                _project.value = loaded
                undoStack.clear()
                redoStack.clear()
                syncHistoryFlags()
                ensureProxiesForLoadedProject(loaded)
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
            if (base != null) {
                gestureBase = null
                if (undoStack.size >= 30) undoStack.removeFirst()
                undoStack.addLast(base)
                redoStack.clear()
                syncHistoryFlags()
            }
        }
        _project.value = next
        clampPlayhead()
        viewModelScope.launch { repository.saveProject(next) }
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

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_project.value)
        _project.value = prev
        clampPlayhead()
        syncHistoryFlags()
        viewModelScope.launch { repository.saveProject(prev) }
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_project.value)
        _project.value = next
        clampPlayhead()
        syncHistoryFlags()
        viewModelScope.launch { repository.saveProject(next) }
    }

    fun selectTarget(target: SelectionTarget) {
        _selection.value = target
        _selectedEffectId.value = null
        _activeTool.value = null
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

    /** True while the Stickers panel shows the controls of the selected Detail. */
    private val _detailPanel = MutableStateFlow(false)
    val detailPanel: StateFlow<Boolean> = _detailPanel.asStateFlow()

    /** Detail button: a NEW Detail is added at the playhead as its own timeline item (existing ones stay). */
    fun addDetail() {
        val total = _project.value.mainTrackDurationMs
        val start = _playheadMs.value.coerceIn(0L, (total - MIN_EFFECT_MS).coerceAtLeast(0L))
        val end = (start + 3000L).coerceAtMost(total)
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
        if (at - r.startMs < MIN_EFFECT_MS || r.endMs - at < MIN_EFFECT_MS) {
            _statusBanner.value = "Move the playhead inside the Detail to split"
            return
        }
        val left = d.copy(startMs = r.startMs, endMs = at)
        val right = d.copy(id = java.util.UUID.randomUUID().toString(), startMs = at, endMs = r.endMs)
        commitProject { p -> p.copy(details = p.details.flatMap { if (it.id == id) listOf(left, right) else listOf(it) }) }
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
                val start = (r.startMs + deltaStartMs).coerceIn(lo, (r.endMs - MIN_EFFECT_MS).coerceAtLeast(lo))
                val end = (r.endMs + deltaEndMs).coerceIn((start + MIN_EFFECT_MS).coerceAtMost(hi), hi)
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

    /** Change the selected on-clip effect: opens the Effect panel for its clip. */
    fun changeSelectedEffect() {
        val id = _selectedEffectId.value ?: return
        val proj = _project.value
        val clip = proj.clips.firstOrNull { it.id == id }
        val pip = proj.pipLayers.firstOrNull { it.id == id }
        _selectedEffectId.value = null
        when {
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
    fun setEffectKnob(knob: EffectKnob, value: Float) {
        val layerId = _editingFxLayerId.value
        if (layerId != null) {
            commitProject(false) { proj ->
                proj.copy(effectLayers = proj.effectLayers.map { l ->
                    if (l.id != layerId) l else when (knob) {
                        EffectKnob.POWER -> l.copy(intensity = value.coerceIn(0.1f, 1f))
                        EffectKnob.SPEED -> l.copy(speed = value.coerceIn(0.25f, 3f))
                        EffectKnob.SIZE -> l.copy(size = value.coerceIn(0.5f, 2f))
                        EffectKnob.BLEND -> l.copy(blend = value.coerceIn(0f, 1f))
                    }
                })
            }
            return
        }
        if (_selection.value is SelectionTarget.Pip) {
            updateSelectedPip(false) {
                when (knob) {
                    EffectKnob.POWER -> it.copy(effectIntensity = value.coerceIn(0.1f, 1f))
                    EffectKnob.SPEED -> it.copy(effectSpeed = value.coerceIn(0.25f, 3f))
                    EffectKnob.SIZE -> it.copy(effectSize = value.coerceIn(0.5f, 2f))
                    EffectKnob.BLEND -> it.copy(effectBlend = value.coerceIn(0f, 1f))
                }
            }
        } else {
            updateSelectedMainClip(false) {
                when (knob) {
                    EffectKnob.POWER -> it.copy(effectIntensity = value.coerceIn(0.1f, 1f))
                    EffectKnob.SPEED -> it.copy(effectSpeed = value.coerceIn(0.25f, 3f))
                    EffectKnob.SIZE -> it.copy(effectSize = value.coerceIn(0.5f, 2f))
                    EffectKnob.BLEND -> it.copy(effectBlend = value.coerceIn(0f, 1f))
                }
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
                start = _playheadMs.value.coerceIn(0L, (total - MIN_EFFECT_MS).coerceAtLeast(0L))
                end = (start + 3000L).coerceAtMost(total)
            }
            val layer = EffectLayer(
                effect = fx, ref = ref, intensity = inten,
                speed = k?.speed ?: 1f, size = k?.size ?: 1f, blend = k?.blend ?: 1f,
                startMs = start, endMs = end
            )
            commitAddition { it.copy(effectLayers = it.effectLayers + layer) }
            _editingFxLayerId.value = layer.id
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

    private val _cropRatio = MutableStateFlow(CropRatio.FREE)
    val cropRatio: StateFlow<CropRatio> = _cropRatio.asStateFlow()
    fun setCropRatio(ratio: CropRatio) { _cropRatio.value = ratio }

    /**
     * Effect / Filter / Adjust toolbar entries act on a clip. With nothing selected they pick the main clip under
     * the playhead first (so the panel never opens empty), then open the tool.
     */
    fun openToolOnClipAtPlayhead(tool: EditorTool) {
        if (_selection.value is SelectionTarget.None) {
            val clip = EditorTimelineHelpers.findActiveClipAt(_project.value.clips, _playheadMs.value)?.clip
                ?: _project.value.clips.firstOrNull()
            if (clip == null) {
                _statusBanner.value = "Add a clip to the main timeline first"
                return
            }
            _selection.value = SelectionTarget.MainClip(clip.id, clip.type == ClipMediaType.VIDEO)
            openTool(tool)
            // Nothing was selected: an effect added now goes to the Effect lane (as it always did).
            if (tool == EditorTool.EFFECT) effectToLane = true
            return
        }
        openTool(tool)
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
        transitionClipId = null
        _editingFxLayerId.value = null
        _ownerFxEdit.value = false
        _detailPanel.value = false
        if (tool == EditorTool.EFFECT) effectToLane = false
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
    fun openKeyframeTool() = toggleKeyframeAtPlayhead()

    fun closeToolPanel() {
        _activeTool.value = null
    }

    fun toggleFullscreenPreview() {
        _isFullscreenPreview.value = !_isFullscreenPreview.value
    }

    fun toggleCompareOriginal() {
        _compareOriginal.value = !_compareOriginal.value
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
        if (next != _playheadMs.value) _playheadMs.value = next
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
        _isPlaying.value = false
        playbackJob?.cancel()
        playbackJob = null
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
        playbackJob = viewModelScope.launch {
            // Hold the playhead until picture and sound are rolling (capped, so a broken file cannot freeze it).
            val pressedAt = System.currentTimeMillis()
            do {
                delay(16L)
            } while (mediaReady?.invoke() == false && System.currentTimeMillis() - pressedAt < 800L)
            var lastTick = System.currentTimeMillis()
            while (_isPlaying.value) {
                delay(33L) // ~30 UI updates a second: half the recompositions of a 16 ms tick
                val now = System.currentTimeMillis()
                val delta = (now - lastTick).coerceIn(1L, 250L)
                lastTick = now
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
                val clock = mediaClock?.invoke()
                val next = if (clock != null && kotlin.math.abs(clock - current) < 500L) maxOf(current, clock)
                else current + delta
                if (next >= limit) {
                    // End of the main layer (first run) or of the last timeline item (continued run): park on the
                    // last frame and stop. No auto-restart; the next Play press decides (see above).
                    _playheadMs.value = limit
                    _isPlaying.value = false
                    break
                }
                _playheadMs.value = next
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
                    // Wait for a quiet moment (no play, no scrubbing): a transcode must never run under the
                    // person's finger, it takes the hardware decoders the preview needs.
                    val phBefore = _playheadMs.value
                    delay(1500L)
                    if (_isPlaying.value || _playheadMs.value != phBefore) continue
                    var interrupted = false
                    kotlinx.coroutines.coroutineScope {
                        val work = async {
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
            viewModelScope.launch { repository.saveProject(linked) }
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
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            var firstInfo: com.example.media.InspectedMedia? = null
            val newClips = uris.map { (uri, isVideo) ->
                val info = MediaUtils.inspectMedia(ctx, uri, isVideo)
                if (firstInfo == null) firstInfo = info
                val id = UUID.randomUUID().toString()
                val thumbs = MediaUtils.extractFilmstripThumbnails(
                    ctx, id, uri.toString(), isVideo, 0L, info.durationMs, 6
                )
                MediaClip(
                    id = id,
                    uri = uri.toString(),
                    type = if (isVideo) ClipMediaType.VIDEO else ClipMediaType.IMAGE,
                    title = info.title,
                    sourceDurationMs = info.durationMs,
                    trimStartMs = 0L,
                    trimEndMs = info.durationMs,
                    thumbnailUris = thumbs,
                    sourceWidth = info.width,
                    sourceHeight = info.height,
                    sourceFps = info.frameRate,
                    proxyUri = if (isVideo) com.example.media.ProxyMediaManager.existingProxy(ctx, uri.toString()) else null
                ).also { if (isVideo) scheduleProxy(uri.toString(), info) }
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

    fun addPipLayer(uri: Uri, isVideo: Boolean) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val info = MediaUtils.inspectMedia(ctx, uri, isVideo)
            val pip = PipLayer(
                uri = uri.toString(),
                isVideo = isVideo,
                title = info.title,
                startTimeMs = _playheadMs.value,
                sourceDurationMs = info.durationMs,
                trimStartMs = 0L,
                trimEndMs = info.durationMs,
                sourceFps = info.frameRate,
                proxyUri = if (isVideo) com.example.media.ProxyMediaManager.existingProxy(ctx, uri.toString()) else null
            )
            if (isVideo) scheduleProxy(uri.toString(), info)
            commitAddition { it.copy(pipLayers = it.pipLayers + pip) }
            _selection.value = SelectionTarget.Pip(pip.id, isVideo)
        }
    }

    fun replaceSelectedMedia(uri: Uri, isVideo: Boolean) {
        val target = _selection.value
        viewModelScope.launch {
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
                                    proxyUri = if (isVideo) com.example.media.ProxyMediaManager.existingProxy(ctx, uri.toString()) else null
                                )
                            } else it
                        })
                    }
                    if (isVideo) scheduleProxy(uri.toString(), info)
                    _selection.value = SelectionTarget.Pip(target.layerId, isVideo)
                }
                is SelectionTarget.Audio -> {
                    val wf = MediaUtils.extractAudioWaveform(ctx, uri, 48)
                    val dur = MediaUtils.inspectMedia(ctx, uri, true).durationMs
                    commitProject { proj ->
                        proj.copy(audioLayers = proj.audioLayers.map {
                            if (it.id == target.layerId) {
                                it.copy(
                                    uri = uri.toString(),
                                    title = info.title,
                                    sourceDurationMs = dur,
                                    trimStartMs = 0L,
                                    trimEndMs = dur,
                                    waveformSamples = wf
                                )
                            } else it
                        })
                    }
                }
                else -> Unit
            }
            _statusBanner.value = "Media replaced"
        }
    }

    // --- Audio / Text / Sticker ---

    fun addExternalAudio(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val info = MediaUtils.inspectMedia(ctx, uri, true)
            val waveform = MediaUtils.extractAudioWaveform(ctx, uri, 48)
            val layer = AudioLayer(
                uri = uri.toString(),
                title = info.title,
                startTimeMs = _playheadMs.value,
                sourceDurationMs = info.durationMs,
                trimStartMs = 0L,
                trimEndMs = info.durationMs,
                waveformSamples = waveform
            )
            commitAddition { it.copy(audioLayers = it.audioLayers + layer) }
            _selection.value = SelectionTarget.Audio(layer.id)
            _activeTool.value = null
        }
    }

    /**
     * Audio > Extract: the person picks a video from the gallery; its audio track is copied (no re-encoding)
     * into a new audio layer on the audio timeline, starting at the playhead. The video itself is not added.
     */
    fun extractAudioFromVideo(videoUri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            _statusBanner.value = "Extracting audio..."
            val info = MediaUtils.inspectMedia(ctx, videoUri, true)
            val dir = File(ctx.filesDir, "extracted_audio").apply { mkdirs() }
            val file = File(dir, "extract_${System.currentTimeMillis()}.m4a")
            val ok = MediaUtils.extractAudioTrackToFile(ctx, videoUri, 0L, Long.MAX_VALUE / 1000L, file)
            if (!ok || !file.exists() || file.length() == 0L) {
                runCatching { file.delete() }
                _statusBanner.value = "This video has no audio to extract"
                return@launch
            }
            val uri = Uri.fromFile(file)
            val durationMs = MediaUtils.inspectMedia(ctx, uri, true).durationMs
                .takeIf { it > 0L } ?: info.durationMs.coerceAtLeast(300L)
            val wf = MediaUtils.extractAudioWaveform(ctx, uri, 48)
            val layer = AudioLayer(
                uri = uri.toString(),
                title = "Extracted - ${info.title}",
                startTimeMs = _playheadMs.value,
                sourceDurationMs = durationMs,
                trimStartMs = 0L,
                trimEndMs = durationMs,
                waveformSamples = wf
            )
            commitAddition { it.copy(audioLayers = it.audioLayers + layer) }
            _selection.value = SelectionTarget.Audio(layer.id)
            _activeTool.value = null
            _statusBanner.value = "Audio extracted"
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

        viewModelScope.launch {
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
                val wf = MediaUtils.extractAudioWaveform(ctx, uri, 48)
                val layer = AudioLayer(
                    uri = uri.toString(),
                    title = "Voiceover",
                    startTimeMs = voiceStartPlayheadMs,
                    sourceDurationMs = info.durationMs,
                    trimStartMs = 0L,
                    trimEndMs = info.durationMs,
                    voiceEnhance = true,
                    waveformSamples = wf
                )
                commitAddition { it.copy(audioLayers = it.audioLayers + layer) }
                _selection.value = SelectionTarget.Audio(layer.id)
                _activeTool.value = null
                _statusBanner.value = "Voiceover added"
            } else {
                runCatching { file.delete() }
                _statusBanner.value = "Hold slightly longer to record voiceover"
            }
        }
    }

    fun addTextLayer(initialText: String = "CutFlow Studio") {
        val layer = TextLayer(
            text = initialText,
            startTimeMs = _playheadMs.value,
            durationMs = 3500L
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
                        it.copy(stickerId = asset.id, glyph = asset.glyph, label = asset.label, imagePath = asset.imagePath)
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
            durationMs = 3000L
        )
        commitAddition { it.copy(stickerLayers = it.stickerLayers + layer) }
        _selection.value = SelectionTarget.Sticker(layer.id)
        _activeTool.value = null
    }

    // --- Direct Actions (Split, Delete, Duplicate, Freeze, Capture, Reverse, Mute) ---

    fun applySplit() {
        val target = resolveEffectiveTarget() ?: return
        commitProject { EditorTimelineHelpers.splitClipAt(it, target, _playheadMs.value) }
        _statusBanner.value = "Split at playhead"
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
    private val freezeDurationMs = 4000L

    /**
     * Freeze: takes the picture of the main layer at the playhead and puts it on the main timeline as a 4 s image
     * clip exactly there (the clip under the playhead is cut in two, the still sits between the halves; at a cut
     * it goes on that cut).
     */
    fun applyFreezeFrame() {
        pausePlayback()
        val playhead = _playheadMs.value
        val win = EditorTimelineHelpers.findActiveClipAt(_project.value.clips, playhead)
        if (win == null) {
            _statusBanner.value = "Move the playhead onto a clip to freeze a frame"
            return
        }
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val offsetMs = (playhead - win.startMs).coerceAtLeast(0L)
            val frozenUri = MediaUtils.captureClipFrame(ctx, win.clip, offsetMs, saveToGallery = false)
            if (frozenUri == null) {
                _statusBanner.value = "Could not capture freeze frame"
                return@launch
            }
            val freezeClip = MediaClip(
                id = UUID.randomUUID().toString(),
                uri = frozenUri.toString(),
                type = ClipMediaType.IMAGE,
                title = "${win.clip.title} Freeze",
                sourceDurationMs = freezeDurationMs,
                trimStartMs = 0L,
                trimEndMs = freezeDurationMs,
                isFreezeFrame = true,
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
            _statusBanner.value = "4.0s freeze frame added"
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

    fun applyCaptureFrame(saveToGallery: Boolean = true, setAsCover: Boolean = false) {
        val win = EditorTimelineHelpers.findActiveClipAt(_project.value.clips, _playheadMs.value) ?: return
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val offsetMs = (_playheadMs.value - win.startMs).coerceAtLeast(0L)
            val uri = MediaUtils.captureClipFrame(ctx, win.clip, offsetMs, saveToGallery = saveToGallery)
            if (uri != null) {
                if (setAsCover) {
                    commitProject { it.copy(coverUri = uri.toString()) }
                    _statusBanner.value = "Project cover updated"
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

    /** User-typed canvas size (any width x height). */
    fun updateCustomCanvas(width: Int, height: Int) {
        if (width < 16 || height < 16) return
        commitProject {
            it.copy(customCanvasW = width, customCanvasH = height, canvasUserChosen = true)
        }
    }

    /** Back to the size of the first main clip. */
    fun resetCanvasToFirstMedia() {
        viewModelScope.launch {
            val first = _project.value.clips.firstOrNull() ?: return@launch
            // Use the size stored with the clip; only re-read the file for clips saved before sizes were stored.
            var w = first.sourceWidth
            var h = first.sourceHeight
            if (w <= 0 || h <= 0) {
                val ctx = getApplication<Application>()
                val info = MediaUtils.inspectMedia(ctx, Uri.parse(first.uri), first.type == ClipMediaType.VIDEO)
                w = info.width
                h = info.height
            }
            if (w <= 0 || h <= 0) return@launch // unknown size: keep the current canvas, never create a zero canvas
            commitProject { it.copy(customCanvasW = w, customCanvasH = h, canvasUserChosen = false) }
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

    fun updateSelectedPip(recordUndo: Boolean = true, transform: (PipLayer) -> PipLayer) {
        val id = (_selection.value as? SelectionTarget.Pip)?.layerId ?: return
        commitProject(recordUndo) { proj ->
            proj.copy(pipLayers = proj.pipLayers.map { if (it.id == id) transform(it) else it })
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
    }

    fun endGesture() {
        gestureBase = null
    }

    // --- Transform controls (Delete / Edit / Flip / Resize & 3D) + Keyframes ---

    private fun LayerTransform.sanitized() = copy(
        offsetX = offsetX.coerceIn(-0.6f, 0.6f),
        offsetY = offsetY.coerceIn(-0.6f, 0.6f),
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
                        if (l.keyframes.isEmpty()) l.withBase(t)
                        else l.copy(keyframes = KeyframeEngine.upsert(l.keyframes, local, t))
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
    fun toggleOverlayFitFill() {
        val sel = _selection.value as? SelectionTarget.Pip ?: return
        val pip = _project.value.pipLayers.firstOrNull { it.id == sel.layerId } ?: return
        val canvas = _project.value.canvasSpec
        viewModelScope.launch {
            val ratio = withContext(Dispatchers.IO) {
                com.example.media.OverlayBox.sourceRatio(getApplication<Application>(), pip.uri, pip.isVideo)
            }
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
    }

    fun addKeyframeAtPlayhead() = toggleKeyframeAtPlayhead(allowRemove = false)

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
                    if (it.id == target.clipId) it.copy(keyframes = KeyframeEngine.upsert(it.keyframes, local, current)) else it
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

    fun clearKeyframes() {
        val target = _selection.value
        // Freeze the layer at its current look so removing keyframes does not cause a visual jump.
        val current = currentOverlayTransform(target)
        commitProject { proj ->
            when (target) {
                is SelectionTarget.MainClip -> proj.copy(clips = proj.clips.map {
                    if (it.id == target.clipId) (if (current != null) it.withBase(current) else it).copy(keyframes = emptyList()) else it
                })
                is SelectionTarget.Pip -> proj.copy(pipLayers = proj.pipLayers.map {
                    if (it.id == target.layerId) (if (current != null) it.withBase(current) else it).copy(keyframes = emptyList()) else it
                })
                is SelectionTarget.Text -> proj.copy(textLayers = proj.textLayers.map {
                    if (it.id == target.layerId) (if (current != null) it.withBase(current) else it).copy(keyframes = emptyList()) else it
                })
                is SelectionTarget.Sticker -> proj.copy(stickerLayers = proj.stickerLayers.map {
                    if (it.id == target.layerId) (if (current != null) it.withBase(current) else it).copy(keyframes = emptyList()) else it
                })
                is SelectionTarget.Audio -> proj.copy(audioLayers = proj.audioLayers.map {
                    if (it.id == target.layerId) (if (current != null) it.withBase(current) else it).copy(keyframes = emptyList()) else it
                })
                else -> proj
            }
        }
        _statusBanner.value = "Keyframes cleared"
    }

    // --- Timeline track ordering ---

    /** Moves [lane] to [newIndex] in the visible track order (drag & drop of whole tracks). */
    fun moveTrack(lane: TrackLane, newIndex: Int) {
        commitProject(false) { proj ->
            val order = TrackLane.normalize(proj.trackOrder).toMutableList()
            val from = order.indexOf(lane)
            val to = newIndex.coerceIn(0, order.lastIndex)
            if (from < 0 || from == to) return@commitProject proj
            order.removeAt(from)
            order.add(to, lane)
            proj.copy(trackOrder = order)
        }
    }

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
                val stretch = if (clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame) 1f
                else clip.speed.coerceIn(0.25f, 4.0f)
                val minRaw = (300L * stretch).toLong()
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
                    keyframes = clip.keyframes.shiftedBy(startShiftMs)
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
                val start = (r.startMs + deltaStartMs).coerceIn(min, (r.endMs - MIN_EFFECT_MS).coerceAtLeast(min))
                val end = (r.endMs + deltaEndMs).coerceIn((start + MIN_EFFECT_MS).coerceAtMost(max), max)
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
        val minRaw = (300L * stretch).toLong()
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
                        loopedDurationMs = 0L,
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
        val minDur = 300L
        val shift = dStart.coerceIn(-startMs, (durationMs - minDur).coerceAtLeast(-startMs))
        val newStart = startMs + shift
        val newDur = (durationMs - shift + dEnd).coerceIn(minDur, 600_000L)
        return Triple(newStart, newDur, shift)
    }

    fun applyFilterToAll(filter: FilterPreset, intensity: Float) {
        commitProject { proj ->
            proj.copy(clips = proj.clips.map { it.copy(filter = filter, filterIntensity = intensity) })
        }
    }

    fun applyEnhanceToAll(enhance: EnhanceParams) {
        commitProject { proj ->
            proj.copy(clips = proj.clips.map { it.copy(enhance = enhance) })
        }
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
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val info = MediaUtils.inspectMedia(ctx, uri, isVideo)
            val p0 = _project.value
            if (index < p0.clips.size) {
                val slot = p0.clips[index]
                val base = if (slot.templateSpeed > 0f) slot.templateSpeed else slot.speed
                val target = slot.timelineDurationMs
                val fit = com.example.templates.TemplateFit.fit(
                    isVideo, info.durationMs, (target * base).toLong().coerceAtLeast(200L), base, target,
                    slot.keyframes.isNotEmpty(), 200L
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
                val slot = p0.pipLayers.getOrNull(j) ?: return@launch
                val base = if (slot.templateSpeed > 0f) slot.templateSpeed else slot.speed
                val target = slot.timelineDurationMs
                val fit = com.example.templates.TemplateFit.fit(
                    isVideo, info.durationMs, (target * base).toLong().coerceAtLeast(300L), base, target,
                    slot.keyframes.isNotEmpty(), 300L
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
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val info = MediaUtils.inspectMedia(ctx, uri, true)
            if (info.durationMs <= 0L) {
                _statusBanner.value = "This file has no playable audio"
                return@launch
            }
            val waveform = MediaUtils.extractAudioWaveform(ctx, uri, 48)
            val limit = _project.value.playheadLimitMs.coerceAtLeast(300L)
            val end = minOf(info.durationMs, limit)
            val layer = AudioLayer(
                uri = uri.toString(), title = info.title, startTimeMs = 0L,
                sourceDurationMs = info.durationMs, trimStartMs = 0L, trimEndMs = end,
                waveformSamples = waveform
            )
            commitProject(recordUndo = false) { it.copy(audioLayers = listOf(layer)) }
            seekTo(0L)
            _statusBanner.value = "Your music is added"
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

    fun showExportDialog() {
        pausePlayback()
        _exportState.value = _exportState.value.copy(
            isDialogVisible = true,
            error = null,
            exportedUri = null
        )
    }

    fun dismissExportDialog() {
        if (_exportState.value.isExporting) {
            exportEngine.cancelExport()
        }
        _exportState.value = _exportState.value.copy(
            isDialogVisible = false,
            isExporting = false
        )
    }

    fun setExportConfig(resolution: ExportResolution, fps: ExportFps) {
        _exportState.value = _exportState.value.copy(resolution = resolution, fps = fps)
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
