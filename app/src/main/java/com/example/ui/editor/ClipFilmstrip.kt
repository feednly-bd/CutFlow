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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import com.example.model.PreviewFrameGrid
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
 * Display only: this composable NEVER generates frames. Frames are generated once per source
 * when the clip is added (see FilmstripCache.ensure) on the canonical source-time grid; here
 * each tile only looks up the stored frame for its centre source time. Scrolling, zooming,
 * splitting and trimming therefore only re-slice stored frames - no decoder work, no
 * regeneration, no placeholder flash for frames that already exist.
 */
/** Horizontal window (in root pixels) in which the timeline is visible. Plain fields: no recomposition on scroll. */
class TimelineViewport {
    var left: Float = 0f
    var right: Float = Float.MAX_VALUE
}

/** Provided by the timeline so every filmstrip only builds the tiles that are on screen. */
val LocalTimelineViewport = compositionLocalOf<TimelineViewport?> { null }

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
    /** Media's own width / height (0 = unknown, the first stored frame decides). */
    sourceRatio: Float,
    /** Stored still used for images and while frames are still generating. */
    stillUri: String?,
    modifier: Modifier = Modifier,
    /** Original source the frames belong to (the proxy in [sourceUri] is only a decode file). */
    cacheUri: String = sourceUri,
    /** Full source duration: part of the frame set's identity. */
    sourceDurationMs: Long = 0L
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val viewport = LocalTimelineViewport.current
    BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds().background(Color(0xFF1B1F27))) {
        val heightDp = maxHeight
        val widthDp = maxWidth

        // Stored frames by canonical grid time: keyed by SOURCE time, so a trim/split/speed
        // change can never leave a stale picture on a tile - each tile asks for its own time.
        val frames = remember(cacheUri, sourceDurationMs) { mutableStateMapOf<Long, ImageBitmap>() }
        // Start from the ratio the cache already learned for this source, so a remounted strip
        // (split's second half, an overlay whose model ratio is unknown) sizes tiles correctly
        // on its first frame instead of 16:9-then-shift.
        var decodedRatio by remember(cacheUri, sourceDurationMs) {
            mutableStateOf(FilmstripCache.ratioFor(cacheUri, sourceDurationMs).takeIf { it > 0f })
        }
        val ratio = sourceRatio.takeIf { it > 0f } ?: decodedRatio ?: (16f / 9f)
        val tileW = (heightDp * ratio).coerceAtLeast(12.dp)
        // The tile grid is anchored to the SOURCE media (tile k always shows the middle of source time
        // [k, k+1] x tileSrcMs), not to the clip's own start. So after a Split / Trim both clips keep exactly the
        // frames they had before: same tiles, same pictures, only the first tile may be cut at the clip edge.
        // Reversed / looping strips keep the old clip-start grid.
        val anchored = !reversed && loopMs == 0L
        // Quantized like the preview's playback rate: a Speed drag then re-maps the strip in
        // 0.05x steps instead of rebuilding it on every slider tick.
        val speedQ = (kotlin.math.round(speed.coerceIn(0.25f, 4f) * 20f) / 20f).coerceIn(0.25f, 4f)
        val tileSrcF = (tileW.value / pxPerSec * 1000f * speedQ).coerceAtLeast(1f)
        val firstTile = if (anchored) PreviewFrameGrid.firstTileIndex(trimStartMs, tileSrcF) else 0
        val leadFrac = if (anchored) PreviewFrameGrid.leadFraction(trimStartMs, tileSrcF) else 0f
        val leadDp = tileW * leadFrac
        // No tile cap: a long clip needs a tile for its whole length. Only the visible ones are ever built.
        val tileCount = ceil((widthDp.value + leadDp.value) / tileW.value).toInt().coerceAtLeast(1)
        val tileMs = (tileW.value / pxPerSec * 1000f).toLong().coerceAtLeast(1L)
        val tilePx = with(density) { tileW.toPx() }.coerceAtLeast(1f)
        val leadPx = with(density) { leadDp.toPx() }

        // Strip's left edge in root pixels, learned at layout. The visible-tile window is DERIVED
        // from it during composition (below), never stored keyed by tileCount: a split/trim/zoom
        // changes tileCount, and the old stored window reset to 0..15 for one frame - tiles
        // vanishing/shifting on split. Derived, the window is correct on the very first frame
        // after any change. NaN = not laid out yet (first mount: show from the start).
        var stripLeftPx by remember { mutableStateOf(Float.NaN) }
        // Last window the layout callback reported; scrolling within one tile must not recompose.
        val reportedWindow = remember { arrayOfNulls<IntRange>(1) }
        val visible: IntRange = run {
            val left = stripLeftPx
            if (left.isNaN() || viewport == null) 0..(minOf(tileCount, 16) - 1)
            else {
                val lo = (floor((viewport.left - left + leadPx) / tilePx).toInt() - 2).coerceAtLeast(0)
                val hi = (ceil((viewport.right - left + leadPx) / tilePx).toInt() + 2)
                    .coerceAtMost(tileCount - 1)
                if (hi < lo) lo..lo else lo..hi
            }
        }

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

        // Canonical grid time shown by every tile: the tile centre's source time (mapped through
        // speed / trim / reverse / loop) snapped to the fixed source grid. Zoom and speed only
        // change WHICH stored frame a tile asks for, never what gets generated.
        val gridTimes = remember(trimStartMs, trimEndMs, speedQ, reversed, loopMs, tileMs, tileCount, firstTile, tileSrcF) {
            List(tileCount) { i ->
                val centreMs = if (anchored) {
                    PreviewFrameGrid.tileCentreSourceMs(firstTile + i, tileSrcF)
                } else {
                    var local = i * tileMs + tileMs / 2
                    if (loopMs > 0L) local %= loopMs
                    val into = (local * speedQ).toLong()
                    if (reversed) (trimEndMs - into).coerceIn(trimStartMs, trimEndMs)
                    else (trimStartMs + into).coerceIn(trimStartMs, trimEndMs)
                }
                PreviewFrameGrid.gridTimeFor(centreMs)
            }
        }

        // Refresh as this source's frames land during its one generation pass.
        val revisions by FilmstripCache.revisions.collectAsState()
        val identity = remember(cacheUri, sourceDurationMs) {
            FilmstripCache.identity(cacheUri, sourceDurationMs)
        }
        val revision = revisions[identity] ?: 0

        // Read stored frames for the visible tiles: memory first, then the stored JPEG.
        // No video decoding here - scrolling can never start frame generation.
        LaunchedEffect(cacheUri, sourceDurationMs, gridTimes, visible, revision) {
            for (i in visible) {
                if (i !in gridTimes.indices) continue
                val gridMs = gridTimes[i]
                if (frames.containsKey(gridMs)) continue
                val bmp = FilmstripCache.peek(cacheUri, sourceDurationMs, gridMs)
                    ?: FilmstripCache.loadStored(context, cacheUri, sourceDurationMs, gridMs)
                if (bmp != null) {
                    frames[gridMs] = bmp.asImageBitmap()
                    if (decodedRatio == null) {
                        decodedRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                    }
                }
            }
        }

        Box(
            Modifier.fillMaxSize().onGloballyPositioned { c ->
                val vp = viewport ?: return@onGloballyPositioned
                val left = c.positionInRoot().x
                val lo = (floor((vp.left - left + leadPx) / tilePx).toInt() - 2).coerceAtLeast(0)
                val hi = (ceil((vp.right - left + leadPx) / tilePx).toInt() + 2).coerceAtMost(tileCount - 1)
                val window = if (hi < lo) lo..lo else lo..hi
                // Only a whole-tile window change (or first layout) recomposes the strip.
                if (window != reportedWindow[0]) {
                    reportedWindow[0] = window
                    stripLeftPx = left
                }
            }
        ) {
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).offset(x = tileW * visible.first - leadDp)) {
                for (i in visible) {
                    val frame = gridTimes.getOrNull(i)?.let { gridMs ->
                        frames[gridMs] ?: (FilmstripCache.peek(cacheUri, sourceDurationMs, gridMs)
                            // Still generating: show the nearest quick picture meanwhile. (Reading
                            // revision here redraws the tiles as pictures arrive.)
                            ?: FilmstripCache.preview(cacheUri, sourceDurationMs, gridMs)
                                .takeIf { revision >= 0 })
                            ?.asImageBitmap()
                    }
                    if (frame != null) {
                        Image(
                            bitmap = frame,
                            contentDescription = null,
                            contentScale = ContentScale.Crop, // frame already has the media's ratio: nothing is cut or stretched
                            modifier = Modifier.width(tileW).height(heightDp)
                        )
                    } else if (stillUri != null) {
                        AsyncImage(
                            model = stillUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(tileW).height(heightDp)
                        )
                    } else {
                        // Frame not generated yet and no still picture: plain strip background
                        // (never an async decode that pops in). Only during initial generation.
                        Box(Modifier.width(tileW).height(heightDp))
                    }
                }
            }
        }
    }
}
