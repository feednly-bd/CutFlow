package com.example.ui.editor

import androidx.media3.exoplayer.SeekParameters
import com.example.model.mainColorLook
import com.example.model.pipColorLook
import com.example.model.activeMainEffect
import com.example.model.activeMainFx
import com.example.model.canvasFxAt
import com.example.model.activePipFx
import com.example.model.EffectShader
import com.example.model.withActiveEffect
import com.example.model.resolvedAt
import com.example.media.OverlayBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import com.example.media.MaskGeometry
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import coil.compose.AsyncImage
import com.example.media.PlaybackStartWatch
import coil.request.videoFrameMillis
import com.example.data.PresetCatalog
import com.example.media.CutFlowAudioProcessor
import com.example.model.*
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioBg
import com.example.viewmodel.ClipTimelineWindow
import com.example.viewmodel.EditorTimelineHelpers
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Real-time multi-layer preview stage rendering:
 * - Background (Blur / Color / Gradient / Image)
 * - Main Video (ExoPlayer -> TextureView) or Photo with live Crop, Rotate, Flip, ColorMatrix, Mask, Cutout, Stabilizer, Animation, FX
 * - Active PIP overlay layers (drag, pinch-to-zoom, rotate!)
 * - Active Text & Sticker layers (drag, pinch-to-zoom, rotate!)
 * - Real-time Audio track ExoPlayer with CutFlowAudioProcessor DSP
 * - Interactive Crop overlay handles when EditorTool.CROP is active
 */
@OptIn(UnstableApi::class)
@Composable
fun PreviewCanvas(
    project: EditorProject,
    playheadMs: Long,
    isPlaying: Boolean,
    selection: SelectionTarget,
    activeTool: EditorTool?,
    /** Open Doodle drawing session (null = not drawing): its strokes show here and the canvas takes the touches. */
    doodle: com.example.viewmodel.EditorViewModel.DoodleSession? = null,
    onDoodleStroke: (com.example.model.DoodleStroke) -> Unit = {},
    onDoodleErase: (Float, Float, Float) -> Unit = { _, _, _ -> },
    onDetailsChange: (List<com.example.model.DetailRegion>) -> Unit = {},
    selectedDetailId: String? = null,
    onSelectDetail: (String) -> Unit = {},
    /** Selected Visualizer item: canvas drag moves it, corner handle resizes it (like a sticker). */
    selectedVisualizer: com.example.model.EffectLayer? = null,
    onVisualizerTransform: (Float, Float, Float) -> Unit = { _, _, _ -> },
    compareOriginal: Boolean,
    modifier: Modifier = Modifier,
    onSelectTarget: (SelectionTarget) -> Unit,
    onTransformLayer: (SelectionTarget, LayerTransform) -> Unit,
    /** Text box left / right handle: new box width (layout units) + centre-shifted transform. */
    onTextBoxWidth: (SelectionTarget, Float, LayerTransform) -> Unit = { _, _, _ -> },
    onFlipLayer: (SelectionTarget) -> Unit,
    onDeleteLayer: (SelectionTarget) -> Unit,
    onEditLayer: (SelectionTarget, EditorTool) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    onUpdateCrop: (NormalizedRect) -> Unit,
    /** Live edits of the selected layer's Mask from the on-screen handles (move, feather, turn, size, 3D). */
    onUpdateMask: (MaskParams) -> Unit = {},
    onMediaClock: ((() -> Long?)?) -> Unit = {},
    /** Reports whether every player that should be heard / seen right now is actually rolling. */
    onMediaReady: ((() -> Boolean)?) -> Unit = {},
    cropRatio: CropRatio = CropRatio.FREE,
    onStageMeasured: (widthPx: Int, heightPx: Int, density: Float, fontScale: Float) -> Unit = { _, _, _, _ -> },
    /** True while a canvas picture is taken: selection frames, handles, guides and badges are not drawn. */
    hideChrome: Boolean = false,
    /** The stage rectangle in window pixels (for the canvas capture). */
    onStageBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {}
) {
    val context = LocalContext.current
    // Real device density: editing UI (handles, crop frame, hit targets) keeps its physical touch size, while the
    // CONTENT of the stage uses the canvas-relative density (see canvasDensity below).
    val deviceDensity = LocalDensity.current
    val activeWindow = remember(project.clips, playheadMs) {
        EditorTimelineHelpers.findActiveClipAt(project.clips, playheadMs)
    }
    // findActiveClipAt keeps returning the last clip past the end (the player and tools need it), but from there on
    // the main track has nothing to show: no picture and no background, only the other timelines.
    val mainVisible = activeWindow != null && playheadMs <= activeWindow.endMs
    // Effect fields come from the effect timeline, not from the clip under the playhead.
    val activeClip = activeWindow?.clip?.let { project.withActiveEffect(it, playheadMs) }
    // The running effect's clock is the TIMELINE: time since the effect started, never since the current clip
    // started. A cut to the next clip therefore changes nothing about how the effect is playing.
    val activeFxTimeMs = project.activeMainEffect(playheadMs)?.timeAt(playheadMs) ?: 0L
    // ALL effects running now (they stack, none replaces another).
    val fxStack = if (compareOriginal) emptyList() else project.activeMainFx(playheadMs)
    // "All videos" effects cover the whole canvas: one pass over the finished picture (background, video, overlays).
    val canvasFx = if (compareOriginal) emptyList() else project.canvasFxAt(playheadMs)
    var canvasFxSize by remember { mutableStateOf(IntSize.Zero) }

    // Two main players ("ping-pong"). One shows the clip under the playhead; the other is already prepared on the
    // NEXT clip and parked on its first frame. At a cut the two simply swap roles, so the picture never goes black
    // (a single player that is re-loaded at every cut shows a blank surface for 2-3 frames = the "canvas shake").
    val processors = remember { listOf(CutFlowAudioProcessor(), CutFlowAudioProcessor()) }
    val players = remember(context) {
        processors.map { proc ->
            ExoPlayer.Builder(context, object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(
                    ctx: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink {
                    return DefaultAudioSink.Builder(ctx)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf(proc))
                        .build()
                }
            }).setLoadControl(previewLoadControl()).build().apply {
                repeatMode = Player.REPEAT_MODE_OFF
            }
        }
    }
    // Start gate per player: "rolling" means the sound is really coming out, not only that the decoder is ready.
    val startWatches = remember(players) { players.map { PlaybackStartWatch(it) } }
    val slots = remember { MainPlayerSlots() }
    // Decided while composing (before anything is drawn), so the very first frame of a new clip already comes from
    // the player that was prepared for it.
    if (activeClip != null && activeClip.id != slots.shownClipId) {
        if (activeClip.type == ClipMediaType.VIDEO && !activeClip.isFreezeFrame &&
            slots.standbyKey == MainPlayerSlots.keyOf(activeClip)
        ) {
            players[slots.active].playWhenReady = false
            slots.active = 1 - slots.active
            slots.standbyKey = null
        }
        slots.shownClipId = activeClip.id
    }
    val activeIdx = slots.active
    val videoPlayer = players[activeIdx]
    val standbyPlayer = players[1 - activeIdx]
    val mainAudioProcessor = processors[activeIdx]
    val videoWatch = startWatches[activeIdx]

    DisposableEffect(Unit) {
        onDispose {
            players.forEach { it.release() }
        }
    }

    // Preload the next main clip on the standby player.
    // After the last clip the preview loops back to the first one, so that one is prepared too.
    val nextClip = activeWindow?.let { w ->
        project.clips.getOrNull(w.index + 1) ?: project.clips.firstOrNull()?.takeIf { it.id != w.clip.id }
    }
    LaunchedEffect(activeClip?.id, nextClip?.id, nextClip?.playbackUri, nextClip?.trimStartMs, nextClip?.isFreezeFrame, activeIdx) {
        val n = nextClip
        if (n != null && n.type == ClipMediaType.VIDEO && !n.isFreezeFrame) {
            val key = MainPlayerSlots.keyOf(n)
            if (slots.standbyKey != key) {
                standbyPlayer.playWhenReady = false
                standbyPlayer.volume = 0f
                standbyPlayer.setSeekParameters(SeekParameters.EXACT)
                standbyPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(n.playbackUri)), n.trimStartMs)
                standbyPlayer.prepare()
                slots.standbyKey = key
            }
        } else if (slots.standbyKey != null) {
            standbyPlayer.stop()
            standbyPlayer.clearMediaItems()
            slots.standbyKey = null
        }
    }

    // The main player is the master clock while it plays a video clip.
    val clockWindow by rememberUpdatedState(activeWindow)
    val clockClip by rememberUpdatedState(activeClip)
    val clockPlayhead by rememberUpdatedState(playheadMs)
    DisposableEffect(videoPlayer) {
        onMediaClock(clock@{
            val window = clockWindow ?: return@clock null
            val clip = clockClip ?: return@clock null
            if (clip.type != ClipMediaType.VIDEO || clip.isFreezeFrame || !videoPlayer.playWhenReady ||
                videoPlayer.currentMediaItem?.localConfiguration?.uri != Uri.parse(clip.playbackUri)
            ) return@clock null
            // Still buffering: hold the timeline so it does not run ahead of the picture.
            if (videoPlayer.playbackState == Player.STATE_BUFFERING) return@clock com.example.model.PlayheadSync.HOLD
            if (videoPlayer.playbackState != Player.STATE_READY) return@clock null
            // Source position -> timeline position through the clip's own speed mapping, so a
            // plain speed, manual speed keyframes and a speed curve all keep the playhead glued
            // to the picture (the wall clock alone drifted and then seek-corrected = lag).
            val srcMs = (videoPlayer.currentPosition - clip.trimStartMs).coerceAtLeast(0L)
            val local = com.example.model.SpeedCurves.localTimelineForSourceMs(clip, srcMs)
            // Close to the cut the wall clock takes over so the next clip is reached.
            if (local >= clip.timelineDurationMs - 80L) null else window.startMs + local.coerceAtLeast(0L)
        })
        onDispose { onMediaClock(null) }
    }

    // Play start gate: the playhead must not move before the picture and the sound do.
    val layerReady = remember { mutableMapOf<String, () -> Boolean>() }
    DisposableEffect(videoPlayer) {
        onMediaReady {
            val window = clockWindow
            val clip = clockClip
            val mainReady = window == null || clip == null || clip.type != ClipMediaType.VIDEO ||
                clip.isFreezeFrame || clockPlayhead >= window.endMs || videoWatch.isRollingOrDone()
            mainReady && layerReady.values.all { it() }
        }
        onDispose { onMediaReady(null) }
    }

    // Preview decodes the lightweight proxy when one exists (falls back to the original); export never does.
    LaunchedEffect(activeClip?.id, activeClip?.playbackUri, activeClip?.type, activeClip?.isFreezeFrame, activeIdx) {
        if (activeClip != null && activeClip.type == ClipMediaType.VIDEO && !activeClip.isFreezeFrame) {
            // Normally the standby player already holds this clip; only load when it does not.
            val want = Uri.parse(activeClip.playbackUri)
            if (videoPlayer.currentMediaItem?.localConfiguration?.uri != want) {
                videoPlayer.setMediaItem(MediaItem.fromUri(want))
                videoPlayer.prepare()
            }
            if (videoPlayer.playWhenReady && !isPlaying) videoPlayer.playWhenReady = false
        } else {
            videoPlayer.playWhenReady = false
            videoPlayer.pause()
        }
    }

    // Keep ExoPlayer synced with playhead & real-time audio parameters.
    // The effect is keyed ONLY by what can move the picture or the sound (clip, playhead, play state,
    // speed / volume at the playhead, trim, mute / voice). It is deliberately NOT keyed by the clip
    // object: every edit (Filter, Adjust, effect knobs, ...) makes a new clip copy, and relaunching
    // this sync - with its seek checks - on every such tick is what made the preview hitch while
    // editing. The latest clip / window are read through rememberUpdatedState instead.
    val syncClip by rememberUpdatedState(activeClip)
    val syncWindow by rememberUpdatedState(activeWindow)
    val mainSync = remember { PreviewSyncState() }
    val mainLocalMs = (playheadMs - (activeWindow?.startMs ?: 0L)).coerceAtLeast(0L)
    val mainKf = activeClip?.resolvedTransform(mainLocalMs)
    val mainSpeedKey = mainKf?.let { (kotlin.math.round(it.speed * 100f) / 100f).coerceIn(0.1f, 10f) } ?: 1f
    val mainVolumeKey = mainKf?.volume?.coerceIn(0f, 2f) ?: 1f
    LaunchedEffect(
        activeClip?.id, activeClip?.type, activeClip?.isFreezeFrame, playheadMs, isPlaying, activeIdx,
        mainSpeedKey, mainVolumeKey, activeClip?.trimStartMs, activeClip?.trimEndMs,
        activeClip?.isMuted, activeClip?.voiceEnhance, activeClip?.voiceEffect, activeClip?.pitchPreserved
    ) {
        val clip = syncClip
        val window = syncWindow
        if (clip != null && clip.type == ClipMediaType.VIDEO && !clip.isFreezeFrame && window != null) {
            val localTimelineMs = (playheadMs - window.startMs).coerceAtLeast(0L)
            val nowVolume = mainVolumeKey
            val nowSpeed = mainSpeedKey
            mainAudioProcessor.volumeGain = nowVolume
            mainAudioProcessor.isMuted = clip.isMuted
            mainAudioProcessor.voiceEnhance = clip.voiceEnhance
            mainAudioProcessor.voiceEffect = clip.voiceEffect
            val effSpeed = (nowSpeed * clip.voiceEffect.speedMul).coerceIn(0.1f, 8f) // 8x = audio sink limit
            val effPitch = if (clip.pitchPreserved) clip.voiceEffect.pitch else (nowSpeed * clip.voiceEffect.pitch).coerceIn(0.4f, 2.0f)
            videoPlayer.volume = if (clip.isMuted) 0f else nowVolume.coerceIn(0f, 1f)

            val targetMediaMs = (clip.trimStartMs +
                KeyframeEngine.mediaOffsetMs(clip.baseTransform(), clip.keyframes, localTimelineMs))
                .coerceIn(clip.trimStartMs, clip.trimEndMs)
            // While playing, the player follows the evenly moving playhead by adjusting its rate.
            followSpeed(
                videoPlayer, effSpeed, effPitch,
                if (isPlaying && videoPlayer.isPlaying) targetMediaMs - videoPlayer.currentPosition else 0L
            )
            // Scrubbing (the playhead itself moved) wants the frame at once; an edit at a parked
            // playhead (speed / curve / trim) must not pile seeks on the decoder per tick.
            val scrubbing = mainSync.notePosition(playheadMs)

            if (isPlaying && playheadMs >= window.endMs) {
                // Playing past the main layer (only other timelines go on): the main video rests on its last frame.
                videoPlayer.playWhenReady = false
                if (kotlin.math.abs(videoPlayer.currentPosition - targetMediaMs) > 90L &&
                    videoPlayer.playbackState != Player.STATE_BUFFERING
                ) {
                    videoPlayer.setSeekParameters(SeekParameters.EXACT)
                    videoPlayer.seekTo(targetMediaMs)
                }
            } else if (isPlaying) {
                // NOTE: the playhead ticks every ~33 ms and re-runs this block. Testing `isPlaying` here (false
                // while the player is still buffering after a seek) re-seeked on EVERY tick, so the video never
                // started. Seek once when play starts, then only correct real drift once the player is READY.
                // A speed / curve change remaps the playhead to the same source frame, so it needs no seek at all.
                if (!videoPlayer.playWhenReady) {
                    // A player that was prepared in advance already sits on this frame: no seek, no hitch.
                    if (kotlin.math.abs(videoPlayer.currentPosition - targetMediaMs) > START_TOLERANCE_MS) {
                        videoPlayer.setSeekParameters(SeekParameters.EXACT)
                        videoPlayer.seekTo(targetMediaMs)
                    }
                    videoPlayer.playWhenReady = true
                } else if (videoPlayer.playbackState == Player.STATE_READY &&
                    kotlin.math.abs(videoPlayer.currentPosition - targetMediaMs) > seekThresholdMs(effSpeed)
                ) {
                    videoPlayer.seekTo(targetMediaMs)
                }
            } else {
                videoPlayer.playWhenReady = false
                val gap = kotlin.math.abs(videoPlayer.currentPosition - targetMediaMs)
                if (scrubbing && gap > 90L) {
                    // Scrubbing: show the nearest keyframe (cheap) and never pile seeks on a busy decoder.
                    if (videoPlayer.playbackState != Player.STATE_BUFFERING) {
                        videoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                        videoPlayer.seekTo(targetMediaMs)
                    }
                    // A newer playhead value cancels this wait; once the finger rests, land on the exact frame.
                    kotlinx.coroutines.delay(120L)
                    videoPlayer.setSeekParameters(SeekParameters.EXACT)
                    videoPlayer.seekTo(targetMediaMs)
                } else if (gap > PARKED_TOLERANCE_MS) {
                    // Parked edit (or a small gap left by a pause): wait for the edit burst to settle,
                    // then land on the exact frame with ONE seek instead of one per tick.
                    kotlinx.coroutines.delay(150L)
                    videoPlayer.setSeekParameters(SeekParameters.EXACT)
                    videoPlayer.seekTo(targetMediaMs)
                }
            }
        }
    }

    // Audio layers: EVERY layer gets its own player (+ its own DSP chain), so any number of tracks that overlap
    // on the timeline are all heard at the same time. Each player follows the playhead on its own.
    project.audioLayers.forEach { audio ->
        key(audio.id) {
            AudioLayerPlayer(audio = audio, playheadMs = playheadMs, isPlaying = isPlaying, readiness = layerReady)
        }
    }

    var stageSize by remember { mutableStateOf(IntSize(400, 700)) }
    // Measured (un-transformed) size of each overlay, used to place the corner handles and the smart guides.
    val overlaySizes = remember { mutableStateMapOf<String, IntSize>() }
    // Smart guides: editing aid drawn over the preview only (never part of the exported frames).
    val guides = remember { GuideSession() }
    val snapThresholdPx = with(deviceDensity) { 6.dp.toPx() }
    val latestSizes by rememberUpdatedState(overlaySizes)

    // --- Whole-canvas move: once a layer is selected, dragging with a finger ANYWHERE on the canvas area
    // (inside or outside the layer's border, even outside the video frame) moves / pinches / rotates it.
    // Gestures that start on a layer body or on a handle are consumed by those first, so nothing is doubled.
    val latestProject by rememberUpdatedState(project)
    val latestSelection by rememberUpdatedState(selection)
    val latestPlayhead by rememberUpdatedState(playheadMs)
    val latestPlaying by rememberUpdatedState(isPlaying)
    val latestTool by rememberUpdatedState(activeTool)
    val latestStage by rememberUpdatedState(stageSize)
    val latestWindow by rememberUpdatedState(activeWindow)
    val latestOnTransform by rememberUpdatedState(onTransformLayer)
    val latestOnSelect by rememberUpdatedState(onSelectTarget)
    val latestOnGestureStart by rememberUpdatedState(onGestureStart)
    val latestOnGestureEnd by rememberUpdatedState(onGestureEnd)

    // BoxWithConstraints: the stage is sized from the REAL workspace (after padding), in both dimensions.
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(StudioBg)
            .gestureBoundary(
                key = "canvasWide",
                onStart = { if (!latestPlaying && latestSelection !is SelectionTarget.None) latestOnGestureStart() },
                onEnd = { guides.end(); latestOnGestureEnd() }
            )
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, rotation ->
                    if (latestPlaying || latestTool == EditorTool.CROP || latestTool == EditorTool.MASK) return@detectTransformGestures
                    val target = latestSelection
                    val cur = canvasTransformOf(latestProject, target, latestPlayhead, latestWindow) ?: return@detectTransformGestures
                    val st = latestStage
                    val newScale = ZoomRange.apply(cur.scale, zoom)
                    val newRot = cur.rotationZ + rotation
                    var nx = cur.offsetX + pan.x / st.width.coerceAtLeast(1)
                    var ny = cur.offsetY + pan.y / st.height.coerceAtLeast(1)
                    val mainWin = latestWindow
                    // A main clip that is not on screen cannot be dragged or pinched.
                    if (target is SelectionTarget.MainClip && mainWin != null && latestPlayhead > mainWin.endMs) return@detectTransformGestures
                    val oneFinger = zoom == 1f && rotation == 0f
                    if (!oneFinger) guides.end()
                    if (oneFinger && target is SelectionTarget.MainClip && mainWin != null && mainWin.clip.id == target.clipId) {
                        val box = mainClipBoxPx(st, mainWin.clip, latestProject.fitModeFill)
                        val snapped = guides.move(
                            owner = target.clipId,
                            curX = cur.offsetX, curY = cur.offsetY,
                            dX = pan.x / st.width.coerceAtLeast(1), dY = pan.y / st.height.coerceAtLeast(1),
                            stage = st,
                            threshold = snapThresholdPx,
                            rectAt = { ox, oy ->
                                GuideRect.ofRotated(
                                    st.width / 2f + ox * st.width, st.height / 2f + oy * st.height,
                                    box.first * newScale, box.second * newScale, newRot
                                )
                            },
                            others = overlayGuideRects(latestProject, latestPlayhead, st, latestSizes, excludeId = null, mainRect = null)
                        )
                        nx = snapped.first; ny = snapped.second
                    }
                    latestOnTransform(
                        target,
                        cur.copy(offsetX = nx, offsetY = ny, scale = newScale, rotationZ = newRot)
                    )
                }
            }
            .pointerInput(Unit) {
                // Tap on the picture while nothing is selected picks the main video layer; a tap on
                // empty canvas (not on a layer / handle / button, which consume their own taps)
                // clears the selection. While a tool panel is open the selection is kept.
                detectTapGestures(onTap = {
                    val w = latestWindow?.takeIf { latestPlayhead <= it.endMs }
                    if (latestSelection is SelectionTarget.None && w != null) {
                        latestOnSelect(SelectionTarget.MainClip(w.clip.id, w.clip.type == ClipMediaType.VIDEO))
                    } else if (latestSelection !is SelectionTarget.None && latestTool == null) {
                        latestOnSelect(SelectionTarget.None)
                    }
                })
            }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        // ---- Unified canvas ------------------------------------------------------------------------------
        // The ORIGINAL canvas (project.canvasSpec, e.g. 1920x1080) is only ever scaled DOWN uniformly to fit the
        // available workspace (width AND height, padding already removed by the modifier chain above). The preview
        // never changes the original resolution, never stretches the canvas and can never overflow the workspace.
        val canvasSpec = project.canvasSpec
        val availW = if (constraints.hasBoundedWidth) constraints.maxWidth.toFloat() else stageSize.width.toFloat()
        val availH = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else stageSize.height.toFloat()
        val canvasFit = remember(canvasSpec, availW, availH) { canvasSpec.fitInto(availW, availH) }
        // Layout units inside the stage: the canvas short side is always CanvasSpec.REF_SHORT_SIDE_DP, whatever
        // the screen / orientation is, so text, stickers, PIP boxes and handles keep the same share of the
        // canvas on every device and in the exported video (OverlayFrameRenderer uses the same reference).
        val canvasDensity = remember(canvasFit) {
            Density(
                density = (minOf(canvasFit.widthPx, canvasFit.heightPx) / CanvasSpec.REF_SHORT_SIDE_DP).coerceAtLeast(0.1f),
                fontScale = 1f
            )
        }
        var handleMode by remember { mutableStateOf(HandleMode.RESIZE) }
        // Frame of the layer being masked, reported from inside the stage; the Mask gizmo itself lives in the workspace.
        var maskEdit by remember { mutableStateOf<MaskEditFrame?>(null) }
        var stageWindowPos by remember { mutableStateOf(Offset.Zero) }
        var workspaceWindowPos by remember { mutableStateOf(Offset.Zero) }
        // Invisible marker the size of the workspace: tells where the workspace starts, so the handles can be placed.
        Box(Modifier.fillMaxSize().onGloballyPositioned { workspaceWindowPos = it.positionInWindow() })
        Box(
            modifier = Modifier
                .fixedPixelSize(canvasFit.widthPx.roundToInt(), canvasFit.heightPx.roundToInt())
                .clip(RectangleShape)
                .border(
                    width = if (selection is SelectionTarget.MainClip) 1.5.dp else 1.dp,
                    color = if (hideChrome || activeTool == EditorTool.MASK) Color.Transparent
                    else if (selection is SelectionTarget.MainClip) CyanPrimary else Color.White.copy(alpha = 0.14f),
                    shape = RectangleShape
                )
                .clipToBounds()
                .onGloballyPositioned { stageWindowPos = it.positionInWindow(); onStageBounds(it.boundsInWindow()) }
                .onSizeChanged {
                    stageSize = it
                    // Export needs the real stage size / density to reproduce overlay proportions.
                    onStageMeasured(it.width, it.height, canvasDensity.density, canvasDensity.fontScale)
                }
                .pointerInput(Unit) {
                    // Tapping stage selects active main clip or clears overlay selection
                }
        ) {
          CompositionLocalProvider(LocalDensity provides canvasDensity) {
          Box(
              Modifier.fillMaxSize().detailsEffect(project.details, playheadMs)
                  .onSizeChanged { canvasFxSize = it }
                  .lookEffects(
                      effects = canvasFx,
                      widthPx = canvasFxSize.width.toFloat(),
                      heightPx = canvasFxSize.height.toFloat()
                  )
          ) {
            if (activeClip == null) {
                Box(Modifier.fillMaxSize().background(Color(0xFF14161B)), contentAlignment = Alignment.Center) {
                    Text("Tap + on timeline to add media", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                val bg = if (activeClip.background.mode != BackgroundMode.NONE) activeClip.background else project.globalBackground

                // 1. Background Layer (Blur / Color / Gradient / Custom Image)
                PreviewBackgroundLayer(
                    bg = bg,
                    activeClip = activeClip,
                    players = players,
                    activeIdx = activeIdx
                )

                // 2. Main Clip Layer with Real-Time Animation, Crop, Rotate, Flip, Stabilizer, Mask, ColorMatrix & FX
                // Clip-local time never leaves [0, duration]: a playhead parked past a just-shortened clip must not
                // push the clip into its exit animation / transition (that looked like a preview zoom).
                val clipLocalMs = (playheadMs - (activeWindow?.startMs ?: 0L))
                    .coerceIn(0L, activeClip.timelineDurationMs)
                // Effect animation is driven by the TIMELINE, never by a wall clock: paused = frozen frame,
                // playing = moves exactly with the video, scrubbing shows the matching frame of the effect.
                val fxPhase = (activeFxTimeMs % 1200L) / 1200f
                val clipAnim = computeAnimationTransform(
                    animation = activeClip.animation,
                    localMs = clipLocalMs,
                    clipDurationMs = activeClip.timelineDurationMs
                )
                // Transition at the cut with the previous / next main clip (same math as the exporter).
                val transitionAnim = if (compareOriginal) AnimTransform() else ClipTransition.forClip(
                    clips = project.clips,
                    index = activeWindow?.index ?: 0,
                    localMs = clipLocalMs,
                    durationsMs = project.clips.map { it.timelineDurationMs }
                )
                val animTransform = clipAnim.combineWith(transitionAnim)
                // Keyframed look of the main clip at this moment (equals the static values without keyframes).
                val clipKf = activeClip.resolvedTransform(clipLocalMs)
                // Adjust is off while Before / After shows the original.
                // Filter / Adjust items of the timeline that run over the main picture at this moment.
                val mainLook = if (compareOriginal) null else project.mainColorLook(playheadMs)
                val clipAdjust = if (compareOriginal) com.example.model.AdjustParams() else adjustWithLook(activeClip.adjust, mainLook)
                val colorFilter = if (compareOriginal) null else ColorFilter.colorMatrix(
                    previewColorMatrix(activeClip.filter, activeClip.filterIntensity, clipAdjust, mainLook)
                )
                val fxJitterX = if (!compareOriginal && !lookEffectsSupportedInPreview() && activeClip.effect == VideoEffectPreset.SHAKE) {
                    sin(fxPhase * 6f * PI).toFloat() * 14f * activeClip.effectIntensity
                } else 0f
                val fxScaleBoost = if (!compareOriginal && !lookEffectsSupportedInPreview() && activeClip.effect == VideoEffectPreset.ZOOM_PULSE) {
                    1f + 0.08f * sin(fxPhase * 2f * PI).toFloat() * activeClip.effectIntensity
                } else 1f
                val stabScale = if (compareOriginal) 1f else activeClip.stabilizer.zoomMargin
                // The mask follows the clip's keyframes (position / turn / size / feather at this moment).
                val clipMask = activeClip.mask.withAnimated(clipKf.mask)
                val activeMask = if (compareOriginal || clipMask.shape == MaskShape.NONE) null else clipMask

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = if (compareOriginal) 1f else (clipKf.opacity * animTransform.alpha).coerceIn(0f, 1f)
                            rotationZ = clipKf.rotationZ + animTransform.rotation
                            scaleX = (if (activeClip.flipH) -1f else 1f) * clipKf.scale * stabScale * fxScaleBoost * animTransform.scale * animTransform.squeezeX
                            scaleY = (if (activeClip.flipV) -1f else 1f) * clipKf.scale * stabScale * fxScaleBoost * animTransform.scale
                            translationX = (animTransform.offsetX + clipKf.offsetX) * stageSize.width + fxJitterX
                            translationY = (animTransform.offsetY + clipKf.offsetY) * stageSize.height
                        }
                ) {
                // The mask belongs to the clip: it is cut INSIDE the transformed box, so keyframed position / scale /
                // turn (and flip, zoom, in / out animation) carry the mask along with the picture.
                Box(Modifier.fillMaxSize().let { m -> if (activeMask != null) m.featheredMask(activeMask) else m }) {
                  // The crop is shown live: while the Crop tool is open on this clip the full frame stays visible
                  // under the crop frame; as soon as it is closed the canvas shows only the cropped part.
                  BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                  // Every clip keeps its OWN shape: it is fitted (or, with Frame Fit = Fill, covered) into the canvas
                  // without stretching, so later clips are never zoomed or elongated to the first clip's canvas.
                  // Fit / Fill (and canvas Fit) work from the CROPPED size: the visible
                  // cropped part is fitted into / covers the canvas, so after cropping
                  // the picture never shrinks small in the middle of a fitted canvas.
                  val cropOnNow = !compareOriginal && !(activeTool == EditorTool.CROP && selection !is SelectionTarget.Pip)
                  val clipRatio = if (cropOnNow) com.example.model.croppedRatio(activeClip.sourceRatio, activeClip.cropRect)
                      else activeClip.sourceRatio
                  // The visible (cropped) picture is exactly visW x visH. The full-frame
                  // content box is larger when a crop is on: previewCrop scales the cropped
                  // part by sc inside it and clips the cropped-away part away, so the
                  // visible part fills visW x visH.
                  var visSizeModifier: Modifier = Modifier.fillMaxSize()
                  var contentSizeModifier: Modifier = Modifier.fillMaxSize()
                  if (clipRatio > 0f && maxHeight.value > 0f) {
                      val canvasRatio = maxWidth / maxHeight
                      val widthLimited = if (project.fitModeFill) clipRatio < canvasRatio else clipRatio > canvasRatio
                      val visW = if (widthLimited) maxWidth else maxHeight * clipRatio
                      val visH = if (widthLimited) maxWidth / clipRatio else maxHeight
                      visSizeModifier = Modifier.requiredSize(visW, visH)
                      contentSizeModifier = if (cropOnNow) {
                          val cw = activeClip.cropRect.width
                          val ch = activeClip.cropRect.height
                          val sc = if (project.fitModeFill) maxOf(1f / cw, 1f / ch) else minOf(1f / cw, 1f / ch)
                          Modifier.requiredSize(visW / (cw * sc), visH / (ch * sc))
                      } else Modifier.requiredSize(visW, visH)
                  }
                  // GPU look effects (Monochrome Pop, Ripple, ...) run on the CROPPED
                  // picture only, exactly like the exporter (where Crop is the first
                  // step): this box is the visible cropped picture, the full frame is
                  // cropped inside it below, and only then do Effects / Visualizer /
                  // Filters run — so the cropped-away part can never come back into
                  // the effect, and its centre / bars / bands belong to the cropped
                  // picture, not the full frame.
                  var fxBoxSize by remember { mutableStateOf(IntSize(0, 0)) }
                  Box(
                    modifier = visSizeModifier.roundedPicture(
                        radius = if (compareOriginal) 0f else activeClip.mask.cornerRadius,
                        crop = NormalizedRect(),
                        cropOn = false,
                        fill = false
                    )
                  ) {
                  Box(
                    modifier = Modifier.fillMaxSize().clip(RectangleShape)
                        .onSizeChanged { fxBoxSize = it }
                        // New transitions: light (flash / glare / shade) on top of the finished picture, and the
                        // Echo Shift ghost trail under it - same order as the exporter.
                        .transitionLight(animTransform)
                        .echoTrail(animTransform.echo, fxBoxSize.width.toFloat(), fxBoxSize.height.toFloat())
                        .verticalBlurSmear { animTransform.verticalBlur }
                        .lookEffects(
                            effects = fxStack,
                            widthPx = fxBoxSize.width.toFloat(),
                            heightPx = fxBoxSize.height.toFloat()
                        )
                        // Inside the look effects: Adjust runs first, like in the export.
                        .adjustEffect(clipAdjust, fxBoxSize.width.toFloat(), fxBoxSize.height.toFloat())
                        // Timeline Filter items on a LIVE video: the player surface takes no Compose colour filter.
                        .filterEffect(if (activeClip.type == ClipMediaType.VIDEO && !activeClip.isFreezeFrame) lookOnlyMatrix(mainLook) else null),
                    contentAlignment = Alignment.Center
                  ) {
                  Box(
                    modifier = contentSizeModifier.previewCrop(
                        crop = activeClip.cropRect,
                        enabled = !compareOriginal && !(activeTool == EditorTool.CROP && selection !is SelectionTarget.Pip),
                        fill = project.fitModeFill
                    )
                  ) {
                    // Both surfaces always exist; the one of the active player is on top.
                    players.forEachIndexed { i, p ->
                        key(i) {
                            AndroidView(
                                factory = { ctx ->
                                    TextureView(ctx).also { tv -> p.setVideoTextureView(tv) }
                                },
                                update = { tv ->
                                    // Android 12 and older: colour / tone approximation of Adjust on the video surface.
                                    if (android.os.Build.VERSION.SDK_INT < 33) {
                                        tv.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, adjustLayerPaint(clipAdjust, lookOnlyMatrix(mainLook)))
                                    }
                                },
                                onRelease = { tv -> p.clearVideoTextureView(tv) },
                                modifier = Modifier.fillMaxSize()
                                    .zIndex(if (i == activeIdx && activeClip.type == ClipMediaType.VIDEO && !activeClip.isFreezeFrame) 1f else 0f)
                            )
                        }
                    }
                    if (!(activeClip.type == ClipMediaType.VIDEO && !activeClip.isFreezeFrame)) {
                        AsyncImage(
                            model = activeClip.activeUri,
                            contentDescription = activeClip.title,
                            contentScale = if (activeClip.sourceRatio > 0f) ContentScale.Fit
                                else if (project.fitModeFill) ContentScale.Crop else ContentScale.Fit,
                            colorFilter = colorFilter,
                            modifier = Modifier.fillMaxSize().zIndex(2f)
                        )
                    }
                  }
                    // Color Grading / Filter / Cutout / Effect Overlay Simulation for TextureView.
                    // On the visible cropped picture (not the full frame), like the effects above.
                    if (!compareOriginal) {
                        PreviewVisualEffectsOverlay(
                            clip = activeClip,
                            phase = fxPhase,
                            isVideo = activeClip.type == ClipMediaType.VIDEO && !activeClip.isFreezeFrame
                        )
                    }
                  }
                  }
                  }
                }
                // Mix transition: the neighbour clip's picture (next clip's first frame / previous clip's last frame)
                // dissolves over this clip - the same two bitmaps and the same 0..50 % weights as the exporter, so the
                // old picture fades away while the new one comes in, with no zoom and no black.
                run {
                    val mixIdx = activeWindow?.index ?: -1
                    val mixNextClip = project.clips.getOrNull(mixIdx + 1)
                        ?.takeIf { project.clips.getOrNull(mixIdx)?.transition?.type == TransitionType.MIX }
                    val mixPrevClip = project.clips.getOrNull(mixIdx - 1)
                        ?.takeIf { it.transition.type == TransitionType.MIX }
                    val mixNextBmp by produceState<android.graphics.Bitmap?>(
                        null, mixNextClip?.let { com.example.media.MixFrames.keyOf(it, false) }
                    ) { value = mixNextClip?.let { com.example.media.MixFrames.get(context, it, atEnd = false) } }
                    val mixPrevBmp by produceState<android.graphics.Bitmap?>(
                        null, mixPrevClip?.let { com.example.media.MixFrames.keyOf(it, true) }
                    ) { value = mixPrevClip?.let { com.example.media.MixFrames.get(context, it, atEnd = true) } }
                    val nb = mixNextBmp
                    val pb = mixPrevBmp
                    val mixBmp = if (compareOriginal) null else when {
                        transitionAnim.mixNext > 0f && nb != null -> nb
                        transitionAnim.mixPrev > 0f && pb != null -> pb
                        else -> null
                    }
                    val mixWeight = if (transitionAnim.mixNext > 0f && nb != null) transitionAnim.mixNext else transitionAnim.mixPrev
                    if (mixBmp != null) {
                        BoxWithConstraints(
                            Modifier.fillMaxSize().graphicsLayer { alpha = mixWeight.coerceIn(0f, 1f) },
                            contentAlignment = Alignment.Center
                        ) {
                            val r = mixBmp.width.toFloat() / mixBmp.height
                            val canvasRatio = maxWidth / maxHeight
                            val wide = if (project.fitModeFill) r < canvasRatio else r > canvasRatio
                            val sizeMod = if (wide) Modifier.requiredSize(maxWidth, maxWidth / r)
                            else Modifier.requiredSize(maxHeight * r, maxHeight)
                            Image(
                                bitmap = mixBmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                modifier = sizeMod
                            )
                        }
                    }
                }
                // The Mask handles are drawn in the workspace (see MaskWorkspaceGizmo): here we only say where this clip's
                // box is, so they follow the clip's keyframes / zoom / turn and can still be touched outside its bounds.
                if (!hideChrome && !isPlaying && !compareOriginal && activeTool == EditorTool.MASK &&
                    selection !is SelectionTarget.Pip && activeClip.mask.shape != MaskShape.NONE
                ) {
                    MaskFrameReporter(
                        frame = MaskEditFrame(
                            mask = clipMask,
                            boxW = stageSize.width.toFloat(),
                            boxH = stageSize.height.toFloat(),
                            centerX = stageSize.width / 2f + (animTransform.offsetX + clipKf.offsetX) * stageSize.width + fxJitterX,
                            centerY = stageSize.height / 2f + (animTransform.offsetY + clipKf.offsetY) * stageSize.height,
                            scaleX = (if (activeClip.flipH) -1f else 1f) * clipKf.scale * stabScale * fxScaleBoost * animTransform.scale * animTransform.squeezeX,
                            scaleY = (if (activeClip.flipV) -1f else 1f) * clipKf.scale * stabScale * fxScaleBoost * animTransform.scale,
                            rotationDeg = clipKf.rotationZ + animTransform.rotation
                        ),
                        onFrame = { maskEdit = it }
                    )
                }
                }

                // Past the end of the main track: blank out the main clip together with its background and effects.
                // It is covered, not removed, so the video surfaces stay attached for scrubbing back.
                if (!mainVisible) Box(Modifier.fillMaxSize().background(Color.Black))

                // 3-5. Overlay layers (PIP image/video, Text, Sticker) — one shared transform system:
                // drag / pinch / rotate on the body, keyframes sampled at the playhead,
                // flip + 3D tilt, and the four-corner Transform Controls on the selected layer.
                val ops = OverlayOps(
                    // While the Mask tool is open the layer is locked: only the mask handles may move anything.
                    isPlaying = isPlaying || activeTool == EditorTool.MASK,
                    onSelect = onSelectTarget,
                    onTransform = onTransformLayer,
                    onGestureStart = onGestureStart,
                    onGestureEnd = { guides.end(); onGestureEnd() },
                    guides = guides,
                    snapThresholdPx = snapThresholdPx,
                    othersFor = { id ->
                        overlayGuideRects(
                            project, playheadMs, stageSize, overlaySizes, excludeId = id,
                            mainRect = activeClip.takeIf { mainVisible }?.let { c ->
                                val box = mainClipBoxPx(stageSize, c, project.fitModeFill)
                                val kf = c.resolvedTransform(clipLocalMs)
                                GuideRect.ofRotated(
                                    stageSize.width / 2f + kf.offsetX * stageSize.width,
                                    stageSize.height / 2f + kf.offsetY * stageSize.height,
                                    box.first * kf.scale, box.second * kf.scale, kf.rotationZ
                                )
                            }
                        )
                    }
                )

                com.example.model.OverlayTracks.drawOrder(project.pipLayers).filter { playheadMs in it.startTimeMs until it.endTimeMs }.forEach { pip ->
                    key(pip.id) {
                        val target = SelectionTarget.Pip(pip.id, pip.isVideo)
                        val localMs = playheadMs - pip.startTimeMs
                        val pipLook = if (compareOriginal) null else project.pipColorLook(pip.id, playheadMs)
                        val pipAdjust = if (compareOriginal) com.example.model.AdjustParams() else adjustWithLook(pip.adjust, pipLook)
                        val pipColorFilter = ColorFilter.colorMatrix(
                            previewColorMatrix(pip.filter, pip.filterIntensity, pipAdjust, pipLook)
                        )
                        OverlayLayerHost(
                            target = target,
                            transform = pip.resolvedTransform(localMs),
                            anim = computeAnimationTransform(pip.animation, localMs, pip.timelineDurationMs),
                            flipH = pip.flipH,
                            flipV = pip.flipV,
                            stageSize = stageSize,
                            sizes = overlaySizes,
                            selected = selection is SelectionTarget.Pip && selection.layerId == pip.id,
                            ops = ops,
                            blend = if (compareOriginal) PipBlend.NORMAL else pip.blendMode
                        ) {
                            val boxContext = LocalContext.current
                            val ratio by produceState(0f, pip.uri) {
                                value = withContext(Dispatchers.IO) { OverlayBox.sourceRatio(boxContext, pip.uri, pip.isVideo) }
                            }
                            val (boxW, boxH) = OverlayBox.sizeDp(ratio)
                            // A cropped overlay is drawn fitted inside its full box (same as the export). The layer's
                            // OWN box (what the handles, guides and touches use) must be just that visible picture,
                            // not the empty full box around it - so a wrapper of exactly the visible size is the host
                            // content, and the full-size box sits inside it, centred and clipped.
                            val cropNow = pip.cropRect
                            val cropActive = !compareOriginal &&
                                !(activeTool == EditorTool.CROP && selection is SelectionTarget.Pip && selection.layerId == pip.id) &&
                                !(cropNow.left <= 0.001f && cropNow.top <= 0.001f && cropNow.right >= 0.999f && cropNow.bottom >= 0.999f)
                            val fitK = if (cropActive) minOf(1f / cropNow.width, 1f / cropNow.height) else 1f
                            val visW = if (cropActive) boxW * cropNow.width * fitK else boxW
                            val visH = if (cropActive) boxH * cropNow.height * fitK else boxH
                            Box(
                                modifier = Modifier.size(width = visW.dp, height = visH.dp)
                                    .let { m ->
                                        // "Radius" (Mask tool): only the corners of the visible picture are rounded.
                                        val rad = pip.mask.cornerRadius
                                        if (!compareOriginal && rad > 0.001f)
                                            m.clip(RoundedCornerShape((rad.coerceIn(0f, 1f) * minOf(visW, visH) / 2f).dp))
                                        else if (cropActive) m.clip(androidx.compose.ui.graphics.RectangleShape) else m
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                            Box(
                                modifier = Modifier.requiredSize(width = boxW.dp, height = boxH.dp).let { m ->
                                    // No hard clip: it left a border-like 1px seam on the overlay edge.
                                    if (pip.mask.shape == MaskShape.NONE) m
                                    else m.featheredMask(pip.resolvedMask(localMs))
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                val cropEnabled = !compareOriginal &&
                                    !(activeTool == EditorTool.CROP && selection is SelectionTarget.Pip && selection.layerId == pip.id)
                                var fxSize by remember { mutableStateOf(IntSize.Zero) }
                                // The effect running on this overlay now: its own, or one of its Effect-lane items.
                                val pipFx = if (compareOriginal) emptyList() else project.activePipFx(pip, playheadMs)
                                // Effects / Visualizer / Filters run on the visible CROPPED
                                // picture only (this visW x visH box, inside the mask so the
                                // mask still cuts the effect output, as in the export): the
                                // full frame is cropped inside it below, so the cropped-away
                                // part and the empty margins around it are never part of the
                                // effect and its centre / bars belong to the cropped picture.
                                Box(
                                    Modifier.requiredSize(width = visW.dp, height = visH.dp)
                                        .onSizeChanged { fxSize = it }.lookEffects(
                                            effects = pipFx,
                                            widthPx = fxSize.width.toFloat(), heightPx = fxSize.height.toFloat()
                                        ).adjustEffect(pipAdjust, fxSize.width.toFloat(), fxSize.height.toFloat()),
                                    contentAlignment = Alignment.Center
                                ) {
                                Box(Modifier.requiredSize(width = boxW.dp, height = boxH.dp)) {
                                if (pip.isVideo) {
                                    // A real player per overlay video (picture + sound), not a still frame that is re-requested
                                    // on every tick: that re-request blanked the layer as soon as Play started.
                                    PipVideoSurface(
                                        pip = pip,
                                        localMs = localMs,
                                        isPlaying = isPlaying,
                                        colorFilter = pipColorFilter,
                                        modifier = Modifier.fillMaxSize().previewCrop(
                                            crop = pip.cropRect, enabled = cropEnabled, fill = false
                                        ),
                                        readiness = layerReady
                                    )
                                } else {
                                    AsyncImage(
                                        model = overlayPictureRequest(
                                            boxContext, pip.uri, boxW, boxH, deviceDensity.density,
                                            pip.resolvedTransform(localMs).scale * fitK
                                        ),
                                        contentDescription = pip.title,
                                        contentScale = ContentScale.Fit,
                                        colorFilter = pipColorFilter,
                                        modifier = Modifier.fillMaxSize().previewCrop(
                                            crop = pip.cropRect, enabled = cropEnabled, fill = false
                                        )
                                    )
                                }
                                }
                                }
                            }
                            if (!hideChrome && !isPlaying && !compareOriginal && activeTool == EditorTool.MASK &&
                                selection is SelectionTarget.Pip && selection.layerId == pip.id && pip.mask.shape != MaskShape.NONE
                            ) {
                                val tNow = pip.resolvedTransform(localMs)
                                val aNow = computeAnimationTransform(pip.animation, localMs, pip.timelineDurationMs)
                                val unit = LocalDensity.current.density   // px of the stage per layout unit
                                MaskFrameReporter(
                                    frame = MaskEditFrame(
                                        mask = pip.resolvedMask(localMs),
                                        boxW = boxW * unit,
                                        boxH = boxH * unit,
                                        centerX = stageSize.width / 2f + (tNow.offsetX + aNow.offsetX) * stageSize.width,
                                        centerY = stageSize.height / 2f + (tNow.offsetY + aNow.offsetY) * stageSize.height,
                                        scaleX = (if (pip.flipH) -1f else 1f) * tNow.scale * aNow.scale,
                                        scaleY = (if (pip.flipV) -1f else 1f) * tNow.scale * aNow.scale,
                                        rotationDeg = tNow.rotationZ + aNow.rotation
                                    ),
                                    onFrame = { maskEdit = it }
                                )
                            }
                            }
                        }
                    }
                }

                project.textLayers.filter { playheadMs in it.startTimeMs until it.endTimeMs }.forEach { textLayer ->
                    key(textLayer.id) {
                        val localMs = playheadMs - textLayer.startTimeMs
                        OverlayLayerHost(
                            target = SelectionTarget.Text(textLayer.id),
                            transform = textLayer.resolvedTransform(localMs),
                            anim = computeAnimationTransform(textLayer.animation, localMs, textLayer.durationMs),
                            flipH = textLayer.flipH,
                            flipV = textLayer.flipV,
                            stageSize = stageSize,
                            sizes = overlaySizes,
                            selected = selection is SelectionTarget.Text && selection.layerId == textLayer.id,
                            ops = ops,
                            onDoubleTap = { onEditLayer(SelectionTarget.Text(textLayer.id), EditorTool.EDIT_TEXT) }
                        ) {
                            TextLayerContent(
                                textLayer,
                                barRevealProgress(textLayer.animation, localMs),
                                typewriterProgress(
                                    textLayer.animation, localMs, textLayer.durationMs
                                )
                            )
                        }
                    }
                }

                project.stickerLayers.filter { playheadMs in it.startTimeMs until it.endTimeMs }.forEach { sticker ->
                    key(sticker.id) {
                        val localMs = playheadMs - sticker.startTimeMs
                        OverlayLayerHost(
                            target = SelectionTarget.Sticker(sticker.id),
                            transform = sticker.resolvedTransform(localMs),
                            anim = computeAnimationTransform(sticker.animation, localMs, sticker.durationMs),
                            flipH = sticker.flipH,
                            flipV = sticker.flipV,
                            stageSize = stageSize,
                            sizes = overlaySizes,
                            selected = selection is SelectionTarget.Sticker && selection.layerId == sticker.id,
                            ops = ops
                        ) {
                            Box(modifier = if (sticker.doodle != null) Modifier else Modifier.padding(6.dp)) {
                                val doodleData = sticker.doodle
                                if (doodleData != null) {
                                    // Hand-drawn doodle: the box is the drawing's own size, strokes drawn by the shared renderer.
                                    androidx.compose.foundation.Canvas(
                                        Modifier.size(doodleData.widthDp.dp, doodleData.heightDp.dp)
                                    ) {
                                        drawIntoCanvas { c ->
                                            val n = c.nativeCanvas
                                            n.save()
                                            n.scale(density, density)
                                            com.example.model.DoodleDraw.draw(n, doodleData.strokes)
                                            n.restore()
                                        }
                                    }
                                } else if (sticker.stickerId in setOf("rec", "live", "hd", "sub")) {
                                    Surface(
                                        color = if (sticker.stickerId == "rec" || sticker.stickerId == "live") Color(0xFFE53935) else CyanPrimary,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = sticker.glyph,
                                            color = if (sticker.stickerId == "hd" || sticker.stickerId == "sub") StudioBg else Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 16.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                } else {
                                    val pic = remember(sticker.imagePath) {
                                        sticker.imagePath?.let { java.io.File(it) }?.takeIf { it.isFile }
                                    }
                                    if (pic != null) {
                                        coil.compose.AsyncImage(
                                            model = overlayPictureRequest(
                                                LocalContext.current, pic,
                                                com.example.model.StickerPicture.SIZE_DP.toFloat(),
                                                com.example.model.StickerPicture.SIZE_DP.toFloat(),
                                                deviceDensity.density, sticker.resolvedTransform(localMs).scale
                                            ),
                                            contentDescription = sticker.label,
                                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                            modifier = Modifier.size(com.example.model.StickerPicture.SIZE_DP.dp)
                                        )
                                    } else {
                                        Text(text = sticker.glyph, fontSize = 38.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // 5a. Smart guides (centre / edge / object alignment, equal spacing, safe areas) while a layer is dragged.
                if (!hideChrome) SmartGuideOverlay(guides)

                // Visualizer move / resize handles on the canvas, like a sticker.
                if (!hideChrome && selectedVisualizer != null && playheadMs >= selectedVisualizer.startMs &&
                    playheadMs < selectedVisualizer.endMs
                ) {
                    VisualizerCanvasControls(
                        layer = selectedVisualizer.resolvedAt(playheadMs),
                        stageWidthPx = stageSize.width.toFloat(),
                        stageHeightPx = stageSize.height.toFloat(),
                        onTransform = onVisualizerTransform,
                        onGestureStart = onGestureStart,
                        onGestureEnd = onGestureEnd
                    )
                }

                // 5a'. The Mask handles sit inside each layer's own box (main clip above, PIP in its overlay host).

                // (Crop has its own full-screen page now: see CropPage.)

                // Cutout & Stabilizer Active Badge
                if (!hideChrome && mainVisible && (activeClip.cutout.mode != CutoutMode.OFF || activeClip.stabilizer != StabilizerLevel.OFF)) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (activeClip.cutout.mode != CutoutMode.OFF) {
                            Surface(color = Color.Black.copy(alpha = 0.65f), shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    "Cutout: ${activeClip.cutout.mode.label}",
                                    color = CyanPrimary,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (activeClip.stabilizer != StabilizerLevel.OFF) {
                            Surface(color = Color.Black.copy(alpha = 0.65f), shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    "Stabilized: ${activeClip.stabilizer.label}",
                                    color = CyanPrimary,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }
          }
          // Handles show while the Stickers panel is open, and whenever a Detail is selected (e.g. from the timeline).
          val detailSelected = selectedDetailId != null && project.details.any { it.id == selectedDetailId }
          if (!hideChrome && (activeTool == EditorTool.STICKER || detailSelected)) {
              DetailHandles(
                  list = project.details.filter { it.visibleAt(playheadMs) },
                  selectedId = selectedDetailId,
                  onChange = { shown -> onDetailsChange(project.details.filterNot { it.visibleAt(playheadMs) } + shown) },
                  onSelect = onSelectDetail
              )
          }
          // Doodle mode: a drawing surface over the whole canvas. It takes every touch (nothing below moves) and
          // draws the strokes of the open session; Done turns them into a sticker layer.
          if (doodle != null && !hideChrome) {
              DoodleDrawOverlay(
                  session = doodle,
                  onStroke = onDoodleStroke,
                  onErase = onDoodleErase,
                  modifier = Modifier.fillMaxSize()
              )
          }
          }
        }

        // 5a. Mask handles: in the workspace, on top of every layer, so every touch while the Mask tool is open
        // reaches them (overlays above the clip cannot take the touch, handles outside the layer can still be grabbed).
        if (!hideChrome && !isPlaying && !compareOriginal && activeTool == EditorTool.MASK) {
            maskEdit?.let { f ->
                MaskWorkspaceGizmo(
                    frame = f,
                    originX = stageWindowPos.x - workspaceWindowPos.x,
                    originY = stageWindowPos.y - workspaceWindowPos.y,
                    density = deviceDensity.density,
                    onChange = onUpdateMask,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 5b. Transform Controls (Delete / Edit / Flip / Resize & 3D) for the selected overlay.
        // They live in the WORKSPACE (outside the clipped stage), so a layer that is larger than the canvas or has been
        // moved past its edge still shows its frame and handles, and every handle can still be touched and dragged.
        // The frame is given in stage pixels and shifted by where the stage sits inside the workspace.
        if (!hideChrome && !isPlaying && !compareOriginal && activeTool != EditorTool.CROP && activeTool != EditorTool.MASK) {
            val info = selectedOverlayInfo(project, selection, playheadMs)
            val size = if (info != null) overlaySizes[info.layerId] else null
            if (info != null && size != null && size.width > 0 && size.height > 0) {
                val originX = stageWindowPos.x - workspaceWindowPos.x
                val originY = stageWindowPos.y - workspaceWindowPos.y
                // Width at which the selected text is already on one line (longest explicit
                // line, measured with its own font + the box padding): the side handles
                // stop there instead of dragging the text outside its box.
                val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
                val headlineStyle = MaterialTheme.typography.headlineSmall
                val selectedText = (info.target as? SelectionTarget.Text)?.let { t ->
                    project.textLayers.firstOrNull { it.id == t.layerId }
                }
                val textSingleLineWidthDp = if (selectedText == null) 0f else {
                    val style = headlineStyle.copy(
                        fontFamily = com.example.data.PresetCatalog.fontFamilyFor(selectedText.fontKey),
                        fontSize = selectedText.fontSizeSp.sp,
                        fontWeight = if (selectedText.boldEnabled) {
                            androidx.compose.ui.text.font.FontWeight.Bold
                        } else androidx.compose.ui.text.font.FontWeight.Normal,
                        fontStyle = if (selectedText.isItalic) {
                            androidx.compose.ui.text.font.FontStyle.Italic
                        } else androidx.compose.ui.text.font.FontStyle.Normal
                    )
                    val longestPx = selectedText.text.split("\n").maxOfOrNull { line ->
                        textMeasurer.measure(
                            text = line.ifEmpty { " " },
                            style = style,
                            softWrap = false,
                            density = canvasDensity
                        ).size.width
                    } ?: 0
                    longestPx / canvasDensity.density +
                        2f * (10f + selectedText.bgExtra) + 2f
                }
                // A text box wider than the stage is measured capped by the stage, which
                // made the selection frame narrower than the box (text hung outside it).
                // The frame uses the box's real width: stored width clamped to one line.
                val frameWidth = if (selectedText != null && textSingleLineWidthDp > 0f) {
                    val effDp = if (selectedText.boxWidthDp > 0f) {
                        minOf(selectedText.boxWidthDp, textSingleLineWidthDp)
                    } else textSingleLineWidthDp
                    effDp * canvasDensity.density
                } else size.width.toFloat()
                val frame = OverlayFrame(
                    centerX = originX + stageSize.width / 2f + (info.transform.offsetX + info.anim.offsetX) * stageSize.width,
                    centerY = originY + stageSize.height / 2f + (info.transform.offsetY + info.anim.offsetY) * stageSize.height,
                    width = frameWidth,
                    height = size.height.toFloat(),
                    scale = info.transform.scale * info.anim.scale,
                    rotationZ = info.transform.rotationZ + info.anim.rotation,
                    stageWidth = stageSize.width.toFloat(),
                    stageHeight = stageSize.height.toFloat()
                )
                CompositionLocalProvider(LocalDensity provides deviceDensity) {
                    TransformControlsOverlay(
                        frame = frame,
                        transform = info.transform,
                        mode = handleMode,
                        editMenuTools = info.editMenuTools,
                        directEditTool = info.directEditTool,
                        onToggleMode = {
                            handleMode = if (handleMode == HandleMode.RESIZE) HandleMode.TILT_3D else HandleMode.RESIZE
                        },
                        onDelete = { onDeleteLayer(info.target) },
                        onEdit = { tool -> onEditLayer(info.target, tool) },
                        onFlip = { onFlipLayer(info.target) },
                        canvasUnitsPerPx = project.canvasSpec.width.toFloat() / stageSize.width.coerceAtLeast(1),
                        textBox = info.target is SelectionTarget.Text,
                        layoutUnitsPerPx = com.example.model.OverlayFit.canvasUnits(project.canvasSpec).first /
                            stageSize.width.coerceAtLeast(1),
                        onTextBoxWidth = { w, t ->
                            onTextBoxWidth(info.target, w, t)
                            guides.end()
                        },
                        textMaxBoxWidthDp = textSingleLineWidthDp,
                        onTransformChange = { t ->
                            onTransformLayer(info.target, t)
                            // Like the photo editor: no guides while a handle is dragged.
                            guides.end()
                        },
                        onGestureStart = onGestureStart,
                        onGestureEnd = { guides.end(); onGestureEnd() },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

/**
 * An overlay picture, asked for at the size it is really drawn at on screen (box in dp x screen density x zoom, and
 * the crop fit). Without a size Coil decodes at the un-zoomed layout size, and a zoomed picture is stretched = blurry.
 */
private fun overlayPictureRequest(
    context: Context,
    data: Any,
    boxWDp: Float,
    boxHDp: Float,
    density: Float,
    zoom: Float
): coil.request.ImageRequest {
    val k = zoom.coerceIn(0.05f, com.example.model.ZoomRange.MAX)
    val w = (boxWDp * density * k).roundToInt().coerceIn(1, 4096)
    val h = (boxHDp * density * k).roundToInt().coerceIn(1, 4096)
    return coil.request.ImageRequest.Builder(context).data(data).size(w, h).build()
}

/**
 * Gives the stage an exact pixel size (the fitted canvas). It is clamped to the incoming constraints, so even in a
 * pathological layout it can never be larger than the workspace.
 */
private fun Modifier.fixedPixelSize(widthPx: Int, heightPx: Int): Modifier = layout { measurable, constraints ->
    val w = constraints.constrainWidth(widthPx.coerceAtLeast(0))
    val h = constraints.constrainHeight(heightPx.coerceAtLeast(0))
    val placeable = measurable.measure(Constraints.fixed(w, h))
    layout(w, h) { placeable.place(0, 0) }
}

/** Callbacks shared by every overlay layer on the stage. */
private class OverlayOps(
    val isPlaying: Boolean,
    val onSelect: (SelectionTarget) -> Unit,
    val onTransform: (SelectionTarget, LayerTransform) -> Unit,
    val onGestureStart: () -> Unit,
    val onGestureEnd: () -> Unit,
    val guides: GuideSession,
    val snapThresholdPx: Float,
    /** Bounds (stage px) of every other visible layer, for object alignment / equal spacing. */
    val othersFor: (String) -> List<GuideRect>
)

private class SelectedOverlayInfo(
    val layerId: String,
    val target: SelectionTarget,
    val transform: LayerTransform,
    val anim: AnimTransform,
    val directEditTool: EditorTool?,
    val editMenuTools: List<EditorTool>
)

/** Tools offered by the Edit handle of an image/video overlay. */
private val PIP_EDIT_MENU = listOf(
    EditorTool.CROP, EditorTool.ENHANCE, EditorTool.FILTER, EditorTool.EFFECT,
    EditorTool.MASK, EditorTool.CUTOUT, EditorTool.ANIMATION, EditorTool.OPACITY, EditorTool.BLEND
)

private fun selectedOverlayInfo(
    project: EditorProject,
    selection: SelectionTarget,
    playheadMs: Long
): SelectedOverlayInfo? = when (selection) {
    is SelectionTarget.Pip -> project.pipLayers
        .firstOrNull { it.id == selection.layerId && playheadMs in it.startTimeMs until it.endTimeMs }
        ?.let { pip ->
            val local = playheadMs - pip.startTimeMs
            val available = EditorTool.toolsFor(selection.layerType)
            SelectedOverlayInfo(
                layerId = pip.id,
                target = selection,
                transform = pip.resolvedTransform(local),
                anim = computeAnimationTransform(pip.animation, local, pip.timelineDurationMs),
                directEditTool = null,
                editMenuTools = PIP_EDIT_MENU.filter { it in available }
            )
        }
    is SelectionTarget.Text -> project.textLayers
        .firstOrNull { it.id == selection.layerId && playheadMs in it.startTimeMs until it.endTimeMs }
        ?.let { t ->
            val local = playheadMs - t.startTimeMs
            SelectedOverlayInfo(
                layerId = t.id,
                target = selection,
                transform = t.resolvedTransform(local),
                anim = computeAnimationTransform(t.animation, local, t.durationMs),
                directEditTool = EditorTool.EDIT_TEXT,
                editMenuTools = emptyList()
            )
        }
    is SelectionTarget.Sticker -> project.stickerLayers
        .firstOrNull { it.id == selection.layerId && playheadMs in it.startTimeMs until it.endTimeMs }
        ?.let { st ->
            val local = playheadMs - st.startTimeMs
            SelectedOverlayInfo(
                layerId = st.id,
                target = selection,
                transform = st.resolvedTransform(local),
                anim = computeAnimationTransform(st.animation, local, st.durationMs),
                directEditTool = EditorTool.CHANGE_STICKER,
                editMenuTools = emptyList()
            )
        }
    else -> null
}

/**
 * Hosts any overlay content with the common transform pipeline:
 * keyframed position / scale / rotation / 3D tilt / opacity + flip + entrance/exit animation.
 * Body gestures (drag, pinch, twist) write back through [OverlayOps.onTransform]; when the layer
 * has keyframes the ViewModel stores those edits as a keyframe at the playhead.
 */
@Composable
private fun BoxScope.OverlayLayerHost(
    target: SelectionTarget,
    transform: LayerTransform,
    anim: AnimTransform,
    flipH: Boolean,
    flipV: Boolean,
    stageSize: IntSize,
    sizes: MutableMap<String, IntSize>,
    selected: Boolean,
    ops: OverlayOps,
    onDoubleTap: (() -> Unit)? = null,
    blend: PipBlend = PipBlend.NORMAL,
    content: @Composable BoxScope.() -> Unit
) {
    val layerId = when (target) {
        is SelectionTarget.Pip -> target.layerId
        is SelectionTarget.Text -> target.layerId
        is SelectionTarget.Sticker -> target.layerId
        is SelectionTarget.Audio -> target.layerId
        is SelectionTarget.MainClip -> target.clipId
        SelectionTarget.None -> ""
    }
    val density = LocalDensity.current
    val latestTransform by rememberUpdatedState(transform)
    val latestAnim by rememberUpdatedState(anim)
    val latestSelected by rememberUpdatedState(selected)
    val latestStage by rememberUpdatedState(stageSize)
    val latestFlipH by rememberUpdatedState(flipH)
    val latestFlipV by rememberUpdatedState(flipV)
    val latestOps by rememberUpdatedState(ops)
    val latestDoubleTap by rememberUpdatedState(onDoubleTap)

    DisposableEffect(layerId) {
        onDispose { sizes.remove(layerId) }
    }

    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .offset {
                IntOffset(
                    ((transform.offsetX + anim.offsetX) * stageSize.width).roundToInt(),
                    ((transform.offsetY + anim.offsetY) * stageSize.height).roundToInt()
                )
            }
            // Blend: the whole transformed overlay is composited onto what is under it with the chosen mode.
            .pipBlend(blend)
            .graphicsLayer {
                scaleX = (if (flipH) -1f else 1f) * transform.scale * anim.scale
                scaleY = (if (flipV) -1f else 1f) * transform.scale * anim.scale
                rotationZ = transform.rotationZ + anim.rotation
                rotationX = transform.rotationX
                rotationY = transform.rotationY
                cameraDistance = 12f * density.density
                // A text shadow may reach outside the text box; an offscreen (faded) layer would cut it off.
                if (target is SelectionTarget.Text) compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = (transform.opacity * anim.alpha).coerceIn(0f, 1f)
            }
            .onSizeChanged { sizes[layerId] = it }
            .gestureBoundary(
                key = layerId,
                onStart = { if (!latestOps.isPlaying) latestOps.onGestureStart() },
                onEnd = { latestOps.onGestureEnd() }
            )
            .pointerInput(layerId) {
                detectTapGestures(
                    onTap = { latestOps.onSelect(target) },
                    onDoubleTap = { latestDoubleTap?.invoke() ?: latestOps.onSelect(target) }
                )
            }
            .pointerInput(layerId) {
                detectTransformGestures { _, pan, zoom, rotation ->
                    if (latestOps.isPlaying) return@detectTransformGestures
                    if (!latestSelected) latestOps.onSelect(target)
                    val t = latestTransform
                    val a = latestAnim
                    // `pan` arrives in the layer's own (scaled / rotated / flipped) space:
                    // map it back to stage space so the layer follows the finger exactly.
                    val sx = (if (latestFlipH) -1f else 1f) * t.scale * a.scale
                    val sy = (if (latestFlipV) -1f else 1f) * t.scale * a.scale
                    val rad = Math.toRadians((t.rotationZ + a.rotation).toDouble())
                    val c = cos(rad).toFloat()
                    val s = sin(rad).toFloat()
                    val px = pan.x * sx
                    val py = pan.y * sy
                    val stagePanX = px * c - py * s
                    val stagePanY = px * s + py * c
                    val flipSign = if (latestFlipH != latestFlipV) -1f else 1f
                    val stW = latestStage.width.coerceAtLeast(1)
                    val stH = latestStage.height.coerceAtLeast(1)
                    val newScale = ZoomRange.apply(t.scale, zoom)
                    val newRot = t.rotationZ + rotation * flipSign
                    var nx = t.offsetX + stagePanX / stW
                    var ny = t.offsetY + stagePanY / stH
                    val own = sizes[layerId]
                    // Guides work for a ONE-finger move only (pinch / twist clears them), like the photo editor.
                    val oneFinger = zoom == 1f && rotation == 0f
                    if (!oneFinger) latestOps.guides.end()
                    if (oneFinger && own != null && own.width > 0 && own.height > 0) {
                        val snapped = latestOps.guides.move(
                            owner = layerId,
                            curX = t.offsetX, curY = t.offsetY,
                            dX = stagePanX / stW, dY = stagePanY / stH,
                            stage = latestStage,
                            threshold = latestOps.snapThresholdPx,
                            rectAt = { ox, oy ->
                                GuideRect.ofRotated(
                                    latestStage.width / 2f + (ox + a.offsetX) * latestStage.width,
                                    latestStage.height / 2f + (oy + a.offsetY) * latestStage.height,
                                    own.width * newScale * a.scale, own.height * newScale * a.scale,
                                    newRot + a.rotation
                                )
                            },
                            others = latestOps.othersFor(layerId)
                        )
                        nx = snapped.first; ny = snapped.second
                    }
                    latestOps.onTransform(
                        target,
                        t.copy(offsetX = nx, offsetY = ny, scale = newScale, rotationZ = newRot)
                    )
                }
            },
        content = content
    )
}

@Composable
private fun PreviewBackgroundLayer(
    bg: BackgroundConfig,
    activeClip: MediaClip,
    players: List<ExoPlayer>,
    activeIdx: Int
) {
    when (bg.mode) {
        BackgroundMode.NONE -> Box(Modifier.fillMaxSize().background(Color.Black))
        BackgroundMode.COLOR -> Box(Modifier.fillMaxSize().background(Color(bg.solidColorArgb)))
        BackgroundMode.GRADIENT -> Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(listOf(Color(bg.gradientStartArgb), Color(bg.gradientEndArgb)))
            )
        )
        BackgroundMode.BLUR -> {
            // 0 = No Blur (sharp normal background), 0.5 = Light Blur, 1..4 as before.
            val level = bg.blurLevel.coerceIn(0f, 4f)
            val bgAlpha = if (level <= 0f) 1f else 0.85f
            Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
                if (activeClip.type == ClipMediaType.VIDEO && !activeClip.isFreezeFrame) {
                    // Effects are fixed per player: a new level gets a new player and surface.
                    // One blurred follower per main player: the one of the standby player is already prepared on the next
                    // clip, so at a cut the blurred picture swaps instantly too (no dark flash behind the clip).
                    players.forEachIndexed { i, p ->
                        key(level, i) {
                            // The standby follower stays (almost) invisible so it never tints the active one, but is still drawn.
                            BlurBackgroundVideo(
                                main = p, level = level,
                                modifier = Modifier.fillMaxSize().alpha(if (i == activeIdx) bgAlpha else 0.01f),
                                z = if (i == activeIdx) 1f else 0f
                            )
                        }
                    }
                } else {
                    // A photo (or freeze frame) gets the same picture as the main layer.
                    AsyncImage(
                        model = coil.request.ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
                            .data(activeClip.activeUri)
                            .transformations(SoftBlurTransformation(level))
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().alpha(bgAlpha)
                    )
                }
            }
        }
        BackgroundMode.IMAGE -> {
            if (!bg.imageUri.isNullOrBlank()) {
                AsyncImage(
                    model = bg.imageUri,
                    contentDescription = "Background image",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize().background(Color.Black))
            }
        }
    }
}

@Composable
private fun PreviewVisualEffectsOverlay(
    clip: MediaClip,
    phase: Float,
    isVideo: Boolean
) {
    // Visual tint overlay when a Filter is applied on top of TextureView
    if (isVideo && clip.filter != FilterPreset.NONE) {
        val tint = when (clip.filter) {
            FilterPreset.TEAL_ORANGE -> Color(0xFF00B8B0).copy(alpha = 0.16f * clip.filterIntensity)
            FilterPreset.WARM, FilterPreset.RETRO, FilterPreset.SEPIA -> Color(0xFFFFA726).copy(alpha = 0.18f * clip.filterIntensity)
            FilterPreset.COOL, FilterPreset.CINEMA -> Color(0xFF2979FF).copy(alpha = 0.15f * clip.filterIntensity)
            FilterPreset.CYBER -> Color(0xFFD500F9).copy(alpha = 0.16f * clip.filterIntensity)
            FilterPreset.NOIR -> Color(0xFF111111).copy(alpha = 0.35f * clip.filterIntensity)
            else -> Color.White.copy(alpha = 0.08f * clip.filterIntensity)
        }
        Box(Modifier.fillMaxSize().background(tint))
    }

    // Active Video Effect rendering (Glitch, VHS, Sparkle, Chromatic, Neon Edge, Dream Glow)
    if (clip.effect != VideoEffectPreset.NONE && !(lookEffectsSupportedInPreview() && EffectShader.isShaderEffect(clip.effect))) {
        val intensity = clip.effectIntensity.coerceIn(0.1f, 1f)
        Canvas(modifier = Modifier.fillMaxSize()) {
            when (clip.effect) {
                VideoEffectPreset.MONOCHROME_POP -> if (!lookEffectsSupportedInPreview()) {
                    val ph = (phase * 1200f / 2400f) % 1f
                    drawRect(Color(0xFFFFD21F).copy(alpha = 0.55f * intensity * (if (ph < 0.6f) 1f else 0f)))
                }
                VideoEffectPreset.GLITCHY_DIGITS, VideoEffectPreset.CYBER_TRACKING -> if (!lookEffectsSupportedInPreview()) {
                    val shift = size.width * 0.02f * intensity * sin(phase * 8f * PI).toFloat()
                    drawRect(Color.Cyan.copy(alpha = 0.16f * intensity), topLeft = Offset(shift, 0f), size = size)
                    drawRect(Color.Magenta.copy(alpha = 0.16f * intensity), topLeft = Offset(-shift, 0f), size = size)
                }
                VideoEffectPreset.ASTRAL, VideoEffectPreset.STRANGE_WORLD, VideoEffectPreset.SHINY_BILLBOARD,
                VideoEffectPreset.INTO_STARDUST, VideoEffectPreset.RIPPLE -> if (!lookEffectsSupportedInPreview()) {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Transparent, Color(0xFF3A86FF).copy(alpha = 0.30f * intensity)),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.maxDimension * 0.7f
                        )
                    )
                }
                VideoEffectPreset.GLITCH, VideoEffectPreset.CHROMATIC -> {
                    val shift = size.width * 0.03f * intensity * sin(phase * 4f * PI).toFloat()
                    drawRect(
                        color = Color.Cyan.copy(alpha = 0.18f * intensity),
                        topLeft = Offset(shift, 0f),
                        size = size
                    )
                    drawRect(
                        color = Color.Magenta.copy(alpha = 0.18f * intensity),
                        topLeft = Offset(-shift, 0f),
                        size = size
                    )
                }
                VideoEffectPreset.VHS -> {
                    val step = 12f
                    var y = (phase * step) % step
                    while (y < size.height) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.14f * intensity),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 2f
                        )
                        y += step
                    }
                }
                VideoEffectPreset.SPARKLE -> {
                    for (i in 0 until 8) {
                        val px = size.width * (((i * 0.17f + phase * 0.2f) % 0.85f) + 0.08f)
                        val py = size.height * (((i * 0.23f + phase * 0.35f) % 0.85f) + 0.08f)
                        val r = 6f + 6f * sin((phase + i * 0.15f) * 2f * PI).toFloat()
                        drawCircle(Color.White.copy(alpha = 0.8f * intensity), radius = r, center = Offset(px, py))
                    }
                }
                VideoEffectPreset.NEON_EDGE -> {
                    drawRect(
                        color = CyanPrimary.copy(alpha = 0.7f * intensity),
                        style = Stroke(width = 10f * intensity)
                    )
                }
                VideoEffectPreset.DREAM_GLOW -> {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.22f * intensity), Color.Transparent),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.maxDimension * 0.65f
                        )
                    )
                }
                else -> Unit
            }
        }
    }
}

/**
 * Cuts this layer with a [MaskParams] shape: moved, turned (also in 3D), soft-edged (feather) and optionally inverted.
 * Same geometry as the export ([MaskGeometry]), so the preview is what is rendered.
 */
internal fun Modifier.featheredMask(mask: MaskParams): Modifier =
    if (mask.featherAmount > 0.01f) {
        // Soft edge. The mask picture (shape + blur + hide inside / outside) is drawn once, in software, by the SAME
        // code the export uses, at a reduced size, and multiplied into the layer. A blur drawn straight onto the
        // hardware canvas flips between "all visible" and "all hidden"; this gives a smooth ramp.
        this
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawWithCache {
                val s = (256f / maxOf(size.width, size.height, 1f)).coerceAtMost(1f)
                val bw = (size.width * s).roundToInt().coerceAtLeast(2)
                val bh = (size.height * s).roundToInt().coerceAtLeast(2)
                val bmp = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                canvas.drawColor(android.graphics.Color.BLACK)
                MaskGeometry.apply(canvas, mask, bw.toFloat(), bh.toFloat(), 24f * s)
                val img = bmp.asImageBitmap()
                val dst = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
                onDrawWithContent {
                    drawContent()
                    drawImage(img, dstSize = dst, filterQuality = FilterQuality.Medium, blendMode = BlendMode.DstIn)
                }
            }
    } else {
        // Sharp edge: a plain clip. Hide outside = keep what is inside the shape (Linear: the part above the line);
        // Hide inside = keep what is outside it. No blend modes involved, so it cannot come out reversed.
        this.drawWithContent {
            val path = MaskGeometry.buildPath(mask, size.width, size.height).asComposePath()
            clipPath(
                path,
                if (mask.inverted) androidx.compose.ui.graphics.ClipOp.Difference
                else androidx.compose.ui.graphics.ClipOp.Intersect
            ) { this@drawWithContent.drawContent() }
        }
    }


/** Transform of the selected layer at the playhead, or null when it cannot be moved right now. */
private fun canvasTransformOf(
    project: EditorProject,
    selection: SelectionTarget,
    playheadMs: Long,
    window: ClipTimelineWindow?
): LayerTransform? = when (selection) {
    is SelectionTarget.MainClip ->
        if (window != null && window.clip.id == selection.clipId) {
            window.clip.resolvedTransform((playheadMs - window.startMs).coerceAtLeast(0L))
        } else null
    is SelectionTarget.Pip, is SelectionTarget.Text, is SelectionTarget.Sticker ->
        selectedOverlayInfo(project, selection, playheadMs)?.transform
    else -> null
}

/**
 * Live crop preview: only the [crop] part of the content is kept (clipped) and scaled up uniformly so it fits
 * (or, with [fill], fills) the frame. Mirrors what the exporter does with the same rectangle.
 */
private fun Modifier.previewCrop(crop: NormalizedRect, enabled: Boolean, fill: Boolean): Modifier {
    val full = crop.left <= 0.001f && crop.top <= 0.001f && crop.right >= 0.999f && crop.bottom >= 0.999f
    if (!enabled) return this
    // A hair of overscan so no border-like seam shows on the picture's edge.
    if (full) return this.graphicsLayer { scaleX = 1.01f; scaleY = 1.01f }
    return this
        .graphicsLayer {
            val w = crop.width
            val h = crop.height
            val s = (if (fill) max(1f / w, 1f / h) else min(1f / w, 1f / h)) * 1.01f
            scaleX = s
            scaleY = s
            translationX = -((crop.left + crop.right) / 2f - 0.5f) * size.width * s
            translationY = -((crop.top + crop.bottom) / 2f - 0.5f) * size.height * s
        }
        .clip(CropRectShape(crop))
}

/**
 * "Radius": rounds the corners of the picture itself. The picture is the cropped part scaled to fit (or fill) the box,
 * centred in it; [radius] 0..1 = share of half its shorter side (same rule as the export).
 */
private fun Modifier.roundedPicture(radius: Float, crop: NormalizedRect, cropOn: Boolean, fill: Boolean): Modifier {
    if (radius <= 0.001f) return this
    val full = crop.left <= 0.001f && crop.top <= 0.001f && crop.right >= 0.999f && crop.bottom >= 0.999f
    var fw = 1f
    var fh = 1f
    if (cropOn && !full) {
        val s = if (fill) max(1f / crop.width, 1f / crop.height) else min(1f / crop.width, 1f / crop.height)
        fw = crop.width * s
        fh = crop.height * s
    }
    return this.clip(CenteredRoundRectShape(fw, fh, radius.coerceIn(0f, 1f)))
}

private class CenteredRoundRectShape(
    private val fracW: Float,
    private val fracH: Float,
    private val radius: Float
) : Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density): Outline {
        val w = size.width * fracW
        val h = size.height * fracH
        val r = radius * minOf(w, h) / 2f
        val l = (size.width - w) / 2f
        val t = (size.height - h) / 2f
        return Outline.Rounded(
            androidx.compose.ui.geometry.RoundRect(l, t, l + w, t + h, androidx.compose.ui.geometry.CornerRadius(r, r))
        )
    }
}

private class CropRectShape(private val crop: NormalizedRect) : Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density): Outline =
        Outline.Rectangle(Rect(crop.left * size.width, crop.top * size.height, crop.right * size.width, crop.bottom * size.height))
}


/**
 * Preview playback of ONE audio layer. Each layer owns an ExoPlayer with its own [CutFlowAudioProcessor], so several
 * audio layers at the same timeline position play together. The player is silent outside the layer's time window and
 * follows play / pause / scrub of the project playhead inside it.
 */
@OptIn(UnstableApi::class)
@Composable
private fun AudioLayerPlayer(
    audio: AudioLayer,
    playheadMs: Long,
    isPlaying: Boolean,
    readiness: MutableMap<String, () -> Boolean>
) {
    val context = LocalContext.current
    val processor = remember { CutFlowAudioProcessor() }
    val player = remember(context, audio.id, audio.uri) {
        ExoPlayer.Builder(context, object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                ctx: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(ctx)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(processor))
                    .build()
            }
        }).setLoadControl(previewLoadControl()).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            // Mixing: every layer keeps its own audio focus-free output so tracks never silence each other.
            setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ false
            )
            // Sound only, never picture: an extracted layer points at its source VIDEO
            // (no track copy is made when extracting), and a picked sound may be a video
            // file too. Disabling the video track keeps this player from decoding
            // pictures nobody sees, so the new layer prepares and plays at once.
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build()
            setMediaItem(MediaItem.fromUri(Uri.parse(audio.uri)))
            prepare()
            playWhenReady = false
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    val startWatch = remember(player) { PlaybackStartWatch(player) }

    val inWindow = playheadMs >= audio.startTimeMs && playheadMs < audio.endTimeMs

    // Live audio parameters (volume, mute, voice effects, speed / pitch) - volume and speed follow the keyframes.
    val kfNow = audio.resolvedTransform((playheadMs - audio.startTimeMs).coerceAtLeast(0L))
    val nowVolume = kfNow.volume.coerceIn(0f, 2f)
    val nowSpeed = (kotlin.math.round(kfNow.speed * 100f) / 100f).coerceIn(0.25f, 4.0f)
    // Fade in / out: a linear ramp on the player volume, following the playhead (rounded to 1/50 to limit updates).
    val fadeNow = (kotlin.math.round(
        audio.fadeGainAt((playheadMs - audio.startTimeMs).coerceAtLeast(0L)) * 50f
    ) / 50f).coerceIn(0f, 1f)
    LaunchedEffect(player, nowVolume, nowSpeed, fadeNow, audio.isMuted, audio.voiceEnhance, audio.voiceEffect) {
        processor.volumeGain = nowVolume
        processor.isMuted = audio.isMuted
        processor.voiceEnhance = audio.voiceEnhance
        processor.voiceEffect = audio.voiceEffect
        val effSpeed = (nowSpeed * audio.voiceEffect.speedMul).coerceIn(0.25f, 4.0f)
        followSpeed(player, effSpeed, audio.voiceEffect.pitch.coerceIn(0.4f, 2.0f), 0L)
        player.volume = if (audio.isMuted) 0f else nowVolume.coerceIn(0f, 1f) * fadeNow
    }

    val latestInWindow by rememberUpdatedState(inWindow)
    DisposableEffect(player) {
        readiness[audio.id] = { !latestInWindow || startWatch.isRollingOrDone() }
        onDispose { readiness.remove(audio.id) }
    }

    val latest by rememberUpdatedState(audio)
    val latestSpeed by rememberUpdatedState(nowSpeed)
    val audioSync = remember { PreviewSyncState() }
    LaunchedEffect(player, playheadMs, isPlaying, inWindow, audio.trimStartMs, audio.trimEndMs, audio.startTimeMs) {
        // A speed change only changes the playback rate; the drift seek waits until it settles,
        // so dragging Speed never seek-stutters this layer.
        val speedSettled = audioSync.noteSpeed(latestSpeed)
        val l = latest
        if (!inWindow) {
            player.playWhenReady = false
            // A layer that is still ahead waits on its in-point, so it starts without a seek.
            if (playheadMs < l.startTimeMs && kotlin.math.abs(player.currentPosition - l.trimStartMs) > PARKED_TOLERANCE_MS) {
                player.seekTo(l.trimStartMs)
            }
            return@LaunchedEffect
        }
        val target = (l.trimStartMs +
            KeyframeEngine.mediaOffsetMs(l.baseTransform(), l.keyframes, playheadMs - l.startTimeMs))
            .coerceIn(l.trimStartMs, l.trimEndMs)
        if (isPlaying) {
            val rate = (latestSpeed * l.voiceEffect.speedMul).coerceIn(0.25f, 4.0f)
            followSpeed(
                player, rate, l.voiceEffect.pitch.coerceIn(0.4f, 2.0f),
                if (player.isPlaying) target - player.currentPosition else 0L
            )
            if (!player.playWhenReady) {
                // Already parked on this spot: no seek, so no decoder flush and no re-buffering.
                if (kotlin.math.abs(player.currentPosition - target) > START_TOLERANCE_MS) player.seekTo(target)
                player.playWhenReady = true
            } else if (speedSettled && player.playbackState == Player.STATE_READY &&
                kotlin.math.abs(player.currentPosition - target) > seekThresholdMs(rate)
            ) {
                player.seekTo(target)
            }
        } else {
            player.playWhenReady = false
            if (kotlin.math.abs(player.currentPosition - target) > PARKED_TOLERANCE_MS) {
                // Cancelled by the next playhead value, so a drag causes no audio seeks at all.
                kotlinx.coroutines.delay(150L)
                player.seekTo(target)
            }
        }
    }
}


/**
 * Live overlay video. One ExoPlayer per overlay layer (created when the layer enters its time window, released when it
 * leaves), drawn into a TextureView that is sized to COVER the layer box exactly like the still image path does.
 * A first-frame poster sits underneath so the layer never flashes empty while the player prepares or seeks.
 * The player follows the project playhead: seek on play / scrub, drift correction while playing, loop per copy,
 * speed, volume and mute from the layer.
 */
@OptIn(UnstableApi::class)
@Composable
private fun PipVideoSurface(
    pip: PipLayer,
    localMs: Long,
    isPlaying: Boolean,
    colorFilter: ColorFilter?,
    modifier: Modifier = Modifier,
    readiness: MutableMap<String, () -> Boolean>? = null
) {
    val context = LocalContext.current
    val player = remember(pip.id, pip.playbackUri) {
        ExoPlayer.Builder(context).setLoadControl(previewLoadControl()).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            setMediaItem(MediaItem.fromUri(Uri.parse(pip.playbackUri)))
            prepare()
            playWhenReady = false
        }
    }
    // While this overlay is on screen, the play start waits for its sound too (see AudioLayerPlayer).
    val startWatch = remember(player) { PlaybackStartWatch(player) }
    DisposableEffect(player) {
        val key = "pip_${pip.id}"
        readiness?.set(key) { startWatch.isRollingOrDone() }
        onDispose { readiness?.remove(key) }
    }
    var videoSize by remember(player) { mutableStateOf(VideoSize.UNKNOWN) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
        }
        player.addListener(listener)
        videoSize = player.videoSize
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    val latestPip by rememberUpdatedState(pip)
    // Volume and speed follow the overlay's keyframes (static values when it has none).
    val pipKf = pip.resolvedTransform(localMs.coerceAtLeast(0L))
    val pipVolume = pipKf.volume.coerceIn(0f, 2f)
    val pipSpeed = (kotlin.math.round(pipKf.speed * 100f) / 100f).coerceIn(0.25f, 4.0f)
    LaunchedEffect(player, pipSpeed, pipVolume, pip.isMuted) {
        followSpeed(player, pipSpeed, 1f, 0L)
        player.volume = if (pip.isMuted) 0f else pipVolume.coerceIn(0f, 1f)
    }
    val latestPipSpeed by rememberUpdatedState(pipSpeed)
    val pipSync = remember { PreviewSyncState() }
    // pip.speed is deliberately not a key: changing Speed at a parked playhead must not seek per
    // tick (the frame stays where it is); while playing only the rate changes and
    // the drift correction waits until the speed settles.
    LaunchedEffect(player, localMs, isPlaying, pip.trimStartMs, pip.trimEndMs) {
        val speedSettled = pipSync.noteSpeed(latestPipSpeed)
        val scrubbing = pipSync.notePosition(localMs)
        val l = latestPip
        val raw = l.trimStartMs + KeyframeEngine.mediaOffsetMs(l.baseTransform(), l.keyframes, l.loopedLocalMs(localMs))
        val target = raw.coerceIn(l.trimStartMs, maxOf(l.trimStartMs, l.trimEndMs - 1))
        if (isPlaying) {
            followSpeed(player, latestPipSpeed, 1f, if (player.isPlaying) target - player.currentPosition else 0L)
            if (!player.playWhenReady) {
                if (kotlin.math.abs(player.currentPosition - target) > START_TOLERANCE_MS) {
                    player.setSeekParameters(SeekParameters.EXACT)
                    player.seekTo(target)
                }
                player.playWhenReady = true
            } else if (speedSettled && player.playbackState == Player.STATE_READY &&
                kotlin.math.abs(player.currentPosition - target) > seekThresholdMs(latestPipSpeed)
            ) {
                player.seekTo(target)
            }
        } else {
            player.playWhenReady = false
            val gap = kotlin.math.abs(player.currentPosition - target)
            if (scrubbing && gap > 90L) {
                if (player.playbackState != Player.STATE_BUFFERING) {
                    player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                    player.seekTo(target)
                }
                kotlinx.coroutines.delay(120L)
                player.setSeekParameters(SeekParameters.EXACT)
                player.seekTo(target)
            } else if (gap > PARKED_TOLERANCE_MS) {
                // Parked edit: one settle seek after the burst, not one per tick.
                kotlinx.coroutines.delay(150L)
                player.setSeekParameters(SeekParameters.EXACT)
                player.seekTo(target)
            }
        }
    }

    BoxWithConstraints(modifier = modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        // Poster: the first frame of the trim window, requested ONCE per layer / in-point (not per tick).
        AsyncImage(
            model = coil.request.ImageRequest.Builder(context)
                .data(pip.playbackUri)
                .videoFrameMillis(pip.trimStartMs)
                .decoderFactory(coil.decode.VideoFrameDecoder.Factory())
                .memoryCacheKey("pip_poster_${pip.id}_${pip.trimStartMs}")
                .build(),
            contentDescription = pip.title,
            contentScale = ContentScale.Fit,
            colorFilter = colorFilter,
            modifier = Modifier.fillMaxSize()
        )
        val vw = videoSize.width * (if (videoSize.pixelWidthHeightRatio > 0f) videoSize.pixelWidthHeightRatio else 1f)
        val vh = videoSize.height.toFloat()
        val textureModifier = if (vw > 0f && vh > 0f && maxWidth.value > 0f && maxHeight.value > 0f) {
            val videoRatio = vw / vh
            val boxRatio = maxWidth / maxHeight
            // fit: the whole frame stays visible, never stretched
            if (videoRatio < boxRatio) Modifier.requiredSize(maxHeight * videoRatio, maxHeight)
            else Modifier.requiredSize(maxWidth, maxWidth / videoRatio)
        } else Modifier.fillMaxSize()
        AndroidView(
            factory = { ctx -> TextureView(ctx).also { tv -> player.setVideoTextureView(tv) } },
            onRelease = { tv -> player.clearVideoTextureView(tv) },
            modifier = textureModifier
        )
    }
}


/** Snap session of the layer that is being dragged / resized, plus the guide lines currently shown. */
private class GuideSession {
    var lines by mutableStateOf<List<GuideLine>>(emptyList())
        private set
    var active by mutableStateOf(false)
        private set
    private var owner: String? = null
    private var rawX = 0f
    private var rawY = 0f
    private var outX = 0f
    private var outY = 0f

    fun end() {
        owner = null
        if (active) active = false
        if (lines.isNotEmpty()) lines = emptyList()
    }

    fun show(next: List<GuideLine>) {
        active = true
        lines = next
    }

    /**
     * Applies one finger movement and returns the snapped normalised offset. The UNSNAPPED position is accumulated
     * here, so a layer that snapped can always be pulled free again (the snap never traps small movements).
     */
    fun move(
        owner: String,
        curX: Float, curY: Float,
        dX: Float, dY: Float,
        stage: IntSize,
        threshold: Float,
        rectAt: (Float, Float) -> GuideRect,
        others: List<GuideRect>
    ): Pair<Float, Float> {
        val externallyChanged = kotlin.math.abs(curX - outX) > 1e-4f || kotlin.math.abs(curY - outY) > 1e-4f
        if (this.owner != owner || externallyChanged) {
            this.owner = owner
            rawX = curX
            rawY = curY
        }
        rawX += dX
        rawY += dY
        val w = stage.width.coerceAtLeast(1).toFloat()
        val h = stage.height.coerceAtLeast(1).toFloat()
        val res = SmartGuides.compute(rectAt(rawX, rawY), w, h, others, threshold, snap = true)
        outX = rawX + res.dx / w
        outY = rawY + res.dy / h
        show(res.lines)
        return outX to outY
    }
}

/** Size of the main clip's picture on the stage (before the clip's own scale), same fit rules as the renderer. */
private fun mainClipBoxPx(stage: IntSize, clip: MediaClip, fill: Boolean): Pair<Float, Float> {
    val sw = stage.width.coerceAtLeast(1).toFloat()
    val sh = stage.height.coerceAtLeast(1).toFloat()
    val r = clip.sourceRatio
    if (r <= 0f) return sw to sh
    val canvasRatio = sw / sh
    val widthLimited = if (fill) r < canvasRatio else r > canvasRatio
    return if (widthLimited) sw to sw / r else sh * r to sh
}

/** Bounds (stage px) of every overlay visible at the playhead, optionally without [excludeId], plus the main clip. */
private fun overlayGuideRects(
    project: EditorProject,
    playheadMs: Long,
    stage: IntSize,
    sizes: Map<String, IntSize>,
    excludeId: String?,
    mainRect: GuideRect?
): List<GuideRect> {
    val out = ArrayList<GuideRect>()
    if (mainRect != null) out.add(mainRect)
    val w = stage.width.toFloat()
    val h = stage.height.toFloat()
    fun add(id: String, t: LayerTransform, a: AnimTransform) {
        if (id == excludeId) return
        val sz = sizes[id] ?: return
        if (sz.width <= 0 || sz.height <= 0) return
        out.add(
            GuideRect.ofRotated(
                w / 2f + (t.offsetX + a.offsetX) * w, h / 2f + (t.offsetY + a.offsetY) * h,
                sz.width * t.scale * a.scale, sz.height * t.scale * a.scale, t.rotationZ + a.rotation
            )
        )
    }
    project.pipLayers.filter { playheadMs in it.startTimeMs until it.endTimeMs }.forEach {
        val l = playheadMs - it.startTimeMs
        add(it.id, it.resolvedTransform(l), computeAnimationTransform(it.animation, l, it.timelineDurationMs))
    }
    project.textLayers.filter { playheadMs in it.startTimeMs until it.endTimeMs }.forEach {
        val l = playheadMs - it.startTimeMs
        add(it.id, it.resolvedTransform(l), computeAnimationTransform(it.animation, l, it.durationMs))
    }
    project.stickerLayers.filter { playheadMs in it.startTimeMs until it.endTimeMs }.forEach {
        val l = playheadMs - it.startTimeMs
        add(it.id, it.resolvedTransform(l), computeAnimationTransform(it.animation, l, it.durationMs))
    }
    return out
}

/**
 * Draws the alignment / center guides exactly like the photo editor: thin pink lines (1.5 px) across the whole
 * canvas. Non-interactive: it never takes touches from the layers below.
 */
@Composable
private fun SmartGuideOverlay(session: GuideSession) {
    if (!session.active) return
    val lines = session.lines
    Canvas(Modifier.fillMaxSize()) {
        val stroke = 1.5.dp.toPx()
        val color = Color(0xFFFF2D87) // photo editor AppColors.snapGuide
        for (l in lines) {
            if (l.vertical) drawLine(color, Offset(l.pos, l.from), Offset(l.pos, l.to), strokeWidth = stroke)
            else drawLine(color, Offset(l.from, l.pos), Offset(l.to, l.pos), strokeWidth = stroke)
        }
    }
}

/** A paused player further than this from the playhead is re-aligned in the background. */
private const val PARKED_TOLERANCE_MS = 20L
/** On Play, a player within this distance starts at once; a seek would delay it. */
private const val START_TOLERANCE_MS = 80L

/**
 * Bookkeeping for one preview player's sync (plain fields: read/written inside effects, never
 * during composition, so it causes no recomposition). [notePosition] tells a scrub (the playhead
 * itself moved) from an edit at a parked playhead; [noteSpeed] tells whether the speed has
 * settled, so drift correction never seek-stutters while Speed / Curve is being dragged.
 */
/**
 * Sets [player]'s rate to [speed], nudged by up to 10 % to close [driftMs] (media ms; positive = player behind).
 * Changes under 2 % are skipped so the audio pipeline is not reconfigured on every frame.
 */
private fun followSpeed(player: ExoPlayer, speed: Float, pitch: Float, driftMs: Long) {
    val drift = driftMs / speed.coerceAtLeast(0.1f) // timeline ms
    val nudge = if (kotlin.math.abs(drift) > 60f) (drift / 1500f).coerceIn(-0.1f, 0.1f) else 0f
    val wanted = PlaybackParameters((speed * (1f + nudge)).coerceIn(0.1f, 8f), pitch)
    val now = player.playbackParameters
    if (kotlin.math.abs(now.speed - wanted.speed) > wanted.speed * 0.02f || kotlin.math.abs(now.pitch - wanted.pitch) > 0.02f) {
        player.playbackParameters = wanted
    }
}

/** A fast section covers more media per moment, so it may be further off before a seek is worth it. */
private fun seekThresholdMs(speed: Float): Long = (450f * speed.coerceAtLeast(1f)).toLong()

private class PreviewSyncState {
    private var lastPosMs = Long.MIN_VALUE
    private var lastSpeed = Float.NaN
    private var speedChangedAtMs = 0L

    fun notePosition(posMs: Long): Boolean {
        val moved = posMs != lastPosMs
        lastPosMs = posMs
        return moved
    }

    /** True when [speed] has been unchanged for a moment (safe to correct drift with a seek). */
    fun noteSpeed(speed: Float): Boolean {
        val now = System.currentTimeMillis()
        if (speed != lastSpeed) {
            lastSpeed = speed
            speedChangedAtMs = now
            return false
        }
        return now - speedChangedAtMs > 350L
    }
}

/** Local files need only seconds of read-ahead; the 50 s default wastes RAM on every layer's player. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun previewLoadControl() = androidx.media3.exoplayer.DefaultLoadControl.Builder()
    .setBufferDurationsMs(2_500, 5_000, 100, 250)
    .build()

/** A second, silent player showing the same video behind the clip; it follows [main] for play, pause, seek and speed. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun BlurBackgroundVideo(main: ExoPlayer, level: Float, modifier: Modifier, z: Float = 0f) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val follower = remember {
        ExoPlayer.Builder(context).setLoadControl(previewLoadControl()).build().apply {
            volume = 0f
            // OpenGL blur inside the video pipeline: works from Android 7, not just 12+.
            // Downscaling first keeps it cheap. Must be set before prepare().
            // No Blur: no downscale and no blur at all - the normal background, sharp.
            // Light / levels 1..4: downscale first (cheap), then Gaussian blur.
            setVideoEffects(
                if (level <= 0f) emptyList() else listOf(
                    androidx.media3.effect.Presentation.createForHeight(240),
                    androidx.media3.effect.GaussianBlur(com.example.model.BackgroundBlur.sigma(level))
                )
            )
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true)
                .build()
        }
    }
    DisposableEffect(follower) { onDispose { follower.release() } }
    var aspect by remember { mutableStateOf(0f) }

    LaunchedEffect(follower, main) {
        while (true) {
            val item = main.currentMediaItem
            if (item != null && item.localConfiguration?.uri != follower.currentMediaItem?.localConfiguration?.uri) {
                follower.setMediaItem(item, main.currentPosition.coerceAtLeast(0L))
                follower.prepare()
            }
            val size = main.videoSize
            if (size.width > 0 && size.height > 0) aspect = size.width.toFloat() / size.height
            val target = main.currentPosition
            val drift = target - follower.currentPosition
            follower.playWhenReady = main.isPlaying
            // Only correct when ready, so seeks never pile up on the decoder.
            if (follower.playbackState == Player.STATE_READY) {
                val base = main.playbackParameters.speed
                var speed = base
                if (kotlin.math.abs(drift) > if (main.isPlaying) 350L else 40L) {
                    follower.seekTo(target)
                } else if (main.isPlaying) {
                    // Small drift is closed by a slight speed change instead of a visible seek.
                    speed = base * (1f + (drift / 2000f).coerceIn(-0.08f, 0.08f))
                }
                if (follower.playbackParameters.speed != speed) follower.setPlaybackSpeed(speed)
            }
            kotlinx.coroutines.delay(60L)
        }
    }

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().zIndex(z), contentAlignment = Alignment.Center) {
        // Cover the canvas while keeping the video's own ratio.
        val boxAspect = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
        val ratio = if (aspect > 0f) aspect else boxAspect
        val width = if (ratio > boxAspect) maxHeight * ratio else maxWidth
        val height = if (ratio > boxAspect) maxHeight else maxWidth / ratio
        Box(modifier) {
            AndroidView(
                factory = { ctx -> TextureView(ctx).also { follower.setVideoTextureView(it) } },
                onRelease = { follower.clearVideoTextureView(it) },
                modifier = Modifier.align(Alignment.Center).requiredSize(width, height)
            )
        }
    }
}

/** Software blur for still backgrounds: shrink, then enlarge with filtering, twice. Works on every Android version. */
private class SoftBlurTransformation(private val level: Float) : coil.transform.Transformation {
    override val cacheKey = "soft_blur_$level"

    override suspend fun transform(input: android.graphics.Bitmap, size: coil.size.Size): android.graphics.Bitmap {
        fun scaled(b: android.graphics.Bitmap, longSide: Int): android.graphics.Bitmap {
            val k = longSide.toFloat() / maxOf(b.width, b.height)
            return android.graphics.Bitmap.createScaledBitmap(
                b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true
            )
        }
        // No Blur keeps the picture sharp; Light shrinks half as much as level 1.
        val small = com.example.model.BackgroundBlur.smallSide(level) ?: return input
        return scaled(scaled(scaled(scaled(input, small * 2), small), small * 3), 384)
    }
}


/** Bookkeeping for the two ping-pong main players (plain fields on purpose: they are decided while composing). */
private class MainPlayerSlots {
    var active = 0
    var shownClipId: String? = null
    /** Identifies the clip the standby player is prepared for (clip, file, first frame). */
    var standbyKey: String? = null

    companion object {
        fun keyOf(c: MediaClip) = "${c.id}|${c.playbackUri}|${c.trimStartMs}"
    }
}


private fun PipBlend.toComposeBlendMode(): BlendMode = when (this) {
    PipBlend.NORMAL -> BlendMode.SrcOver
    PipBlend.LIGHTEN -> BlendMode.Lighten
    PipBlend.SCREEN -> BlendMode.Screen
    PipBlend.DODGE -> BlendMode.ColorDodge
    PipBlend.DARKEN -> BlendMode.Darken
    PipBlend.MULTIPLY -> BlendMode.Multiply
    PipBlend.OVERLAY -> BlendMode.Overlay
    PipBlend.HARD -> BlendMode.Hardlight
    PipBlend.ISOLATE_CONTRAST -> BlendMode.Difference
    // dodge(backdrop, 1 - overlay) = backdrop / overlay: the overlay colours are inverted (see below).
    PipBlend.DIVIDE -> BlendMode.ColorDodge
}

/** RGB inverted, alpha kept: feeds the Divide blend. */
private val InvertRgb = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

/**
 * Draws this node (with everything inside it, already transformed) as one group and composites that group onto the
 * stage underneath with [mode]. Normal leaves the node untouched.
 */
private fun Modifier.pipBlend(mode: PipBlend): Modifier {
    if (mode == PipBlend.NORMAL) return this
    return this.drawWithContent {
        drawIntoCanvas { canvas ->
            val paint = Paint().apply {
                blendMode = mode.toComposeBlendMode()
                if (mode == PipBlend.DIVIDE) colorFilter = InvertRgb
            }
            // Generous bounds: the group is rotated / scaled / moved after this point; the stage clips it anyway.
            canvas.saveLayer(Rect(-size.width * 4f, -size.height * 4f, size.width * 5f, size.height * 5f), paint)
            drawContent()
            canvas.restore()
        }
    }
}


/**
 * Move / resize box for the selected Visualizer, like a sticker: drag inside to move it
 * anywhere on the canvas, drag the corner handle (or pinch) to make it smaller / bigger.
 */
@Composable
private fun VisualizerCanvasControls(
    layer: com.example.model.EffectLayer,
    stageWidthPx: Float,
    stageHeightPx: Float,
    onTransform: (Float, Float, Float) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit
) {
    if (stageWidthPx < 10f || stageHeightPx < 10f) return
    val density = LocalDensity.current
    val boxPx = minOf(stageWidthPx, stageHeightPx) * 0.62f * layer.size.coerceIn(0.5f, 2f)
    val cx = stageWidthPx * (0.5f + layer.vizPosX)
    val cy = stageHeightPx * (0.5f + layer.vizPosY)
    val latest by rememberUpdatedState(layer)
    Box(
        Modifier
            .offset { androidx.compose.ui.unit.IntOffset((cx - boxPx / 2).toInt(), (cy - boxPx / 2).toInt()) }
            .size(with(density) { boxPx.toDp() })
            .border(1.5.dp, Color(0xFFFF4FC3), RoundedCornerShape(6.dp))
            .pointerInput(layer.id) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val l = latest
                    onTransform(
                        l.vizPosX + pan.x / stageWidthPx,
                        l.vizPosY + pan.y / stageHeightPx,
                        l.size * zoom
                    )
                }
            }
            .pointerInput(layer.id + "drag") {
                detectDragGestures(
                    onDragStart = { onGestureStart() },
                    onDragEnd = { onGestureEnd() },
                    onDragCancel = { onGestureEnd() }
                ) { change, drag ->
                    change.consume()
                    val l = latest
                    onTransform(
                        l.vizPosX + drag.x / stageWidthPx,
                        l.vizPosY + drag.y / stageHeightPx,
                        l.size
                    )
                }
            }
    ) {
        // Corner resize handle.
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 12.dp, y = 12.dp)
                .size(26.dp)
                .background(Color(0xFFFF4FC3), CircleShape)
                .border(2.dp, Color.White, CircleShape)
                .pointerInput(layer.id + "resize") {
                    detectDragGestures(
                        onDragStart = { onGestureStart() },
                        onDragEnd = { onGestureEnd() },
                        onDragCancel = { onGestureEnd() }
                    ) { change, drag ->
                        change.consume()
                        val l = latest
                        val d = (drag.x + drag.y) / minOf(stageWidthPx, stageHeightPx)
                        onTransform(l.vizPosX, l.vizPosY, l.size * (1f + d * 1.6f))
                    }
                }
        )
    }
}
