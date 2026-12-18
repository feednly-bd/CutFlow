package com.example.ui.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.media.FilmstripCache
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Aspect-ratio-aware thumbnail strip shared by the main track and the overlay tracks.
 *
 *  - A tile is always as tall as the strip and exactly as wide as the media's own aspect ratio says
 *    (16:9 -> wide tiles, 9:16 -> narrow tiles, 1:1 -> square). The tile size never depends on the clip width.
 *  - Tiles run back to back over the whole clip; the tile count only follows the clip's real boundaries
 *    ([pxPerSec] x duration), and the last tile is simply clipped at the clip edge.
 *  - Each tile shows the frame at its own spot in the SOURCE media, honouring trim, speed, reverse and loops.
 *
 * This composable only reads the timeline's time-to-pixel scale. It has no access to the preview's scale, crop or
 * zoom, so timeline zoom and clip resizing can never touch the preview.
 */
/** Horizontal window (in root pixels) in which the timeline is visible. Plain fields: no recomposition on scroll. */
class TimelineViewport {
    var left: Float = 0f
    var right: Float = Float.MAX_VALUE
}

/** Provided by the timeline so every filmstrip only builds / decodes the tiles that are on screen. */
val LocalTimelineViewport = compositionLocalOf<TimelineViewport?> { null }

/** True while the preview plays: thumbnail extraction waits, so it never competes with playback for the decoders. */
val LocalThumbnailsPaused = compositionLocalOf<State<Boolean>?> { null }

@Composable
fun ClipFilmstrip(
    sourceUri: String,
    isVideo: Boolean,
    trimStartMs: Long,
    trimEndMs: Long,
    speed: Float,
    reversed: Boolean,
    /** Length of one copy of the media on the timeline; local time wraps at it (0 = no looping). */
    loopMs: Long,
    pxPerSec: Float,
    /** Media's own width / height (0 = unknown, the first decoded frame decides). */
    sourceRatio: Float,
    /** Stored still used for images and while frames are still loading. */
    stillUri: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val viewport = LocalTimelineViewport.current
    val paused = LocalThumbnailsPaused.current
    BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds().background(Color(0xFF1B1F27))) {
        val heightDp = maxHeight
        val widthDp = maxWidth
        val heightPx = with(density) { heightDp.toPx() }.toInt().coerceAtLeast(8)

        // Frames live in a state map: one decoded frame recomposes ONE tile, not the whole strip.
        val frames = remember(sourceUri, heightPx) { mutableStateMapOf<Int, ImageBitmap>() }
        var decodedRatio by remember(sourceUri) { mutableStateOf<Float?>(null) }
        val ratio = sourceRatio.takeIf { it > 0f } ?: decodedRatio ?: (16f / 9f)
        val tileW = (heightDp * ratio).coerceAtLeast(12.dp)
        // The tile grid is anchored to the SOURCE media (tile k always shows the middle of source time
        // [k, k+1] x tileSrcMs), not to the clip's own start. So after a Split / Trim both clips keep exactly the
        // frames they had before: same tiles, same pictures (they come straight from the frame cache), only the
        // first tile may be cut at the clip edge. Reversed / looping strips keep the old clip-start grid.
        val anchored = !reversed && loopMs == 0L
        val tileSrcF = (tileW.value / pxPerSec * 1000f * speed.coerceIn(0.25f, 4f)).coerceAtLeast(1f)
        val firstTile = if (anchored) floor(trimStartMs / tileSrcF).toInt().coerceAtLeast(0) else 0
        val leadFrac = if (anchored) ((trimStartMs - firstTile * tileSrcF) / tileSrcF).coerceIn(0f, 0.999f) else 0f
        val leadDp = tileW * leadFrac
        // No tile cap: a long clip needs a tile for its whole length. Only the visible ones are ever built.
        val tileCount = ceil((widthDp.value + leadDp.value) / tileW.value).toInt().coerceAtLeast(1)
        val tileMs = (tileW.value / pxPerSec * 1000f).toLong().coerceAtLeast(1L)
        val tilePx = with(density) { tileW.toPx() }.coerceAtLeast(1f)
        val leadPx = with(density) { leadDp.toPx() }

        // Tiles currently on screen (+ a small margin). Changes only when a whole tile scrolls in or out.
        var visible by remember(tileCount, tilePx) { mutableStateOf(0..(minOf(tileCount, 16) - 1)) }

        if (!isVideo) {
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true)) {
                repeat(minOf(tileCount, 200)) {
                    AsyncImage(
                        model = stillUri ?: sourceUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(tileW).height(heightDp)
                    )
                }
            }
            return@BoxWithConstraints
        }

        // Source time shown by every tile: the middle of the tile, mapped through speed / trim / reverse / loop.
        val times = remember(trimStartMs, trimEndMs, speed, reversed, loopMs, tileMs, tileCount, firstTile, tileSrcF) {
            List(tileCount) { i ->
                if (anchored) return@List (((firstTile + i + 0.5f) * tileSrcF).toLong()).coerceAtLeast(0L)
                var local = i * tileMs + tileMs / 2
                if (loopMs > 0L) local %= loopMs
                val into = (local * speed.coerceIn(0.25f, 4f)).toLong()
                if (reversed) (trimEndMs - into).coerceIn(trimStartMs, trimEndMs)
                else (trimStartMs + into).coerceIn(trimStartMs, trimEndMs)
            }
        }

        // Layout / trim / speed changed: tile -> time mapping is different, drop the old frames.
        LaunchedEffect(times) { frames.clear() }

        LaunchedEffect(sourceUri, times, heightPx, visible) {
            val range = visible
            if (range.isEmpty()) return@LaunchedEffect
            // Instant: anything already cached.
            fun missing(): List<Int> = range.filter { i ->
                i < times.size && frames[i] == null &&
                    FilmstripCache.peek(sourceUri, times[i], heightPx)
                        ?.also { frames[i] = it.asImageBitmap(); if (decodedRatio == null) decodedRatio = it.width.toFloat() / it.height.coerceAtLeast(1) } == null
            }
            if (missing().isEmpty()) return@LaunchedEffect
            // Debounce: while the finger is scrolling this effect is cancelled and restarted, only the rest decodes.
            delay(150)
            while (true) {
                // Never decode thumbnails while the preview is playing (shared hardware decoders).
                if (paused != null) snapshotFlow { paused.value }.first { !it }
                val todo = missing()
                if (todo.isEmpty()) return@LaunchedEffect
                val center = (range.first + range.last) / 2
                val order = todo.sortedBy { abs(it - center) }
                var interrupted = false
                coroutineScope {
                    val loader = launch {
                        FilmstripCache.load(context, sourceUri, order.map { times[it] }, heightPx) { k, bmp ->
                            frames[order[k]] = bmp.asImageBitmap()
                            if (decodedRatio == null) decodedRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                        }
                    }
                    val watcher = if (paused != null) launch {
                        snapshotFlow { paused.value }.first { it }
                        interrupted = true
                        loader.cancel()
                    } else null
                    loader.join()
                    watcher?.cancel()
                }
                if (!interrupted) return@LaunchedEffect
            }
        }

        Box(
            Modifier.fillMaxSize().onGloballyPositioned { c ->
                val vp = viewport ?: return@onGloballyPositioned
                val left = c.positionInRoot().x
                val lo = (floor((vp.left - left + leadPx) / tilePx).toInt() - 2).coerceAtLeast(0)
                val hi = (ceil((vp.right - left + leadPx) / tilePx).toInt() + 2).coerceAtMost(tileCount - 1)
                val next = lo..hi
                if (next != visible) visible = next
            }
        ) {
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).offset(x = tileW * visible.first - leadDp)) {
                for (i in visible) {
                    val frame = frames[i]
                    if (frame != null) {
                        Image(
                            bitmap = frame,
                            contentDescription = null,
                            contentScale = ContentScale.Crop, // frame already has the media's ratio: nothing is cut or stretched
                            modifier = Modifier.width(tileW).height(heightDp)
                        )
                    } else {
                        AsyncImage(
                            model = stillUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(tileW).height(heightDp)
                        )
                    }
                }
            }
        }
    }
}
