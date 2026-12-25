@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.*

/** Picture used for the live previews in the option tiles: the selected clip / overlay itself. */
data class PreviewSource(val uri: String, val isVideo: Boolean)

/**
 * Layout of every effect gallery (Effects, Visualizer, Filters, Animation, Transition):
 * 3 columns of 4:5 (width:height) preview tiles.
 */
const val GALLERY_COLUMNS = 3
const val GALLERY_TILE_ASPECT_RATIO = 4f / 5f

/**
 * Time fed to a gallery tile's animated preview. Quantised to ~30fps (a tile preview
 * does not need 60fps, and halving the redraws leaves the GPU free for scrolling), and
 * frozen at [lastTimeMs] while the gallery is scrolling, so no tile redraws compete with
 * the scroll itself. The animation resumes from the loop position when scrolling stops.
 */
fun galleryTileTimeMs(loopTimeMs: Long, scrolling: Boolean, lastTimeMs: Long): Long =
    if (scrolling) lastTimeMs else loopTimeMs / 33L * 33L

/**
 * Delay before a gallery tile's live shader preview switches on, staggered a few
 * tiles per frame so opening a gallery does not compile every visible shader in
 * one frame. This is VISUAL ONLY: the tile shows its fixed picture meanwhile and
 * is clickable from the first frame — no tap is ever blocked or dropped by a
 * timer anywhere in the gallery entry path.
 */
fun galleryPreviewStaggerMs(index: Int): Long = 80L + (index.coerceAtLeast(0) % 15) * 28L

// Lazy so merely loading this file's class (e.g. from a unit test of the constants
// above) does not build a Compose brush.
private val PreviewGradient by lazy(LazyThreadSafetyMode.NONE) {
    Brush.verticalGradient(listOf(Color(0xFF6FA8DC), Color(0xFFE8A87C)))
}

@Composable
fun PreviewImage(source: PreviewSource?, modifier: Modifier = Modifier, colorFilter: ColorFilter? = null) {
    Box(modifier.background(PreviewGradient)) {
        if (source != null) {
            val context = LocalContext.current
            val src = source
            // Remembered: a fresh ImageRequest on every recomposition made Coil restart the
            // load check (for a video source, a frame decode) in every tile, every frame the
            // animated preview recomposed. The request only changes with the source itself.
            val request = remember(src.uri, src.isVideo) {
                val builder = coil.request.ImageRequest.Builder(context).data(src.uri).size(240)
                if (src.isVideo) builder.decoderFactory(coil.decode.VideoFrameDecoder.Factory())
                builder.build()
            }
            AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = colorFilter)
        }
    }
}

/**
 * The fixed pictures every item in the effect galleries is previewed on
 * (`res/drawable-nodpi/img_effect_preview.jpg`, 480x600 = 4:5; replace that file to
 * change the picture). The Transition gallery also uses a second, different fixed
 * picture (`img_effect_preview_next.jpg`) as the incoming clip, so a transition between
 * two identical pictures is still visible. Each picture is decoded once per process and
 * shared by every tile: no per-tile Coil load, no video-frame decode of the selected
 * clip, and the same bitmap/texture is reused while scrolling. They live in
 * drawable-nodpi so Android never density-upscales the decode.
 */
private object GalleryPreviewPictures {
    @Volatile private var bitmap: ImageBitmap? = null
    @Volatile private var nextBitmap: ImageBitmap? = null

    /** The already-decoded picture, or null: never decodes. Safe in composition. */
    fun peek(next: Boolean): ImageBitmap? = if (next) nextBitmap else bitmap

    fun get(context: android.content.Context, next: Boolean): ImageBitmap? {
        val cached = if (next) nextBitmap else bitmap
        return cached ?: synchronized(this) {
            val again = if (next) nextBitmap else bitmap
            again ?: android.graphics.BitmapFactory.decodeResource(
                context.resources,
                if (next) R.drawable.img_effect_preview_next else R.drawable.img_effect_preview
            )?.asImageBitmap().also {
                if (next) nextBitmap = it else bitmap = it
            }
        }
    }
}

/** Decodes both fixed gallery pictures now (call off the main thread, e.g. when the editor opens). */
fun prewarmGalleryPreviewPictures(context: android.content.Context) {
    GalleryPreviewPictures.get(context, false)
    GalleryPreviewPictures.get(context, true)
}

/**
 * The fixed gallery preview picture ([next] = the Transition gallery's incoming
 * picture). Never decodes in composition: the first gallery opened used to pay
 * a synchronous JPEG decode on the main thread before it could appear. Tiles
 * show their gradient for the moment until the decoded picture lands (the
 * editor prewarms it, so normally it is already there).
 */
@Composable
fun rememberGalleryPreviewBitmap(next: Boolean = false): ImageBitmap? {
    val context = LocalContext.current
    val state = produceState<ImageBitmap?>(GalleryPreviewPictures.peek(next), next) {
        if (value == null) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                GalleryPreviewPictures.get(context, next)
            }
        }
    }
    return state.value
}

/** The fixed gallery preview picture, filling its tile (the tile itself is 4:5, like the picture). */
@Composable
fun GalleryPreviewImage(
    bitmap: ImageBitmap?,
    modifier: Modifier = Modifier,
    colorFilter: ColorFilter? = null
) {
    if (bitmap != null) {
        Image(bitmap, null, modifier, contentScale = ContentScale.Crop, colorFilter = colorFilter)
    } else {
        Box(modifier.background(PreviewGradient))
    }
}

/** 0..1 loop that drives every animated tile. */
@Composable
fun previewLoop(): State<Float> = rememberInfiniteTransition(label = "preview")
    .animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "t")

/**
 * Corner label of a gallery tile ("Free" / "Uploaded"): small and thin, at 50% opacity
 * (the whole label, background and text together), so it never covers the preview.
 * Every gallery uses this one label, so they all look the same.
 */
@Composable
fun BoxScope.GalleryBadge(text: String) {
    Text(
        text, color = Color.Black, fontSize = 7.sp, fontWeight = FontWeight.Light,
        lineHeight = 9.sp, maxLines = 1,
        modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).alpha(0.5f)
            .clip(RoundedCornerShape(3.dp)).background(CyanPrimary)
            .padding(horizontal = 3.dp, vertical = 1.dp)
    )
}

/**
 * Search bar + confirm, category tabs, grid of previewed options ([GALLERY_COLUMNS]
 * columns of [GALLERY_TILE_ASPECT_RATIO] tiles in every effect gallery). The preview
 * lambda also receives the tile animation clock as a [State]: tiles must read it inside
 * their graphics layer / draw phase, never in composition, so the ticking clock
 * recomposes nothing. The clock is quantised to ~30fps and freezes while the grid is
 * scrolling (see [galleryTileTimeMs]).
 *
 * With [autoHideSearchBar] (Effects / Visualizer / Filters galleries) only the search &
 * category navigation bar slides up and hides while the grid is scrolled down, giving the
 * options more height; scrolling back up — or reaching the top — brings it back. The
 * effect category tab bar never scrolls away: it stays pinned at the top so the category
 * can be changed at any time.
 *
 * There is deliberately NO timed click-blocking here: tiles, Check, Upload, tabs and
 * search are clickable from the very first frame the panel is on screen. Entry is kept
 * instant by prewarming/async loading (see VisualizerPanel), never by swallowing taps.
 */
@Composable
fun <T> OptionGridPanel(
    searchHint: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    categories: List<Pair<String, (T) -> Boolean>>,
    onSelect: (T) -> Unit,
    onConfirm: () -> Unit,
    enabled: (T) -> Boolean = { true },
    footer: @Composable ColumnScope.() -> Unit = {},
    /** Long press on a tile (used to save it). */
    onLongPress: ((T) -> Unit)? = null,
    /** Corner badge of a tile; null = the usual "Free" tag. */
    badge: (@Composable BoxScope.(T) -> Unit)? = null,
    /** Shown instead of the grid when the current tab has nothing (e.g. an empty Saved tab). */
    emptyText: String = "",
    /** Extra action in the header row, left of Confirm (the panels' Upload File button). */
    headerAction: @Composable () -> Unit = {},
    /** Hide only the search bar while scrolling down the grid; show it scrolling up. The category tab bar stays pinned. */
    autoHideSearchBar: Boolean = false,
    /** Grid columns. */
    columns: Int = GALLERY_COLUMNS,
    /** Preview tile width:height. */
    tileAspectRatio: Float = GALLERY_TILE_ASPECT_RATIO,
    /**
     * Stable identity of an option. Without it the grid identifies tiles by position, so a
     * tile entering while scrolling inherits the previous option's remembered state and its
     * preview has to be rebuilt from scratch in that slot.
     */
    itemKey: ((T) -> Any)? = null,
    /**
     * Order of the tiles shown for one category tab (tab name, its tiles) -> tiles in
     * display order. Default: the order of [options], as before. The Effect gallery uses
     * it for its Trending tab only; every other tab keeps the usual order.
     */
    orderShown: (String, List<T>) -> List<T> = { _, items -> items },
    preview: @Composable (T, State<Long>) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var query by remember { mutableStateOf("") }
    // "Saved" always comes first in the row; the panel still opens on the first normal tab.
    // Remembered, as is the filtered list below: this panel recomposes when the search bar
    // hides/shows mid-scroll, and re-filtering then would hand the grid a brand-new list
    // (and recompose every visible tile) in the middle of the scroll.
    val cats = remember(categories) { categories.sortedBy { if (it.first == "Saved") 0 else 1 } }
    var tab by remember { mutableIntStateOf(cats.indexOfFirst { it.first != "Saved" }.coerceAtLeast(0)) }
    // Not a remember key below: a fresh lambda identity on recomposition must not hand
    // the grid a brand-new list mid-scroll (see the note on [cats]).
    val orderShownNow = rememberUpdatedState(orderShown)
    val shown = remember(options, query, tab, cats) {
        val filtered = options.filter {
            if (query.isBlank()) cats[tab].second(it) else label(it).contains(query.trim(), ignoreCase = true)
        }
        if (query.isBlank()) orderShownNow.value(cats[tab].first, filtered) else filtered
    }
    // Auto-hiding search bar: watch the grid's scroll direction. A small accumulated
    // distance (not every pixel) flips it, so a slow drag or a jitter never flickers it.
    val gridState = rememberLazyGridState()
    // The tile animation clock, owned here so every gallery gets the same behaviour:
    // quantised to ~30fps, frozen while scrolling, and only ever read by tiles inside
    // their graphics layer / draw phase. Neither the clock nor the scrolling flag is
    // read in this composition, so ticking/scrolling recomposes nothing here.
    // snapshotFlow for the scrolling flag for the same reason: a state read in
    // composition would recompose the panel in the middle of a scroll.
    val timeState = previewLoop()
    var gridScrolling by remember { mutableStateOf(false) }
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.isScrollInProgress }.collect { gridScrolling = it }
    }
    val tileTimeMs: State<Long> = remember {
        var lastMs = 0L
        derivedStateOf {
            galleryTileTimeMs((timeState.value * 1600f).toLong(), gridScrolling, lastMs)
                .also { lastMs = it }
        }
    }
    var searchBarVisible by remember { mutableStateOf(true) }
    var searchFocused by remember { mutableStateOf(false) }
    val searchBarShown = !autoHideSearchBar || searchBarVisible || searchFocused
    val hideSearchBarConnection = remember {
        object : NestedScrollConnection {
            private var accumulated = 0f
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (autoHideSearchBar && available.y != 0f) {
                    // Direction change starts a fresh measurement.
                    if ((available.y < 0f) != (accumulated < 0f)) accumulated = 0f
                    accumulated += available.y
                    when {
                        // Scrolling down through the options: the search bar slides
                        // away. Only when the grid really can scroll further, so a
                        // short list never loses it to a drag that goes nowhere.
                        accumulated < -48f && gridState.canScrollForward -> {
                            searchBarVisible = false; accumulated = 0f
                        }
                        // Scrolling back up: the search bar returns.
                        accumulated > 48f -> { searchBarVisible = true; accumulated = 0f }
                    }
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (autoHideSearchBar) {
                    if (available.y < -400f && gridState.canScrollForward) searchBarVisible = false
                    else if (available.y > 400f) searchBarVisible = true
                }
                return Velocity.Zero
            }
        }
    }
    // Back at the very top the search bar is always there, whatever the last direction was.
    val atTop by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
        }
    }
    LaunchedEffect(atTop) { if (atTop) searchBarVisible = true }
    // In the layout below the canvas, never over it: the grid takes the space left
    // and the settings footer scrolls inside its own capped area.
    Box(Modifier.fillMaxSize()) {
    Surface(color = Color(0xFF242424), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
            // Search & category navigation bar: it alone slides up out of the way while
            // scrolling down (see hideSearchBarConnection), and the grid below takes the
            // freed height so more options are visible at once.
            AnimatedVisibility(
                visible = searchBarShown,
                enter = expandVertically(animationSpec = tween(220)) + fadeIn(animationSpec = tween(220)),
                exit = shrinkVertically(animationSpec = tween(220)) + fadeOut(animationSpec = tween(180))
            ) {
            Column(Modifier.testTag("gallery_search_bar")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF353535))
                    .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, null, tint = Color.Gray, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(searchHint, color = Color.Gray, fontSize = 13.sp)
                        BasicTextField(query, { query = it }, singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                            cursorBrush = SolidColor(CyanPrimary),
                            modifier = Modifier.fillMaxWidth().onFocusChanged { searchFocused = it.isFocused })
                    }
                }
                headerAction()
                IconButton(onConfirm, Modifier.testTag("panel_confirm_button")) {
                    Icon(Icons.Rounded.Check, "Confirm", tint = Color.White)
                }
            }
            }
            }
            // Effect category tab bar: pinned at the top, never scrolls away, so the
            // category can be changed even while the search bar above is hidden.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                items(cats.indices.toList()) { i ->
                    Column(Modifier.clickable { tab = i; query = "" }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(cats[i].first, color = if (i == tab) Color.White else Color.Gray, fontSize = 14.sp)
                        Spacer(Modifier.height(5.dp))
                        Box(Modifier.size(28.dp, 2.dp).background(if (i == tab) CyanPrimary else Color.Transparent))
                    }
                }
            }
            HorizontalDivider(color = Color(0xFF3A3A3A))
            LazyVerticalGrid(GridCells.Fixed(columns),
                Modifier.weight(1f, fill = false).heightIn(min = 96.dp).nestedScroll(hideSearchBarConnection),
                state = gridState,
                contentPadding = PaddingValues(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shown.isEmpty() && emptyText.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            Text(emptyText, color = Color.Gray, fontSize = 13.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
                items(
                    shown,
                    key = itemKey?.let { keyOf -> { item: T -> keyOf(item) } },
                    contentType = { "option" }
                ) { item ->
                    val on = enabled(item)
                    Column(Modifier.combinedClickable(
                            enabled = on,
                            onClick = { onSelect(item) },
                            onLongClick = onLongPress?.let { lp -> {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress); lp(item)
                            } }
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(tileAspectRatio).clip(RoundedCornerShape(8.dp))
                            .border(2.dp, if (item == selected) CyanPrimary else Color.Transparent, RoundedCornerShape(8.dp))) {
                            Box(Modifier.fillMaxSize().clipToBounds()) { preview(item, tileTimeMs) }
                            if (badge != null) badge(item) else GalleryBadge("Free")
                        }
                        Text(label(item), color = if (on) Color.LightGray else Color.DarkGray, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().heightIn(max = 132.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                footer()
            }
        }
    }
    }
}

/** Looping demo of an entrance animation, used by the transition and animation tiles. */
fun GraphicsLayerScope.demoMotion(name: String, p: Float) {
    val left = 1f - p
    when (name) {
        "FADE" -> alpha = p
        "SLIDE_LEFT" -> translationX = size.width * left
        "SLIDE_RIGHT" -> translationX = -size.width * left
        "SLIDE_UP" -> translationY = size.height * left
        "SLIDE_DOWN" -> translationY = -size.height * left
        "ZOOM_IN" -> { scaleX = 0.3f + 0.7f * p; scaleY = scaleX; alpha = p }
        "ZOOM_OUT" -> { scaleX = 1.7f - 0.7f * p; scaleY = scaleX; alpha = p }
        "SPIN" -> { rotationZ = 360f * left; scaleX = p; scaleY = p }
        "BOUNCE" -> translationY = -size.height * left * kotlin.math.abs(kotlin.math.cos(p * 9.4f))
        // Bar Reveal: the tile picture expands from the left like the bar
        // (the real staging happens inside the text renderer).
        // Typewriter: the tile picture is revealed left to right, letter by letter.
        "TYPEWRITER" -> {
            transformOrigin = TransformOrigin(0f, 0.5f)
            scaleX = p.coerceAtLeast(0.001f)
        }
        "BAR_REVEAL" -> {
            transformOrigin = TransformOrigin(0f, 0.5f)
            scaleX = com.example.model.CinematicBarReveal.stateAtProgress(p).barWidthFraction
                .coerceAtLeast(0.001f)
        }
    }
}
