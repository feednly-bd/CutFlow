package com.example.ui.screens

import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.*
import com.example.ui.editor.*
import com.example.ui.theme.*
import com.example.viewmodel.EditorViewModel

/** Opens a project straight on Export -> "Publish as Template" (used by the template feed's upload button). */
const val PUBLISH_TEMPLATE_TOOL = "PUBLISH_TEMPLATE"

/**
 * Entry point of the editor. A project made from an online template opens in the read-only
 * [TemplateEditorScreen] (replace / trim / adjust / volume per slot + export); every other project opens the full editor.
 */
@Composable
fun EditorScreen(
    projectId: String,
    initialToolName: String?,
    viewModel: EditorViewModel,
    authViewModel: com.example.auth.AuthViewModel,
    templatesViewModel: com.example.templates.TemplatesViewModel,
    onClose: () -> Unit
) {
    LaunchedEffect(projectId, initialToolName) {
        viewModel.loadProject(projectId, initialToolName)
    }
    val loaded by viewModel.project.collectAsStateWithLifecycle()
    when {
        loaded.id != projectId -> {
            BackHandler { onClose() }
            Box(Modifier.fillMaxSize().background(StudioBg), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CyanPrimary)
            }
        }
        loaded.isTemplateLocked -> TemplateEditorScreen(viewModel = viewModel, onClose = onClose)
        else -> EditorScreenFull(projectId, initialToolName, viewModel, authViewModel, templatesViewModel, onClose)
    }
}

@Composable
private fun EditorScreenFull(
    projectId: String,
    initialToolName: String?,
    viewModel: EditorViewModel,
    authViewModel: com.example.auth.AuthViewModel,
    templatesViewModel: com.example.templates.TemplatesViewModel,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var showPublishTemplate by remember { mutableStateOf(false) }
    // Opened from the template feed's "+": go straight to Export, then Publish as Template.
    LaunchedEffect(projectId, initialToolName) {
        if (initialToolName == PUBLISH_TEMPLATE_TOOL) viewModel.showExportDialog()
    }

    val project by viewModel.project.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val selectedFxId by viewModel.selectedEffectId.collectAsStateWithLifecycle()
    val activeTool by viewModel.activeTool.collectAsStateWithLifecycle()
    // Read .value only inside PlayheadScope so a playback tick does not recompose the whole editor.
    val playheadState = viewModel.playheadMs.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val isFullscreen by viewModel.isFullscreenPreview.collectAsStateWithLifecycle()
    val compareOriginal by viewModel.compareOriginal.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val reverseProgress by viewModel.reverseProgress.collectAsStateWithLifecycle()
    val isRecordingVoice by viewModel.isRecordingVoiceover.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val cropRatio by viewModel.cropRatio.collectAsStateWithLifecycle()

    val missingMedia by viewModel.missingMedia.collectAsStateWithLifecycle()
    val galleryPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.recoverMissingMedia() }

    var showToolSearchDialog by remember { mutableStateOf(false) }

    // Which toolbar section is open (null = root picker). The timeline shows the matching lane.
    var openSection by remember { mutableStateOf<ToolbarSection?>(null) }
    var section by remember { mutableStateOf(TimelineSection.VIDEO) }
    LaunchedEffect(openSection) { openSection?.let { section = it.timeline } }
    // A selected / newly added Detail always brings up the Sticker timeline it lives on.
    LaunchedEffect(selectedFxId) {
        if (project.details.any { it.id == selectedFxId }) {
            openSection = ToolbarSection.STICKER
            section = TimelineSection.STICKER
        }
    }
    LaunchedEffect(selection) {
        val target = ToolbarSection.forSelection(selection) ?: return@LaunchedEffect
        // Effects / Filters keep their own toolbar and timeline while a clip is picked for them.
        val keep = openSection?.ownsToolbarWhileSelected == true &&
            (selection is SelectionTarget.MainClip || selection is SelectionTarget.Pip)
        if (!keep) { openSection = target; section = target.timeline }
    }

    // Keyframe icon state: a keyframe under the playhead counts as selected (icon shows minus).
    val kfInfo = project.overlayKeyframeInfo(selection)
    val keyframeEnabled = kfInfo != null
    val keyframeSelected by remember(kfInfo) {
        derivedStateOf { kfInfo != null && KeyframeEngine.keyframeAt(kfInfo.first, playheadState.value - kfInfo.second) != null }
    }

    // Tap outside the timeline clears the clip selection. The timeline, the layer toolbar (acts on the
    // selection) and the open tool panel are the "inside" areas and never clear it.
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var timelineRect by remember { mutableStateOf(Rect.Zero) }
    var toolbarRect by remember { mutableStateOf(Rect.Zero) }
    var panelRect by remember { mutableStateOf(Rect.Zero) }
    var keyframeBtnRect by remember { mutableStateOf(Rect.Zero) }
    var playBtnRect by remember { mutableStateOf(Rect.Zero) } // Play / Pause keeps the selection
    var compareBtnRect by remember { mutableStateOf(Rect.Zero) }

    // Before/After is temporary and per layer: it exists only while a specific layer is selected, and is
    // switched back to "After" whenever the selection changes (another layer, or leaving layer editing).
    val layerBeingEdited = selection !is SelectionTarget.None
    val compareActive = compareOriginal && layerBeingEdited
    LaunchedEffect(selection) { viewModel.setCompareOriginal(false) }
    LaunchedEffect(layerBeingEdited) { if (!layerBeingEdited) compareBtnRect = Rect.Zero }

    // Media Pickers (Zero-permission Android Photo Picker & SAF)
    val appendMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(6)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.appendMainClips(uris.map { uri ->
                val mime = context.contentResolver.getType(uri) ?: ""
                uri to mime.startsWith("video")
            })
        }
    }

    val pipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: ""
            viewModel.addPipLayer(uri, mime.startsWith("video"))
        }
    }

    val replaceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: ""
            viewModel.replaceSelectedMedia(uri, mime.startsWith("video"))
        }
    }

    val bgImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            com.example.media.MediaAccess.persist(context, uri)
            val cur = viewModel.backgroundTargetClip()?.background ?: project.globalBackground
            viewModel.updateBackground(cur.copy(mode = BackgroundMode.IMAGE, imageUri = uri.toString()), false)
        }
    }

    val audioFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            com.example.media.MediaAccess.persist(context, uri)
            if (activeTool == EditorTool.REPLACE) {
                viewModel.replaceSelectedMedia(uri, true)
                viewModel.closeToolPanel()
            } else {
                viewModel.addExternalAudio(uri)
            }
        }
    }

    // Audio > Extract: pick a video from the gallery, its audio lands on the audio timeline.
    val extractAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.extractAudioFromVideo(uri)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.toggleVoiceoverRecording()
        }
    }

    // Record (Audio toolbar and the Audio panel): starts / stops a voiceover, asking for the mic once.
    val requestVoiceover: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) viewModel.toggleVoiceoverRecording()
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // Trigger external pickers immediately when PIP or Replace tool opens
    LaunchedEffect(activeTool) {
        when (activeTool) {
            EditorTool.PIP -> {
                viewModel.closeToolPanel()
                pipLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            }
            EditorTool.EXTRACT_AUDIO -> {
                viewModel.closeToolPanel()
                extractAudioLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
            EditorTool.TEXT -> {
                if (selection !is SelectionTarget.Text) {
                    viewModel.addTextLayer()
                }
            }
            EditorTool.REPLACE -> {
                val sel = selection
                viewModel.closeToolPanel()
                if (sel is SelectionTarget.Audio) {
                    audioFileLauncher.launch(arrayOf("audio/*"))
                } else {
                    replaceLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
            }
            else -> Unit
        }
    }

    // Capture: hide every editing aid, let the paused frame settle, copy the canvas pixels, restore the UI.
    var capturing by remember { mutableStateOf(false) }
    val stageBoundsRef = remember { arrayOfNulls<Rect>(1) }
    val hostView = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(viewModel) {
        viewModel.canvasCaptureRequests.collect {
            viewModel.clearBanner()
            capturing = true
            withFrameNanos { }
            kotlinx.coroutines.delay(180L)
            withFrameNanos { }
            val r = stageBoundsRef[0]
            var activity: android.content.Context? = hostView.context
            while (activity is android.content.ContextWrapper && activity !is android.app.Activity) activity = activity.baseContext
            val bitmap = if (r != null) com.example.media.CanvasCapture.grab(
                (activity as? android.app.Activity)?.window,
                kotlin.math.floor(r.left).toInt(), kotlin.math.floor(r.top).toInt(),
                kotlin.math.ceil(r.right).toInt(), kotlin.math.ceil(r.bottom).toInt()
            ) else null
            capturing = false
            viewModel.onCanvasGrabbed(bitmap)
        }
    }

    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            kotlinx.coroutines.delay(2200L)
            viewModel.clearBanner()
        }
    }

    BackHandler {
        when {
            isFullscreen -> viewModel.toggleFullscreenPreview()
            activeTool != null -> viewModel.closeToolPanel()
            selection !is SelectionTarget.None -> viewModel.selectTarget(SelectionTarget.None)
            else -> onClose()
        }
    }

    CutFlowTheme(darkTheme = true) {
      Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = StudioBg
        ) { innerPadding ->
            val latestSelection by rememberUpdatedState(selection)
            val latestActiveTool by rememberUpdatedState(activeTool)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .onGloballyPositioned { rootOrigin = it.positionInWindow() }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val up = waitForUpOrCancellation(PointerEventPass.Initial)
                            if (up != null &&
                                (up.position - down.position).getDistance() < viewConfiguration.touchSlop &&
                                latestSelection !is SelectionTarget.None &&
                                latestActiveTool == null
                            ) {
                                val p = rootOrigin + up.position
                                if (!timelineRect.contains(p) && !toolbarRect.contains(p) && !panelRect.contains(p) && !keyframeBtnRect.contains(p) && !compareBtnRect.contains(p) && !playBtnRect.contains(p)) {
                                    viewModel.selectTarget(SelectionTarget.None)
                                }
                            }
                        }
                    }
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 1. Top Studio Header matching Screenshot 1 & 3
                    if (!isFullscreen) {
                        EditorTopBar(
                            resolutionLabel = exportState.resolution.shortTag,
                            onClose = onClose,
                            onSearchTools = { showToolSearchDialog = true },
                            onCycleResolution = {
                                val entries = ExportResolution.entries
                                val next = entries[(entries.indexOf(exportState.resolution) + 1) % entries.size]
                                viewModel.setExportConfig(next, exportState.fps)
                            },
                            onExport = { viewModel.showExportDialog() }
                        )
                    }

                    // 2. Real-time Preview Stage (with the floating per-layer Before/After toggle)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(if (isFullscreen) 1f else 0.62f)
                    ) {
                    PlayheadScope {
                    PreviewCanvas(
                        onDetailsChange = { viewModel.setDetails(it) },
                        selectedDetailId = selectedFxId,
                        onSelectDetail = { viewModel.selectDetailOnCanvas(it) },
                        project = project,
                        playheadMs = playheadState.value,
                        isPlaying = isPlaying,
                        selection = selection,
                        activeTool = activeTool,
                        compareOriginal = compareActive,
                        modifier = Modifier.fillMaxSize(),
                        onSelectTarget = { viewModel.selectTarget(it) },
                        onTransformLayer = { target, t -> viewModel.updateLayerTransform(target, t) },
                        onFlipLayer = { viewModel.flipLayerHorizontally(it) },
                        onDeleteLayer = { viewModel.deleteLayer(it) },
                        onEditLayer = { target, tool -> viewModel.editLayer(target, tool) },
                        onGestureStart = { viewModel.beginGesture() },
                        onGestureEnd = { viewModel.endGesture() },
                        onMediaClock = { viewModel.mediaClock = it },
                        onMediaReady = { viewModel.mediaReady = it },
                        hideChrome = capturing,
                        onStageBounds = { stageBoundsRef[0] = it },
                        onStageMeasured = { w, h, d, f -> viewModel.setPreviewStage(w, h, d, f) },
                        cropRatio = cropRatio,
                        onUpdateMask = { m -> viewModel.updateSelectedMask(m) },
                        onUpdateCrop = { rect ->
                            when (selection) {
                                is SelectionTarget.Pip -> viewModel.updateSelectedPip(false) { it.copy(cropRect = rect) }
                                else -> viewModel.updateSelectedMainClip(false) { it.copy(cropRect = rect) }
                            }
                        }
                    )
                    }

                    if (missingMedia > 0 && !capturing) {
                        Surface(
                            onClick = {
                                galleryPermissionLauncher.launch(
                                    if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf(
                                        android.Manifest.permission.READ_MEDIA_VIDEO,
                                        android.Manifest.permission.READ_MEDIA_IMAGES
                                    ) else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                                )
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = Color.Black.copy(alpha = 0.8f),
                            modifier = Modifier.align(Alignment.TopCenter).padding(12.dp)
                        ) {
                            Text(
                                "$missingMedia media file(s) not accessible. Tap to restore. " +
                                    "If this stays, select the clip and use Replace.",
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    // Before/After toggle: only while a specific layer is selected / being edited.
                    if (layerBeingEdited && !capturing) {
                        Surface(
                            onClick = { viewModel.toggleCompareOriginal() },
                            shape = CircleShape,
                            color = if (compareOriginal) CyanPrimary else Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 12.dp, bottom = 12.dp)
                                .size(40.dp)
                                .onGloballyPositioned { compareBtnRect = it.boundsInWindow() }
                                .testTag("editor_compare_toggle")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    Icons.Rounded.Compare,
                                    contentDescription = "Before / After preview",
                                    tint = if (compareOriginal) StudioBg else StudioTextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                    }

                    // 3. Playback Controls Bar matching Screenshot 1 & 3
                    PlaybackControlStrip(
                        isPlaying = isPlaying,
                        isFullscreen = isFullscreen,
                        keyframeEnabled = keyframeEnabled,
                        keyframeSelected = keyframeSelected,
                        canUndo = canUndo,
                        canRedo = canRedo,
                        onToggleFullscreen = { viewModel.toggleFullscreenPreview() },
                        onPlayPause = { viewModel.togglePlayPause() },
                        onKeyframe = { viewModel.openKeyframeTool() },
                        onKeyframeBounds = { keyframeBtnRect = it },
                        onPlayBounds = { playBtnRect = it },
                        onUndo = { viewModel.undo() },
                        onRedo = { viewModel.redo() }
                    )

                    if (!isFullscreen) {
                        // 4. Multi-Track Timeline OR Active Tool Sub-Panel (Screenshot 1/3 vs Screenshot 4)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.34f)
                                // the timeline keeps enough room for its ruler + main track + one extra lane
                                .heightIn(min = 132.dp)
                                .onGloballyPositioned { timelineRect = it.boundsInWindow() }
                        ) {
                            PlayheadScope {
                            TimelineView(
                                project = project,
                                playheadMs = playheadState.value,
                                isPlaying = isPlaying,
                                selection = selection,
                                section = section,
                                onSeek = { viewModel.seekTo(it) },
                                onSelectTarget = { viewModel.selectTarget(it) },
                                onMuteToggle = { viewModel.toggleMuteActiveOrAll() },
                                onOpenPrecut = {
                                    val first = viewModel.resolveEffectiveMainClip()
                                    if (first != null && first.type == ClipMediaType.VIDEO) {
                                        viewModel.selectTarget(SelectionTarget.MainClip(first.id, true))
                                        viewModel.openTool(EditorTool.PRECUT)
                                    }
                                },
                                onSetCover = { viewModel.applyCaptureFrame(saveToGallery = false, setAsCover = true) },
                                onTrimMainClip = { id, dStart, dEnd -> viewModel.trimMainClipEdge(id, dStart, dEnd) },
                                onMoveOverlayTime = { target, ns -> viewModel.moveOverlayTime(target, ns) },
                                onMoveOverlayRow = { id, pos -> viewModel.moveOverlayTrack(id, pos) },
                                onSetLaneRows = { viewModel.setLaneRows(it) },
                                onTrimEffect = viewModel::trimEffect,
                                onMoveEffect = viewModel::moveEffect,
                                onTrimTimed = viewModel::trimTimedItem,
                                onMoveTimed = viewModel::moveTimedItem,
                                selectedEffectId = selectedFxId,
                                onSelectEffect = { viewModel.selectEffect(it) },
                                onTrimOverlay = { target, dStart, dEnd -> viewModel.trimOverlayEdge(target, dStart, dEnd) },
                                onOpenTransition = { clip -> viewModel.openTransitionForClip(clip.id) },
                                onSwapClips = { a, b -> viewModel.swapMainClips(a, b) },
                                onAppendMedia = {
                                    appendMediaLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                onGestureStart = { viewModel.beginGesture() },
                                onGestureEnd = { viewModel.endGesture() },
                                onPausePlayback = { viewModel.pausePlayback() },
                                modifier = Modifier.fillMaxSize()
                            )
                            }
                        }

                        // 5. Bottom Contextual Layer Toolbar (hidden when a Tool Sub-Panel overlays)
                        if (activeTool == null) {
                            // An effect sitting on a clip is selected (the clip is not): Change / Delete for just that effect.
                            val fxOwnerId = if (selection is SelectionTarget.None) selectedFxId else null
                            val fxLabel = fxOwnerId?.let { id ->
                                project.clips.firstOrNull { it.id == id && it.effect != VideoEffectPreset.NONE }?.effect?.label
                                    ?: project.pipLayers.firstOrNull { it.id == id && it.effect != VideoEffectPreset.NONE }?.effect?.label
                                    ?: project.effectLayers.firstOrNull { it.id == id }?.effect?.label
                                    ?: project.details.firstOrNull { it.id == id }?.let { d ->
                                        "Detail · " + com.example.model.DetailShader.types.getOrElse(d.type) { "Detail" }
                                    }
                            }
                            var objectPicker by remember { mutableStateOf(false) }
                            if (fxLabel == null) objectPicker = false
                            val isDetail = project.details.any { it.id == fxOwnerId }
                            val effectActions = if (fxLabel == null) null else buildList<ToolbarAction> {
                                add(ToolbarAction("effect_change", "Change", Icons.Outlined.SwapHoriz) { viewModel.changeSelectedEffect() })
                                if (isDetail || project.effectLayers.any { it.id == fxOwnerId }) {
                                    add(ToolbarAction("effect_copy", "Copy", iconForTool(EditorTool.COPY)) { viewModel.copySelectedEffect() })
                                }
                                if (isDetail) {
                                    add(ToolbarAction("effect_split", "Split", iconForTool(EditorTool.SPLIT)) { viewModel.splitSelectedDetail() })
                                    add(ToolbarAction("effect_duplicate", "Duplicate", iconForTool(EditorTool.DUPLICATE)) { viewModel.duplicateSelectedDetail() })
                                } else {
                                    add(ToolbarAction("effect_object", "Object", Icons.Outlined.Layers) { objectPicker = !objectPicker })
                                }
                                add(ToolbarAction("effect_delete", "Delete", iconForTool(EditorTool.DELETE), danger = true) { viewModel.deleteSelectedEffect() })
                            }
                            Box(modifier = Modifier.onGloballyPositioned { toolbarRect = it.boundsInWindow() }) {
                                androidx.compose.foundation.layout.Column {
                                if (objectPicker && fxOwnerId != null && fxLabel != null) com.example.ui.editor.EffectObjectPicker(
                                    project = project,
                                    effectId = fxOwnerId,
                                    onToggle = { viewModel.toggleSelectedEffectObject(it) }
                                )
                                LayerToolbar(
                                    selection = selection,
                                    openSection = openSection,
                                    effectActions = effectActions,
                                    onBack = onBack@{
                                        if (effectActions != null) {
                                            viewModel.selectEffect(null)
                                            return@onBack
                                        }
                                        val (nextSel, nextSection) = toolbarBackTarget(selection, openSection)
                                        viewModel.selectTarget(nextSel)
                                        openSection = nextSection
                                    },
                                    isRecording = isRecordingVoice,
                                    scrollMemory = viewModel.toolbarScroll,
                                    onToolClick = { tool ->
                                        if (tool == EditorTool.RECORD) requestVoiceover()
                                        else if (openSection?.ownsToolbarWhileSelected == true &&
                                            (tool == EditorTool.EFFECT || tool == EditorTool.FILTER || tool == EditorTool.ENHANCE)
                                        ) viewModel.openToolOnClipAtPlayhead(tool)
                                        else viewModel.openTool(tool)
                                    },
                                    onSectionClick = {
                                        openSection = it
                                        // Stickers go straight into their own interface.
                                        if (it == ToolbarSection.STICKER) viewModel.openTool(EditorTool.STICKER)
                                    },
                                    // Only Overlay and Text have a "+" (centered in their toolbar).
                                    onAdd = {
                                        when (openSection) {
                                            ToolbarSection.OVERLAY -> pipLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                            )
                                            ToolbarSection.TEXT -> viewModel.addTextLayer()
                                            else -> Unit
                                        }
                                    }
                                )
                                }
                            }
                        }
                    }
                }

                // Active Tool Sub-Panel Overlay at Bottom (Screenshot 4)
                val currentTool = activeTool
                if (currentTool != null && !isFullscreen) {
                    Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().onGloballyPositioned { panelRect = it.boundsInWindow() }) {
                        PlayheadScope {
                        ActiveToolPanelHost(
                            tool = currentTool,
                            project = project,
                            selection = selection,
                            playheadMs = playheadState.value,
                            isRecordingVoice = isRecordingVoice,
                            viewModel = viewModel,
                            onPickBgImage = {
                                bgImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onPickDeviceAudio = { audioFileLauncher.launch(arrayOf("audio/*")) },
                            onRecordVoiceover = requestVoiceover
                        )
                        }
                    }
                }

                // Reverse Video Encoding Progress Modal
                val revProg = reverseProgress
                if (revProg != null) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(shape = RoundedCornerShape(18.dp), color = StudioPanel) {
                            Column(
                                modifier = Modifier.padding(24.dp).width(240.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("Reversing video & sound...", style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                                Spacer(Modifier.height(12.dp))
                                LinearProgressIndicator(
                                    progress = { revProg },
                                    color = CyanPrimary,
                                    trackColor = StudioPanelElevated,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                Text("${(revProg * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = CyanPrimary)
                                Spacer(Modifier.height(10.dp))
                                androidx.compose.material3.TextButton(onClick = { viewModel.cancelReverse() }) {
                                    Text("Cancel", color = StudioTextPrimary)
                                }
                            }
                        }
                    }
                }

                // Status Toast Pill
                if (statusBanner != null) {
                    Surface(
                        color = StudioPanelElevated,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 64.dp)
                    ) {
                        Text(
                            text = statusBanner ?: "",
                            color = CyanPrimary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Crop opens as its OWN full-screen page: only the original media (no canvas, background, other layers).
        if (activeTool == EditorTool.CROP) {
            val cropPip = (selection as? SelectionTarget.Pip)
                ?.let { sel -> project.pipLayers.firstOrNull { it.id == sel.layerId } }
            val cropClip = if (cropPip == null) viewModel.resolveEffectiveMainClip() else null
            // An overlay has no stored ratio: read the real shape of its file (same reader as the preview box),
            // so the Crop page can lay the media out for photos and videos alike.
            val cropPipRatio by produceState(0f, cropPip?.uri, cropPip?.isVideo) {
                value = if (cropPip == null) 0f else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.example.media.OverlayBox.sourceRatio(context, cropPip.uri, cropPip.isVideo)
                }
            }
            val source = when {
                cropPip != null -> CropSource(
                    uri = cropPip.uri, isVideo = cropPip.isVideo,
                    trimStartMs = cropPip.trimStartMs, trimEndMs = cropPip.trimEndMs,
                    muted = cropPip.isMuted, volume = cropPip.volume.coerceIn(0f, 1f),
                    sourceRatio = cropPipRatio, cropRect = cropPip.cropRect
                )
                cropClip != null -> CropSource(
                    uri = cropClip.activeUri,
                    isVideo = cropClip.type == ClipMediaType.VIDEO && !cropClip.isFreezeFrame,
                    trimStartMs = cropClip.trimStartMs, trimEndMs = cropClip.trimEndMs,
                    muted = cropClip.isMuted, volume = cropClip.volume.coerceIn(0f, 1f),
                    sourceRatio = cropClip.sourceRatio, cropRect = cropClip.cropRect
                )
                else -> null
            }
            if (source != null) {
                val cropRatio by viewModel.cropRatio.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { viewModel.pausePlayback() }
                BackHandler { viewModel.closeToolPanel() }
                CropPage(
                    source = source,
                    ratio = cropRatio,
                    onRatio = { viewModel.setCropRatio(it) },
                    onUpdateCrop = { rect ->
                        if (cropPip != null) viewModel.updateSelectedPip(false) { it.copy(cropRect = rect) }
                        else viewModel.updateSelectedMainClip(false) { it.copy(cropRect = rect) }
                    },
                    onReset = {
                        viewModel.setCropRatio(CropRatio.FREE)
                        if (cropPip != null) viewModel.updateSelectedPip(false) { it.copy(cropRect = NormalizedRect()) }
                        else viewModel.updateSelectedMainClip(false) { it.copy(cropRect = NormalizedRect()) }
                    },
                    onConfirm = { viewModel.closeToolPanel() }
                )
            }
        }
      }

        // Export Dialog Sheet
        ExportSheet(
            state = exportState,
            onDismiss = { viewModel.dismissExportDialog() },
            onConfigChange = { res, fps -> viewModel.setExportConfig(res, fps) },
            onStartExport = { viewModel.startExport() },
            onPublishTemplate = {
                // the template file (edit data, no media) is created right now, in the background
                exportState.exportedProject?.let { templatesViewModel.buildTemplateFile(it) }
                showPublishTemplate = true
            }
        )
        val exportedForTemplate = exportState.exportedUri
        val exportedSnapshot = exportState.exportedProject
        if (showPublishTemplate && exportedForTemplate != null && exportedSnapshot != null) {
            // The template file was built from the project exactly as it was when this video was exported, so what
            // the feed plays and what a user gets when filling the template can never drift apart.
            PublishTemplateDialog(
                vm = templatesViewModel,
                authVm = authViewModel,
                defaultTitle = exportedSnapshot.name,
                videoUri = android.net.Uri.parse(exportedForTemplate),
                onDismiss = { showPublishTemplate = false; templatesViewModel.discardTemplateFile() }
            )
        }

        // Quick Tool Search Dialog (Top Bar Magnifier Icon)
        if (showToolSearchDialog) {
            val available = EditorTool.toolsFor(selection.layerType)
            AlertDialog(
                onDismissRequest = { showToolSearchDialog = false },
                containerColor = StudioPanel,
                titleContentColor = StudioTextPrimary,
                title = {
                    Text(
                        if (selection is SelectionTarget.None) "Project & Add Tools"
                        else "Layer Tools (${selection.layerType?.name})"
                    )
                },
                text = {
                    LazyColumn(modifier = Modifier.heightIn(max = 340.dp)) {
                        items(available) { tool ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showToolSearchDialog = false
                                        viewModel.openTool(tool)
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(iconForTool(tool), contentDescription = null, tint = CyanPrimary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(tool.label, color = StudioTextPrimary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showToolSearchDialog = false }) {
                        Text("Close", color = CyanPrimary)
                    }
                }
            )
        }
    }
}

@Composable
private fun EditorTopBar(
    resolutionLabel: String,
    onClose: () -> Unit,
    onSearchTools: () -> Unit,
    onCycleResolution: () -> Unit,
    onExport: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(StudioBg)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, modifier = Modifier.testTag("editor_close_button")) {
                Icon(Icons.Rounded.Close, contentDescription = "Close editor", tint = StudioTextPrimary)
            }
            IconButton(onClick = onSearchTools, modifier = Modifier.testTag("editor_search_tools_button")) {
                Icon(Icons.Rounded.Search, contentDescription = "Find tools", tint = StudioTextPrimary)
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = onCycleResolution,
                shape = RoundedCornerShape(10.dp),
                color = StudioPanelElevated
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(resolutionLabel, color = StudioTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Change resolution", tint = StudioTextSecondary, modifier = Modifier.size(16.dp))
                }
            }

            Button(
                onClick = onExport,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = StudioBg),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp).testTag("editor_export_button")
            ) {
                Text("Export", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun PlaybackControlStrip(
    isPlaying: Boolean,
    isFullscreen: Boolean,
    keyframeEnabled: Boolean,
    keyframeSelected: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onToggleFullscreen: () -> Unit,
    onPlayPause: () -> Unit,
    onKeyframe: () -> Unit,
    onKeyframeBounds: (Rect) -> Unit,
    onPlayBounds: (Rect) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(StudioBg)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onToggleFullscreen, modifier = Modifier.testTag("editor_fullscreen_button")) {
            Icon(
                if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                contentDescription = "Fullscreen preview",
                tint = StudioTextPrimary
            )
        }

        IconButton(
            onClick = onPlayPause,
            modifier = Modifier
                .onGloballyPositioned { onPlayBounds(it.boundsInWindow()) }
                .testTag("editor_play_pause_button")
        ) {
            Icon(
                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = StudioTextPrimary,
                modifier = Modifier.size(30.dp)
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            // Keyframe shortcut (moved here from the top bar, where Before/After used to be).
            IconButton(
                onClick = onKeyframe,
                modifier = Modifier
                    .onGloballyPositioned { onKeyframeBounds(it.boundsInWindow()) }
                    .testTag("editor_keyframe_button")
            ) {
                // Plus: add a keyframe at the playhead. Minus: a keyframe is selected, tap to remove it.
                KeyframeIcon(keyframeSelected = keyframeSelected, enabled = keyframeEnabled, size = 26.dp, tint = StudioTextPrimary)
            }
            IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.testTag("editor_undo_button")) {
                Icon(
                    Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    tint = if (canUndo) StudioTextPrimary else StudioTextMuted
                )
            }
            IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.testTag("editor_redo_button")) {
                Icon(
                    Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    tint = if (canRedo) StudioTextPrimary else StudioTextMuted
                )
            }
        }
    }
}

@Composable
private fun ActiveToolPanelHost(
    tool: EditorTool,
    project: EditorProject,
    selection: SelectionTarget,
    playheadMs: Long,
    isRecordingVoice: Boolean,
    viewModel: EditorViewModel,
    onPickBgImage: () -> Unit,
    onPickDeviceAudio: () -> Unit,
    onRecordVoiceover: () -> Unit
) {
    val mainClip = viewModel.resolveEffectiveMainClip()
    val bgClip = viewModel.backgroundTargetClip()
    val pipLayer = (selection as? SelectionTarget.Pip)?.let { s -> project.pipLayers.firstOrNull { it.id == s.layerId } }
    val audioLayer = (selection as? SelectionTarget.Audio)?.let { s -> project.audioLayers.firstOrNull { it.id == s.layerId } }
    val textLayer = (selection as? SelectionTarget.Text)?.let { s -> project.textLayers.firstOrNull { it.id == s.layerId } }
    val stickerLayer = (selection as? SelectionTarget.Sticker)?.let { s -> project.stickerLayers.firstOrNull { it.id == s.layerId } }

    val close = { viewModel.closeToolPanel() }

    when (tool) {
        EditorTool.CANVAS -> CanvasPanel(
            currentRatio = project.aspectRatio,
            fitFill = project.fitModeFill,
            customW = project.customCanvasW,
            customH = project.customCanvasH,
            onUpdate = viewModel::updateProjectCanvas,
            onFitFill = viewModel::setFrameFit,
            onCustomSize = viewModel::updateCustomCanvas,
            onResetToMedia = viewModel::resetCanvasToFirstMedia,
            onConfirm = close
        )
        EditorTool.BACKGROUND -> BackgroundPanel(
            // The clip under the playhead: the one a single change (right check) applies to.
            current = bgClip?.background ?: project.globalBackground,
            previewThumbUri = bgClip?.thumbnailUris?.firstOrNull() ?: bgClip?.uri,
            onPickImage = onPickBgImage,
            onUpdate = viewModel::updateBackground,
            onConfirm = close
        )
        EditorTool.AUDIO -> AudioPickerPanel(
            isRecording = isRecordingVoice,
            onPickDeviceAudio = onPickDeviceAudio,
            onToggleRecord = onRecordVoiceover,
            onConfirm = close
        )
        EditorTool.SOUNDS -> AudioPickerPanel(
            isRecording = isRecordingVoice,
            onPickDeviceAudio = onPickDeviceAudio,
            onToggleRecord = onRecordVoiceover,
            onConfirm = close,
            title = "Sounds",
            showRecord = false
        )
        EditorTool.STICKER, EditorTool.CHANGE_STICKER -> StickerPanel(
            onSelectSticker = viewModel::addStickerLayer,
            details = project.details,
            showDetail = viewModel.detailPanel.collectAsStateWithLifecycle().value,
            onAddDetail = { viewModel.addDetail() },
            onDetails = { viewModel.setDetails(it) },
            playheadMs = playheadMs,
            onConfirm = close
        )
        EditorTool.EDIT_TEXT -> if (textLayer != null) {
            EditTextPanel(
                layer = textLayer,
                onChange = { updated -> viewModel.updateSelectedText(false) { updated } },
                onConfirm = close
            )
        }
        EditorTool.TEXT_STYLE, EditorTool.TEXT_SHADOW, EditorTool.TEXT_BACKGROUND -> if (textLayer != null) {
            // Toggles and chips are one undo step each; a slider drag is one step from start to release.
            val onPick: (TextLayer) -> Unit = { updated -> viewModel.updateSelectedText { updated } }
            val onDrag: (TextLayer) -> Unit = { updated -> viewModel.updateSelectedText(false) { updated } }
            when (tool) {
                EditorTool.TEXT_STYLE -> TextStylePanel(textLayer, onPick, close)
                EditorTool.TEXT_SHADOW -> TextShadowPanel(
                    textLayer, onPick, onDrag, viewModel::beginGesture, viewModel::endGesture, close
                )
                else -> TextBackgroundPanel(
                    textLayer, onPick, onDrag, viewModel::beginGesture, viewModel::endGesture, close
                )
            }
        }
        EditorTool.EDIT_AUDIO -> if (audioLayer != null) {
            AudioEditPanel(
                layer = audioLayer,
                playheadMs = playheadMs,
                onTrim = { s, e, undo -> viewModel.updateSelectedAudio(undo) { it.withTrim(s, e) } },
                onFades = { i, o, changedIn, undo -> viewModel.updateSelectedAudio(undo) { it.withFades(i, o, changedIn) } },
                onSeekLocal = { local ->
                    viewModel.pausePlayback()
                    viewModel.seekTo(audioLayer.startTimeMs + local)
                },
                onGestureStart = viewModel::beginGesture,
                onGestureEnd = viewModel::endGesture,
                onConfirm = close
            )
        }
        EditorTool.VOLUME -> when {
            audioLayer != null -> VolumePanel(
                volume = audioLayer.resolvedTransform(playheadMs - audioLayer.startTimeMs).volume,
                isMuted = audioLayer.isMuted,
                onVolumeChange = { v -> viewModel.updateSelectedOverlayTransform { it.copy(volume = v) } },
                onMuteToggle = { viewModel.updateSelectedAudio { it.copy(isMuted = !it.isMuted) } },
                onConfirm = close
            )
            pipLayer != null -> VolumePanel(
                volume = pipLayer.resolvedTransform(playheadMs - pipLayer.startTimeMs).volume,
                isMuted = pipLayer.isMuted,
                onVolumeChange = { v -> viewModel.updateSelectedOverlayTransform { it.copy(volume = v) } },
                onMuteToggle = { viewModel.updateSelectedPip { it.copy(isMuted = !it.isMuted) } },
                onConfirm = close
            )
            mainClip != null -> VolumePanel(
                volume = mainClip.resolvedTransform(playheadMs - project.mainClipStartMs(mainClip.id)).volume,
                isMuted = mainClip.isMuted,
                onVolumeChange = { v ->
                    if (selection is SelectionTarget.MainClip) viewModel.updateSelectedOverlayTransform { it.copy(volume = v) }
                    else viewModel.updateSelectedMainClip(false) { it.copy(volume = v) }
                },
                onMuteToggle = { viewModel.updateSelectedMainClip { it.copy(isMuted = !it.isMuted) } },
                onConfirm = close
            )
        }
        EditorTool.SPEED -> when {
            audioLayer != null -> SpeedPanel(
                speed = audioLayer.resolvedTransform(playheadMs - audioLayer.startTimeMs).speed,
                pitchPreserved = true,
                showPitchToggle = false,
                onSpeedChange = { s -> viewModel.updateSelectedOverlayTransform { it.copy(speed = s) } },
                onPitchToggle = {},
                onConfirm = close
            )
            pipLayer != null -> SpeedPanel(
                speed = pipLayer.resolvedTransform(playheadMs - pipLayer.startTimeMs).speed,
                pitchPreserved = true,
                showPitchToggle = false,
                onSpeedChange = { s -> viewModel.updateSelectedOverlayTransform { it.copy(speed = s) } },
                onPitchToggle = {},
                onConfirm = close
            )
            mainClip != null -> SpeedPanel(
                speed = mainClip.resolvedTransform(playheadMs - project.mainClipStartMs(mainClip.id)).speed,
                pitchPreserved = mainClip.pitchPreserved,
                showPitchToggle = true,
                onSpeedChange = { s ->
                    if (selection is SelectionTarget.MainClip) viewModel.updateSelectedOverlayTransform { it.copy(speed = s) }
                    else viewModel.updateSelectedMainClip(false) { it.copy(speed = s) }
                },
                onPitchToggle = { viewModel.updateSelectedMainClip { it.copy(pitchPreserved = !it.pitchPreserved) } },
                onConfirm = close
            )
        }
        EditorTool.VOICE_ENHANCE -> when {
            audioLayer != null -> VoiceEnhancePanel(
                enabled = audioLayer.voiceEnhance,
                onToggle = { viewModel.updateSelectedAudio { it.copy(voiceEnhance = !it.voiceEnhance) } },
                onConfirm = close
            )
            mainClip != null -> VoiceEnhancePanel(
                enabled = mainClip.voiceEnhance,
                onToggle = { viewModel.updateSelectedMainClip { it.copy(voiceEnhance = !it.voiceEnhance) } },
                onConfirm = close
            )
        }
        EditorTool.VOICE_EFFECT -> when {
            audioLayer != null -> VoiceEffectPanel(
                selected = audioLayer.voiceEffect,
                onSelect = { fx -> viewModel.updateSelectedAudio { it.copy(voiceEffect = fx) } },
                onConfirm = close
            )
            mainClip != null -> VoiceEffectPanel(
                selected = mainClip.voiceEffect,
                onSelect = { fx -> viewModel.updateSelectedMainClip { it.copy(voiceEffect = fx) } },
                onConfirm = close
            )
        }
        EditorTool.ENHANCE -> if (pipLayer != null) {
            EnhancePanel(
                enhance = pipLayer.enhance,
                onChange = { e -> viewModel.updateSelectedPip(false) { it.copy(enhance = e) } },
                onApplyAll = {},
                onConfirm = close
            )
        } else if (mainClip != null) {
            EnhancePanel(
                enhance = mainClip.enhance,
                onChange = { e -> viewModel.updateSelectedMainClip(false) { it.copy(enhance = e) } },
                onApplyAll = { viewModel.applyEnhanceToAll(mainClip.enhance) },
                onConfirm = close
            )
        }
        EditorTool.FILTER -> if (pipLayer != null) {
            FilterPanel(
                source = pipLayer.let { PreviewSource(it.uri, it.isVideo) },
                selected = pipLayer.filter,
                intensity = pipLayer.filterIntensity,
                onSelect = { f, i -> viewModel.updateSelectedPip(false) { it.copy(filter = f, filterIntensity = i) } },
                onApplyAll = {},
                onConfirm = close
            )
        } else if (mainClip != null) {
            FilterPanel(
                source = mainClip.let { PreviewSource(it.activeUri, it.type == ClipMediaType.VIDEO) },
                selected = mainClip.filter,
                intensity = mainClip.filterIntensity,
                onSelect = { f, i -> viewModel.updateSelectedMainClip(false) { it.copy(filter = f, filterIntensity = i) } },
                onApplyAll = { viewModel.applyFilterToAll(mainClip.filter, mainClip.filterIntensity) },
                onConfirm = close
            )
        }
        EditorTool.EFFECT -> {
        val fxLayerId by viewModel.editingFxLayerId.collectAsStateWithLifecycle()
        val ownerFxEdit by viewModel.ownerFxEdit.collectAsStateWithLifecycle()
        val fxLayer = fxLayerId?.let { id -> project.effectLayers.firstOrNull { it.id == id } }
        if (fxLayer != null && mainClip != null) {
            // An Effect-lane item: every effect on the timeline keeps its own values.
            EffectPanel(
                source = PreviewSource(mainClip.activeUri, mainClip.type == ClipMediaType.VIDEO),
                selected = fxLayer.effect, selectedRef = fxLayer.ref,
                intensity = fxLayer.intensity,
                speed = fxLayer.speed, size = fxLayer.size, blend = fxLayer.blend,
                onKnob = { k, v -> viewModel.setEffectKnob(k, v) },
                onSelect = { fx, i -> viewModel.applyEffect(fx, i) },
                onUseCatalogEffect = viewModel::applyRemoteEffect,
                onConfirm = close
            )
        } else if (pipLayer != null) {
            EffectPanel(
                source = PreviewSource(pipLayer.uri, pipLayer.isVideo),
                selected = pipLayer.effect, selectedRef = pipLayer.effectRef,
                intensity = pipLayer.effectIntensity,
                speed = pipLayer.effectSpeed, size = pipLayer.effectSize, blend = pipLayer.effectBlend,
                onKnob = { k, v -> viewModel.setEffectKnob(k, v) },
                onSelect = { fx, i -> viewModel.applyEffect(fx, i) },
                onUseCatalogEffect = viewModel::applyRemoteEffect,
                onConfirm = close
            )
        } else if (mainClip != null) {
            // Opened to ADD an effect: nothing is highlighted (the clip's old effect is not the one being edited).
            val showOwn = ownerFxEdit
            EffectPanel(
                source = PreviewSource(mainClip.activeUri, mainClip.type == ClipMediaType.VIDEO),
                selected = if (showOwn) mainClip.effect else VideoEffectPreset.NONE,
                selectedRef = if (showOwn) mainClip.effectRef else "",
                intensity = if (showOwn) mainClip.effectIntensity else 0.7f,
                speed = if (showOwn) mainClip.effectSpeed else 1f,
                size = if (showOwn) mainClip.effectSize else 1f,
                blend = if (showOwn) mainClip.effectBlend else 1f,
                onKnob = { k, v -> viewModel.setEffectKnob(k, v) },
                onSelect = { fx, i -> viewModel.applyEffect(fx, i) },
                onUseCatalogEffect = viewModel::applyRemoteEffect,
                onConfirm = close
            )
        }
        }
        EditorTool.CROP -> {
            val cropRatio by viewModel.cropRatio.collectAsStateWithLifecycle()
            val playing by viewModel.isPlaying.collectAsStateWithLifecycle()
            val resetCrop = {
                viewModel.setCropRatio(CropRatio.FREE)
                if (pipLayer != null) viewModel.updateSelectedPip(false) { it.copy(cropRect = NormalizedRect()) }
                else viewModel.updateSelectedMainClip(false) { it.copy(cropRect = NormalizedRect()) }
            }
            if (pipLayer != null || mainClip != null) {
                CropPanel(
                    ratio = cropRatio,
                    isPlaying = playing,
                    onRatio = { viewModel.setCropRatio(it) },
                    onReset = { resetCrop() },
                    onRestart = { viewModel.pausePlayback(); viewModel.seekTo(0L) },
                    onPlayPause = { viewModel.togglePlayPause() },
                    onConfirm = { viewModel.pausePlayback(); close() }
                )
            }
        }
        EditorTool.ROTATE -> when {
            textLayer != null -> RotatePanel(
                rotationDegrees = textLayer.resolvedTransform(playheadMs - textLayer.startTimeMs).rotationZ,
                flipH = textLayer.flipH,
                flipV = textLayer.flipV,
                onUpdate = { r, fh, fv -> viewModel.setOverlayRotateFlip(selection, r, fh, fv) },
                onConfirm = close
            )
            stickerLayer != null -> RotatePanel(
                rotationDegrees = stickerLayer.resolvedTransform(playheadMs - stickerLayer.startTimeMs).rotationZ,
                flipH = stickerLayer.flipH,
                flipV = stickerLayer.flipV,
                onUpdate = { r, fh, fv -> viewModel.setOverlayRotateFlip(selection, r, fh, fv) },
                onConfirm = close
            )
            pipLayer != null -> RotatePanel(
                rotationDegrees = pipLayer.resolvedTransform(playheadMs - pipLayer.startTimeMs).rotationZ,
                flipH = pipLayer.flipH,
                flipV = pipLayer.flipV,
                onUpdate = { r, fh, fv -> viewModel.setOverlayRotateFlip(selection, r, fh, fv) },
                onConfirm = close
            )
            mainClip != null -> RotatePanel(
                rotationDegrees = mainClip.resolvedTransform(playheadMs - project.mainClipStartMs(mainClip.id)).rotationZ,
                flipH = mainClip.flipH,
                flipV = mainClip.flipV,
                onUpdate = { r, fh, fv ->
                    if (selection is SelectionTarget.MainClip) viewModel.setOverlayRotateFlip(selection, r, fh, fv)
                    else viewModel.updateSelectedMainClip(false) { it.copy(rotationDegrees = r, flipH = fh, flipV = fv) }
                },
                onConfirm = close
            )
        }
        EditorTool.OPACITY -> when {
            textLayer != null -> OpacityPanel(
                textLayer.resolvedTransform(playheadMs - textLayer.startTimeMs).opacity,
                { o -> viewModel.updateSelectedOverlayTransform { it.copy(opacity = o) } }, close
            )
            stickerLayer != null -> OpacityPanel(
                stickerLayer.resolvedTransform(playheadMs - stickerLayer.startTimeMs).opacity,
                { o -> viewModel.updateSelectedOverlayTransform { it.copy(opacity = o) } }, close
            )
            pipLayer != null -> OpacityPanel(
                pipLayer.resolvedTransform(playheadMs - pipLayer.startTimeMs).opacity,
                { o -> viewModel.updateSelectedOverlayTransform { it.copy(opacity = o) } }, close
            )
            mainClip != null -> OpacityPanel(
                mainClip.resolvedTransform(playheadMs - project.mainClipStartMs(mainClip.id)).opacity,
                { o ->
                    if (selection is SelectionTarget.MainClip) viewModel.updateSelectedOverlayTransform { it.copy(opacity = o) }
                    else viewModel.updateSelectedMainClip(false) { it.copy(opacity = o) }
                },
                close
            )
        }
        EditorTool.BLEND -> if (pipLayer != null) {
            BlendPanel(
                selected = pipLayer.blendMode,
                onSelect = { m -> viewModel.updateSelectedPip(true) { it.copy(blendMode = m) } },
                onConfirm = close
            )
        }
        EditorTool.ANIMATION -> when {
            textLayer != null -> AnimationPanel(textLayer.animation, { a -> viewModel.updateSelectedText(false) { it.copy(animation = a) } }, close)
            stickerLayer != null -> AnimationPanel(stickerLayer.animation, { a -> viewModel.updateSelectedSticker(false) { it.copy(animation = a) } }, close)
            pipLayer != null -> AnimationPanel(pipLayer.animation, { a -> viewModel.updateSelectedPip(false) { it.copy(animation = a) } }, close, source = pipLayer.let { PreviewSource(it.uri, it.isVideo) })
            mainClip != null -> AnimationPanel(mainClip.animation, { a -> viewModel.updateSelectedMainClip(false) { it.copy(animation = a) } }, close, source = mainClip.let { PreviewSource(it.activeUri, it.type == ClipMediaType.VIDEO) })
        }
        EditorTool.TRANSITION -> if (mainClip != null) {
            val idx = project.clips.indexOfFirst { it.id == mainClip.id }
            val nextClip = project.clips.getOrNull(idx + 1)
            val progress = if (idx >= 0 && nextClip != null && mainClip.transition.type != TransitionType.NONE) {
                val half = ClipTransition.halfMs(mainClip.transition, mainClip.timelineDurationMs, nextClip.timelineDurationMs)
                val start = ClipTransition.windowStartMs(project.mainClipStartMs(mainClip.id), mainClip.timelineDurationMs, half)
                ClipTransition.windowProgress(start, half, playheadMs)
            } else 0f
            TransitionPanel(
                source = mainClip.let { PreviewSource(it.activeUri, it.type == ClipMediaType.VIDEO) },
                nextSource = nextClip?.let { PreviewSource(it.activeUri, it.type == ClipMediaType.VIDEO) },
                transition = mainClip.transition,
                hasNextClip = idx >= 0 && idx < project.clips.lastIndex,
                progress = progress,
                onChange = { t -> viewModel.updateSelectedMainClip(false) { it.copy(transition = t) } },
                onSeekToStart = { viewModel.goToTransitionStart(play = false) },
                onPlayFromStart = { viewModel.goToTransitionStart(play = true) },
                onConfirm = close
            )
        }
        EditorTool.MASK -> if (pipLayer != null) {
            MaskPanel(pipLayer.resolvedMask(playheadMs - pipLayer.startTimeMs), { m -> viewModel.updateSelectedMask(m) }, close)
        } else if (mainClip != null) {
            MaskPanel(mainClip.resolvedMask(playheadMs - project.mainClipStartMs(mainClip.id)), { m -> viewModel.updateSelectedMask(m) }, close)
        }
        EditorTool.CUTOUT -> if (pipLayer != null) {
            CutoutPanel(pipLayer.cutout, { c -> viewModel.updateSelectedPip(false) { it.copy(cutout = c) } }, close)
        } else if (mainClip != null) {
            CutoutPanel(mainClip.cutout, { c -> viewModel.updateSelectedMainClip(false) { it.copy(cutout = c) } }, close)
        }
        EditorTool.STABILIZER -> if (mainClip != null) {
            StabilizerPanel(mainClip.stabilizer, { s -> viewModel.updateSelectedMainClip { it.copy(stabilizer = s) } }, close)
        }
        EditorTool.PRECUT -> if (mainClip != null) {
            PrecutPanel(
                clip = mainClip,
                onUpdateTrim = { s, e -> viewModel.updateSelectedMainClip(false) { it.copy(trimStartMs = s, trimEndMs = e) } },
                onConfirm = close
            )
        }
        // Keyframe has no panel any more: the icon adds / removes a keyframe at the playhead directly.
        EditorTool.KEYFRAME -> Unit
        else -> Unit
    }
}

/** A separate restart scope: state read inside [content] invalidates only [content]. */
@Composable
private fun PlayheadScope(content: @Composable () -> Unit) = content()
