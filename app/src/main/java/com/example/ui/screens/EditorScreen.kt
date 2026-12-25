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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalDensity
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
 * Height (dp) of the Main Timeline strip on the Crop page: ruler (26dp) + main
 * track (52dp) + padding, the Main Timeline exactly as it always looked.
 * Everywhere else the original layout stands: a gallery / panel open means
 * ONLY the gallery, all the way up to the Player Control Toolbar, with no
 * timeline shown at all; with no gallery open, the Main Timeline workspace is
 * under that toolbar in every option section, main track pinned with the other
 * timelines scrolling below it. The canvas never changes size.
 */
internal const val MAIN_TIMELINE_STRIP_HEIGHT_DP = 86f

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
    // Autosave is debounced while editing; leaving the editor writes the last state at once.
    DisposableEffect(Unit) { onDispose { viewModel.flushSave() } }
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
    val isPreparingPlayback by viewModel.isPreparingPlayback.collectAsStateWithLifecycle()
    val processingLabel by viewModel.processingLabel.collectAsStateWithLifecycle()
    val isFullscreen by viewModel.isFullscreenPreview.collectAsStateWithLifecycle()
    val compareOriginal by viewModel.compareOriginal.collectAsStateWithLifecycle()
    val backgroundEraserActive by viewModel.backgroundEraserActive.collectAsStateWithLifecycle()
    val adjustBusy by viewModel.adjustBusy.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val musicProgress by com.example.media.MusicAnalyzer.progress.collectAsStateWithLifecycle()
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
    // Effect "Object" picker: an OVERLAY above the bottom toolbar (drawn over
    // the timeline's bottom edge), never a layout row of its own. As a row it
    // added ~110 dp above the toolbar while open, so opening it, closing it,
    // or deselecting the effect shrank/grew the timeline and the playhead
    // jumped. As an overlay the timeline and toolbar heights never change.
    var objectPicker by remember { mutableStateOf(false) }
    LaunchedEffect(selectedFxId) { if (selectedFxId == null) objectPicker = false }
    var section by remember { mutableStateOf(TimelineSection.VIDEO) }
    // The main timeline workspace is a place of its own: selecting a clip / opening an
    // option leaves it, and tapping outside to deselect stays in that option's
    // workspace — except Edit/Stickers, whose section toolbar is empty, so
    // deselecting there returns to the root (previous) state instead of leaving
    // an empty bottom toolbar. The toolbar back button also returns here.
    var inMainWorkspace by remember { mutableStateOf(true) }
    LaunchedEffect(openSection) { openSection?.let { section = it.timeline } }
    // A selected / newly added Detail always brings up the Sticker timeline it lives on.
    // A selected Filter / Adjust item likewise brings up the lane it lives on, so it is always
    // visible as its own timeline item (select / move / trim / edit it there).
    var previousFxId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedFxId) {
        // Same empty-toolbar guard for effect/detail items (e.g. a Detail lives in
        // the Stickers section): deselecting returns to the root state.
        if (previousFxId != null && selectedFxId == null &&
            selection is SelectionTarget.None
        ) {
            val remaining = com.example.ui.editor.sectionAfterDeselect(openSection)
            if (remaining == null && openSection != null) {
                openSection = null
                inMainWorkspace = true
                section = TimelineSection.VIDEO
            }
        }
        previousFxId = selectedFxId
        if (project.details.any { it.id == selectedFxId }) {
            openSection = ToolbarSection.STICKER
            section = TimelineSection.STICKER
        } else if (project.effectLayers.any { it.id == selectedFxId && it.isVisualizerItem }) {
            openSection = ToolbarSection.VISUALIZER
            section = TimelineSection.VISUALIZER
        } else if (project.effectLayers.any { it.id == selectedFxId && it.isColorItem }) {
            section = TimelineSection.FILTER
        } else if (project.effectLayers.any { it.id == selectedFxId }) {
            openSection = ToolbarSection.EFFECT
            section = TimelineSection.EFFECT
        }
        if (selectedFxId != null) inMainWorkspace = false
    }
    // Filters / Adjust opened from a clip's own tools: show the lane the new item will be added to,
    // instead of the main track where the item could never be seen.
    LaunchedEffect(activeTool) {
        if (activeTool == EditorTool.FILTER || activeTool == EditorTool.ENHANCE) {
            section = TimelineSection.FILTER
        }
        if (activeTool == EditorTool.VISUALIZER) {
            openSection = ToolbarSection.VISUALIZER
            section = TimelineSection.VISUALIZER
        }
    }
    var previousSelection by remember { mutableStateOf<SelectionTarget>(SelectionTarget.None) }
    LaunchedEffect(selection) {
        // Deselecting (tap outside the timeline / tapping the item again) in a
        // section with an empty toolbar returns to the root state; it must not
        // strand the user on a toolbar holding only "<".
        if (previousSelection !is SelectionTarget.None && selection is SelectionTarget.None) {
            val remaining = com.example.ui.editor.sectionAfterDeselect(openSection)
            if (remaining == null && openSection != null) {
                openSection = null
                inMainWorkspace = true
                section = TimelineSection.VIDEO
            }
        }
        previousSelection = selection
        if (selection !is SelectionTarget.None) inMainWorkspace = false
        val target = ToolbarSection.forSelection(selection) ?: return@LaunchedEffect
        // Effects / Filters keep their own toolbar and timeline while a clip is picked for them.
        val keep = openSection?.ownsToolbarWhileSelected == true &&
            (selection is SelectionTarget.MainClip || selection is SelectionTarget.Pip)
        if (!keep) { openSection = target; section = target.timeline }
    }

    // What is actually drawn this frame. Deselecting in Edit/Stickers must
    // land on the root toolbar + main workspace in the SAME frame (see
    // effectiveWorkspace): waiting for the LaunchedEffects above to sync the
    // state vars left one frame with no toolbar at all, which expanded the
    // timeline and made the toolbar and playhead jump / vanish / return.
    val workspace = effectiveWorkspace(selection, selectedFxId, openSection, inMainWorkspace, section)
    val effectiveOpenSection = workspace.openSection
    val effectiveInMainWorkspace = workspace.inMainWorkspace
    val effectiveSection = workspace.section

    // Prewarm, off the main thread and after the editor's first frames, what
    // the galleries otherwise load synchronously on their first click:
    // catalog indexes + uploaded items (disk reads in CatalogStore's
    // constructor) and the fixed gallery preview picture (a JPEG decode in
    // composition). Without this the first Visualizer tap paid for all of it
    // before the panel could appear.
    LaunchedEffect(Unit) {
        // No delay: start at once (still off the main thread, so the editor's
        // first frames are not blocked). With the old 250 ms delay, a quick
        // first Visualizer tap could still arrive before the prewarm had even
        // started. The Visualizer tile shaders are warmed too, so their first
        // compile is not paid on entry either.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.example.catalog.UploadedItems.init(context.applicationContext)
            com.example.catalog.CatalogStore.get(context.applicationContext)
            prewarmGalleryPreviewPictures(context.applicationContext)
            com.example.ui.editor.prewarmVisualizerTileShaders()
        }
    }

    // Keyframe icon state: a keyframe under the playhead counts as selected (icon shows minus).
    // Every timeline supports keyframes: layers, and Effect / Filter / Adjust /
    // Visualizer / Detail items (and effects sitting on a clip / overlay) alike.
    val kfInfo = project.overlayKeyframeInfo(selection)
    val fxKfTimes: List<Long>? = selectedFxId?.let { id ->
        project.effectLayers.firstOrNull { it.id == id }?.let { l -> l.keyframes.map { l.startMs + it.timeMs } }
            ?: project.details.firstOrNull { it.id == id }?.let { d -> d.keyframes.map { d.startMs + it.timeMs } }
            ?: project.clips.firstOrNull { it.id == id && it.effect != VideoEffectPreset.NONE }
                ?.let { c -> c.effectKeyframes.map { project.mainClipStartMs(c.id) + c.effectOffsetMs - c.effectLeadMs + it.timeMs } }
            ?: project.pipLayers.firstOrNull { it.id == id && it.effect != VideoEffectPreset.NONE }
                ?.let { pip -> pip.effectKeyframes.map { pip.startTimeMs + pip.effectOffsetMs - pip.effectLeadMs + it.timeMs } }
    }
    val keyframeEnabled = kfInfo != null || fxKfTimes != null
    val keyframeSelected by remember(kfInfo, fxKfTimes) {
        derivedStateOf {
            (kfInfo != null && KeyframeEngine.keyframeAt(kfInfo.first, playheadState.value - kfInfo.second) != null) ||
                (fxKfTimes?.any { kotlin.math.abs(it - playheadState.value) <= 40L } == true)
        }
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
    var fitBtnRect by remember { mutableStateOf(Rect.Zero) }

    // Before/After is temporary and per layer: it exists only while a specific layer is selected, and is
    // switched back to "After" whenever the selection changes (another layer, or leaving layer editing).
    val layerBeingEdited = selection !is SelectionTarget.None
    val compareActive = compareOriginal && layerBeingEdited
    LaunchedEffect(selection) { viewModel.setCompareOriginal(false) }
    LaunchedEffect(layerBeingEdited) {
        if (!layerBeingEdited) {
            compareBtnRect = Rect.Zero
            fitBtnRect = Rect.Zero
        }
    }

    // Media pickers: every photo / video choice uses the shared gallery picker (Recent folders, All / Videos / Photos).
    val mediaPicker = LocalMediaPicker.current

    val pickAppendMedia: () -> Unit = {
        mediaPicker.pick(PickKind.IMAGE_AND_VIDEO, NO_PICK_LIMIT) { picks ->
            viewModel.appendMainClips(picks.map { it.uri to it.isVideo })
        }
    }

    val pickPip: () -> Unit = {
        mediaPicker.pick(PickKind.IMAGE_AND_VIDEO, 1) { picks ->
            val p = picks.first()
            viewModel.addPipLayer(p.uri, p.isVideo)
        }
    }

    val pickReplace: () -> Unit = {
        mediaPicker.pick(PickKind.IMAGE_AND_VIDEO, 1) { picks ->
            val p = picks.first()
            viewModel.replaceSelectedMedia(p.uri, p.isVideo)
        }
    }

    val pickBgImage: () -> Unit = {
        mediaPicker.pick(PickKind.IMAGE_ONLY, 1) { picks ->
            val uri = picks.first().uri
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
    val pickExtractAudio: () -> Unit = {
        mediaPicker.pick(PickKind.VIDEO_ONLY, 1) { picks -> viewModel.extractAudioFromVideo(picks.first().uri) }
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

    // Pictures, videos, audio and subtitles picked with a panel's Upload File button.
    LaunchedEffect(viewModel) {
        com.example.media.UniversalImport.toProject.collect { viewModel.addImported(it) }
    }

    // Trigger external pickers immediately when PIP or Replace tool opens
    LaunchedEffect(activeTool) {
        when (activeTool) {
            EditorTool.PIP -> {
                viewModel.closeToolPanel()
                pickPip()
            }
            EditorTool.EXTRACT_AUDIO -> {
                viewModel.closeToolPanel()
                // On a selected main / overlay video clip it extracts THAT clip's audio onto
                // the audio timeline (and mutes the clip); from the Audio section, where no
                // clip is selected, it picks a video from the gallery instead.
                if (selection is SelectionTarget.MainClip || selection is SelectionTarget.Pip) {
                    viewModel.extractAudioFromSelectedClip()
                } else {
                    pickExtractAudio()
                }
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
                    audioFileLauncher.launch(arrayOf("audio/*", "video/*", "application/ogg", "application/octet-stream"))
                } else {
                    pickReplace()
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
            selectedFxId != null -> viewModel.selectEffect(null)
            // Same one-click target as the toolbar "<" button: a selected main-timeline
            // clip goes straight back to the root toolbar (its section toolbar is empty,
            // so stopping there needed a second press), and an open section with nothing
            // selected goes back to the root instead of leaving the editor.
            selection !is SelectionTarget.None || effectiveOpenSection != null -> {
                val (nextSel, nextSection) = toolbarBackTarget(selection, effectiveOpenSection)
                viewModel.selectTarget(nextSel)
                openSection = nextSection
                if (nextSection == null) inMainWorkspace = true
            }
            else -> onClose()
        }
    }
    // While the app is working, the back button does nothing (it would leave a half-finished job behind).
    BackHandler(enabled = processingLabel != null) { }

    // The Main Timeline, as one shared piece of UI for the editor workspace (below
    // the Player Control Toolbar, in every option section) and for the Crop page.
    // A gallery / panel open replaces it entirely, as before: only the gallery is
    // shown then, all the way up to the Player Control Toolbar. Same callbacks
    // everywhere, so seeking, selecting, trimming, moving and adding clips work
    // identically in every option.
    val timelineContent: @Composable (Modifier) -> Unit = { modifier ->
        PlayheadScope {
            TimelineView(
                project = project,
                playheadMs = playheadState.value,
                isPlaying = isPlaying,
                selection = selection,
                section = effectiveSection,
                onSeek = { viewModel.seekTo(it) },
                onSelectTarget = { viewModel.selectTarget(it) },
                onMuteToggle = { viewModel.toggleMuteActiveOrAll() },
                onSetCover = { viewModel.openCoverTool() },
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
                inMainWorkspace = effectiveInMainWorkspace,
                // On the Crop page only the Main Timeline strip (ruler + main
                // track) is shown; in the editor this is the full workspace.
                mainOnly = activeTool == EditorTool.CROP,
                onTrimOverlay = { target, dStart, dEnd -> viewModel.trimOverlayEdge(target, dStart, dEnd) },
                onOpenTransition = { clip -> viewModel.openTransitionForClip(clip.id) },
                onSwapClips = { a, b -> viewModel.swapMainClips(a, b) },
                onAppendMedia = { pickAppendMedia() },
                onGestureStart = { viewModel.beginGesture() },
                onGestureEnd = { viewModel.endGesture() },
                onPausePlayback = { viewModel.pausePlayback() },
                modifier = modifier
            )
        }
    }

    CutFlowTheme(darkTheme = true) {
      Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = StudioBg
        ) { innerPadding ->
            val latestSelection by rememberUpdatedState(selection)
            val latestSelectedFxId by rememberUpdatedState(selectedFxId)
            val latestActiveTool by rememberUpdatedState(activeTool)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .onGloballyPositioned { rootOrigin = it.positionInWindow() }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            // Final pass: by then every button / handle / layer has had its chance and
                            // a tap it took is marked consumed. Only an unconsumed tap on empty area
                            // clears the selection - a consumed one (Fit / Fill, Compare, playback,
                            // transform handles, ...) must never deselect first and break its action.
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                            val up = waitForUpOrCancellation(PointerEventPass.Final)
                            if (up != null && !up.isConsumed &&
                                (up.position - down.position).getDistance() < viewConfiguration.touchSlop &&
                                // A selected Effect / Visualizer / Detail item
                                // counts too: it is selected by id with the
                                // layer selection empty, and tapping outside
                                // used to leave it selected (the user tapped
                                // again and again, then a later tap inside
                                // the timeline cleared it with a jump).
                                (latestSelection !is SelectionTarget.None ||
                                    latestSelectedFxId != null) &&
                                latestActiveTool == null
                            ) {
                                val p = rootOrigin + up.position
                                if (!timelineRect.contains(p) && !toolbarRect.contains(p) && !panelRect.contains(p) && !keyframeBtnRect.contains(p) && !compareBtnRect.contains(p) && !fitBtnRect.contains(p) && !playBtnRect.contains(p)) {
                                    viewModel.selectTarget(SelectionTarget.None)
                                }
                            }
                        }
                    }
            ) {
                // Original layout: the canvas never changes size, and a gallery /
                // panel open takes ALL the height under the Player Control
                // Toolbar — only the gallery is shown then, no timeline at all,
                // exactly as before. With no gallery open, the Main Timeline
                // workspace is under that toolbar in every option section
                // (ruler + pinned main track, the other timelines scrolling
                // below it), above the bottom toolbar.
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val navBottom = with(LocalDensity.current) {
                        WindowInsets.navigationBars.getBottom(this).toDp()
                    }
                    // The one and only canvas height, in every state: the same
                    // height the old 0.62 / 0.34 weights gave in the timeline
                    // state (52 top bar + 44 player controls + 66 bottom toolbar
                    // + nav bar are the fixed bars around it). It does not depend
                    // on which option, panel or section is open — and never on
                    // the keyboard: while the keyboard is up the window is
                    // shorter, but the canvas is still sized from the FULL
                    // height, so typing can never move or resize it.
                    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
                    var fullHeight by remember { mutableStateOf(maxHeight) }
                    SideEffect { if (imeBottom == 0) fullHeight = maxHeight }
                    val canvasHeight = ((fullHeight - 52.dp - 44.dp - 66.dp - navBottom) *
                        (0.62f / 0.96f)).coerceAtLeast(0.dp)
                Column(modifier = Modifier.fillMaxSize()) {
                    // 1. Top Studio Header matching Screenshot 1 & 3
                    if (!isFullscreen) {
                        EditorTopBar(
                            resolutionLabel = exportState.resolution.shortTag,
                            onClose = onClose,
                            onSearchTools = { showToolSearchDialog = true },
                            onCycleResolution = {
                                // Only resolutions the source + device check approved are cycled.
                                viewModel.cycleExportResolution()
                            },
                            onExport = { viewModel.showExportDialog() }
                        )
                    }

                    // 2. Real-time Preview Stage (with the floating per-layer Before/After toggle)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            // Fullscreen preview (toggled by the user) still takes
                            // everything; otherwise ALWAYS the same fixed canvas
                            // height, whatever option or panel is open.
                            .then(if (isFullscreen) Modifier.weight(1f) else Modifier.height(canvasHeight))
                            // Adjust open: touch and hold the preview to see the original, let go to see the edit.
                            .holdToCompare(activeTool == EditorTool.ENHANCE) { viewModel.setCompareOriginal(it) }
                    ) {
                    PlayheadScope {
                    PreviewCanvas(
                        onDetailsChange = { viewModel.setDetails(it) },
                        selectedDetailId = selectedFxId,
                        onSelectDetail = { viewModel.selectDetailOnCanvas(it) },
                        selectedVisualizer = project.effectLayers.firstOrNull {
                            it.id == selectedFxId && it.isVisualizerItem
                        },
                        onVisualizerTransform = { x, y, sz -> viewModel.setVisualizerCanvasTransform(x, y, sz) },
                        project = project,
                        playheadMs = playheadState.value,
                        isPlaying = isPlaying,
                        selection = selection,
                        activeTool = activeTool,
                        doodle = viewModel.doodle.collectAsStateWithLifecycle().value,
                        onDoodleStroke = { viewModel.addDoodleStroke(it) },
                        onDoodleErase = { x, y, r -> viewModel.eraseDoodleAt(x, y, r) },
                        compareOriginal = compareActive,
                        modifier = Modifier.fillMaxSize(),
                        onSelectTarget = { viewModel.selectTarget(it) },
                        onTransformLayer = { target, t -> viewModel.updateLayerTransform(target, t) },
                        onTextBoxWidth = { target, w, t -> viewModel.setTextBoxWidth(target, w, t) },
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

                    // Eyedropper: while armed, a tap anywhere on the canvas / preview
                    // picks that spot's colour for the tool that armed it.
                    EyedropperOverlay()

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
                            shape = CircleShape,
                            color = if (compareOriginal) CyanPrimary else Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 12.dp, bottom = 12.dp)
                                .size(40.dp)
                                .alpha(0.5f)
                                .onGloballyPositioned { compareBtnRect = it.boundsInWindow() }
                                // Touch and hold = Before (original); let go = After (edited).
                                .pointerInput(Unit) {
                                    detectTapGestures(onPress = {
                                        viewModel.setCompareOriginal(true)
                                        try { tryAwaitRelease() } finally { viewModel.setCompareOriginal(false) }
                                    })
                                }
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

                    // Frame Fit / Fill: one icon on the canvas, right above the Before / After button. Each tap flips
                    // Fit <-> Fill in the same place; it is hidden while no clip / layer is selected.
                    if (layerBeingEdited && !capturing) {
                        // An overlay is selected: the icon fits / fills THAT overlay; otherwise it is the main frame fit.
                        val pipId = (selection as? SelectionTarget.Pip)?.layerId
                        val overlayMode by produceState<OverlayFitMode?>(null, selection, project, playheadState.value) {
                            value = if (pipId != null) viewModel.selectedOverlayFitMode(pipId) else null
                        }
                        val fillNow = if (pipId != null) overlayMode == OverlayFitMode.FILL else project.fitModeFill
                        Surface(
                            onClick = {
                                if (pipId != null) viewModel.toggleOverlayFitFill(pipId)
                                else viewModel.setFrameFit(!fillNow)
                            },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 12.dp, bottom = 60.dp)
                                .size(40.dp)
                                .alpha(0.5f)
                                .onGloballyPositioned { fitBtnRect = it.boundsInWindow() }
                                .testTag("editor_frame_fit")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    if (fillNow) Icons.Rounded.Fullscreen else Icons.Rounded.FitScreen,
                                    contentDescription = if (fillNow) "Frame: Fill (tap for Fit)" else "Frame: Fit (tap for Fill)",
                                    tint = StudioTextPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                    // Background Eraser open: the canvas is locked. This overlay
                    // consumes every canvas touch, so the picture/layer cannot be
                    // moved, resized or rotated and no other element on the canvas
                    // can be clicked or selected until the eraser closes. The
                    // canvas size/position and the Player Control Toolbar below
                    // are untouched.
                    if (backgroundEraserActive) {
                        Box(
                            modifier = Modifier.fillMaxSize()
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(
                                            requireUnconsumed = false,
                                            pass = PointerEventPass.Initial
                                        )
                                        down.consume()
                                        var pressed = true
                                        while (pressed) {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                            event.changes.forEach { it.consume() }
                                            pressed = event.changes.any { it.pressed }
                                        }
                                    }
                                }
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.Black.copy(alpha = 0.55f),
                                modifier = Modifier.align(Alignment.TopCenter)
                                    .padding(top = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        horizontal = 10.dp, vertical = 5.dp
                                    ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.Lock,
                                        contentDescription = "Canvas locked",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        "Background Eraser - canvas locked",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                    }

                    // 3. Playback Controls Bar matching Screenshot 1 & 3
                    PlaybackControlStrip(
                        isPlaying = isPlaying,
                        isPreparing = isPreparingPlayback,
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
                        // 4. Gallery / panel OR Main Timeline workspace, as before.
                        // A gallery open means ONLY the gallery: it goes all the
                        // way up to the Player Control Toolbar and no timeline
                        // (main or any other) is shown. With no gallery open, the
                        // Main Timeline workspace is here in every option section,
                        // directly under that toolbar, display unchanged.
                        // Edit Text never takes the workspace: its input box floats
                        // above the keyboard (below), the layout behind it unchanged.
                        val panelTool = activeTool?.takeIf { it != EditorTool.EDIT_TEXT }
                        if (panelTool == null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .onGloballyPositioned { timelineRect = it.boundsInWindow() }
                                    .testTag("main_timeline")
                            ) {
                                timelineContent(Modifier.fillMaxSize())
                                // Object picker overlay: floats over the
                                // timeline's bottom edge; opening/closing it
                                // (or deselecting) never resizes the timeline
                                // or the toolbar, so the playhead stays put.
                                val pickerFxId = selectedFxId
                                if (objectPicker && pickerFxId != null) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                    ) {
                                        com.example.ui.editor.EffectObjectPicker(
                                            project = project,
                                            effectId = pickerFxId,
                                            onToggle = { viewModel.toggleSelectedEffectObject(it) }
                                        )
                                    }
                                }
                            }
                        }

                        // 5. Active Tool Sub-Panel / gallery: all the height under
                        // the Player Control Toolbar, its original size and system,
                        // controls scrolling inside it.
                        if (panelTool != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .onGloballyPositioned { panelRect = it.boundsInWindow() }
                            ) {
                                PlayheadScope {
                                    ActiveToolPanelHost(
                                        tool = panelTool,
                                        project = project,
                                        selection = selection,
                                        playheadMs = playheadState.value,
                                        isRecordingVoice = isRecordingVoice,
                                        viewModel = viewModel,
                                        onPickBgImage = { pickBgImage() },
                                        onPickDeviceAudio = { audioFileLauncher.launch(arrayOf("audio/*", "video/*", "application/ogg", "application/octet-stream")) },
                                        onRecordVoiceover = requestVoiceover
                                    )
                                }
                            }
                        }

                        // 6. Bottom Contextual Layer Toolbar (hidden while a gallery / panel is open, as before)
                        if (activeTool == null) {
                            // An effect sitting on a clip is selected (the clip is not): Change / Delete for just that effect.
                            // The selected Effect / Filter / Adjust / Detail item owns the toolbar, even
                            // while the clip it was just applied to is still the canvas selection.
                            val fxOwnerId = selectedFxId
                            val fxLabel = fxOwnerId?.let { id ->
                                project.clips.firstOrNull { it.id == id && it.effect != VideoEffectPreset.NONE }?.effect?.label
                                    ?: project.pipLayers.firstOrNull { it.id == id && it.effect != VideoEffectPreset.NONE }?.effect?.label
                                    ?: project.effectLayers.firstOrNull { it.id == id }?.let { l ->
                                        if (l.isColorItem) l.colorLabel()
                                        else com.example.model.effectLabel(l.effect, l.ref)
                                    }
                                    ?: project.details.firstOrNull { it.id == id }?.let { d ->
                                        "Detail · " + com.example.model.DetailShader.types.getOrElse(d.type) { "Detail" }
                                    }
                            }
                            val isDetail = project.details.any { it.id == fxOwnerId }
                            val effectActions = if (fxLabel == null) null else buildList<ToolbarAction> {
                                // Re-edit first: Adjust reopens this item's own panel (effect knobs /
                                // filter + intensity / adjust sliders / detail controls).
                                add(ToolbarAction("effect_adjust", "Adjust", iconForTool(EditorTool.ENHANCE)) { viewModel.adjustSelectedEffect() })
                                add(ToolbarAction("effect_change", "Change", Icons.Outlined.SwapHoriz) { viewModel.changeSelectedEffect() })
                                if (isDetail || project.effectLayers.any { it.id == fxOwnerId }) {
                                    add(ToolbarAction("effect_copy", "Copy", iconForTool(EditorTool.COPY)) { viewModel.copySelectedEffect() })
                                }
                                if (isDetail) {
                                    add(ToolbarAction("effect_split", "Split", iconForTool(EditorTool.SPLIT)) { viewModel.splitSelectedDetail() })
                                    add(ToolbarAction("effect_duplicate", "Duplicate", iconForTool(EditorTool.DUPLICATE)) { viewModel.duplicateSelectedDetail() })
                                } else if (project.effectLayers.any { it.id == fxOwnerId }) {
                                    // Effect / Filter / Adjust items split at the playhead, like other timeline items.
                                    add(ToolbarAction("effect_split", "Split", iconForTool(EditorTool.SPLIT)) { viewModel.splitSelectedEffect() })
                                    add(ToolbarAction("effect_object", "Object", Icons.Outlined.Layers) { objectPicker = !objectPicker })
                                } else {
                                    add(ToolbarAction("effect_object", "Object", Icons.Outlined.Layers) { objectPicker = !objectPicker })
                                }
                                // Opacity in every timeline toolbar, keyframe-linked.
                                add(ToolbarAction("effect_opacity", "Opacity", iconForTool(EditorTool.OPACITY)) { viewModel.openOpacityTool() })
                                add(ToolbarAction("effect_keyframe", "Keyframe", iconForTool(EditorTool.KEYFRAME)) { viewModel.toggleEffectKeyframe() })
                                add(ToolbarAction("effect_delete", "Delete", iconForTool(EditorTool.DELETE), danger = true) { viewModel.deleteSelectedEffect() })
                            }
                            Box(modifier = Modifier.onGloballyPositioned { toolbarRect = it.boundsInWindow() }) {
                                LayerToolbar(
                                    selection = selection,
                                    openSection = effectiveOpenSection,
                                    effectActions = effectActions,
                                    onBack = onBack@{
                                        if (effectActions != null) {
                                            viewModel.selectEffect(null)
                                            return@onBack
                                        }
                                        val (nextSel, nextSection) = toolbarBackTarget(selection, effectiveOpenSection)
                                        viewModel.selectTarget(nextSel)
                                        openSection = nextSection
                                        // Back to the root = back to the main timeline workspace.
                                        if (nextSection == null) inMainWorkspace = true
                                    },
                                    isRecording = isRecordingVoice,
                                    scrollMemory = viewModel.toolbarScroll,
                                    onToolClick = { tool ->
                                        if (tool == EditorTool.RECORD) requestVoiceover()
                                        else if (effectiveOpenSection?.ownsToolbarWhileSelected == true && tool == EditorTool.EFFECT)
                                            viewModel.openToolOnClipAtPlayhead(tool)
                                        else viewModel.openTool(tool)
                                    },
                                    onSectionClick = {
                                        inMainWorkspace = false
                                        openSection = it
                                        // Edit with nothing selected: pick the clip under the playhead right away.
                                        if (it == ToolbarSection.MAIN) viewModel.selectMainClipAtPlayhead()
                                        // Stickers go straight into their own interface.
                                        if (it == ToolbarSection.STICKER) viewModel.openTool(EditorTool.STICKER)
                                        if (it == ToolbarSection.VISUALIZER) viewModel.openTool(EditorTool.VISUALIZER)
                                    },
                                    // Only Overlay and Text have a "+" (centered in their toolbar).
                                    onAdd = {
                                        when (effectiveOpenSection) {
                                            ToolbarSection.OVERLAY -> pickPip()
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

                // Edit Text input box: floating at the bottom of the screen, just
                // above the keyboard. It is an overlay, so opening it, typing in it
                // and the keyboard itself never move or resize the canvas.
                if (activeTool == EditorTool.EDIT_TEXT) {
                    val editLayer = (selection as? SelectionTarget.Text)?.let { sel ->
                        project.textLayers.firstOrNull { it.id == sel.layerId }
                    }
                    if (editLayer != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .imePadding()
                                .navigationBarsPadding()
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                .onGloballyPositioned { panelRect = it.boundsInWindow() }
                        ) {
                            EditTextPanel(
                                layer = editLayer,
                                onChange = { updated ->
                                    viewModel.updateSelectedText(false) { updated }
                                },
                                onConfirm = { viewModel.closeToolPanel() }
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

        // Crop opens as its OWN page: only the original media (no canvas, background, other
        // layers) — but the Main Timeline stays visible and usable on it too, as in
        // every other option (passed into the page below).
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
                    onConfirm = { viewModel.closeToolPanel() },
                    timeline = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                // Main Timeline strip (ruler + main track).
                                .height(MAIN_TIMELINE_STRIP_HEIGHT_DP.dp)
                                .onGloballyPositioned { timelineRect = it.boundsInWindow() }
                                .testTag("main_timeline")
                        ) {
                            timelineContent(Modifier.fillMaxSize())
                        }
                    }
                )
            }
        }

        // Processing overlay: top-most layer, centred, blocks all touches until the work is finished.
        com.example.ui.editor.ProcessingOverlay(label = processingLabel)

        // Music analysis does not block editing: a small pill says it is running and how far it is.
        musicProgress.values.minOrNull()?.let { percent ->
            com.example.ui.editor.ProcessingPill(
                "Analysing music… $percent%",
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 104.dp)
            )
        }

        // Export page (full screen): cover at the canvas ratio, smart resolution / frame rate
        ExportSheet(
            state = exportState,
            // Manual cover, or the first clip's first frame (display only).
            coverUri = project.displayCoverUri,
            coverIsVideo = project.displayCoverIsVideo,
            coverFrameMs = project.displayCoverFrameMs,
            canvasRatio = project.canvasRatio,
            onDismiss = { viewModel.dismissExportDialog() },
            onConfigChange = { res, fps -> viewModel.setExportConfig(res, fps) },
            onStartExport = { viewModel.startExport() },
            onCoverLongPress = { viewModel.analyseCoverOnLongPress() },
            precutClips = project.clips,
            onAnalyseRange = { s, e -> viewModel.analyseCoverRange(s, e) },
            onCancelPrecut = { viewModel.cancelCoverPrecut() },
            onPublishTemplate = {
                // the template file (edit data, no media) is created right now, in the background
                exportState.exportedProject?.let { templatesViewModel.buildTemplateFile(it) }
                showPublishTemplate = true
            },
            onCoverClick = {
                viewModel.dismissExportDialog()
                viewModel.openCoverTool()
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
    isPreparing: Boolean,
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
            // While Play waits for the sound to come out, a spinner shows instead of the icon (the playhead holds).
            if (isPreparing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.dp,
                    color = CyanPrimary
                )
            } else {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = StudioTextPrimary,
                    modifier = Modifier.size(30.dp)
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            // Keyframe shortcut.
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
    var showBackgroundEraser by remember(tool) { mutableStateOf(false) }
    // Speed > Curve sub-panel (reset whenever the tool changes) and its play state.
    var showCurve by remember(tool) { mutableStateOf(false) }
    val curvePlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    // Adjust panel state (these live in the view model; the host is a separate function from EditorScreen).
    val adjustBusy by viewModel.adjustBusy.collectAsStateWithLifecycle()
    // Toolbar "Adjust" on an already-added Effect / Visualizer / Filter item: controls only,
    // no preview grid, so the panel never covers the canvas preview (see EditorViewModel).
    val adjustOnly by viewModel.adjustOnlyPanel.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()

    when (tool) {
        EditorTool.CANVAS -> CanvasPanel(
            currentRatio = project.aspectRatio,
            fitFill = project.fitModeFill,
            // Fit is picked exactly while the canvas matches the current clip's
            // (cropped) size; cropping the clip again un-picks it until Fit is tapped again.
            fitPicked = viewModel.fitCanvasSpec()?.let { it == project.canvasSpec } == true,
            fitEnabled = mainClip != null,
            hasExactSize = project.customCanvasW > 0 && project.customCanvasH > 0,
            onUpdate = viewModel::updateProjectCanvas,
            onFit = viewModel::fitCanvasToVideo,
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
            doodle = viewModel.doodle.collectAsStateWithLifecycle().value,
            onStartDoodle = { viewModel.startDoodle() },
            onDoodleChange = { viewModel.updateDoodle(it) },
            onDoodleUndo = { viewModel.undoDoodle() },
            onDoodleRedo = { viewModel.redoDoodle() },
            onDoodleClear = { viewModel.clearDoodle() },
            onDetails = { viewModel.setDetails(it) },
            playheadMs = playheadMs,
            onConfirm = close
        )
        // Edit Text is the floating input box over the keyboard, not a panel here.
        EditorTool.EDIT_TEXT -> Unit
        EditorTool.TEXT_STYLE, EditorTool.TEXT_SHADOW, EditorTool.TEXT_BACKGROUND -> if (textLayer != null) {
            // Toggles and chips are one undo step each; a slider drag is one step from start to release.
            val onPick: (TextLayer) -> Unit = { updated -> viewModel.updateSelectedText { updated } }
            val onDrag: (TextLayer) -> Unit = { updated -> viewModel.updateSelectedText(false) { updated } }
            when (tool) {
                EditorTool.TEXT_STYLE -> TextStylePanel(
                    textLayer, onPick, onDrag, viewModel::beginGesture, viewModel::endGesture, close
                )
                EditorTool.TEXT_SHADOW -> TextShadowPanel(
                    textLayer, onPick, onDrag, viewModel::beginGesture, viewModel::endGesture, close
                )
                else -> TextBackgroundPanel(
                    textLayer, onPick, onDrag, viewModel::beginGesture, viewModel::endGesture, close
                )
            }
        }
        EditorTool.TEXT_ALIGN -> if (textLayer != null) {
            TextAlignPanel(
                layer = textLayer,
                onChange = { updated -> viewModel.updateSelectedText { updated } },
                onConfirm = close
            )
        }
        EditorTool.TEXT_EFFECT -> if (textLayer != null) {
            TextEffectPanel(
                layer = textLayer,
                onChange = { updated -> viewModel.updateSelectedText { updated } },
                onConfirm = close
            )
        }
        EditorTool.TEXT_FONT -> if (textLayer != null) {
            TextFontPanel(
                layer = textLayer,
                onChange = { updated -> viewModel.updateSelectedText { updated } },
                onConfirm = close
            )
        }
        EditorTool.TEXT_TEMPLATE -> if (textLayer != null) {
            TextTemplatePanel(
                layer = textLayer,
                onChange = { updated -> viewModel.updateSelectedText { updated } },
                onConfirm = close,
                onDragChange = { updated -> viewModel.updateSelectedText(false) { updated } },
                onGestureStart = viewModel::beginGesture,
                onGestureEnd = viewModel::endGesture,
                onPreviewAnimation = { out ->
                    val setting = textLayer.animation.setting(out)
                    val dur = setting.delayMs + setting.durationMs
                    if (out) viewModel.previewAnimation(
                        (textLayer.endTimeMs - dur).coerceAtLeast(textLayer.startTimeMs),
                        textLayer.endTimeMs
                    ) else viewModel.previewAnimation(
                        textLayer.startTimeMs,
                        (textLayer.startTimeMs + dur).coerceAtMost(textLayer.endTimeMs)
                    )
                }
            )
        }
        EditorTool.TEXT_TRACKING -> if (textLayer != null) {
            val trackingState by viewModel.textTrackingState.collectAsStateWithLifecycle()
            TextTrackingPanel(
                layer = textLayer,
                trackingState = trackingState,
                onStart = { viewModel.startTextTracking() },
                onRemove = { viewModel.removeTextTracking() },
                onConfirm = close
            )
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
                onSpeedChange = { s -> viewModel.setSelectedSpeed(s) },
                onSpeedChangeFinished = { viewModel.flushSpeedChange() },
                onConfirm = close
            )
            pipLayer != null -> SpeedPanel(
                speed = pipLayer.resolvedTransform(playheadMs - pipLayer.startTimeMs).speed,
                onSpeedChange = { s -> viewModel.setSelectedSpeed(s) },
                onSpeedChangeFinished = { viewModel.flushSpeedChange() },
                onConfirm = close
            )
            mainClip != null -> {
                val curveable = mainClip.type == ClipMediaType.VIDEO && !mainClip.isFreezeFrame
                if (showCurve && curveable) {
                    val clipStart = project.mainClipStartMs(mainClip.id)
                    CurvePanel(
                        clip = mainClip,
                        clipStartMs = clipStart,
                        playheadMs = playheadMs,
                        isPlaying = curvePlaying,
                        onApply = { c, undo -> viewModel.applyMainSpeedCurve(c, undo) },
                        onSeek = { ms -> viewModel.seekTo(ms) },
                        onClose = { viewModel.pausePlayback(); showCurve = false }
                    )
                } else {
                    SpeedPanel(
                        speed = mainClip.resolvedTransform(playheadMs - project.mainClipStartMs(mainClip.id)).speed,
                        onSpeedChange = { s -> viewModel.setSelectedSpeed(s) },
                        onSpeedChangeFinished = { viewModel.flushSpeedChange() },
                        onConfirm = close,
                        curveActive = SpeedCurves.active(mainClip) != null,
                        onCurve = if (curveable) ({ showCurve = true }) else null
                    )
                }
            }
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
                pitchPreserved = mainClip.pitchPreserved,
                onPitchToggle = { viewModel.updateSelectedMainClip { it.copy(pitchPreserved = !it.pitchPreserved) } },
                onConfirm = close
            )
        }
        EditorTool.ENHANCE -> {
            // Adjust is a timeline item: the first change creates it (on the selected clip / overlay, or at the playhead).
            val lookId by viewModel.editingLookId.collectAsStateWithLifecycle()
            val lookLayer = lookId?.let { id -> project.effectLayers.firstOrNull { it.id == id } }
            AdjustPanel(
                adjust = lookLayer?.adjust ?: AdjustParams(),
                onChange = { a -> viewModel.setLookAdjust(a) },
                onGestureStart = { viewModel.beginGesture() },
                onGestureEnd = { viewModel.endGesture() },
                onAuto = { viewModel.runAutoAdjust() },
                isAnalyzing = adjustBusy,
                canUndo = canUndo, canRedo = canRedo,
                onUndo = { viewModel.undo() }, onRedo = { viewModel.redo() },
                onApplyAll = { viewModel.applyAdjustToAll(lookLayer?.adjust ?: AdjustParams()) },
                onConfirm = close
            )
        }
        EditorTool.FILTER -> {
            val lookId by viewModel.editingLookId.collectAsStateWithLifecycle()
            val lookLayer = lookId?.let { id -> project.effectLayers.firstOrNull { it.id == id } }
            val src = if (pipLayer != null) PreviewSource(pipLayer.uri, pipLayer.isVideo)
            else mainClip?.let { PreviewSource(it.activeUri, it.type == ClipMediaType.VIDEO) }
            FilterPanel(
                source = src,
                selected = lookLayer?.filter ?: FilterPreset.NONE,
                intensity = lookLayer?.filterIntensity ?: 1f,
                onSelect = { f, i -> viewModel.setLookFilter(f, i) },
                onApplyAll = { viewModel.applyFilterToAll(lookLayer?.filter ?: FilterPreset.NONE, lookLayer?.filterIntensity ?: 1f) },
                onConfirm = close,
                selectedRef = lookLayer?.filterRef ?: "",
                onSelectUploaded = { f, i -> viewModel.setLookUploadedFilter(f, i) },
                onApplyAllUploaded = { f, i -> viewModel.applyUploadedFilterToAll(f, i) },
                adjustOnly = adjustOnly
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
                onUseCatalogEffect = { e -> viewModel.applyRemoteEffect(e) },
                musicSync = fxLayer.musicSync,
                onMusicSync = { viewModel.setEffectMusicSync(it) },
                musicReaction = fxLayer.musicReaction,
                onMusicReaction = { viewModel.setMusicReaction(it) },
                onConfirm = close,
                adjustOnly = adjustOnly
            )
        } else if (pipLayer != null) {
            EffectPanel(
                source = PreviewSource(pipLayer.uri, pipLayer.isVideo),
                selected = pipLayer.effect, selectedRef = pipLayer.effectRef,
                intensity = pipLayer.effectIntensity,
                speed = pipLayer.effectSpeed, size = pipLayer.effectSize, blend = pipLayer.effectBlend,
                onKnob = { k, v -> viewModel.setEffectKnob(k, v) },
                onSelect = { fx, i -> viewModel.applyEffect(fx, i) },
                onUseCatalogEffect = { e -> viewModel.applyRemoteEffect(e) },
                musicSync = pipLayer.effectMusicSync,
                onMusicSync = { viewModel.setEffectMusicSync(it) },
                musicReaction = pipLayer.effectMusicReaction,
                onMusicReaction = { viewModel.setMusicReaction(it) },
                onConfirm = close,
                adjustOnly = adjustOnly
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
                onUseCatalogEffect = { e -> viewModel.applyRemoteEffect(e) },
                musicSync = if (showOwn) mainClip.effectMusicSync else false,
                onMusicSync = { viewModel.setEffectMusicSync(it) },
                musicReaction = if (showOwn) mainClip.effectMusicReaction else com.example.model.MusicReaction.ALL,
                onMusicReaction = { viewModel.setMusicReaction(it) },
                onConfirm = close,
                adjustOnly = adjustOnly
            )
        }
        }
        EditorTool.VISUALIZER -> {
            val fxLayerId by viewModel.editingFxLayerId.collectAsStateWithLifecycle()
            val fxLayer = fxLayerId?.let { id -> project.effectLayers.firstOrNull { it.id == id } }
            VisualizerPanel(
                selectedRef = fxLayer?.ref ?: "",
                onSelectBuiltin = { ref -> viewModel.applyVisualizer(ref) },
                onUseCatalogVisualizer = { e -> viewModel.applyRemoteVisualizer(e) },
                onConfirm = close,
                source = mainClip?.let { PreviewSource(it.activeUri, it.type == ClipMediaType.VIDEO) },
                settings = fxLayer?.takeIf { it.isVisualizerItem },
                onSetting = { key, v -> viewModel.setVisualizerSetting(key, v) },
                onMusicSync = { viewModel.setEffectMusicSync(it) },
                onMusicReaction = { viewModel.setMusicReaction(it) },
                onResetSettings = { viewModel.resetVisualizerSettings() },
                adjustOnly = adjustOnly
            )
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
        EditorTool.OPACITY -> viewModel.selectedTimelineOpacity()?.let { value ->
            OpacityPanel(value, { o -> viewModel.setSelectedTimelineOpacity(o) }, close)
        }
        EditorTool.BLEND -> if (pipLayer != null) {
            BlendPanel(
                selected = pipLayer.blendMode,
                onSelect = { m -> viewModel.updateSelectedPip(true) { it.copy(blendMode = m) } },
                onConfirm = close
            )
        }
        EditorTool.ANIMATION, EditorTool.EFFECT_ANIMATIONS -> when {
            textLayer != null -> AnimationPanel(
                textLayer.animation,
                { a -> viewModel.updateSelectedText(false) { it.copy(animation = a) } },
                close,
                onPreview = { out ->
                    val dur = textLayer.animation.setting(out).let { it.delayMs + it.durationMs }
                    if (out) viewModel.previewAnimation(
                        (textLayer.endTimeMs - dur).coerceAtLeast(textLayer.startTimeMs), textLayer.endTimeMs
                    ) else viewModel.previewAnimation(
                        textLayer.startTimeMs, (textLayer.startTimeMs + dur).coerceAtMost(textLayer.endTimeMs)
                    )
                }
            )
            stickerLayer != null -> AnimationPanel(
                stickerLayer.animation,
                { a -> viewModel.updateSelectedSticker(false) { it.copy(animation = a) } },
                close,
                onPreview = { out ->
                    val dur = stickerLayer.animation.setting(out).let { it.delayMs + it.durationMs }
                    if (out) viewModel.previewAnimation(
                        (stickerLayer.endTimeMs - dur).coerceAtLeast(stickerLayer.startTimeMs), stickerLayer.endTimeMs
                    ) else viewModel.previewAnimation(
                        stickerLayer.startTimeMs, (stickerLayer.startTimeMs + dur).coerceAtMost(stickerLayer.endTimeMs)
                    )
                }
            )
            pipLayer != null -> AnimationPanel(
                pipLayer.animation,
                { a -> viewModel.updateSelectedPip(false) { it.copy(animation = a) } },
                close,
                onPreview = { out ->
                    val dur = pipLayer.animation.setting(out).let { it.delayMs + it.durationMs }
                    if (out) viewModel.previewAnimation(
                        (pipLayer.endTimeMs - dur).coerceAtLeast(pipLayer.startTimeMs), pipLayer.endTimeMs
                    ) else viewModel.previewAnimation(
                        pipLayer.startTimeMs, (pipLayer.startTimeMs + dur).coerceAtMost(pipLayer.endTimeMs)
                    )
                },
                source = pipLayer.let { PreviewSource(it.uri, it.isVideo) }
            )
            mainClip != null -> AnimationPanel(
                mainClip.animation,
                { a -> viewModel.updateSelectedMainClip(false) { it.copy(animation = a) } },
                close,
                onPreview = { out ->
                    val start = project.mainClipStartMs(mainClip.id)
                    val dur = mainClip.animation.setting(out).let { it.delayMs + it.durationMs }
                    if (out) viewModel.previewAnimation(
                        (start + mainClip.timelineDurationMs - dur).coerceAtLeast(start),
                        start + mainClip.timelineDurationMs
                    ) else viewModel.previewAnimation(
                        start, (start + dur).coerceAtMost(start + mainClip.timelineDurationMs)
                    )
                },
                source = mainClip.let { PreviewSource(it.activeUri, it.type == ClipMediaType.VIDEO) }
            )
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
            CutoutPanel(
                pipLayer.cutout,
                { c -> viewModel.updateSelectedPip(false) { it.copy(cutout = c) } },
                close,
                isImage = !pipLayer.isVideo,
                onRestoreBackground = { viewModel.restoreBackgroundSelected() },
                onBackgroundEraser = { showBackgroundEraser = true }
            )
        } else if (mainClip != null) {
            CutoutPanel(
                mainClip.cutout,
                { c -> viewModel.updateSelectedMainClip(false) { it.copy(cutout = c) } },
                close,
                isImage = mainClip.type == ClipMediaType.IMAGE,
                onRestoreBackground = { viewModel.restoreBackgroundSelected() },
                onBackgroundEraser = { showBackgroundEraser = true }
            )
        }
        EditorTool.STABILIZER -> if (mainClip != null) {
            StabilizerPanel(mainClip.stabilizer, { s -> viewModel.updateSelectedMainClip { it.copy(stabilizer = s) } }, close)
        }
        EditorTool.PRECUT -> if (mainClip != null) {
            PrecutPanel(
                clip = mainClip,
                onUpdateTrim = { s, e -> viewModel.updateSelectedMainClip(false) { it.copy(trimStartMs = s, trimEndMs = e) } },
                onConfirm = close,
                onPreview = { ms -> viewModel.previewPrecut(mainClip.id, ms) }
            )
        }
        EditorTool.COVER -> CoverPanel(
            clips = project.clips,
            playheadMs = playheadMs,
            totalMs = project.mainTrackDurationMs,
            onSeek = { viewModel.seekTo(it) },
            onSave = { viewModel.saveCoverAtPlayhead() },
            onConfirm = close,
            onSaveGallery = { viewModel.saveCoverFromGallery(it) }
        )
        // Keyframe has no panel any more: the icon adds / removes a keyframe at the playhead directly.
        EditorTool.KEYFRAME -> Unit
        else -> Unit
    }
    // While the eraser workspace is open the editor canvas stays locked.
    LaunchedEffect(showBackgroundEraser) {
        viewModel.setBackgroundEraserActive(showBackgroundEraser)
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.setBackgroundEraserActive(false) }
    }
    if (showBackgroundEraser) {
        val source = viewModel.selectedImageCutoutSource()
        if (source != null) {
            com.example.ui.editor.BackgroundEraserScreen(
                sourceUri = source.first,
                onApply = { alpha, w, h, save ->
                    viewModel.applyEditedCutout(alpha, w, h, save)
                },
                onClose = { showBackgroundEraser = false }
            )
        }
    }
}

/** A separate restart scope: state read inside [content] invalidates only [content]. */
@Composable
private fun PlayheadScope(content: @Composable () -> Unit) = content()


/**
 * Touch and hold anywhere on this node to see the ORIGINAL ([onHold] true); let go to see the edit again ([onHold]
 * false). The touch is only watched, never consumed, so every other gesture on the preview keeps working.
 */
private fun Modifier.holdToCompare(enabled: Boolean, onHold: (Boolean) -> Unit): Modifier =
    if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val timedOut = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var cancelled = false
                while (!cancelled) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    if (ev.changes.none { it.pressed } ||
                        ev.changes.any { (it.position - down.position).getDistance() > viewConfiguration.touchSlop }
                    ) cancelled = true
                }
                false
            } == null
            if (timedOut) {
                onHold(true)
                try {
                    do { val ev = awaitPointerEvent(PointerEventPass.Initial) } while (ev.changes.any { it.pressed })
                } finally { onHold(false) }
            }
        }
    }
