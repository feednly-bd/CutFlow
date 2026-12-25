@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.ModeComment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.example.auth.AuthViewModel
import com.example.model.EditorProject
import com.example.templates.SlotPick
import com.example.templates.TemplateComment
import com.example.templates.TemplateSocialState
import com.example.templates.TemplateSummary
import com.example.templates.authorKeyOf
import com.example.templates.formatTemplateCount
import com.example.templates.localCommentDelta
import com.example.templates.mergedComments
import com.example.templates.shareCount
import com.example.templates.toggledCount
import com.example.templates.TemplatesViewModel
import com.example.ui.theme.*

/** Playback position per template id, kept for the whole app session. */
private object FeedPositions {
    val map = HashMap<String, Long>()
}

/**
 * Full-screen template feed (vertical pager, one template per page, auto-playing preview) in the
 * reference design: full-bleed preview, right action rail (author + follow, like, comment, save,
 * share, spinning disc), bottom-left author/caption/yellow "Use template" button, progress line.
 * Every element works: like/save/follow/comments are kept on this device and synced to the server
 * when signed in; no login is needed to browse or use templates.
 */
@Composable
fun TemplateFeed(
    vm: TemplatesViewModel,
    authVm: AuthViewModel,
    projects: List<EditorProject>,
    onOpenProject: (String) -> Unit,
    /** Opens a project of the creator straight on its export + "Publish as Template" step. */
    onPublishProject: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val feed by vm.feed.collectAsStateWithLifecycle()
    val auth by authVm.state.collectAsStateWithLifecycle()
    val preparing by vm.preparing.collectAsStateWithLifecycle()
    val preparingItemId by vm.preparingItemId.collectAsStateWithLifecycle()
    val social by vm.social.collectAsStateWithLifecycle()
    val follows by vm.follows.collectAsStateWithLifecycle()
    val serverComments by vm.serverComments.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var commentsFor by remember { mutableStateOf<TemplateSummary?>(null) }
    var authorFor by remember { mutableStateOf<TemplateSummary?>(null) }
    var savedOpen by remember { mutableStateOf(false) }
    val message by vm.message.collectAsStateWithLifecycle()
    val items = feed.items

    // (Re)load whenever the signed-in account changes so "your templates" are marked correctly.
    LaunchedEffect(auth.user?.id) { vm.refresh(authVm.sessionToken()) }
    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }

    // ---- "Use template": preview -> Use template -> clip picker (one slot per clip) -> template editor ----
    val prepared by vm.prepared.collectAsStateWithLifecycle()

    // Fallback when gallery access is refused: the system picker (each clip once, exactly as many as slots).
    var fallbackFor by remember { mutableStateOf<com.example.templates.PreparedTemplate?>(null) }
    val systemPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(30)
    ) { uris ->
        val pt = fallbackFor
        fallbackFor = null
        if (pt != null && uris.isNotEmpty()) {
            val need = pt.userSlots.size
            when {
                uris.size > need -> Toast.makeText(
                    context, "This template takes exactly $need clip${if (need == 1) "" else "s"}. You picked ${uris.size}.",
                    Toast.LENGTH_LONG
                ).show()
                uris.size < need -> Toast.makeText(
                    context, "Please pick all $need clip${if (need == 1) "" else "s"} for this template. You picked ${uris.size}.",
                    Toast.LENGTH_LONG
                ).show()
                else -> vm.useTemplate(
                    pt,
                    uris.map { uri ->
                        SlotPick(uri, (context.contentResolver.getType(uri) ?: "").startsWith("video"))
                    }
                ) { id -> onOpenProject(id) }
            }
        }
    }

    // ---- "Upload template": choose a project; it opens on Export -> Publish as Template, so the uploaded
    //      video is exactly the file the creator exports (the same one that lands in the gallery) ----
    var showProjectChooser by remember { mutableStateOf(false) }
    val startUpload: () -> Unit = {
        if (projects.none { !it.isTemplateLocked }) {
            Toast.makeText(context, "Create a video first.", Toast.LENGTH_SHORT).show()
        } else {
            showProjectChooser = true
        }
    }

    // ---- shared player (only the settled page shows it) ----
    // It plays through the shared on-disk media cache: a part of a video that
    // loaded once is replayed from disk, never requested again. Neighbouring
    // videos are deliberately NOT prefetched, so no extra requests are made
    // for videos the user may never watch.
    val player = remember {
        com.example.media.MediaCache.playerBuilder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            playWhenReady = true
        }
    }
    // Where each video was left, so paging back resumes instead of restarting.
    // Process-wide, so leaving the Templates tab and coming back also resumes.
    val positions = FeedPositions.map
    var playingId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { player.release() } }

    var muted by remember { mutableStateOf(false) }
    var userPaused by remember { mutableStateOf(false) }
    var appResumed by remember { mutableStateOf(true) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) appResumed = true
            if (e == Lifecycle.Event.ON_PAUSE) appResumed = false
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val pagerState = rememberPagerState(pageCount = { items.size })
    val current = items.getOrNull(pagerState.settledPage)

    LaunchedEffect(current?.id) {
        userPaused = false
        // Remember where the previous video stopped before switching away.
        playingId?.let { positions[it] = player.currentPosition.coerceAtLeast(0L) }
        playingId = current?.id
        if (current != null) {
            val resumeMs = positions[current.id] ?: 0L
            player.setMediaItem(
                com.example.media.MediaCache.mediaItem(current.videoUrl),
                resumeMs
            )
            player.prepare()
        } else {
            player.stop()
            player.clearMediaItems()
        }
    }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }
    val dialogOpen = showProjectChooser || prepared != null || commentsFor != null || authorFor != null || savedOpen
    LaunchedEffect(appResumed, userPaused, current?.id, preparing, dialogOpen) {
        player.playWhenReady = appResumed && !userPaused && !preparing && !dialogOpen && current != null
    }
    LaunchedEffect(pagerState.settledPage, items.size) {
        if (items.isNotEmpty() && pagerState.settledPage >= items.size - 3) {
            vm.loadMore(authVm.sessionToken())
        }
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {

        if (items.isEmpty()) {
            FeedPlaceholder(
                loading = feed.loading || !feed.loadedOnce,
                error = feed.error,
                onRetry = { vm.refresh(authVm.sessionToken(), force = true) },
                onUpload = startUpload
            )
        } else {
            VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val item = items.getOrNull(page) ?: return@VerticalPager
                val st = social[item.id]
                val serverList = serverComments[item.id].orEmpty()
                TemplatePage(
                    item = item,
                    isCurrent = page == pagerState.settledPage,
                    player = player,
                    userPaused = userPaused,
                    preparingThis = preparingItemId == item.id,
                    social = st,
                    following = follows[authorKeyOf(item)] ?: item.followingAuthor,
                    commentCount = item.comments + localCommentDelta(
                        serverList, st?.localComments.orEmpty(), serverComments.containsKey(item.id)
                    ),
                    onTogglePause = { userPaused = !userPaused },
                    onUse = { vm.prepare(item) },
                    onToggleLike = { vm.toggleLike(item, authVm.sessionToken()) },
                    onOpenComments = {
                        commentsFor = item
                        vm.loadComments(item)
                    },
                    onToggleSave = { vm.toggleSave(item, authVm.sessionToken()) },
                    onShare = {
                        vm.recordShare(item)
                        val text = "${item.title} by ${item.authorName.ifBlank { "creator" }} — made with CutFlow\n${item.videoUrl}"
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, item.title)
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(Intent.createChooser(send, "Share template"))
                    },
                    onToggleFollow = { vm.toggleFollow(item, authVm.sessionToken()) },
                    onOpenAuthor = { authorFor = item }
                )
            }
        }

        // Minimal top actions over the full-bleed preview: saved templates, report/delete, sound, upload.
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { savedOpen = true }) {
                Icon(Icons.Rounded.Bookmark, contentDescription = "Saved templates", tint = Color.White)
            }
            if (current != null) {
                var menuOpen by remember(current.id) { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "More", tint = Color.White)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (current.mine) {
                            DropdownMenuItem(
                                text = { Text("Delete my template", color = MaterialTheme.colorScheme.onSurface) },
                                onClick = { menuOpen = false; vm.delete(current, authVm.sessionToken()) }
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text("Report") },
                                onClick = { menuOpen = false; vm.report(current, authVm.sessionToken()) }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (items.isNotEmpty()) {
                IconButton(onClick = { muted = !muted }) {
                    Icon(
                        if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                        contentDescription = "Sound", tint = Color.White
                    )
                }
            }
            IconButton(onClick = startUpload) {
                Icon(Icons.Outlined.AddCircleOutline, contentDescription = "Upload template", tint = Color.White)
            }
        }

        // Clip picker: opens over the feed once the template (recipe) has been downloaded.
        prepared?.let { pt ->
            // the clickable box keeps touches from reaching the feed underneath
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null
                ) {}
            ) {
                TemplateClipPicker(
                    slots = pt.userSlots,
                    onClose = { vm.cancelPrepared() },
                    onNoPermission = {
                        fallbackFor = pt
                        vm.cancelPrepared()
                        systemPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    onDone = { picks -> vm.useTemplate(pt, picks) { id -> onOpenProject(id) } }
                )
            }
        }

        if (preparing) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = TemplateYellow)
                    Spacer(Modifier.height(12.dp))
                    Text("Preparing template…", color = Color.White)
                    if (preparingItemId != null) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { vm.cancelPrepare() }) {
                            Text("Cancel", color = Color.White)
                        }
                    }
                }
            }
        }
    }


    // ---- social sheets ----
    commentsFor?.let { item ->
        val st = social[item.id]
        CommentsSheet(
            item = item,
            comments = mergedComments(
                serverComments[item.id].orEmpty(),
                st?.localComments.orEmpty(),
                serverComments.containsKey(item.id)
            ),
            signedIn = auth.user != null,
            onDismiss = { commentsFor = null },
            onPost = { body ->
                vm.postComment(
                    item, body,
                    auth.user?.name?.ifBlank { auth.user?.username ?: "" } ?: auth.user?.username ?: "You",
                    authVm.sessionToken()
                )
            }
        )
    }
    authorFor?.let { item ->
        AuthorSheet(
            item = item,
            authorItems = items.filter { authorKeyOf(it) == authorKeyOf(item) },
            following = follows[authorKeyOf(item)] ?: item.followingAuthor,
            onDismiss = { authorFor = null },
            onToggleFollow = { vm.toggleFollow(item, authVm.sessionToken()) },
            onJumpTo = { target ->
                authorFor = null
                val index = items.indexOfFirst { it.id == target.id }
                if (index >= 0) scope.launch { pagerState.animateScrollToPage(index) }
            }
        )
    }
    if (savedOpen) {
        SavedSheet(
            savedItems = items.filter { (social[it.id]?.saved ?: it.savedByMe) },
            onDismiss = { savedOpen = false },
            onJumpTo = { target ->
                savedOpen = false
                val index = items.indexOfFirst { it.id == target.id }
                if (index >= 0) scope.launch { pagerState.animateScrollToPage(index) }
            }
        )
    }

    // ---- upload dialogs ----
    if (showProjectChooser) {
        AlertDialog(
            onDismissRequest = { showProjectChooser = false },
            title = { Text("Upload as template") },
            text = {
                Column {
                    Text(
                        "Choose the project to publish. It opens on Export: tap Export MP4, then Publish as Template. " +
                            "Only the complete exported MP4 is uploaded, together with data describing how it was edited " +
                            "(clips, overlays, text, effects, animations and where each one sits). Your own photos and videos are never uploaded.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(projects.filter { !it.isTemplateLocked }, key = { it.id }) { p ->
                            Text(
                                p.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showProjectChooser = false
                                        onPublishProject(p.id)
                                    }
                                    .padding(vertical = 12.dp)
                            )
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showProjectChooser = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FeedPlaceholder(
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onUpload: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        when {
            loading -> CircularProgressIndicator(color = TemplateYellow)
            error != null -> {
                Text(error, color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = TemplateYellow, contentColor = Color.White)) {
                    Text("Retry")
                }
            }
            else -> {
                Icon(Icons.Rounded.MovieFilter, null, tint = TemplateYellow, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("No templates yet", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Be the first to share one.",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onUpload, colors = ButtonDefaults.buttonColors(containerColor = TemplateYellow, contentColor = Color.White)) {
                    Text("Upload template")
                }
            }
        }
    }
}

/**
 * One full-screen template page, laid out like the reference design: full-bleed preview, right-hand
 * action rail (author avatar + follow badge, like, comment, save, share, spinning disc), bottom-left
 * author + caption + yellow "Use template" button, and a thin progress line with a yellow dot.
 * Every element is functional; counts come from the template data plus this device's own choices.
 */
@Composable
private fun TemplatePage(
    item: TemplateSummary,
    isCurrent: Boolean,
    player: ExoPlayer,
    userPaused: Boolean,
    preparingThis: Boolean,
    social: TemplateSocialState?,
    following: Boolean,
    commentCount: Int,
    onTogglePause: () -> Unit,
    onUse: () -> Unit,
    onToggleLike: () -> Unit,
    onOpenComments: () -> Unit,
    onToggleSave: () -> Unit,
    onShare: () -> Unit,
    onToggleFollow: () -> Unit,
    onOpenAuthor: () -> Unit
) {
    val liked = social?.liked ?: item.likedByMe
    val saved = social?.saved ?: item.savedByMe
    val likes = toggledCount(item.likes, item.likedByMe, social?.liked)
    val saves = toggledCount(item.saves, item.savedByMe, social?.saved)
    val shares = shareCount(item.shares, social)

    // Playback position for the progress line and the disc (only the settled page plays).
    var positionMs by remember(item.id) { mutableStateOf(0L) }
    var durationMs by remember(item.id) { mutableStateOf(item.durationMs.coerceAtLeast(0L)) }
    var playing by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(player, isCurrent, item.id) {
        if (!isCurrent) {
            positionMs = 0L
            playing = false
            return@LaunchedEffect
        }
        while (true) {
            val d = player.duration
            durationMs = if (d != C.TIME_UNSET && d > 0) d else item.durationMs.coerceAtLeast(0L)
            positionMs = player.currentPosition.coerceAtLeast(0L)
            playing = player.isPlaying
            delay(100)
        }
    }

    // Brief play/pause feedback in the centre after tapping the preview (visual only).
    var feedbackPaused by remember(item.id) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(feedbackPaused) {
        if (feedbackPaused != null) {
            delay(550)
            feedbackPaused = null
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Full-bleed preview: cover picture first, then the playing video cropped to fill.
        if (item.thumbUrl != null) {
            AsyncImage(
                model = item.thumbUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (isCurrent) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        this.player = player
                    }
                },
                update = { it.player = player },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize()
            )
        }
        // Tap the preview to pause/play. Rail and buttons are drawn after this, so they stay tappable.
        Box(
            Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                feedbackPaused = !userPaused
                onTogglePause()
            }
        )
        feedbackPaused?.let { paused ->
            Box(
                Modifier.align(Alignment.Center).size(76.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (paused) "Paused" else "Playing",
                    tint = Color.White, modifier = Modifier.size(44.dp)
                )
            }
        }

        // Soft bottom scrim so white text stays readable on bright previews.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(240.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.38f))
                    )
                )
        )

        // ---- right action rail ----
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 10.dp, bottom = 34.dp)
                .width(64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Author avatar with the yellow follow badge overlapping its bottom edge.
            Box(contentAlignment = Alignment.TopCenter) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape)
                        .border(1.5.dp, Color.White, CircleShape)
                        .background(Color.White.copy(alpha = 0.25f))
                        .clickable { onOpenAuthor() },
                    contentAlignment = Alignment.Center
                ) {
                    if (item.authorPicture.isNullOrBlank()) {
                        Icon(Icons.Rounded.PersonOutline, contentDescription = "Author", tint = Color.White)
                    } else {
                        AsyncImage(
                            model = item.authorPicture, contentDescription = "Author",
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                if (!item.mine) {
                    Box(
                        Modifier.offset(y = 40.dp).size(22.dp).clip(CircleShape)
                            .border(1.5.dp, if (following) TemplateYellow else Color.White, CircleShape)
                            .background(if (following) Color.White else TemplateYellow)
                            .clickable { onToggleFollow() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (following) Icons.Rounded.Check else Icons.Rounded.Add,
                            contentDescription = if (following) "Following" else "Follow",
                            tint = if (following) TemplateYellow else Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))

            RailAction(
                icon = Icons.Rounded.Favorite,
                description = "Like",
                count = formatTemplateCount(likes),
                tint = if (liked) TemplateYellow else Color.White,
                countColor = if (liked) TemplateYellow else Color.White,
                onClick = onToggleLike
            )
            RailAction(
                icon = Icons.Rounded.ModeComment,
                description = "Comments",
                count = formatTemplateCount(commentCount),
                tint = Color.White,
                onClick = onOpenComments
            )
            RailAction(
                icon = Icons.Rounded.Bookmark,
                description = "Save",
                count = formatTemplateCount(saves),
                tint = if (saved) TemplateYellow else Color.White,
                countColor = if (saved) TemplateYellow else Color.White,
                onClick = onToggleSave
            )
            RailAction(
                icon = Icons.Rounded.Reply,
                description = "Share",
                count = formatTemplateCount(shares),
                tint = Color.White,
                flipHorizontally = true,
                onClick = onShare
            )

            // Spinning disc (author picture), turning while the preview plays; tap = play/pause.
            var discRotation by remember(item.id) { mutableStateOf(0f) }
            LaunchedEffect(playing, isCurrent) {
                while (playing && isCurrent) {
                    delay(16)
                    discRotation = (discRotation + 1.4f) % 360f
                }
            }
            Box(
                Modifier.size(46.dp)
                    .graphicsLayer { rotationZ = discRotation }
                    .clip(CircleShape)
                    .border(2.dp, Color.White, CircleShape)
                    .background(Color.DarkGray)
                    .clickable {
                        feedbackPaused = !userPaused
                        onTogglePause()
                    },
                contentAlignment = Alignment.Center
            ) {
                val discImage = item.authorPicture?.takeIf { it.isNotBlank() } ?: item.thumbUrl
                if (discImage != null) {
                    AsyncImage(
                        model = discImage, contentDescription = "Play or pause",
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Rounded.MusicNote, contentDescription = "Play or pause",
                        tint = Color.White, modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // ---- bottom-left: author, caption, Use template ----
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 88.dp, bottom = 34.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { onOpenAuthor() }
            ) {
                Text(
                    item.authorName.ifBlank { "creator" },
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 4f))
                )
                if (item.authorVerified) {
                    Spacer(Modifier.width(5.dp))
                    Icon(
                        Icons.Rounded.Verified, contentDescription = "Verified",
                        tint = TemplateYellow, modifier = Modifier.size(18.dp)
                    )
                }
            }
            val caption = item.description.ifBlank { item.title }
            if (caption.isNotBlank()) {
                Text(
                    caption, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 4f))
                )
            }
            Spacer(Modifier.height(2.dp))
            Button(
                onClick = onUse,
                enabled = !preparingThis,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TemplateYellow, contentColor = Color.White,
                    disabledContainerColor = TemplateYellow.copy(alpha = 0.75f),
                    disabledContentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.fillMaxWidth(0.58f).height(48.dp)
            ) {
                if (preparingThis) {
                    CircularProgressIndicator(
                        color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Preparing…", fontSize = 16.sp, maxLines = 1)
                } else {
                    Text("Use template", fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }

        // ---- progress line with yellow dot; tap or drag to seek ----
        TemplateProgressLine(
            positionMs = positionMs,
            durationMs = durationMs,
            onSeek = { frac ->
                if (isCurrent && durationMs > 0) player.seekTo((frac * durationMs).toLong())
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

/** White-and-yellow scheme for this screen: white by default, this yellow for every accent/active state. */
private val TemplateYellow = Color(0xFFFFC400)

@Composable
private fun RailAction(
    icon: ImageVector,
    description: String,
    count: String,
    tint: Color,
    countColor: Color = Color.White,
    flipHorizontally: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick
        ).padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Icon(
            icon, contentDescription = description, tint = tint,
            modifier = Modifier.size(39.dp).then(
                if (flipHorizontally) Modifier.graphicsLayer { scaleX = -1f } else Modifier
            )
        )
        Spacer(Modifier.height(2.dp))
        Text(
            count, color = countColor, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 4f))
        )
    }
}

/** Thin progress line at the very bottom: translucent white track, yellow watched part and dot. */
@Composable
private fun TemplateProgressLine(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    BoxWithConstraints(
        modifier = modifier.height(22.dp).pointerInput(durationMs) {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitFirstDown()
                    fun seek(x: Float) {
                        if (size.width > 0) onSeek((x / size.width).coerceIn(0f, 1f))
                    }
                    seek(down.position.x)
                    var up = false
                    while (!up) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull()
                        if (change == null || !change.pressed) up = true
                        else {
                            seek(change.position.x)
                            change.consume()
                        }
                    }
                }
            }
        },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier.fillMaxWidth().height(1.5.dp)
                .background(Color.White.copy(alpha = 0.55f))
        )
        Box(
            Modifier.fillMaxWidth(frac).height(1.5.dp)
                .background(TemplateYellow)
        )
        Box(
            Modifier.offset(x = (maxWidth - 9.dp) * frac).size(9.dp)
                .clip(CircleShape).background(TemplateYellow)
        )
    }
}

/** Comments sheet: server comments plus this device's own; posting works signed-in or as guest. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentsSheet(
    item: TemplateSummary,
    comments: List<TemplateComment>,
    signedIn: Boolean,
    onDismiss: () -> Unit,
    onPost: (String) -> Unit
) {
    var draft by remember(item.id) { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text(
                "${formatTemplateCount(comments.size)} comments",
                fontWeight = FontWeight.Bold, fontSize = 16.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(10.dp))
            if (comments.isEmpty()) {
                Text(
                    "No comments yet. Be the first to comment.",
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    modifier = Modifier.padding(vertical = 18.dp).align(Alignment.CenterHorizontally)
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(comments, key = { it.id }) { c ->
                        Row {
                            Box(
                                Modifier.size(34.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    c.authorName.trim().firstOrNull()?.uppercase() ?: "?",
                                    fontWeight = FontWeight.Bold, fontSize = 14.sp
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(c.authorName.ifBlank { "creator" }, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(c.body, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
            if (!signedIn) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "You are browsing as a guest: your comment is kept on this device. Sign in to post it publicly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it.take(300) },
                    placeholder = { Text("Add a comment…") },
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TemplateYellow,
                        focusedLabelColor = TemplateYellow,
                        cursorColor = TemplateYellow
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    enabled = draft.isNotBlank(),
                    onClick = {
                        onPost(draft)
                        draft = ""
                    }
                ) {
                    Icon(
                        Icons.Rounded.Send, contentDescription = "Post comment",
                        tint = if (draft.isNotBlank()) TemplateYellow
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Author sheet: who made it, follow button, and their templates in this feed (tap to jump). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthorSheet(
    item: TemplateSummary,
    authorItems: List<TemplateSummary>,
    following: Boolean,
    onDismiss: () -> Unit,
    onToggleFollow: () -> Unit,
    onJumpTo: (TemplateSummary) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (item.authorPicture.isNullOrBlank()) {
                        Icon(Icons.Rounded.PersonOutline, contentDescription = null)
                    } else {
                        AsyncImage(
                            model = item.authorPicture, contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.authorName.ifBlank { "creator" },
                            fontWeight = FontWeight.Bold, fontSize = 18.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (item.authorVerified) {
                            Spacer(Modifier.width(5.dp))
                            Icon(Icons.Rounded.Verified, contentDescription = "Verified", tint = TemplateYellow, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        "${authorItems.size} template${if (authorItems.size == 1) "" else "s"} in this feed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                    )
                }
                if (!item.mine) {
                    Button(
                        onClick = onToggleFollow,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (following) MaterialTheme.colorScheme.surfaceVariant else TemplateYellow,
                            contentColor = if (following) MaterialTheme.colorScheme.onSurface else Color.White
                        )
                    ) { Text(if (following) "Following" else "Follow") }
                }
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(authorItems, key = { it.id }) { t ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onJumpTo(t) }
                            .padding(vertical = 8.dp)
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            if (t.thumbUrl != null) {
                                AsyncImage(
                                    model = t.thumbUrl, contentDescription = null,
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Rounded.Movie, contentDescription = null, tint = Color.White)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${clockText(t.durationMs)} · ${t.slotCount} clips · ${formatTemplateCount(t.uses)} uses",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Saved templates (bookmarked on this device / account): tap one to jump to it in the feed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedSheet(
    savedItems: List<TemplateSummary>,
    onDismiss: () -> Unit,
    onJumpTo: (TemplateSummary) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text("Saved templates", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.height(10.dp))
            if (savedItems.isEmpty()) {
                Text(
                    "Nothing saved yet. Tap the bookmark on a template to save it here.",
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(savedItems, key = { it.id }) { t ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { onJumpTo(t) }
                                .padding(vertical = 8.dp)
                        ) {
                            Box(
                                Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                if (t.thumbUrl != null) {
                                    AsyncImage(
                                        model = t.thumbUrl, contentDescription = null,
                                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = Color.White)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                Text(
                                    t.authorName.ifBlank { "creator" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                )
                            }
                            Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = TemplateYellow)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}


private fun clockText(ms: Long): String {
    val sec = (ms / 1000).coerceAtLeast(0)
    return String.format("%02d:%02d", sec / 60, sec % 60)
}

/**
 * Publish dialog: shows the exported MP4 and asks for a title and description. The template file (edit data, no
 * media) was already built in the background when "Publish as Template" was tapped; it is never shown, and is
 * uploaded together with the MP4 when the user taps Publish.
 * Publishing needs an account (so the template has an author and can be removed);
 * browsing and using templates never does.
 */
@Composable
fun PublishTemplateDialog(
    vm: TemplatesViewModel,
    authVm: AuthViewModel,
    defaultTitle: String,
    videoUri: Uri,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val auth by authVm.state.collectAsStateWithLifecycle()
    val upload by vm.upload.collectAsStateWithLifecycle()
    val pending by vm.pendingFile.collectAsStateWithLifecycle()

    var title by remember { mutableStateOf(defaultTitle.take(60)) }
    var description by remember { mutableStateOf("") }
    var agreed by remember { mutableStateOf(false) }

    LaunchedEffect(upload.finished) {
        if (upload.finished) {
            Toast.makeText(context, "Template published!", Toast.LENGTH_SHORT).show()
            vm.resetUpload()
            onDismiss()
        }
    }

    val signedIn = auth.user != null
    val ready = pending?.ready == true
    AlertDialog(
        onDismissRequest = { if (!upload.active) { vm.resetUpload(); onDismiss() } },
        title = { Text("Publish as Template") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // the exported MP4 is the only thing the user sees of the template
                ExportedVideoPreview(videoUri)
                if (!signedIn) {
                    Text(
                        "Log in or sign up to publish a template. Browsing and using templates never needs an account.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    AuthForm(
                        auth = auth,
                        onLogin = authVm::login,
                        onRegister = authVm::register,
                        onMessageShown = authVm::consumeMessage
                    )
                } else {
                    OutlinedTextField(
                        value = title, onValueChange = { title = it.take(60) },
                        label = { Text("Title") }, singleLine = true, enabled = !upload.active,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = description, onValueChange = { description = it.take(300) },
                        label = { Text("Description (optional)") }, enabled = !upload.active,
                        minLines = 2, maxLines = 3, modifier = Modifier.fillMaxWidth()
                    )
                    pending?.project?.let { proj ->
                        AddMediaSlots(
                            project = proj,
                            enabled = pending?.enabled.orEmpty(),
                            onToggle = vm::toggleSlot,
                            onAuto = vm::autoSelectSlots,
                            onSelectAll = vm::enableAllSlots,
                            editable = !upload.active
                        )
                    }
                    Text(
                        "This exported video is the template preview. Whoever uses the template fills the Enabled clip slots " +
                            "with their own media. Disabled clips (and the pictures the template needs) are saved with the " +
                            "template. Your music is not uploaded.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = agreed, onCheckedChange = { agreed = it }, enabled = !upload.active)
                        Text(
                            "I own this content and it follows the community rules (no illegal, hateful or sexual content).",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (upload.active) {
                        Text(upload.stage, style = MaterialTheme.typography.labelMedium)
                        LinearProgressIndicator(progress = { upload.progress }, modifier = Modifier.fillMaxWidth())
                    }
                    (upload.error ?: pending?.error)?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            if (signedIn) {
                TextButton(
                    enabled = !upload.active && ready && agreed && title.trim().length >= 2,
                    onClick = {
                        val token = authVm.sessionToken() ?: return@TextButton
                        vm.publish(token, videoUri, title, description)
                    }
                ) { Text(if (pending?.building == true) "Preparing…" else "Publish") }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !upload.active,
                onClick = { vm.resetUpload(); onDismiss() }
            ) { Text("Cancel") }
        }
    )
}

/** Plays the exported MP4 inside the publish dialog. */
@Composable
private fun ExportedVideoPreview(uri: Uri) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = true } },
        modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp))
    )
}
