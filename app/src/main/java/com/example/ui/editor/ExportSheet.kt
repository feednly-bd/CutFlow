package com.example.ui.editor

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.example.model.ExportFps
import com.example.model.ExportResolution
import com.example.ui.theme.*
import com.example.viewmodel.ExportUiState

// Export screen colours, from the reference design: dark grey-blue page, teal selected
// options, bright cyan Export button.
private val ExportBg = Color(0xFF23262D)
private val ExportLabel = Color(0xFFB7BEC9)
private val ExportChipText = Color(0xFFD3D8E0)
private val ExportChipBorder = Color(0xFF3B404B)
private val ExportSelectedBg = Color(0xFF0B3A3D)
private val ExportShareCircle = Color(0xFF2B2E35)
private val ExportShareBorder = Color(0xFF3D424D)

/**
 * The full-screen Export page.
 *
 * Settings state: the cover at the canvas's own aspect ratio (the cover picked by
 * hand, or the first clip's first frame shown for display only), then ALL resolution
 * and frame-rate options — 720p HD, 1080p Full HD, 2K, AI UHD 4K and 24, 25, 30,
 * 50, 60 fps — each set in ONE smaller, swipeable line that never wraps, always
 * shown whatever the edited video's resolution / frame rate is and whatever this
 * device's encoder supports. There is no Auto option; a pick beyond the device is
 * exported exactly as picked. The line under the options is the exact size and
 * frame rate of the
 * finished file. Exporting state: the cover with the circular
 * progress over it and the share row under it. Finished state: tick +
 * "Export Complete!" / "Saved MP4 to Movies/CutFlow" at the very top, the exported
 * video in the preview with a centre Play/Pause button, the share row, and Publish
 * as Template directly under the social icons. No Play MP4 or Done button.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExportSheet(
    state: ExportUiState,
    /** The cover picked by hand, or the first clip (its first frame shows, display only). */
    coverUri: String? = null,
    /** True when [coverUri] is the first clip's video: show its first frame. */
    coverIsVideo: Boolean = false,
    coverFrameMs: Long = 0L,
    /** Width / height of the project canvas: the cover is shown at exactly this ratio. */
    canvasRatio: Float = 16f / 9f,
    onDismiss: () -> Unit,
    onConfigChange: (ExportResolution, ExportFps) -> Unit,
    onStartExport: () -> Unit,
    /** null = no "Publish as Template" button (e.g. for a project made from a template). */
    onPublishTemplate: (() -> Unit)? = null,
    /** Tapping the cover opens the Cover option; null = the cover is not tappable here. */
    onCoverClick: (() -> Unit)? = null,
    /** Long-pressing the cover opens the Precut range picker for cover analysis. */
    onCoverLongPress: (() -> Unit)? = null,
    /** Main-track clips for the Precut filmstrip. */
    precutClips: List<com.example.model.MediaClip> = emptyList(),
    /** Precut confirmed: analyse only this part (at most one minute). */
    onAnalyseRange: ((Long, Long) -> Unit)? = null,
    onCancelPrecut: (() -> Unit)? = null
) {
    if (!state.isDialogVisible) return

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = ExportBg,
            contentColor = StudioTextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!state.isExporting && state.exportedUri != null) {
                        // Finished: the tick and "Export Complete!" live at the very
                        // top, where the "Export MP4" title was.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldTrack,
                                modifier = Modifier.size(30.dp)
                            )
                            Column {
                                Text(
                                    "Export Complete!",
                                    color = StudioTextPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Saved MP4 to Movies/CutFlow",
                                    color = StudioTextSecondary,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    } else {
                        Text(
                            "Export MP4",
                            color = StudioTextPrimary,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = Color(0xFFC7CCD4),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                when {
                    state.isExporting -> {
                        Spacer(Modifier.height(18.dp))
                        ExportCover(
                            coverUri = coverUri,
                            coverIsVideo = coverIsVideo,
                            coverFrameMs = coverFrameMs,
                            canvasRatio = canvasRatio,
                            maxHeight = 300.dp,
                            progress = state.progress
                        )
                        Spacer(Modifier.height(30.dp))
                        ExportShareRow(exportedUri = null, enabled = false)
                        Spacer(Modifier.height(28.dp))
                        Text(
                            "Keep the app open while your video exports.",
                            color = StudioTextSecondary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(16.dp))
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ExportChipBorder)
                        ) {
                            Text("Cancel Export", color = CoralDanger, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    state.exportedUri != null -> {
                        Spacer(Modifier.height(18.dp))
                        // The exported video itself, with the Play/Pause button in the
                        // centre of the preview (where the tick used to be).
                        ExportPreviewPlayer(
                            videoUri = state.exportedUri,
                            coverUri = coverUri,
                            coverIsVideo = coverIsVideo,
                            coverFrameMs = coverFrameMs,
                            canvasRatio = canvasRatio,
                            maxHeight = 300.dp
                        )
                        Spacer(Modifier.height(30.dp))
                        ExportShareRow(exportedUri = state.exportedUri, enabled = true)
                        if (onPublishTemplate != null) {
                            // Directly under the social media icons.
                            Spacer(Modifier.height(20.dp))
                            OutlinedButton(
                                onClick = onPublishTemplate,
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, ExportChipBorder)
                            ) {
                                Text("Publish as Template", color = CyanPrimary, fontWeight = FontWeight.Bold)
                            }
                        }
                        state.notice?.let {
                            Spacer(Modifier.height(16.dp))
                            Text(it, color = StudioTextSecondary, fontSize = 14.sp)
                        }
                    }

                    else -> {
                        Spacer(Modifier.height(8.dp))
                        ExportCover(
                            coverUri = coverUri,
                            coverIsVideo = coverIsVideo,
                            coverFrameMs = coverFrameMs,
                            canvasRatio = canvasRatio,
                            maxHeight = 340.dp,
                            showChangeIcon = onCoverClick != null,
                            isAnalysing = state.isAnalysingCover,
                            analysingFrame = state.analysingFrame,
                            onClick = onCoverClick,
                            onLongClick = onCoverLongPress
                        )
                        Spacer(Modifier.height(28.dp))

                        if (state.coverPrecutVisible && precutClips.isNotEmpty()) {
                            CoverPrecutPicker(
                                clips = precutClips,
                                onAnalyse = { s, e -> onAnalyseRange?.invoke(s, e) },
                                onCancel = { onCancelPrecut?.invoke() }
                            )
                        } else {
                        // One serial line each, smaller chips, swipeable: an option
                        // never wraps onto a second line.
                        Text("Resolution", color = ExportLabel, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .testTag("export_resolution_row")
                        ) {
                            ExportResolution.entries.forEach { res ->
                                ExportOptionChip(
                                    label = res.label,
                                    selected = state.resolution == res,
                                    testTag = "export_resolution_${res.targetShortSide}",
                                    onClick = { onConfigChange(res, state.fps) }
                                )
                            }
                        }

                        Spacer(Modifier.height(18.dp))
                        Text("Frame Rate", color = ExportLabel, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .testTag("export_fps_row")
                        ) {
                            ExportFps.entries.forEach { fps ->
                                ExportOptionChip(
                                    label = "${fps.fps} fps",
                                    selected = state.fps == fps,
                                    testTag = "export_fps_${fps.fps}",
                                    onClick = { onConfigChange(state.resolution, fps) }
                                )
                            }
                        }

                        if (state.outputWidth > 0 && state.outputHeight > 0) {
                            Spacer(Modifier.height(18.dp))
                            Text(
                                "Output ${state.outputWidth} × ${state.outputHeight} · ${state.fps.fps} fps",
                                color = StudioTextSecondary,
                                fontSize = 13.sp
                            )
                        }

                        state.error?.let {
                            Spacer(Modifier.height(12.dp))
                            Text(it, color = CoralDanger, fontSize = 14.sp)
                        }

                        Spacer(Modifier.height(28.dp))
                        Button(
                            onClick = onStartExport,
                            enabled = state.canExport,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("confirm_export_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyanPrimary,
                                contentColor = StudioBg,
                                disabledContainerColor = StudioPanelElevated,
                                disabledContentColor = StudioTextSecondary
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Export MP4", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}


/**
 * Precut before cover analysis: drag either side to choose which part of the
 * video will be analysed — at most one minute, so analysis stays fast.
 */
@Composable
private fun CoverPrecutPicker(
    clips: List<com.example.model.MediaClip>,
    onAnalyse: (Long, Long) -> Unit,
    onCancel: () -> Unit
) {
    val totalMs = clips.sumOf { it.timelineDurationMs }.coerceAtLeast(1L)
    val maxRangeMs = com.example.model.COVER_ANALYSIS_MAX_MS
    var startMs by remember(totalMs) { mutableStateOf(0L) }
    var endMs by remember(totalMs) { mutableStateOf(minOf(totalMs, maxRangeMs)) }
    var playheadMs by remember(totalMs) { mutableStateOf(0L) }

    fun format(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    Column(modifier = Modifier.fillMaxWidth().testTag("cover_precut")) {
        Text("Precut — choose the part to analyse", color = StudioTextPrimary,
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Drag either side. At most 1 minute, so analysis stays fast.",
            color = StudioTextSecondary, fontSize = 13.sp
        )
        Spacer(Modifier.height(16.dp))
        ClipTimelineStrip(
            segments = clips.map { it to it.timelineDurationMs },
            totalMs = totalMs,
            startMs = startMs,
            endMs = endMs,
            playheadMs = playheadMs,
            onHandles = { s, e ->
                // At most one minute, at least one second, either side draggable.
                var ns = s.coerceIn(0L, totalMs)
                var ne = e.coerceIn(0L, totalMs)
                if (ne - ns > maxRangeMs) {
                    if (ns != startMs) ne = ns + maxRangeMs else ns = ne - maxRangeMs
                }
                if (ne - ns < 1000L) {
                    if (ns != startMs) ns = (ne - 1000L).coerceAtLeast(0L)
                    else ne = (ns + 1000L).coerceAtMost(totalMs)
                }
                playheadMs = if (ns != startMs) ns else ne
                startMs = ns
                endMs = ne
            },
            onPlayhead = { playheadMs = it },
            tag = "cover_precut_strip"
        )
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(format(startMs), color = StudioTextSecondary, fontSize = 13.sp)
            Text(
                "${format(endMs - startMs)} selected",
                color = CyanPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
            )
            Text(format(endMs), color = StudioTextSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { onAnalyse(startMs, endMs) },
            modifier = Modifier.fillMaxWidth().height(54.dp).testTag("cover_precut_analyse"),
            colors = ButtonDefaults.buttonColors(
                containerColor = CyanPrimary, contentColor = StudioBg
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Analyse this part", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, ExportChipBorder)
        ) {
            Text("Cancel", color = StudioTextPrimary)
        }
    }
}

/** Cover picture: the picked cover image, or the first clip's first frame (display only). */
@Composable
private fun CoverImage(coverUri: String, coverIsVideo: Boolean, coverFrameMs: Long) {
    val context = LocalContext.current
    val request = remember(coverUri, coverIsVideo, coverFrameMs) {
        ImageRequest.Builder(context)
            .data(coverUri)
            .size(720)
            .crossfade(false)
            .apply {
                if (coverIsVideo) {
                    decoderFactory(VideoFrameDecoder.Factory())
                    videoFrameMillis(coverFrameMs)
                }
            }
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = "Cover",
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
    )
}

/**
 * The exported video in the preview box (canvas aspect ratio, height-capped like the
 * cover), with a Play/Pause button in its centre. The cover shows until playback first
 * starts; tapping anywhere on the preview toggles play/pause, and when the video ends
 * it rewinds and shows Play again.
 */
@Composable
private fun ExportPreviewPlayer(
    videoUri: String,
    coverUri: String?,
    coverIsVideo: Boolean = false,
    coverFrameMs: Long = 0L,
    canvasRatio: Float,
    maxHeight: Dp
) {
    val context = LocalContext.current
    val player = remember(videoUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(videoUri)))
            prepare()
            playWhenReady = false
        }
    }
    var isPlaying by remember(videoUri) { mutableStateOf(false) }
    var hasStarted by remember(videoUri) { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) hasStarted = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                    player.pause()
                    isPlaying = false
                    hasStarted = false
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    val togglePlayPause = {
        if (player.isPlaying) player.pause() else player.play()
    }
    val ratio = if (canvasRatio > 0f) canvasRatio else 16f / 9f
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val coverWidth = minOf(maxWidth, maxHeight * ratio)
        val coverHeight = coverWidth / ratio
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(coverWidth)
                .height(coverHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(StudioPanelElevated)
                .clickable(onClick = togglePlayPause)
                .testTag("export_preview_player"),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (!hasStarted && coverUri != null) {
                CoverImage(coverUri, coverIsVideo, coverFrameMs)
            }
            // Play/Pause in the centre of the preview.
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = togglePlayPause)
                    .testTag("export_play_pause_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(38.dp)
                )
            }
        }
    }
}

/**
 * The cover, sized by the canvas: the box has exactly the canvas's aspect ratio (a 16:9
 * canvas gets a wide cover, a 9:16 canvas a tall one, centred and height-capped so the
 * options stay on screen), and the picture fills it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExportCover(
    coverUri: String?,
    coverIsVideo: Boolean = false,
    coverFrameMs: Long = 0L,
    canvasRatio: Float,
    maxHeight: Dp,
    progress: Int? = null,
    showChangeIcon: Boolean = false,
    /** Long-press cover analysis is running: frames flip like a video. */
    isAnalysing: Boolean = false,
    /** The frame being analysed right now. */
    analysingFrame: android.graphics.Bitmap? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null
) {
    val haptics = LocalHapticFeedback.current
    val ratio = if (canvasRatio > 0f) canvasRatio else 16f / 9f
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val coverWidth = minOf(maxWidth, maxHeight * ratio)
        val coverHeight = coverWidth / ratio
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(coverWidth)
                .height(coverHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(StudioPanelElevated)
                .then(
                    if (onClick != null || onLongClick != null) {
                        Modifier.combinedClickable(
                            onClick = { onClick?.invoke() },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onLongClick?.invoke()
                            }
                        )
                    } else Modifier
                )
                .testTag("export_cover"),
            contentAlignment = Alignment.Center
        ) {
            if (isAnalysing && analysingFrame != null) {
                // The frames being analysed, changing as fast as analysis runs.
                Image(
                    bitmap = analysingFrame.asImageBitmap(),
                    contentDescription = "Analysing cover",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize().testTag("cover_analysing_frame")
                )
            } else if (coverUri != null) {
                CoverImage(coverUri, coverIsVideo, coverFrameMs)
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        tint = StudioTextSecondary,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Cover", color = StudioTextSecondary, fontSize = 14.sp)
                }
            }

            when {
                progress != null -> {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            progress = { (progress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.size(112.dp),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.35f),
                            strokeWidth = 7.dp
                        )
                        Text(
                            "$progress%",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                isAnalysing -> {
                    Text(
                        "Analysing…",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                showChangeIcon && coverUri != null -> {
                    Icon(
                        Icons.Rounded.AddPhotoAlternate,
                        contentDescription = "Change cover",
                        tint = Color.White,
                        modifier = Modifier.size(46.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportOptionChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) ExportSelectedBg else Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (selected) CyanPrimary.copy(alpha = 0.35f) else ExportChipBorder
        ),
        modifier = Modifier.testTag(testTag)
    ) {
        Text(
            label,
            color = if (selected) CyanPrimary else ExportChipText,
            fontSize = 13.sp,
            maxLines = 1,
            softWrap = false,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        )
    }
}

private enum class ShareKind { GENERIC, WHATSAPP, FACEBOOK, YOUTUBE, X, TIKTOK }

private data class ShareTarget(
    val label: String,
    val kind: ShareKind,
    val packages: List<String> = emptyList()
)

private val shareTargets = listOf(
    ShareTarget("Share", ShareKind.GENERIC),
    ShareTarget("WhatsApp", ShareKind.WHATSAPP, listOf("com.whatsapp", "com.whatsapp.w4b")),
    ShareTarget("Facebook", ShareKind.FACEBOOK, listOf("com.facebook.katana")),
    ShareTarget("YouTube", ShareKind.YOUTUBE, listOf("com.google.android.youtube")),
    ShareTarget("X/Twitter", ShareKind.X, listOf("com.twitter.android")),
    ShareTarget("TikTok", ShareKind.TIKTOK, listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"))
)

/** The share row from the reference: Share, WhatsApp, Facebook, YouTube, X/Twitter, TikTok. */
@Composable
private fun ExportShareRow(exportedUri: String?, enabled: Boolean) {
    val context = LocalContext.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val circleSize = minOf(54.dp, maxWidth / shareTargets.size - 4.dp)
        Row(
            modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
        shareTargets.forEach { target ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = enabled && exportedUri != null) {
                        exportedUri?.let { shareExport(context, Uri.parse(it), target) }
                    }
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(circleSize)
                        .clip(CircleShape)
                        .background(ExportShareCircle)
                        .border(1.dp, ExportShareBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    ShareGlyph(target.kind)
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    target.label,
                    color = Color(0xFFC9CED6),
                    fontSize = 11.sp,
                    maxLines = 1,
                    textAlign = TextAlign.Center
                )
            }
        }
        }
    }
}

@Composable
private fun ShareGlyph(kind: ShareKind) {
    when (kind) {
        ShareKind.GENERIC -> Icon(
            Icons.Rounded.Share,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(26.dp)
        )
        ShareKind.WHATSAPP -> Box(
            modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF25D366)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Call,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(19.dp)
            )
        }
        ShareKind.FACEBOOK -> Box(
            modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF1877F2)),
            contentAlignment = Alignment.Center
        ) {
            Text("f", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        ShareKind.YOUTUBE -> Box(
            modifier = Modifier
                .width(36.dp)
                .height(26.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFFFF0000)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        ShareKind.X -> Text("X", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        ShareKind.TIKTOK -> Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color(0xFF25F4EE),
                modifier = Modifier.size(26.dp).offset(x = (-2).dp)
            )
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color(0xFFFE2C55),
                modifier = Modifier.size(26.dp).offset(x = 2.dp)
            )
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

/** Shares the exported MP4 to one target; a missing app is reported, never silently rerouted. */
private fun shareExport(context: Context, uri: Uri, target: ShareTarget) {
    fun sendIntent(): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("video", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    if (target.packages.isEmpty()) {
        runCatching {
            context.startActivity(Intent.createChooser(sendIntent(), "Share Video"))
        }
        return
    }
    for (pkg in target.packages) {
        val sent = runCatching {
            context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(sendIntent().setPackage(pkg))
        }.isSuccess
        if (sent) return
    }
    Toast.makeText(context, "${target.label} is not installed", Toast.LENGTH_SHORT).show()
}
