package com.example.ui.editor

import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import com.example.model.CropRatio
import com.example.model.NormalizedRect

/** What the Crop page shows: the ORIGINAL media of one layer, nothing else. */
data class CropSource(
    val uri: String,
    val isVideo: Boolean,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val muted: Boolean,
    val volume: Float,
    /** Width / height of the media, 0 = unknown (then it is read from the player / image). */
    val sourceRatio: Float,
    val cropRect: NormalizedRect
)

/**
 * Crop page. It shows ONLY the original video / photo, fitted into the screen with its own
 * proportions, and the crop frame on top of it. No canvas, no background (blur / colour / image), no other
 * layers, no filters, no transform: what you see is the untouched source, so the frame always maps 1:1 to it.
 * The Main Timeline stays visible and usable here too, as in every other option: the editor
 * passes it in as [timeline] as the same Main Timeline strip as in every other option
 * (ruler + main track), shown between the media and the crop controls.
 */
@Composable
fun CropPage(
    source: CropSource,
    ratio: CropRatio,
    onRatio: (CropRatio) -> Unit,
    onUpdateCrop: (NormalizedRect) -> Unit,
    onReset: () -> Unit,
    onConfirm: () -> Unit,
    timeline: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    var playing by remember { mutableStateOf(false) }
    var measuredRatio by remember(source.uri) { mutableStateOf(0f) }

    val player = remember(source.uri, source.isVideo, source.trimStartMs, source.trimEndMs) {
        if (!source.isVideo) null else ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            val clip = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(source.trimStartMs)
                .setEndPositionMs(maxOf(source.trimEndMs, source.trimStartMs + 1L))
                .build()
            setMediaItem(MediaItem.Builder().setUri(Uri.parse(source.uri)).setClippingConfiguration(clip).build())
            volume = if (source.muted) 0f else source.volume
            prepare()
            playWhenReady = false
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) {
                    val rot = size.unappliedRotationDegrees
                    val w = size.width * (if (size.pixelWidthHeightRatio > 0f) size.pixelWidthHeightRatio else 1f)
                    val h = size.height.toFloat()
                    measuredRatio = if (rot == 90 || rot == 270) h / w else w / h
                }
            }
        }
        player?.addListener(l)
        onDispose { player?.removeListener(l); player?.release() }
    }
    LaunchedEffect(player, playing) { player?.playWhenReady = playing }

    val mediaRatio = if (source.sourceRatio > 0f) source.sourceRatio else measuredRatio

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("crop_page")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            if (mediaRatio > 0f) {
                val boxRatio = maxWidth / maxHeight
                val mediaModifier = if (mediaRatio > boxRatio) Modifier.size(maxWidth, maxWidth / mediaRatio)
                else Modifier.size(maxHeight * mediaRatio, maxHeight)
                Box(modifier = mediaModifier) {
                    if (source.isVideo && player != null) {
                        AndroidView(
                            factory = { ctx -> TextureView(ctx).also { player.setVideoTextureView(it) } },
                            onRelease = { player.clearVideoTextureView(it) },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        AsyncImage(
                            model = source.uri,
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds, // the box already has the photo's own proportions
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    FreeformCropOverlay(
                        cropRect = source.cropRect,
                        ratio = ratio,
                        onUpdateCrop = onUpdateCrop
                    )
                }
            } else if (!source.isVideo) {
                // Photo of unknown size: read its shape once, then lay out as above.
                AsyncImage(
                    model = source.uri,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    onSuccess = { s ->
                        val d = s.painter.intrinsicSize
                        if (d.width > 0f && d.height > 0f) measuredRatio = d.width / d.height
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Main Timeline, always visible and usable, as in every other option.
        timeline()

        CropPanel(
            ratio = ratio,
            isPlaying = playing,
            onRatio = onRatio,
            onReset = onReset,
            onRestart = { player?.seekTo(0L) },
            onPlayPause = { if (source.isVideo) playing = !playing },
            onConfirm = onConfirm
        )
    }
}
