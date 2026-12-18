package com.example.ui.editor

import com.example.model.hitsMain
import com.example.model.objectKeys

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.example.model.OverlayTracks
import com.example.model.laneMainEffects
import com.example.model.effectRange
import com.example.model.timelineRange
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.model.*
import com.example.ui.theme.*
import com.example.viewmodel.EditorTimelineHelpers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Base time scale (dp per second) at zoom 1x. The live scale is PX_PER_SECOND * the pinch zoom. */
private const val PX_PER_SECOND = 56f

/** Pinch-to-zoom limits. The real limits also depend on the project length (see the pinch handler). */
private const val MIN_ZOOM = 0.1f
private const val MAX_ZOOM = 10f
/** The zoomed track never gets wider than this (px): Compose layout constraints cap out far above it. */
private const val MAX_TRACK_PX = 150_000f
/** The zoomed-out track never gets narrower than this (dp), so very short projects stay usable. */
private const val MIN_TRACK_DP = 120f
/** Finger-span change (dp) needed before a two-finger touch counts as a pinch (ignores jitter). */
private const val PINCH_SLOP_DP = 8f
/** Ruler label spacing candidates (seconds): the ruler picks the smallest that leaves room for a label. */
private val RULER_STEPS_SEC = listOf(1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 1800, 3600)
private const val RULER_LABEL_MIN_DP = 52f

/** Width of the left "Mute clip / Precut / Cover / Overlay / Audio / Text" column. It scrolls WITH the timeline. */
private const val HEADER_DP = 152

/** Space after the last layer (room for the "+" button). The timeline can never be scrolled further than this. */
private const val END_PAD_DP = 64
/** Edge auto-scroll while a layer is dragged: width of the side zones, drag needed first, top speed. */
private const val AUTO_SCROLL_ZONE_DP = 56
private const val AUTO_SCROLL_SLOP_DP = 8
private const val AUTO_SCROLL_MAX_DP_PER_SEC = 480
/** A dragged edge or layer further than this behind the finger has reached its limit. */
private const val FOLLOW_DP = 40
private val LocalLayerDragScroll = staticCompositionLocalOf<LayerDragScroll?> { null }
private const val PLAYHEAD_WIDTH_DP = 2

/** A time (ms) that a trim handle may magnetically snap to: the start / end of another layer, or the playhead. */
private data class SnapEdge(val id: String, val ms: Long, val onMainTrack: Boolean)

private val LocalSnapEdges = compositionLocalOf<List<SnapEdge>> { emptyList() }

/** On-screen box of a trim handle (root coordinates). The playhead is drawn above the lanes, so the handles that
 *  touch it are redrawn above the playhead from these boxes: position and z-order are controlled separately. */
private class HandleBox(val rect: Rect, val barHeightDp: Float)

private val LocalHandleBoxes = compositionLocalOf<SnapshotStateMap<String, HandleBox>?> { null }
private const val SNAP_DP = 7f

/** Cut points of the main timeline: 0, the end of every main clip, and so the end of the whole video (last entry). */
private val LocalMainBounds = compositionLocalOf<List<Long>> { listOf(0L) }

/** Moves the playhead; a trim handle calls it on release so the playhead lands exactly on the handle's edge. */
private val LocalTrimSeek = compositionLocalOf<(Long) -> Unit> { {} }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TimelineView(
    project: EditorProject,
    playheadMs: Long,
    isPlaying: Boolean,
    selection: SelectionTarget,
    section: TimelineSection,
    onSeek: (Long) -> Unit,
    onSelectTarget: (SelectionTarget) -> Unit,
    onMuteToggle: () -> Unit,
    onOpenPrecut: () -> Unit,
    onSetCover: () -> Unit,
    onTrimMainClip: (String, Long, Long) -> Unit,
    onMoveOverlayTime: (SelectionTarget, Long) -> Unit,
    onMoveOverlayRow: (String, Int) -> Unit = { _, _ -> },
    /** Audio / Text / Sticker / Effect items dragged up or down: the new line of every item (see LaneTracks). */
    onSetLaneRows: (Map<String, Int>) -> Unit = {},
    onTrimEffect: (SelectionTarget, Long, Long) -> Unit = { _, _, _ -> },
    onMoveEffect: (SelectionTarget, Long) -> Unit = { _, _ -> },
    onTrimTimed: (String, Long, Long) -> Unit = { _, _, _ -> },
    onMoveTimed: (String, Long) -> Unit = { _, _ -> },
    selectedEffectId: String? = null,
    onSelectEffect: (String?) -> Unit = {},
    onTrimOverlay: (SelectionTarget, Long, Long) -> Unit,
    onOpenTransition: (MediaClip) -> Unit,
    onSwapClips: (Int, Int) -> Unit,
    onAppendMedia: () -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    onPausePlayback: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Tapping the already-selected item again clears the selection; any other item gets selected.
    val toggleSelect: (SelectionTarget) -> Unit = { t ->
        onSelectTarget(if (selection == t) SelectionTarget.None else t)
    }
    val density = LocalDensity.current
    // Pinch-to-zoom: the playhead stays pinned, so the zoom always happens around the playhead.
    var zoom by rememberSaveable { mutableStateOf(1f) }
    val pxPerSecDp = PX_PER_SECOND * zoom
    val pxPerSecPx = with(density) { pxPerSecDp.dp.toPx() }
    val latestPxPerSecPx by rememberUpdatedState(pxPerSecPx)
    var pinching by remember { mutableStateOf(false) }
    // Scroll position to apply right after the next layout (the scroll range only grows / shrinks then).
    val pendingScrollPx = remember { intArrayOf(-1) }
    val uiScope = rememberCoroutineScope()
    val latestPlayheadMs by rememberUpdatedState(playheadMs)
    val scrollState = rememberScrollState()
    val verticalScroll = rememberScrollState()
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp

    // True while a layer / trim handle is being dragged. The playhead must stay exactly where it is then.
    var layerDragging by remember { mutableStateOf(false) }
    val itemGestureStart: () -> Unit = { layerDragging = true; onGestureStart() }
    val itemGestureEnd: () -> Unit = { layerDragging = false; onGestureEnd() }

    // A layer dragged to a side of the screen pulls the timeline along, for as long as it is held there.
    val dragScroll = remember { LayerDragScroll() }
    val latestSeek by rememberUpdatedState(onSeek)
    val latestPause by rememberUpdatedState(onPausePlayback)
    // While a layer is moved, the timeline never gets shorter than it was: a shrinking end would jerk the view.
    var dragFloorMs by remember { mutableStateOf(0L) }
    val latestTotalMs by rememberUpdatedState(project.totalDurationMs)
    val reorderScroll = rememberScrollState()
    LaunchedEffect(dragScroll.drag) {
        val drag = dragScroll.drag
        if (drag == null) {
            dragFloorMs = 0L
            return@LaunchedEffect
        }
        if (!drag.reorder) dragFloorMs = latestTotalMs
        val scroll = if (drag.reorder) reorderScroll else scrollState
        val zone = with(density) { AUTO_SCROLL_ZONE_DP.dp.toPx() }
        val slop = with(density) { AUTO_SCROLL_SLOP_DP.dp.toPx() }
        val maxSpeed = with(density) { AUTO_SCROLL_MAX_DP_PER_SEC.dp.toPx() }
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val seconds = ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
            last = now
            val area = if (drag.reorder) dragScroll.reorderViewport else dragScroll.viewport
            val speed = edgeAutoScrollSpeed(
                drag.fingerX, drag.startFingerX, drag.grabOffset, drag.itemWidth,
                area.left, area.right, zone, slop, maxSpeed
            )
            if (speed == 0f || !drag.canScroll(drag, speed)) continue
            val consumed = scroll.scrollBy(speed * seconds)
            if (consumed == 0f) continue
            latestPause()
            drag.scrolled += consumed
            drag.move(drag)
            // The playhead stays on its line, so its time follows what has scrolled under it.
            if (!drag.reorder) latestSeek(((scrollState.value / latestPxPerSecPx) * 1000f).toLong())
        }
    }

    // Only the lane of the picked section is shown (never all layers at once).
    val lane = section.lane
    val shownTexts = if (section == TimelineSection.STICKER) emptyList() else project.textLayers
    val shownStickers = if (section == TimelineSection.TEXT) emptyList() else project.stickerLayers
    val effects = remember(project.clips, project.pipLayers, project.effectLayers) { effectSpans(project) }
    // Details are added from Stickers, so they live on the Sticker timeline.
    val details = remember(project.details, project.clips) { detailSpans(project) }
    val shownDetails = if (section == TimelineSection.STICKER) details else emptyList()
    val laneRows = remember(lane, project, section, effects) {
        when (lane) {
            TrackLane.MAIN -> 1
            TrackLane.PIP -> OverlayTracks.rowCount(OverlayTracks.resolveRows(project.pipLayers)).coerceAtLeast(1)
            TrackLane.AUDIO -> rowCountOf(LaneTracks.resolve(audioSpans(project.audioLayers), project.laneRows))
            TrackLane.TEXT -> rowCountOf(LaneTracks.resolve(textStickerSpans(shownTexts, shownStickers) + effectLaneSpans(shownDetails), project.laneRows))
            TrackLane.EFFECT -> rowCountOf(LaneTracks.resolve(effectLaneSpans(effects), project.laneRows))
        }
    }

    // --- Clip drag & drop reorder (long-press a main clip -> thumbnail strip, drag anywhere, release) ---
    var reorderOpen by remember { mutableStateOf(false) }
    var reorderFrom by remember { mutableStateOf<Int?>(null) }
    var reorderDx by remember { mutableStateOf(0f) }
    val reorderStepPx = with(density) { (REORDER_ITEM_DP + REORDER_GAP_DP).dp.toPx() }
    val latestSwap by rememberUpdatedState(onSwapClips)
    val latestClipCount by rememberUpdatedState(project.clips.size)
    val endReorderScroll: () -> Unit = { if (dragScroll.drag?.reorder == true) dragScroll.drag = null }
    val reorderStart = { index: Int, fingerX: Float ->
        reorderOpen = true
        reorderFrom = index
        reorderDx = 0f
        dragScroll.drag = LayerDragScroll.Drag(fingerX, grabOffset = 0f, itemWidth = 0f, reorder = true) {
            reorderDx = this.fingerX - startFingerX + scrolled
        }
    }
    val reorderMove = { fingerX: Float ->
        dragScroll.drag?.takeIf { it.reorder }?.let {
            it.fingerX = fingerX
            it.move(it)
        }
        Unit
    }
    val reorderCancel = {
        endReorderScroll()
        reorderFrom = null
        reorderDx = 0f
    }
    val reorderEnd = {
        endReorderScroll()
        val from = reorderFrom
        if (from != null) {
            val to = (from + (reorderDx / reorderStepPx).roundToInt()).coerceIn(0, (latestClipCount - 1).coerceAtLeast(0))
            if (to != from) latestSwap(from, to)
        }
        reorderFrom = null
        reorderDx = 0f
    }
    // When the strip opens, the held clip's slot is brought under the finger, so it never starts off screen.
    LaunchedEffect(reorderOpen) {
        if (!reorderOpen) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val from = reorderFrom ?: return@LaunchedEffect
        val drag = dragScroll.drag?.takeIf { it.reorder } ?: return@LaunchedEffect
        val halfItem = with(density) { (REORDER_ITEM_DP / 2).dp.toPx() }
        val fingerInStrip = drag.startFingerX - dragScroll.reorderViewport.left
        reorderScroll.scrollTo((from * reorderStepPx - (fingerInStrip - halfItem)).roundToInt())
    }

    // Swiping the timeline by hand while playing pauses playback, so the swipe is never fought by playback.
    val userDragging by scrollState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(userDragging, isPlaying) {
        if (userDragging && isPlaying) onPausePlayback()
    }

    // Hard scroll limit: with the playhead pinned at HEADER_DP, the last scroll position puts the END of the last
    // layer exactly under the playhead (max scroll = total duration). Only a short end pad exists after it.
    val totalSec = (maxOf(project.totalDurationMs, dragFloorMs) / 1000f).coerceAtLeast(1f)
    val trackWidthDp = (totalSec * pxPerSecDp + END_PAD_DP).dp
    val trailingDp = (screenWidth - HEADER_DP.dp - END_PAD_DP.dp).coerceAtLeast(0.dp)

    // Edges other layers offer to a trim handle (snap), refreshed with the project and the playhead.
    // Rows and snap targets ignore the moving playhead during playback, so they are not rebuilt on every tick.
    val playStartMs = remember(isPlaying) { playheadMs }
    val lanePlayheadMs = if (isPlaying) playStartMs else playheadMs
    val snapEdges = remember(project, lanePlayheadMs) {
        buildList {
            var cursor = 0L
            project.clips.forEach { c ->
                val d = c.timelineDurationMs
                add(SnapEdge(c.id, cursor, true)); add(SnapEdge(c.id, cursor + d, true))
                cursor += d
            }
            project.pipLayers.forEach { add(SnapEdge(it.id, it.startTimeMs, false)); add(SnapEdge(it.id, it.endTimeMs, false)) }
            project.audioLayers.forEach { add(SnapEdge(it.id, it.startTimeMs, false)); add(SnapEdge(it.id, it.endTimeMs, false)) }
            project.textLayers.forEach { add(SnapEdge(it.id, it.startTimeMs, false)); add(SnapEdge(it.id, it.endTimeMs, false)) }
            project.stickerLayers.forEach { add(SnapEdge(it.id, it.startTimeMs, false)); add(SnapEdge(it.id, it.endTimeMs, false)) }
            project.details.forEach {
                val r = it.timelineRange(project.mainTrackDurationMs)
                add(SnapEdge(it.id, r.startMs, false)); add(SnapEdge(it.id, r.endMs, false))
            }
            add(SnapEdge("playhead", lanePlayheadMs, false))
        }
    }

    // Only a FINGER scroll / its fling may move the playhead. A scroll that the app itself performs to follow the
    // playhead never feeds back into a seek, which is what made a paused timeline and preview shake.
    var fingerScrolling by remember { mutableStateOf(false) }
    LaunchedEffect(userDragging) { if (userDragging) fingerScrolling = true }
    LaunchedEffect(scrollState.isScrollInProgress) { if (!scrollState.isScrollInProgress) fingerScrolling = false }

    // playhead -> scroll (playback, seek buttons, undo ...). Never while the finger / a layer drag is in control.
    LaunchedEffect(playheadMs) {
        if (layerDragging || fingerScrolling || pinching) return@LaunchedEffect
        val targetPx = ((playheadMs / 1000f) * latestPxPerSecPx).roundToInt()
        if (kotlin.math.abs(scrollState.value - targetPx) > 1) {
            scrollState.scrollTo(targetPx)
        }
    }

    // finger scroll -> playhead (clamped to the main layer by the ViewModel)
    // snapshotFlow: following the scroll position must not recompose the whole timeline on every frame.
    val latestPlayingNow by rememberUpdatedState(isPlaying)
    val playingState = rememberUpdatedState(isPlaying)
    val viewport = remember { TimelineViewport() }
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value }.collect { value ->
            if (!layerDragging && !latestPlayingNow && fingerScrolling && !pinching) {
                latestSeek(((value / latestPxPerSecPx) * 1000f).toLong())
            }
        }
    }

    val mainBounds = remember(project.clips) {
        var c = 0L
        listOf(0L) + project.clips.map { c += it.timelineDurationMs; c }
    }
    val handleBoxes = remember { mutableStateMapOf<String, HandleBox>() }
    var bodyOrigin by remember { mutableStateOf(Offset.Zero) }

    // No rubber-band / stretch past the ends: the timeline simply stops at the first and last layer.
    CompositionLocalProvider(
        LocalOverscrollConfiguration provides null,
        LocalSnapEdges provides snapEdges,
        LocalHandleBoxes provides handleBoxes,
        LocalMainBounds provides mainBounds,
        LocalTrimSeek provides onSeek,
        LocalLayerDragScroll provides dragScroll,
        LocalTimelineViewport provides viewport,
        LocalThumbnailsPaused provides playingState
    ) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(StudioBg)
            // After a zoom step the content width changes; the scroll is re-set here, once the new scroll range is
            // known (same layout pass), so the content never shows for even one frame at a wrong position.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    val want = pendingScrollPx[0]
                    if (want >= 0) {
                        pendingScrollPx[0] = -1
                        val delta = want - scrollState.value
                        if (delta != 0) scrollState.dispatchRawDelta(delta.toFloat())
                    }
                    placeable.place(0, 0)
                }
            }
            // Two-finger pinch: watched in the Initial pass so it never blocks one-finger scroll / tap / drag, and
            // takes over (consumes) as soon as a second finger is down.
            .pointerInput(Unit) {
                val slopPx = PINCH_SLOP_DP.dp.toPx()
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var active = false
                    var lastSpan = 0f
                    var startSpan = 0f
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val down = event.changes.filter { it.pressed }
                        val blocked = reorderOpen || (layerDragging && !active)
                        if (down.size >= 2 && !blocked) {
                            val span = (down[0].position - down[1].position).getDistance()
                            if (!active) {
                                if (startSpan == 0f) startSpan = span
                                if (kotlin.math.abs(span - startSpan) > slopPx) {
                                    active = true
                                    pinching = true
                                    lastSpan = span
                                    latestPause()
                                    // Stop a running fling, so it cannot fight the zoom.
                                    uiScope.launch { scrollState.scrollBy(0f) }
                                }
                            } else if (span > 0f && lastSpan > 0f) {
                                val totalSecNow = (latestTotalMs / 1000f).coerceAtLeast(1f)
                                val density1 = density.density
                                val maxZoom = minOf(MAX_ZOOM, MAX_TRACK_PX / (PX_PER_SECOND * density1 * totalSecNow))
                                    .coerceAtLeast(1f)
                                val minZoom = (MIN_TRACK_DP / (PX_PER_SECOND * totalSecNow)).coerceIn(MIN_ZOOM, 1f)
                                val next = (zoom * (span / lastSpan)).coerceIn(minZoom, maxOf(maxZoom, minZoom))
                                lastSpan = span
                                if (next != zoom) {
                                    zoom = next
                                    val newPx = (PX_PER_SECOND * next).dp.toPx()
                                    pendingScrollPx[0] = ((latestPlayheadMs / 1000f) * newPx).roundToInt()
                                }
                            }
                            event.changes.forEach { it.consume() }
                        } else if (active) {
                            // One finger lifted: keep swallowing the rest of the gesture (no stray scroll / tap).
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (active) pinching = false
                }
            }
            .onGloballyPositioned {
                val l = it.positionInRoot().x
                viewport.left = l
                viewport.right = l + it.size.width
            }
    ) {
        val measurer = rememberTextMeasurer()
        val rulerStyle = MaterialTheme.typography.labelSmall.copy(color = StudioTextMuted, fontSize = 9.sp)
        val rulerLabels = remember(rulerStyle) { HashMap<Int, androidx.compose.ui.text.TextLayoutResult>() }
        val rulerViewportPx = with(density) { screenWidth.toPx() }
        // Timecode & ruler. The ruler scrolls with the timeline; the timecode stays pinned on the left.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize().horizontalScroll(scrollState)) {
                Row(modifier = Modifier.fillMaxHeight()) {
                    Spacer(Modifier.width(HEADER_DP.dp))
                    Box(modifier = Modifier.width(trackWidthDp).fillMaxHeight()) {
                        // Labels and dots exist only inside 0..duration.
                        // PERFORMANCE: this canvas is redrawn on every scroll step (= every playback tick). It must
                        // therefore only touch the seconds that are on screen, and never re-measure text it has
                        // already measured (TextMeasurer's own cache holds just 8 entries, so a 2 minute clip
                        // re-laid-out 130+ labels per frame and froze the UI at ~7 fps).
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val endMs = project.totalDurationMs
                            val endPx = endMs / 1000f * pxPerSecPx
                            // Left edge of the SCREEN in canvas coordinates (negative at the start). Labels are drawn up to
                            // there, so they slide behind the timecode's background instead of vanishing early.
                            val screenLeft = scrollState.value - HEADER_DP.dp.toPx()
                            // Zoomed out: labels every 2 / 5 / 10 ... s; zoomed in: dots every 0.25 s.
                            val labelMinPx = RULER_LABEL_MIN_DP.dp.toPx()
                            val stepSec = RULER_STEPS_SEC.firstOrNull { it * pxPerSecPx >= labelMinPx } ?: RULER_STEPS_SEC.last()
                            val stepPx = stepSec * pxPerSecPx
                            val subdivisions = if (stepSec == 1 && pxPerSecDp >= 140f) 4 else 2
                            val firstIdx = (kotlin.math.floor(screenLeft / stepPx).toInt() - 1).coerceAtLeast(0)
                            val lastIdx = minOf(
                                (endMs / 1000L).toInt() / stepSec,
                                kotlin.math.ceil((screenLeft + rulerViewportPx) / stepPx).toInt() + 1
                            )
                            var lastRight = -Float.MAX_VALUE
                            val gap = 4.dp.toPx()
                            for (idx in firstIdx..lastIdx) {
                                val sIdx = idx * stepSec
                                val x = sIdx * pxPerSecPx
                                val label = rulerLabels.getOrPut(sIdx) { measurer.measure(formatTimecode(sIdx * 1000L), rulerStyle) }
                                val w = label.size.width.toFloat()
                                val left = (x - w / 2f).coerceAtMost(endPx - w).coerceAtLeast(0f)
                                if (left + w >= screenLeft && left > lastRight + gap && left + w <= endPx + 1f) {
                                    drawText(label, topLeft = Offset(left, (size.height - label.size.height) / 2f))
                                    lastRight = left + w
                                }
                                for (k in 1 until subdivisions) {
                                    val dot = x + stepPx * k / subdivisions
                                    if (dot <= endPx && dot >= screenLeft) {
                                        drawCircle(color = StudioTextMuted, radius = 2f, center = Offset(dot, size.height / 2f))
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(trailingDp))
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    // Only as wide as the text, so ruler labels stay visible until they reach it.
                    .fillMaxHeight()
                    .background(StudioBg)
                    .padding(start = 12.dp, end = 8.dp)
                    .testTag("timeline_timecode"),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "${formatTimecode(playheadMs)} / ${formatTimecode(project.totalDurationMs)}",
                    // Fixed-width digits: the background does not change width while the time runs.
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = StudioTextSecondary,
                    maxLines = 1
                )
            }
        }

        // Timeline body: the left options column and the lane scroll TOGETHER (one shared horizontal scroll).
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onGloballyPositioned {
                    bodyOrigin = it.positionInRoot()
                    dragScroll.viewport = it.boundsInRoot()
                }
        ) {
            Row(modifier = Modifier.fillMaxSize().horizontalScroll(scrollState)) {
                Column(
                    modifier = Modifier
                        .width(HEADER_DP.dp + trackWidthDp)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp)
                ) {
                  Column(
                      modifier = Modifier
                          .weight(1f)
                          .fillMaxWidth()
                          .verticalScroll(verticalScroll)
                          // Children (clips, layers) consume their own taps; this only fires on empty space.
                          .pointerInput(Unit) { detectTapGestures(onTap = { onSelectTarget(SelectionTarget.None) }) }
                  ) {
                    Row(modifier = Modifier.height(laneHeightDp(lane, laneRows).dp)) {
                        TrackHeaderRow(
                            lane = lane,
                            section = section,
                            rows = laneRows,
                            allMuted = project.clips.isNotEmpty() && project.clips.all { it.isMuted },
                            onMuteToggle = onMuteToggle,
                            onOpenPrecut = onOpenPrecut,
                            onSetCover = onSetCover
                        )
                        Box(modifier = Modifier.width(trackWidthDp)) {
                            when (lane) {
                                TrackLane.MAIN -> MainClipTrackRow(
                                    project = project,
                                    selectedEffectId = selectedEffectId,
                                    onSelectEffect = onSelectEffect,
                                    selection = selection,
                                    playheadMs = lanePlayheadMs,
                                    pxPerSec = pxPerSecDp,
                                    onSelect = { clip ->
                                        toggleSelect(
                                            SelectionTarget.MainClip(clip.id, clip.type == ClipMediaType.VIDEO)
                                        )
                                    },
                                    onTrimEdge = onTrimMainClip,
                                    onReorderStart = reorderStart,
                                    onReorderMove = reorderMove,
                                    onReorderEnd = reorderEnd,
                                    onReorderCancel = reorderCancel,
                                    onOpenTransition = onOpenTransition,
                                    onGestureStart = itemGestureStart,
                                    onGestureEnd = itemGestureEnd
                                )
                                TrackLane.PIP -> OverlayLaneRow(
                                    lane = TrackLane.PIP,
                                    items = project.pipLayers,
                                    selectedEffectId = selectedEffectId,
                                    onSelectEffect = onSelectEffect,
                                    emptyLabel = "Tap + below to add overlay (PIP)",
                                    laneColor = EmeraldTrack,
                                    pxPerSec = pxPerSecDp,
                                    selection = selection,
                                    playheadMs = lanePlayheadMs,
                                    onSelectItem = { pip ->
                                        toggleSelect(SelectionTarget.Pip(pip.id, pip.isVideo))
                                    },
                                    onDragMove = { pip, newStart ->
                                        onMoveOverlayTime(SelectionTarget.Pip(pip.id, pip.isVideo), newStart)
                                    },
                                    onTrim = { pip, dS, dE ->
                                        onTrimOverlay(SelectionTarget.Pip(pip.id, pip.isVideo), dS, dE)
                                    },
                                    onMoveToRow = { pip, pos -> onMoveOverlayRow(pip.id, pos) },
                                    onGestureStart = itemGestureStart,
                                    onGestureEnd = itemGestureEnd
                                )
                                TrackLane.AUDIO -> AudioLaneRow(
                                    items = project.audioLayers,
                                    pxPerSec = pxPerSecDp,
                                    selection = selection,
                                    playheadMs = lanePlayheadMs,
                                    onSelectItem = { toggleSelect(SelectionTarget.Audio(it.id)) },
                                    onDragMove = { audio, newStart ->
                                        onMoveOverlayTime(SelectionTarget.Audio(audio.id), newStart)
                                    },
                                    onTrim = { audio, dS, dE ->
                                        onTrimOverlay(SelectionTarget.Audio(audio.id), dS, dE)
                                    },
                                    storedRows = project.laneRows,
                                    onSetRows = onSetLaneRows,
                                    onGestureStart = itemGestureStart,
                                    onGestureEnd = itemGestureEnd
                                )
                                TrackLane.TEXT -> TextStickerLaneRow(
                                    texts = shownTexts,
                                    stickers = shownStickers,
                                    details = shownDetails,
                                    selectedEffectId = selectedEffectId,
                                    onSelectDetail = { onSelectEffect(it) },
                                    onTrimDetail = onTrimTimed,
                                    onMoveDetail = onMoveTimed,
                                    emptyLabel = if (section == TimelineSection.STICKER) "Tap + below to add a sticker" else "Tap + below to add text",
                                    pxPerSec = pxPerSecDp,
                                    selection = selection,
                                    playheadMs = lanePlayheadMs,
                                    onSelectText = { toggleSelect(SelectionTarget.Text(it.id)) },
                                    onSelectSticker = { toggleSelect(SelectionTarget.Sticker(it.id)) },
                                    onDragText = { t, ns -> onMoveOverlayTime(SelectionTarget.Text(t.id), ns) },
                                    onDragSticker = { st, ns -> onMoveOverlayTime(SelectionTarget.Sticker(st.id), ns) },
                                    onTrimText = { t, dS, dE -> onTrimOverlay(SelectionTarget.Text(t.id), dS, dE) },
                                    onTrimSticker = { st, dS, dE -> onTrimOverlay(SelectionTarget.Sticker(st.id), dS, dE) },
                                    storedRows = project.laneRows,
                                    onSetRows = onSetLaneRows,
                                    onGestureStart = itemGestureStart,
                                    onGestureEnd = itemGestureEnd
                                )
                                TrackLane.EFFECT -> EffectLaneRow(
                                    spans = effects,
                                    pxPerSec = pxPerSecDp,
                                    selection = selection,
                                    onSelect = toggleSelect,
                                    onTrimEffect = onTrimEffect,
                                    onMoveEffect = onMoveEffect,
                                    selectedEffectId = selectedEffectId,
                                    onSelectEffect = onSelectEffect,
                                    onTrimTimed = onTrimTimed,
                                    onMoveTimed = onMoveTimed,
                                    storedRows = project.laneRows,
                                    onSetRows = onSetLaneRows,
                                    onGestureStart = itemGestureStart,
                                    onGestureEnd = itemGestureEnd
                                )
                            }
                        }
                    }
                  }
                  // Compact overview bars of every OTHER layer group: follow them while one group is being edited.
                  LayerOverviewBars(
                      project = project,
                      lane = lane,
                      selection = selection,
                      effects = effects,
                      details = details,
                      pxPerSec = pxPerSecDp,
                      trackWidthDp = trackWidthDp
                  )
                }
                // Nothing after the last layer except the fixed pad: the timeline cannot be pushed past its end.
                Spacer(modifier = Modifier.width(trailingDp))
            }

            // Floating "+" add clip: pinned to the right-middle of the main timeline's visible area. It does not scroll
            // with the clips, so it is always on screen and always reachable. The new clip is inserted by the playhead.
            if (lane == TrackLane.MAIN && !reorderOpen) {
                Surface(
                    onClick = onAppendMedia,
                    shape = RoundedCornerShape(6.dp),
                    color = Color.White,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = (4 + (MAIN_ROW_DP - ADD_BUTTON_DP) / 2).dp, end = 8.dp)
                        .size(ADD_BUTTON_DP.dp)
                        .zIndex(5f)
                        .testTag("timeline_add_clip_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add clip", tint = StudioBg, modifier = Modifier.size(20.dp))
                    }
                }
            }

            if (reorderOpen && project.clips.isNotEmpty()) {
                ClipReorderStrip(
                    clips = project.clips,
                    dragIndex = reorderFrom,
                    dragDx = reorderDx,
                    scrollState = reorderScroll,
                    onViewport = { dragScroll.reorderViewport = it },
                    stepPx = reorderStepPx,
                    onDragStart = reorderStart,
                    onDragMove = reorderMove,
                    onDragEnd = reorderEnd,
                    onDragCancel = reorderCancel,
                    onClose = { reorderOpen = false; reorderCancel() },
                    modifier = Modifier.matchParentSize()
                )
            }

            // Zoom level badge, shown only while two fingers are pinching.
            if (pinching) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp).zIndex(6f)
                ) {
                    Text(
                        text = "${(zoom * 10).roundToInt() / 10f}×",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Crisp vertical white playhead. t = 0 sits exactly under it when the timeline is scrolled to the start.
            if (!reorderOpen) Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = HEADER_DP.dp)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Color.White)
            )

        }
    }
    }
}

private const val MAIN_ROW_DP = 52
private const val ADD_BUTTON_DP = 34
private const val ROW_DP = 28
private const val ROW_GAP_DP = 3
/** Half height (dp) of the zone around the border of two lines in which a dropped item gets a NEW line. */
private const val NEW_LINE_BAND_DP = 5
private const val LANE_GAP_DP = 6

/** Height of a lane that holds [rows] stacked rows. */
private fun laneHeightDp(lane: TrackLane, rows: Int = 1): Int =
    if (lane == TrackLane.MAIN) MAIN_ROW_DP else rows * ROW_DP + (rows - 1) * ROW_GAP_DP

private fun audioSpans(items: List<AudioLayer>) =
    items.map { LaneTracks.Span(it.id, it.startTimeMs, it.timelineDurationMs) }

/** Text and stickers share one lane, so they are packed together and never overlap on a line. */
private fun textStickerSpans(texts: List<TextLayer>, stickers: List<StickerLayer>) =
    texts.map { LaneTracks.Span(it.id, it.startTimeMs, it.durationMs) } +
        stickers.map { LaneTracks.Span(it.id, it.startTimeMs, it.durationMs) }

private fun effectLaneSpans(spans: List<EffectSpan>) =
    spans.map { LaneTracks.Span(it.id, it.startMs, it.durationMs) }

private fun rowCountOf(rows: Map<String, Int>): Int = LaneTracks.rowCount(rows)

/** Left column of the lane: Mute clip / Precut / Cover for the video lane, a label for the others. Scrolls with the timeline. */
@Composable
private fun TrackHeaderRow(
    lane: TrackLane,
    section: TimelineSection,
    rows: Int,
    allMuted: Boolean,
    onMuteToggle: () -> Unit,
    onOpenPrecut: () -> Unit,
    onSetCover: () -> Unit
) {
    Row(
        modifier = Modifier
            .width(HEADER_DP.dp)
            .height(laneHeightDp(lane, rows).dp)
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (lane) {
            TrackLane.MAIN -> Row(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onMuteToggle)
                        .testTag("timeline_mute_button"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (allMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Mute clip",
                        tint = if (allMuted) CoralDanger else StudioTextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("Mute\nclip", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = StudioTextSecondary, lineHeight = 10.sp)
                }
                Surface(
                    onClick = onOpenPrecut,
                    shape = RoundedCornerShape(8.dp),
                    color = StudioPanel,
                    modifier = Modifier.weight(1f).fillMaxHeight().testTag("timeline_precut_button")
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(Icons.Rounded.ContentCut, contentDescription = "Precut", tint = CyanPrimary, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.height(2.dp))
                        Text("Precut", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = StudioTextPrimary)
                    }
                }
                Surface(
                    onClick = onSetCover,
                    shape = RoundedCornerShape(8.dp),
                    color = StudioPanelElevated,
                    modifier = Modifier.weight(1f).fillMaxHeight().testTag("timeline_cover_button")
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Cover", tint = StudioTextPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.height(2.dp))
                        Text("Cover", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = StudioTextPrimary)
                    }
                }
            }
            else -> LaneHeaderLabel(iconForSection(section), if (lane == TrackLane.PIP) "Overlay" else section.label)
        }
    }
}

@Composable
private fun RowScope.LaneHeaderLabel(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String
) {
    Icon(icon, contentDescription = label, tint = StudioTextSecondary, modifier = Modifier.padding(start = 6.dp).size(16.dp))
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = StudioTextSecondary,
        modifier = Modifier.weight(1f).padding(start = 6.dp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * Press-and-hold + horizontal drag of a timeline item. The new start time is computed from the value the item had
 * when the drag began plus the TOTAL finger travel, so it accumulates correctly however many
 * recompositions happen during the drag (the old per-event delta on a captured value did not).
 */
@Composable
private fun Modifier.timeDrag(
    key: Any,
    startMs: Long,
    pxPerSecPx: Float,
    onMove: (Long) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    /** Optional up / down drag: total vertical finger travel (px) since the drag began. */
    onVerticalDrag: ((Float) -> Unit)? = null,
    /** Optional: the finger was lifted; the argument is the final vertical travel (px). Called before [onGestureEnd]. */
    onVerticalEnd: ((Float) -> Unit)? = null
): Modifier {
    val latestVDrag by rememberUpdatedState(onVerticalDrag)
    val latestVEnd by rememberUpdatedState(onVerticalEnd)
    val latestStartMs by rememberUpdatedState(startMs)
    val latestMove by rememberUpdatedState(onMove)
    val latestStart by rememberUpdatedState(onGestureStart)
    val latestEnd by rememberUpdatedState(onGestureEnd)
    val haptic = LocalHapticFeedback.current
    val scroller = LocalLayerDragScroll.current
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var ownDrag by remember { mutableStateOf<LayerDragScroll.Drag?>(null) }
    DisposableEffect(scroller) {
        onDispose { if (ownDrag != null && scroller?.drag === ownDrag) scroller?.drag = null }
    }
    // The layer only starts to move after a press-and-hold; a plain swipe scrolls the timeline instead,
    // so a layer can never be moved by accident and the playhead never jumps.
    return this
        .onGloballyPositioned { coords = it }
        .pointerInput(key, pxPerSecPx) {
            val followPx = FOLLOW_DP.dp.toPx()
            // Vertical travel is measured in ROOT coordinates (the item itself moves while it is dragged).
            var startRootY = 0f
            var travelY = 0f
            fun finish(dropped: Boolean) {
                if (scroller?.drag === ownDrag) scroller?.drag = null
                ownDrag = null
                val vy = travelY
                travelY = 0f
                if (dropped) latestVEnd?.invoke(vy) else latestVEnd?.invoke(0f)
                latestEnd()
            }
            detectDragGesturesAfterLongPress(
                onDragStart = { offset ->
                    val baseMs = latestStartMs
                    startRootY = coords?.localToRoot(offset)?.y ?: offset.y
                    travelY = 0f
                    ownDrag = LayerDragScroll.Drag(
                        startFingerX = coords?.localToRoot(offset)?.x ?: offset.x,
                        grabOffset = offset.x,
                        itemWidth = size.width.toFloat(),
                        // Stop once the layer stays behind the finger (e.g. an effect at the end of its range).
                        canScroll = { direction ->
                            val left = coords?.takeIf { it.isAttached }?.localToRoot(Offset.Zero)?.x
                            if (left == null) true else {
                                val lag = fingerX - grabOffset - left
                                if (direction > 0f) lag <= followPx else lag >= -followPx
                            }
                        }
                    ) {
                        val movedPx = fingerX - startFingerX + scrolled
                        latestMove((baseMs + (movedPx / pxPerSecPx * 1000f).toLong()).coerceAtLeast(0L))
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    latestStart()
                    scroller?.drag = ownDrag
                },
                onDragEnd = { finish(true) },
                onDragCancel = { finish(false) },
                onDrag = { change, _ ->
                    change.consume()
                    ownDrag?.let { drag ->
                        coords?.let {
                            val root = it.localToRoot(change.position)
                            drag.fingerX = root.x
                            travelY = root.y - startRootY
                            latestVDrag?.invoke(travelY)
                        }
                        drag.move(drag)
                    }
                }
            )
        }
}

/** Small diamonds on a timeline item, one per keyframe. The one under the playhead is the selected keyframe. */
@Composable
private fun KeyframeMarkers(keyframes: List<Keyframe>, pxPerSec: Float, maxWidthDp: Float, activeLocalMs: Long?) {
    if (keyframes.isEmpty()) return
    Box(modifier = Modifier.fillMaxSize()) {
        keyframes.forEach { k ->
            val active = activeLocalMs != null &&
                kotlin.math.abs(k.timeMs - activeLocalMs) <= KeyframeEngine.MATCH_TOLERANCE_MS
            val sizeDp = if (active) 11f else 8f
            val xDp = ((k.timeMs / 1000f) * pxPerSec).coerceIn(0f, maxWidthDp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (xDp - sizeDp / 2f).dp, y = (-2).dp)
                    .size(sizeDp.dp)
                    .rotate(45f)
                    .background(Color(0xFFFFD54F))
                    .border(if (active) 1.5.dp else 0.5.dp, if (active) Color.White else Color.Black.copy(alpha = 0.6f))
            )
        }
    }
}

/**
 * One drag handle on the left / right edge of a selected timeline item. The finger travel is measured in
 * ROOT coordinates, so it stays correct even when the handle itself moves while it trims (left edge of
 * an overlay moves with its start time).
 *
 * Magnet: [edgeMs] is the timeline time this handle controls (it moves by [edgeSign] x the trim delta). When
 * it comes within a few dp of the start / end of any other layer (or the playhead) it snaps onto it softly;
 * moving the finger a little further simply pulls it free again.
 */
@Composable
private fun BoxScope.TrimHandle(
    isLeft: Boolean,
    key: Any,
    pxPerSecPx: Float,
    handleWidth: Dp,
    barHeight: Dp,
    edgeMs: Long,
    edgeSign: Int,
    onTrim: (Long, Long) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    /** The handle sits just OUTSIDE the clip's edge (left of the start / right of the end), never over the playhead. */
    outside: Boolean = false,
    /** Timeline time of the edge this handle controls (where the playhead lands on release). Default: [edgeMs]. */
    seekMs: Long = edgeMs,
    /** A plain tap opens the CLIP END / VIDEO END (or CLIP START / VIDEO START) menu. */
    menu: Boolean = false
) {
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val latestTrim by rememberUpdatedState(onTrim)
    val latestStart by rememberUpdatedState(onGestureStart)
    val latestEnd by rememberUpdatedState(onGestureEnd)
    val latestEdge by rememberUpdatedState(edgeMs)
    val latestEdges by rememberUpdatedState(LocalSnapEdges.current)
    val haptic = LocalHapticFeedback.current
    val boxes = LocalHandleBoxes.current
    val mainBounds = LocalMainBounds.current
    val seekTo = LocalTrimSeek.current
    val latestSeekMs by rememberUpdatedState(seekMs)
    val latestSeekTo by rememberUpdatedState(seekTo)
    var menuOpen by remember { mutableStateOf(false) }
    val scroller = LocalLayerDragScroll.current
    var ownDrag by remember { mutableStateOf<LayerDragScroll.Drag?>(null) }
    DisposableEffect(scroller) {
        onDispose { if (ownDrag != null && scroller?.drag === ownDrag) scroller?.drag = null }
    }
    // On release the playhead jumps to the handle's edge. It waits two frames so the trimmed project (and so the
    // real, possibly clamped edge) is what it reads.
    var seekRequest by remember { mutableStateOf(0) }
    LaunchedEffect(seekRequest) {
        if (seekRequest > 0) {
            withFrameNanos { }
            withFrameNanos { }
            latestSeekTo(latestSeekMs)
        }
    }
    val boxKey = "$key-$isLeft"
    DisposableEffect(boxes, boxKey) { onDispose { boxes?.remove(boxKey) } }
    val shape = if (isLeft) RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp)
    else RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)

    Box(
        modifier = Modifier
            .align(if (isLeft) Alignment.CenterStart else Alignment.CenterEnd)
            // Outside the clip: left handle ends exactly at the clip start, right handle starts exactly at the clip
            // end. No gap between a handle and the clip on either side.
            .then(
                if (!outside) Modifier
                else Modifier.offset(x = if (isLeft) -handleWidth else handleWidth)
            )
            .width(handleWidth)
            .fillMaxHeight()
            .clip(shape)
            .background(Color.White)
            .onGloballyPositioned {
                coords = it
                boxes?.put(boxKey, HandleBox(it.boundsInRoot(), barHeight.value))
            }
            .pointerInput(menu) {
                if (menu) detectTapGestures(onTap = { menuOpen = true })
            }
            .pointerInput(key, pxPerSecPx, isLeft, edgeSign) {
                var startEdge = 0L
                var appliedMs = 0L    // what was actually sent to the trim so far
                var snapped = false
                val snapMs = (SNAP_DP.dp.toPx() / pxPerSecPx * 1000f).toLong()
                val followPx = FOLLOW_DP.dp.toPx()

                // [rawDeltaMs]: where the finger (plus automatic scrolling) wants the handle, without magnet.
                fun trimTo(rawDeltaMs: Float) {
                    val rawEdge = startEdge + (rawDeltaMs * edgeSign).toLong()
                    val ownOnMain = latestEdges.any { it.id == key && it.onMainTrack }
                    val target = latestEdges
                        .asSequence()
                        // the main track ripples while it is trimmed, so its own edges are no stable target
                        .filter { it.id != key && !(ownOnMain && it.onMainTrack) }
                        .minByOrNull { kotlin.math.abs(it.ms - rawEdge) }
                        ?.takeIf { kotlin.math.abs(it.ms - rawEdge) <= snapMs }
                    val desiredMs = if (target != null) ((target.ms - startEdge) * edgeSign).toFloat() else rawDeltaMs
                    if (target != null && !snapped) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    snapped = target != null

                    val step = (desiredMs - appliedMs).toLong()
                    if (step != 0L) {
                        appliedMs += step
                        if (isLeft) latestTrim(step, 0L) else latestTrim(0L, step)
                    }
                }
                fun finish() {
                    if (scroller?.drag === ownDrag) scroller?.drag = null
                    ownDrag = null
                    latestEnd()
                    seekRequest++
                }
                detectDragGestures(
                    onDragStart = { offset ->
                        startEdge = latestEdge
                        appliedMs = 0L
                        snapped = false
                        ownDrag = LayerDragScroll.Drag(
                            startFingerX = coords?.localToRoot(offset)?.x ?: offset.x,
                            grabOffset = 0f,
                            itemWidth = 0f,
                            // Stop once the handle stays behind the finger: the layer cannot get any longer.
                            canScroll = { direction ->
                                val handleX = coords?.takeIf { it.isAttached }
                                    ?.localToRoot(Offset(size.width / 2f, 0f))?.x
                                handleX == null ||
                                    if (direction > 0f) handleX >= fingerX - followPx else handleX <= fingerX + followPx
                            }
                        ) {
                            trimTo((fingerX - startFingerX + scrolled) / pxPerSecPx * 1000f)
                        }
                        latestStart()
                        // The main track's left handle keeps the clip start in place (the end moves instead),
                        // so scrolling would only carry that handle away from the finger.
                        if (edgeSign > 0) scroller?.drag = ownDrag
                    },
                    onDragEnd = { finish() },
                    onDragCancel = { finish() },
                    onDrag = { change, _ ->
                        change.consume()
                        ownDrag?.let { drag ->
                            coords?.let { drag.fingerX = it.localToRoot(change.position).x }
                            drag.move(drag)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.width(2.dp).height(barHeight).background(StudioBg))

        if (menu) {
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                // Where the handle goes: the next cut of the main timeline (CLIP), or the very end / start of the
                // whole video (VIDEO). The media's own length still limits it (the trim clamps), so with too little
                // video the handle stops exactly where the video ends.
                val edge = latestEdge
                val total = mainBounds.lastOrNull() ?: 0L
                val clipTarget = if (isLeft) mainBounds.lastOrNull { it < edge } ?: 0L
                else mainBounds.firstOrNull { it > edge } ?: total
                val videoTarget = if (isLeft) 0L else total
                fun go(target: Long) {
                    menuOpen = false
                    val delta = target - edge
                    if (delta != 0L) {
                        latestStart()
                        if (isLeft) latestTrim(delta, 0L) else latestTrim(0L, delta)
                        latestEnd()
                    }
                    seekRequest++
                }
                DropdownMenuItem(
                    text = { Text(if (isLeft) "CLIP START" else "CLIP END") },
                    onClick = { go(clipTarget) },
                    modifier = Modifier.testTag("trim_clip_${if (isLeft) "start" else "end"}")
                )
                DropdownMenuItem(
                    text = { Text(if (isLeft) "VIDEO START" else "VIDEO END") },
                    onClick = { go(videoTarget) },
                    modifier = Modifier.testTag("trim_video_${if (isLeft) "start" else "end"}")
                )
            }
        }
    }
}

/** Shared chrome of one overlay item (PIP / audio / text / sticker): drag in time, select, trim handles. */
@Composable
private fun TimelineItem(
    id: String,
    startMs: Long,
    durationMs: Long,
    row: Int,
    pxPerSec: Float,
    minWidthDp: Float,
    color: Color,
    selected: Boolean,
    onSelect: () -> Unit,
    onDragMove: (Long) -> Unit,
    onTrim: (Long, Long) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    /**
     * Overlay lanes only: number of lines in the lane, and what to do when the item is dropped elsewhere. The argument
     * is a half-step position: odd = join line (pos - 1) / 2, even = open a NEW line in front of line pos / 2.
     */
    rowCount: Int = 1,
    onDropRow: ((Int) -> Unit)? = null,
    /** Key of the trim handles (snap bookkeeping); defaults to [id]. */
    handleKey: String = id,
    testTag: String? = null,
    content: @Composable BoxScope.(widthDp: Float) -> Unit
) {
    val density = LocalDensity.current
    val pxPerSecPx = with(density) { pxPerSec.dp.toPx() }
    val rowStepPx = with(density) { (ROW_DP + ROW_GAP_DP).dp.toPx() }
    val rowPx = with(density) { ROW_DP.dp.toPx() }
    val bandPx = with(density) { NEW_LINE_BAND_DP.dp.toPx() }
    // Up / down drag of this item (px); 0 when it is not being dragged vertically.
    var dragYPx by remember { mutableStateOf(0f) }
    val latestRowCount by rememberUpdatedState(rowCount)
    val latestRow by rememberUpdatedState(row)
    val latestDrop by rememberUpdatedState(onDropRow)
    // Where the middle of the item is, in half steps: line r = 2r + 1 (join that line), the gap in front of line g = 2g
    // (a NEW line of its own there; 0 = above the first line, 2 x rowCount = under the last line). A drop on a gap always
    // gives the item its own line, even when it would also fit into a free spot of another line.
    fun posFor(travelPx: Float): Int {
        val count = latestRowCount
        val centre = latestRow * rowStepPx + travelPx + rowPx / 2f
        val gapHalf = (rowStepPx - rowPx) / 2f
        // Past the first / last line: a new line on top / at the bottom.
        if (centre < -gapHalf) return 0
        if (centre > count * rowStepPx - gapHalf) return count * 2
        // Close to the border between two lines: a new line between them.
        val g = ((centre + gapHalf) / rowStepPx).roundToInt()
        if (g in 1 until count) {
            val border = g * rowStepPx - gapHalf
            if (kotlin.math.abs(centre - border) < bandPx) return g * 2
        }
        val r = kotlin.math.floor(centre / rowStepPx).toInt().coerceIn(0, count - 1)
        return r * 2 + 1
    }
    val widthDp = ((durationMs / 1000f) * pxPerSec).coerceAtLeast(minWidthDp)
    val shape = RoundedCornerShape(6.dp)
    // Outer box: not clipped, so the trim handles can sit outside the item's edges.
    Box(
        modifier = Modifier
            .offset(x = ((startMs / 1000f) * pxPerSec).dp, y = (row * (ROW_DP + ROW_GAP_DP)).dp)
            .offset { androidx.compose.ui.unit.IntOffset(0, dragYPx.roundToInt()) }
            .width(widthDp.dp)
            .height(ROW_DP.dp)
            .zIndex(if (dragYPx != 0f) 6f else if (selected) 3f else 0f)
            .graphicsLayer { alpha = if (dragYPx != 0f) 0.85f else 1f }
    ) {
    // While the item is dragged up / down: a ghost shows the line it would land on (a thin bar at the very top / bottom
    // of the lane = a NEW line there). It stays put while the item follows the finger.
    if (dragYPx != 0f && onDropRow != null) {
        val barPx = with(density) { 3.dp.toPx() }
        val pos = posFor(dragYPx)
        val isNewLine = pos % 2 == 0
        val gapIdx = pos / 2
        val ghostTop = when {
            !isNewLine -> ((pos - 1) / 2) * rowStepPx
            gapIdx <= 0 -> 0f
            gapIdx >= latestRowCount -> (latestRowCount - 1) * rowStepPx + rowPx - barPx
            else -> gapIdx * rowStepPx - (rowStepPx - rowPx)   // the gap between two lines
        }
        Box(
            modifier = Modifier
                .offset { androidx.compose.ui.unit.IntOffset(0, (ghostTop - latestRow * rowStepPx - dragYPx).roundToInt()) }
                .fillMaxWidth()
                .height(if (isNewLine) 3.dp else ROW_DP.dp)
                .zIndex(-1f)
                .clip(RoundedCornerShape(if (isNewLine) 2.dp else 6.dp))
                .background(Color.White.copy(alpha = if (isNewLine) 0.9f else 0.14f))
                .then(if (isNewLine) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(6.dp)))
        )
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(color.copy(alpha = if (selected) 0.45f else 0.28f))
            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) Color.White else color, shape)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clickable(onClick = onSelect)
            .timeDrag(
                key = id,
                startMs = startMs,
                pxPerSecPx = pxPerSecPx,
                onMove = onDragMove,
                onGestureStart = onGestureStart,
                onGestureEnd = onGestureEnd,
                onVerticalDrag = if (onDropRow == null) null else { y -> dragYPx = y },
                onVerticalEnd = if (onDropRow == null) null else { y ->
                    val pos = posFor(y)
                    dragYPx = 0f
                    if (y != 0f && pos != latestRow * 2 + 1) latestDrop?.invoke(pos)
                }
            )
    ) {
        content(widthDp)
    }
    if (selected) {
        TrimHandle(true, handleKey, pxPerSecPx, 10.dp, 14.dp, startMs, 1, onTrim, onGestureStart, onGestureEnd, outside = true, menu = true)
        TrimHandle(false, handleKey, pxPerSecPx, 10.dp, 14.dp, startMs + durationMs, 1, onTrim, onGestureStart, onGestureEnd, outside = true, menu = true)
    }
    }
}

/** Lane background: [rows] stacked lines. Items are placed on their own row by [TimelineItem]. */
@Composable
private fun LaneRows(
    lane: TrackLane,
    rows: Int,
    emptyLabel: String,
    isEmpty: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(laneHeightDp(lane, rows).dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
            repeat(rows) { r ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(ROW_DP.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioPanel)
                ) {
                    if (isEmpty && r == 0) {
                        Text(
                            text = emptyLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextMuted,
                            modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp)
                        )
                    }
                }
            }
        }
        content()
    }
}

@Composable
private fun MainClipTrackRow(
    project: EditorProject,
    selectedEffectId: String? = null,
    onSelectEffect: (String?) -> Unit = {},
    selection: SelectionTarget,
    playheadMs: Long,
    pxPerSec: Float,
    onSelect: (MediaClip) -> Unit,
    onTrimEdge: (String, Long, Long) -> Unit,
    onReorderStart: (Int, Float) -> Unit,
    onReorderMove: (Float) -> Unit,
    onReorderEnd: () -> Unit,
    onReorderCancel: () -> Unit,
    onOpenTransition: (MediaClip) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit
) {
    val density = LocalDensity.current
    val pxPerSecPx = with(density) { pxPerSec.dp.toPx() }

    Row(
        modifier = Modifier.height(MAIN_ROW_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
        // No gap at all: clips touch each other, the transition icon floats over the cut.
        horizontalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        val clipStarts = remember(project.clips) {
            var c = 0L
            project.clips.map { val st = c; c += it.timelineDurationMs; st }
        }
        project.clips.forEachIndexed { index, clip ->
            val clipEndMs = (clipStarts.getOrNull(index) ?: 0L) + clip.timelineDurationMs
            // Width = rounded end pixel - rounded start pixel: neighbours share the exact same edge, rounding never
            // piles up, and there is no minimum width, so the strip is exactly as long as the video (= the ruler).
            val startMs = clipStarts.getOrNull(index) ?: 0L
            val widthDp: Dp = with(density) {
                ((clipEndMs / 1000f * pxPerSecPx).roundToInt() - (startMs / 1000f * pxPerSecPx).roundToInt()).toDp()
            }
            // Every clip is square: the first and last clip look exactly like the ones in between.
            val clipShape = androidx.compose.ui.graphics.RectangleShape
            val isSelected = selection is SelectionTarget.MainClip && selection.clipId == clip.id

            var clipCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

            // Outer box: no clipping, so the trim handles can sit outside the clip's edges.
            Box(
                modifier = Modifier
                    .width(widthDp)
                    .fillMaxHeight()
                    .zIndex(if (isSelected) 3f else 0f)
            ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(clipShape)
                    .background(StudioPanel)
                    // A border only marks the selected clip; unselected clips touch with nothing between them.
                    .then(if (isSelected) Modifier.border(2.dp, Color.White, clipShape) else Modifier)
                    .clickable { onSelect(clip) }
                    .onGloballyPositioned { clipCoords = it }
                    .pointerInput(clip.id, index) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                onReorderStart(index, clipCoords?.localToRoot(offset)?.x ?: offset.x)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                clipCoords?.let { onReorderMove(it.localToRoot(change.position).x) }
                            },
                            onDragEnd = { onReorderEnd() },
                            onDragCancel = { onReorderCancel() }
                        )
                    }
                    .testTag("timeline_clip_$index")
            ) {
                // Aspect-ratio-aware filmstrip: tile size follows the media's own ratio, tile count follows the
                // clip's real width. Only the timeline's time-to-pixel scale is read here.
                ClipFilmstrip(
                    sourceUri = com.example.model.ProxyLink.resolve(clip.uri, clip.proxyUri),
                    isVideo = clip.type == ClipMediaType.VIDEO && !clip.isFreezeFrame,
                    trimStartMs = clip.trimStartMs,
                    trimEndMs = clip.trimEndMs,
                    speed = clip.speed,
                    reversed = false, // the clip's file is already the reversed render
                    loopMs = 0L,
                    pxPerSec = pxPerSec,
                    sourceRatio = clip.sourceRatio,
                    stillUri = clip.thumbnailUris.firstOrNull()
                )

                // Duration & Badge Overlay (matching "12.0s" badge in Screenshot 1)
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(3.dp)
                ) {
                    Text(
                        text = buildString {
                            append(String.format("%.1fs", clip.timelineDurationMs / 1000f))
                            if (clip.isReversed) append(" REV")
                            if (clip.isFreezeFrame) append(" FRZ")
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }

                // Keyframes of the main clip: diamonds at their exact position; the one under the playhead is
                // highlighted (= the selected keyframe, the toolbar icon then shows minus).
                KeyframeMarkers(
                    clip.keyframes, pxPerSec, widthDp.value,
                    if (isSelected) playheadMs - (clipStarts.getOrNull(index) ?: 0L) else null
                )

                // An effect added while this clip was selected sits right on the clip: tap it to select just the
                // effect (change / delete it there), without selecting the clip.
                if (clip.effectOnClip && clip.effect != VideoEffectPreset.NONE) {
                    ClipEffectChip(
                        label = com.example.model.effectLabel(clip.effect, clip.effectRef),
                        selected = selectedEffectId == clip.id,
                        onClick = { onSelectEffect(clip.id) },
                        modifier = Modifier.align(Alignment.BottomStart).testTag("timeline_clip_effect_${clip.id}")
                    )
                }

            }

                // White draggable Trim Handles (start / end) on the selected clip, outside the clip edges
                if (isSelected) {
                    TrimHandle(
                        isLeft = true, key = clip.id, pxPerSecPx = pxPerSecPx,
                        handleWidth = 14.dp, barHeight = 18.dp,
                        edgeMs = clipEndMs, edgeSign = -1,
                        onTrim = { dS, dE -> onTrimEdge(clip.id, dS, dE) },
                        onGestureStart = onGestureStart, onGestureEnd = onGestureEnd,
                        outside = true,
                        seekMs = clipStarts.getOrNull(index) ?: 0L
                    )
                    TrimHandle(
                        isLeft = false, key = clip.id, pxPerSecPx = pxPerSecPx,
                        handleWidth = 14.dp, barHeight = 18.dp,
                        edgeMs = clipEndMs, edgeSign = 1,
                        onTrim = { dS, dE -> onTrimEdge(clip.id, dS, dE) },
                        onGestureStart = onGestureStart, onGestureEnd = onGestureEnd,
                        outside = true,
                        seekMs = clipEndMs
                    )
                }
            }

            // Transition button sitting on the cut between this clip and the next one
            if (index < project.clips.lastIndex) {
                val hasTransition = clip.transition.type != TransitionType.NONE
                Box(
                    modifier = Modifier.width(0.dp).fillMaxHeight().zIndex(2f),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        onClick = { onOpenTransition(clip) },
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = if (hasTransition) CyanPrimary else Color.Black.copy(alpha = 0.75f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.8f)),
                        modifier = Modifier.requiredSize(22.dp).testTag("timeline_transition_$index")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.SwapHoriz,
                                contentDescription = "Transition",
                                tint = if (hasTransition) StudioBg else Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayLaneRow(
    lane: TrackLane,
    items: List<PipLayer>,
    selectedEffectId: String? = null,
    onSelectEffect: (String?) -> Unit = {},
    emptyLabel: String,
    laneColor: Color,
    pxPerSec: Float,
    selection: SelectionTarget,
    playheadMs: Long,
    onSelectItem: (PipLayer) -> Unit,
    onDragMove: (PipLayer, Long) -> Unit,
    onTrim: (PipLayer, Long, Long) -> Unit,
    onMoveToRow: (PipLayer, Int) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit
) {
    // The line of an overlay is its layer order: the top line is drawn on top of the canvas.
    val rows = remember(items) { OverlayTracks.resolveRows(items) }
    val rowTotal = OverlayTracks.rowCount(rows).coerceAtLeast(1)
    LaneRows(lane, rowTotal, emptyLabel, items.isEmpty()) {
        items.forEach { item ->
            key(item.id) {
                TimelineItem(
                    id = item.id,
                    startMs = item.startTimeMs,
                    durationMs = item.timelineDurationMs,
                    row = rows[item.id] ?: 0,
                    pxPerSec = pxPerSec,
                    minWidthDp = 46f,
                    color = laneColor,
                    selected = selection is SelectionTarget.Pip && selection.layerId == item.id,
                    onSelect = { onSelectItem(item) },
                    onDragMove = { onDragMove(item, it) },
                    onTrim = { dS, dE -> onTrim(item, dS, dE) },
                    onGestureStart = onGestureStart,
                    onGestureEnd = onGestureEnd,
                    rowCount = rowTotal,
                    onDropRow = { pos -> onMoveToRow(item, pos) }
                ) { widthDp ->
                    // Same filmstrip architecture as the main track (proxy-backed decoding, original aspect ratio).
                    ClipFilmstrip(
                        sourceUri = item.playbackUri,
                        isVideo = item.isVideo,
                        trimStartMs = item.trimStartMs,
                        trimEndMs = item.trimEndMs,
                        speed = item.speed,
                        reversed = false,
                        loopMs = item.naturalDurationMs,
                        pxPerSec = pxPerSec,
                        sourceRatio = 0f,
                        stillUri = item.uri
                    )
                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text(
                            text = item.title,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(3.dp))
                                .padding(horizontal = 3.dp)
                        )
                    }
                    if (item.effectOnClip && item.effect != VideoEffectPreset.NONE) {
                        ClipEffectChip(
                            label = com.example.model.effectLabel(item.effect, item.effectRef),
                            selected = selectedEffectId == item.id,
                            onClick = { onSelectEffect(item.id) },
                            modifier = Modifier.align(Alignment.BottomStart).testTag("timeline_clip_effect_${item.id}")
                        )
                    }
                    // Duplicates made by dragging the right handle past the source: one divider per repeated copy.
                    if (item.copyCount > 1) {
                        val copyWidthDp = (item.naturalDurationMs / 1000f) * pxPerSec
                        for (c in 1 until item.copyCount) {
                            Box(
                                Modifier
                                    .offset(x = (copyWidthDp * c).dp)
                                    .width(1.5.dp)
                                    .fillMaxHeight()
                                    .background(Color.White.copy(alpha = 0.7f))
                            )
                        }
                    }
                    val pipSelected = selection is SelectionTarget.Pip && selection.layerId == item.id
                    KeyframeMarkers(item.keyframes, pxPerSec, widthDp, if (pipSelected) playheadMs - item.startTimeMs else null)
                }
            }
        }
    }
}

@Composable
private fun AudioLaneRow(
    items: List<AudioLayer>,
    pxPerSec: Float,
    selection: SelectionTarget,
    playheadMs: Long,
    onSelectItem: (AudioLayer) -> Unit,
    onDragMove: (AudioLayer, Long) -> Unit,
    onTrim: (AudioLayer, Long, Long) -> Unit,
    storedRows: Map<String, Int>,
    onSetRows: (Map<String, Int>) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit
) {
    val spans = remember(items) { audioSpans(items) }
    val rows = remember(spans, storedRows) { LaneTracks.resolve(spans, storedRows) }
    val rowTotal = rowCountOf(rows)
    LaneRows(TrackLane.AUDIO, rowTotal, "Tap + below to add audio", items.isEmpty()) {
        items.forEach { audio ->
            key(audio.id) {
                TimelineItem(
                    id = audio.id,
                    startMs = audio.startTimeMs,
                    durationMs = audio.timelineDurationMs,
                    row = rows[audio.id] ?: 0,
                    pxPerSec = pxPerSec,
                    minWidthDp = 52f,
                    color = VioletAudio,
                    selected = selection is SelectionTarget.Audio && selection.layerId == audio.id,
                    onSelect = { onSelectItem(audio) },
                    onDragMove = { onDragMove(audio, it) },
                    onTrim = { dS, dE -> onTrim(audio, dS, dE) },
                    onGestureStart = onGestureStart,
                    onGestureEnd = onGestureEnd,
                    rowCount = rowTotal,
                    onDropRow = { pos -> onSetRows(LaneTracks.moveToPos(spans, storedRows, audio.id, pos)) }
                ) { audioWidthDp ->
                    AudioWaveformView(
                        uri = audio.uri,
                        trimStartMs = audio.trimStartMs,
                        trimEndMs = audio.trimEndMs,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                    AudioFadeOverlay(audio, Modifier.fillMaxSize())
                    Text(
                        text = audio.title,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 12.dp, vertical = 1.dp)
                    )
                    val audioSelected = selection is SelectionTarget.Audio && selection.layerId == audio.id
                    KeyframeMarkers(audio.keyframes, pxPerSec, audioWidthDp, if (audioSelected) playheadMs - audio.startTimeMs else null)
                }
            }
        }
    }
}

@Composable
private fun TextStickerLaneRow(
    texts: List<TextLayer>,
    stickers: List<StickerLayer>,
    details: List<EffectSpan>,
    selectedEffectId: String?,
    onSelectDetail: (String) -> Unit,
    onTrimDetail: (String, Long, Long) -> Unit,
    onMoveDetail: (String, Long) -> Unit,
    emptyLabel: String,
    pxPerSec: Float,
    selection: SelectionTarget,
    playheadMs: Long,
    onSelectText: (TextLayer) -> Unit,
    onSelectSticker: (StickerLayer) -> Unit,
    onDragText: (TextLayer, Long) -> Unit,
    onDragSticker: (StickerLayer, Long) -> Unit,
    onTrimText: (TextLayer, Long, Long) -> Unit,
    onTrimSticker: (StickerLayer, Long, Long) -> Unit,
    storedRows: Map<String, Int>,
    onSetRows: (Map<String, Int>) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit
) {
    // Text and stickers share one lane, so they are packed together and never overlap on a line.
    val spans = remember(texts, stickers, details) { textStickerSpans(texts, stickers) + effectLaneSpans(details) }
    val rows = remember(spans, storedRows) { LaneTracks.resolve(spans, storedRows) }
    val rowTotal = rowCountOf(rows)
    LaneRows(TrackLane.TEXT, rowTotal, emptyLabel, texts.isEmpty() && stickers.isEmpty() && details.isEmpty()) {
        details.forEach { span ->
            key(span.id) {
                TimelineItem(
                    id = span.id,
                    startMs = span.startMs,
                    durationMs = span.durationMs,
                    row = rows[span.id] ?: 0,
                    pxPerSec = pxPerSec,
                    minWidthDp = 46f,
                    color = CyanPrimary,
                    selected = selectedEffectId == span.id,
                    onSelect = { onSelectDetail(span.id) },
                    onDragMove = { onMoveDetail(span.id, it) },
                    onTrim = { dS, dE -> onTrimDetail(span.id, dS, dE) },
                    onGestureStart = onGestureStart,
                    onGestureEnd = onGestureEnd,
                    rowCount = rowTotal,
                    onDropRow = { pos -> onSetRows(LaneTracks.moveToPos(spans, storedRows, span.id, pos)) },
                    handleKey = "fx_${span.id}",
                    testTag = "timeline_effect_${span.id}"
                ) {
                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxSize()) {
                        Text(span.label, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp))
                    }
                }
            }
        }
        texts.forEach { layer ->
            key(layer.id) {
                TimelineItem(
                    id = layer.id,
                    startMs = layer.startTimeMs,
                    durationMs = layer.durationMs,
                    row = rows[layer.id] ?: 0,
                    pxPerSec = pxPerSec,
                    minWidthDp = 46f,
                    color = WarmTextTrack,
                    selected = selection is SelectionTarget.Text && selection.layerId == layer.id,
                    onSelect = { onSelectText(layer) },
                    onDragMove = { onDragText(layer, it) },
                    onTrim = { dS, dE -> onTrimText(layer, dS, dE) },
                    onGestureStart = onGestureStart,
                    onGestureEnd = onGestureEnd,
                    rowCount = rowTotal,
                    onDropRow = { pos -> onSetRows(LaneTracks.moveToPos(spans, storedRows, layer.id, pos)) }
                ) { widthDp ->
                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text(layer.text, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val textSelected = selection is SelectionTarget.Text && selection.layerId == layer.id
                    KeyframeMarkers(layer.keyframes, pxPerSec, widthDp, if (textSelected) playheadMs - layer.startTimeMs else null)
                }
            }
        }
        stickers.forEach { layer ->
            key(layer.id) {
                TimelineItem(
                    id = layer.id,
                    startMs = layer.startTimeMs,
                    durationMs = layer.durationMs,
                    row = rows[layer.id] ?: 0,
                    pxPerSec = pxPerSec,
                    minWidthDp = 46f,
                    color = PinkStickerTrack,
                    selected = selection is SelectionTarget.Sticker && selection.layerId == layer.id,
                    onSelect = { onSelectSticker(layer) },
                    onDragMove = { onDragSticker(layer, it) },
                    onTrim = { dS, dE -> onTrimSticker(layer, dS, dE) },
                    onGestureStart = onGestureStart,
                    onGestureEnd = onGestureEnd,
                    rowCount = rowTotal,
                    onDropRow = { pos -> onSetRows(LaneTracks.moveToPos(spans, storedRows, layer.id, pos)) }
                ) { widthDp ->
                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text("${layer.glyph} ${layer.label}", color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val stickerSelected = selection is SelectionTarget.Sticker && selection.layerId == layer.id
                    KeyframeMarkers(layer.keyframes, pxPerSec, widthDp, if (stickerSelected) playheadMs - layer.startTimeMs else null)
                }
            }
        }
    }
}

/** One effect shown on the timeline: it spans the clip / overlay it is applied to. */
private data class EffectSpan(
    val id: String,
    val label: String,
    val startMs: Long,
    val durationMs: Long,
    val target: SelectionTarget,
    /** Effect-lane effects and Details are selected by id (selectedEffectId), not through a clip / overlay. */
    val timed: Boolean = false
)

/** Every Detail as a timeline item. */
private fun detailSpans(project: EditorProject): List<EffectSpan> = project.details.map { d ->
    val r = d.timelineRange(project.mainTrackDurationMs)
    val name = com.example.model.DetailShader.types.getOrElse(d.type) { "Detail" }
    EffectSpan(d.id, "Detail · $name", r.startMs, r.endMs - r.startMs, SelectionTarget.None, true)
}

/** Every effect that was added anywhere (main clips and PIP overlays) as a timeline item. */
private fun effectSpans(project: EditorProject): List<EffectSpan> {
    val out = mutableListOf<EffectSpan>()
    val layerIds = project.effectLayers.map { it.id }.toSet()
    project.laneMainEffects().forEach { (clip, r) ->
        val timed = clip.id in layerIds
        out += EffectSpan(
            clip.id, com.example.model.effectLabel(clip.effect, clip.effectRef), r.startMs, r.endMs - r.startMs,
            if (timed) SelectionTarget.None else SelectionTarget.MainClip(clip.id, clip.type == ClipMediaType.VIDEO),
            timed
        )
    }
    project.effectLayers.forEach { l ->
        if (!l.hitsMain() && l.effect != VideoEffectPreset.NONE) {
            out += EffectSpan(l.id, com.example.model.effectLabel(l.effect, l.ref), l.startMs, l.endMs - l.startMs, SelectionTarget.None, true)
        }
    }
    project.pipLayers.forEach { pip ->
        if (pip.effect != VideoEffectPreset.NONE && !pip.effectOnClip) {
            val r = pip.effectRange()
            out += EffectSpan(pip.id, com.example.model.effectLabel(pip.effect, pip.effectRef), r.startMs, r.endMs - r.startMs, SelectionTarget.Pip(pip.id, pip.isVideo))
        }
    }
    // Lane items show which object they act on, e.g. "Main video · Ripple".
    return out.map { s ->
        val l = project.effectLayers.firstOrNull { it.id == s.id } ?: return@map s
        s.copy(label = "${fxObjectLabel(l.objectKeys)} · ${s.label}")
    }
}

@Composable
private fun EffectLaneRow(
    spans: List<EffectSpan>,
    pxPerSec: Float,
    selection: SelectionTarget,
    onSelect: (SelectionTarget) -> Unit,
    onTrimEffect: (SelectionTarget, Long, Long) -> Unit,
    onMoveEffect: (SelectionTarget, Long) -> Unit,
    selectedEffectId: String?,
    onSelectEffect: (String?) -> Unit,
    onTrimTimed: (String, Long, Long) -> Unit,
    onMoveTimed: (String, Long) -> Unit,
    storedRows: Map<String, Int>,
    onSetRows: (Map<String, Int>) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit
) {
    val laneSpans = remember(spans) { effectLaneSpans(spans) }
    val rows = remember(laneSpans, storedRows) { LaneTracks.resolve(laneSpans, storedRows) }
    val rowTotal = rowCountOf(rows)
    LaneRows(TrackLane.EFFECT, rowTotal, "Tap + below to add an effect", spans.isEmpty()) {
        spans.forEach { span ->
            key(span.id) {
                val selected = if (span.timed) selectedEffectId == span.id else selection == span.target
                // The handles change only the effect's own window, never a clip or overlay.
                val trim: (Long, Long) -> Unit = { dS, dE ->
                    if (span.timed) onTrimTimed(span.id, dS, dE) else onTrimEffect(span.target, dS, dE)
                }
                TimelineItem(
                    id = span.id,
                    startMs = span.startMs,
                    durationMs = span.durationMs,
                    row = rows[span.id] ?: 0,
                    pxPerSec = pxPerSec,
                    minWidthDp = 46f,
                    color = CyanPrimary,
                    selected = selected,
                    onSelect = { if (span.timed) onSelectEffect(span.id) else onSelect(span.target) },
                    onDragMove = { if (span.timed) onMoveTimed(span.id, it) else onMoveEffect(span.target, it) },
                    onTrim = trim,
                    onGestureStart = onGestureStart,
                    onGestureEnd = onGestureEnd,
                    rowCount = rowTotal,
                    onDropRow = { pos -> onSetRows(LaneTracks.moveToPos(laneSpans, storedRows, span.id, pos)) },
                    handleKey = "fx_${span.id}",
                    testTag = "timeline_effect_${span.id}"
                ) {
                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = span.label,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

fun formatTimecode(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format("%02d:%02d", min, sec)
}


private const val REORDER_ITEM_DP = 72
private const val REORDER_GAP_DP = 8

/**
 * Full-timeline strip shown while a clip is being reordered: numbered thumbnails, "Drag to swap" hint.
 * The grabbed clip follows the finger; the others slide aside live; releasing drops it at that position.
 */
@Composable
private fun ClipReorderStrip(
    clips: List<MediaClip>,
    dragIndex: Int?,
    dragDx: Float,
    stepPx: Float,
    scrollState: ScrollState,
    onViewport: (Rect) -> Unit,
    onDragStart: (Int, Float) -> Unit,
    onDragMove: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val target = dragIndex?.let { (it + (dragDx / stepPx).roundToInt()).coerceIn(0, clips.lastIndex) }
    val latestStart by rememberUpdatedState(onDragStart)
    val latestMove by rememberUpdatedState(onDragMove)
    val latestEnd by rememberUpdatedState(onDragEnd)
    val latestCancel by rememberUpdatedState(onDragCancel)

    Column(
        modifier = modifier
            .background(StudioBg)
            .pointerInput(Unit) { detectTapGestures { } },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(84.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose, modifier = Modifier.testTag("timeline_reorder_close")) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Back", tint = Color.White)
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .onGloballyPositioned { onViewport(it.boundsInRoot()) }
                    .horizontalScroll(scrollState)
                    .padding(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(REORDER_GAP_DP.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                clips.forEachIndexed { i, clip ->
                    val dragging = dragIndex == i
                    val shift = when {
                        dragIndex == null || target == null || dragging -> 0f
                        dragIndex < target && i in (dragIndex + 1)..target -> -stepPx
                        dragIndex > target && i in target until dragIndex -> stepPx
                        else -> 0f
                    }
                    var itemCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    Box(
                        modifier = Modifier
                            .size(REORDER_ITEM_DP.dp)
                            .zIndex(if (dragging) 2f else 0f)
                            .graphicsLayer {
                                translationX = if (dragging) dragDx else shift
                                scaleX = if (dragging) 1.06f else 1f
                                scaleY = if (dragging) 1.06f else 1f
                            }
                            .clip(RoundedCornerShape(8.dp))
                            .background(StudioPanelElevated)
                            .border(
                                width = if (dragging) 2.dp else 1.dp,
                                color = if (dragging) Color.White else StudioBorder,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .onGloballyPositioned { itemCoords = it }
                            .pointerInput(clip.id, i) {
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        latestStart(i, itemCoords?.localToRoot(offset)?.x ?: offset.x)
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        itemCoords?.let { latestMove(it.localToRoot(change.position).x) }
                                    },
                                    onDragEnd = { latestEnd() },
                                    onDragCancel = { latestCancel() }
                                )
                            }
                            .testTag("timeline_reorder_item_$i")
                    ) {
                        clip.thumbnailUris.firstOrNull()?.let { uri ->
                            AsyncImage(
                                model = uri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Text(
                            text = "${i + 1}",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                        )
                        Text(
                            text = ":%02d".format((clip.timelineDurationMs / 1000f).roundToInt()),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
        Text(
            text = "Drag to swap",
            style = MaterialTheme.typography.bodyMedium,
            color = StudioTextMuted,
            modifier = Modifier.padding(top = 10.dp)
        )
    }
}


private data class OverviewSpan(val startMs: Long, val endMs: Long, val color: Color, val selected: Boolean)

private const val OVERVIEW_BAR_DP = 2
private const val OVERVIEW_GAP_DP = 2

/**
 * Layer Overview Lines: one hairline per timeline that has actually been added (video, overlay, audio, text /
 * sticker, effect), drawn with the same time scale as the lane above and scrolling with it. A project with no
 * timeline shows no line at all; N added timelines show exactly N lines.
 */
@Composable
private fun LayerOverviewBars(
    project: EditorProject,
    lane: TrackLane,
    selection: SelectionTarget,
    effects: List<EffectSpan>,
    details: List<EffectSpan>,
    pxPerSec: Float,
    trackWidthDp: Dp
) {
    // A line exists only for a timeline that has content: nothing added -> no line.
    val groups = TrackLane.entries.filter { group ->
        when (group) {
            TrackLane.MAIN -> project.clips.isNotEmpty()
            TrackLane.PIP -> project.pipLayers.isNotEmpty()
            TrackLane.AUDIO -> project.audioLayers.isNotEmpty()
            TrackLane.TEXT -> project.textLayers.isNotEmpty() || project.stickerLayers.isNotEmpty() || details.isNotEmpty()
            TrackLane.EFFECT -> effects.isNotEmpty()
        }
    }
    if (groups.isEmpty()) return
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(OVERVIEW_GAP_DP.dp)
    ) {
        groups.forEach { group ->
            val color = when (group) {
                TrackLane.MAIN -> Color(0xFFB0BEC5)
                TrackLane.PIP -> EmeraldTrack
                TrackLane.AUDIO -> VioletAudio
                TrackLane.TEXT -> WarmTextTrack
                TrackLane.EFFECT -> CyanPrimary
            }
            val spans = remember(project, selection, effects, details, group) {
                when (group) {
                    TrackLane.MAIN -> {
                        var cursor = 0L
                        project.clips.map { c ->
                            val st = cursor; cursor += c.timelineDurationMs
                            OverviewSpan(st, cursor, color, selection is SelectionTarget.MainClip && selection.clipId == c.id)
                        }
                    }
                    TrackLane.PIP -> project.pipLayers.map {
                        OverviewSpan(it.startTimeMs, it.endTimeMs, color, selection is SelectionTarget.Pip && selection.layerId == it.id)
                    }
                    TrackLane.AUDIO -> project.audioLayers.map {
                        OverviewSpan(it.startTimeMs, it.endTimeMs, color, selection is SelectionTarget.Audio && selection.layerId == it.id)
                    }
                    TrackLane.TEXT ->
                        project.textLayers.map {
                            OverviewSpan(it.startTimeMs, it.endTimeMs, color, selection is SelectionTarget.Text && selection.layerId == it.id)
                        } + project.stickerLayers.map {
                            OverviewSpan(it.startTimeMs, it.endTimeMs, PinkStickerTrack, selection is SelectionTarget.Sticker && selection.layerId == it.id)
                        } + details.map { OverviewSpan(it.startMs, it.startMs + it.durationMs, CyanPrimary, false) }
                    TrackLane.EFFECT -> effects.map { OverviewSpan(it.startMs, it.startMs + it.durationMs, color, selection == it.target) }
                }
            }
            Row(modifier = Modifier.height(OVERVIEW_BAR_DP.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.width(HEADER_DP.dp).fillMaxHeight().padding(start = 8.dp, end = 6.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(Modifier.width(14.dp).fillMaxHeight().background(color))
                }
                Box(
                    modifier = Modifier
                        .width(trackWidthDp)
                        .fillMaxHeight()
                        .background(StudioPanel.copy(alpha = 0.55f))
                ) {
                    spans.forEach { sp ->
                        val w = (((sp.endMs - sp.startMs) / 1000f) * pxPerSec).coerceAtLeast(3f)
                        Box(
                            modifier = Modifier
                                .offset(x = ((sp.startMs / 1000f) * pxPerSec).dp)
                                .width(w.dp)
                                .fillMaxHeight()
                                .background(sp.color.copy(alpha = if (sp.selected) 1f else 0.6f))
                        )
                    }
                }
            }
        }
    }
}


/** Effect bar sitting on the bottom edge of a clip / overlay; its own tap target (select, then change / delete). */
@Composable
private fun ClipEffectChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
            .padding(horizontal = 2.dp, vertical = 1.dp)
            .clip(shape)
            .background(CyanPrimary.copy(alpha = if (selected) 0.95f else 0.7f))
            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) Color.White else CyanPrimary, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = label,
            color = if (selected) StudioBg else Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 5.dp)
        )
    }
}


/**
 * Fade in / fade out of an audio clip on the timeline: a diagonal line from the bottom edge up to full height
 * (fade in) and from full height down to the bottom edge (fade out), with the faded-out corner shaded darker.
 */
@Composable
private fun AudioFadeOverlay(audio: AudioLayer, modifier: Modifier = Modifier) {
    if (audio.fadeInMs <= 0L && audio.fadeOutMs <= 0L) return
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val dur = audio.timelineDurationMs.coerceAtLeast(1L).toFloat()
        val fi = (audio.fadeInMs / dur * w).coerceIn(0f, w)
        val fo = (audio.fadeOutMs / dur * w).coerceIn(0f, w)
        val shade = Color.Black.copy(alpha = 0.38f)
        val line = Color.White
        val stroke = 2.dp.toPx()
        if (fi > 0f) {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, 0f); lineTo(fi, 0f); lineTo(0f, h); close()
            }
            drawPath(path, shade)
            drawLine(line, androidx.compose.ui.geometry.Offset(0f, h), androidx.compose.ui.geometry.Offset(fi, 0f), strokeWidth = stroke)
            drawCircle(line, 3.dp.toPx(), androidx.compose.ui.geometry.Offset(fi, 0f))
        }
        if (fo > 0f) {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(w, 0f); lineTo(w - fo, 0f); lineTo(w, h); close()
            }
            drawPath(path, shade)
            drawLine(line, androidx.compose.ui.geometry.Offset(w - fo, 0f), androidx.compose.ui.geometry.Offset(w, h), strokeWidth = stroke)
            drawCircle(line, 3.dp.toPx(), androidx.compose.ui.geometry.Offset(w - fo, 0f))
        }
    }
}
