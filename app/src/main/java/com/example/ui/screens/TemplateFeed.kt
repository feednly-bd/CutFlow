@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.ui.graphics.Brush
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
import com.example.auth.AuthViewModel
import com.example.model.EditorProject
import com.example.templates.SlotPick
import com.example.templates.TemplateSummary
import com.example.templates.TemplatesViewModel
import com.example.ui.theme.*

/**
 * TikTok-style template feed: full-screen vertical pager, one template per page, auto-playing preview.
 * The right-hand rail has a single "Use Template" action (instead of Like / Comment / Share).
 * All data comes from the Cloudflare database; no login is needed to browse or use templates.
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
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            playWhenReady = true
        }
    }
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
        if (current != null) {
            player.setMediaItem(MediaItem.fromUri(current.videoUrl))
            player.prepare()
        } else {
            player.stop()
            player.clearMediaItems()
        }
    }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }
    val dialogOpen = showProjectChooser || prepared != null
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
                onRetry = { vm.refresh(authVm.sessionToken()) },
                onUpload = startUpload
            )
        } else {
            VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val item = items.getOrNull(page) ?: return@VerticalPager
                TemplatePage(
                    item = item,
                    isCurrent = page == pagerState.settledPage,
                    player = player,
                    userPaused = userPaused,
                    onTogglePause = { userPaused = !userPaused },
                    onUse = { vm.prepare(item) },
                    onReport = { vm.report(item, authVm.sessionToken()) },
                    onDelete = { vm.delete(item, authVm.sessionToken()) }
                )
            }
        }

        // Top bar (fixed over the pager)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Templates",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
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
                    CircularProgressIndicator(color = CyanPrimary)
                    Spacer(Modifier.height(12.dp))
                    Text("Preparing template…", color = Color.White)
                }
            }
        }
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
            loading -> CircularProgressIndicator(color = CyanPrimary)
            error != null -> {
                Text(error, color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = CyanPrimaryDark)) {
                    Text("Retry")
                }
            }
            else -> {
                Icon(Icons.Rounded.MovieFilter, null, tint = CyanPrimary, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text("No templates yet", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Be the first to share one.",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onUpload, colors = ButtonDefaults.buttonColors(containerColor = CyanPrimaryDark)) {
                    Text("Upload template")
                }
            }
        }
    }
}

@Composable
private fun TemplatePage(
    item: TemplateSummary,
    isCurrent: Boolean,
    player: ExoPlayer,
    userPaused: Boolean,
    onTogglePause: () -> Unit,
    onUse: () -> Unit,
    onReport: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    // Layout of the reference template page: the video sits between the top bar and the bottom bar and keeps
    // the exact shape of the creator's exported video; below it the creator, length, clip count and a wide
    // "Use template" button.
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Spacer(Modifier.statusBarsPadding().height(60.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (item.thumbUrl != null) {
                AsyncImage(
                    model = item.thumbUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (isCurrent) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                            this.player = player
                        }
                    },
                    update = { it.player = player },
                    onRelease = { it.player = null },
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onTogglePause
                        )
                )
                if (userPaused) {
                    Icon(
                        Icons.Rounded.PlayArrow, null, tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.align(Alignment.Center).size(72.dp)
                    )
                }
            }

            // creator + length + clip count, over the bottom-left corner of the video
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, end = 96.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "@" + item.authorName.ifBlank { "creator" },
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    item.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Schedule, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(clockText(item.durationMs), color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Movie, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("${item.slotCount}", color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp)
                    }
                }
                item.info.takeUnless { it.isEmpty }?.summaryLine()?.takeIf { it.isNotEmpty() }?.let { line ->
                    Text(line, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // right rail: creator avatar and number of uses
            Column(
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 10.dp).width(56.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (item.authorPicture.isNullOrBlank()) {
                        Icon(Icons.Rounded.PersonOutline, null, tint = Color.White)
                    } else {
                        AsyncImage(
                            model = item.authorPicture, contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.MovieFilter, null, tint = Color.White, modifier = Modifier.size(32.dp))
                    Text(compactCount(item.uses), color = Color.White, fontSize = 14.sp)
                }
            }
        }

        // progress line under the video: total length, watched part and loaded (buffered) part
        VideoProgressLine(
            player = player,
            active = isCurrent,
            fallbackDurationMs = item.durationMs,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        )

        // bottom bar: wide "Use template" button + more
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onUse,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = Color.Black),
                modifier = Modifier.weight(1f).height(52.dp)
            ) { Text("Use template", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.padding(start = 12.dp)) {
                    Icon(Icons.Rounded.MoreHoriz, contentDescription = "More", tint = Color.White)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (item.mine) {
                        DropdownMenuItem(
                            text = { Text("Delete my template", color = CoralDanger) },
                            onClick = { menuOpen = false; onDelete() }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("Report") },
                            onClick = { menuOpen = false; onReport() }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Progress line shown right under the template video.
 *  - full track (faint)      = the whole video length
 *  - lighter bar             = the part already loaded (buffered)
 *  - bright bar + knob       = the part already watched
 * Left time = watched, right time = total length; "Loading…" appears while the player is buffering.
 */
@Composable
private fun VideoProgressLine(
    player: ExoPlayer,
    active: Boolean,
    fallbackDurationMs: Long,
    modifier: Modifier = Modifier
) {
    var positionMs by remember { mutableStateOf(0L) }
    var bufferedMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(fallbackDurationMs.coerceAtLeast(0L)) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(player, active, fallbackDurationMs) {
        if (!active) {
            positionMs = 0L
            bufferedMs = 0L
            durationMs = fallbackDurationMs.coerceAtLeast(0L)
            loading = false
            return@LaunchedEffect
        }
        while (true) {
            val d = player.duration
            durationMs = if (d != C.TIME_UNSET && d > 0) d else fallbackDurationMs.coerceAtLeast(0L)
            positionMs = player.currentPosition.coerceAtLeast(0L)
            bufferedMs = player.bufferedPosition.coerceAtLeast(positionMs)
            loading = player.playbackState == Player.STATE_BUFFERING
            delay(100)
        }
    }

    val total = durationMs.coerceAtLeast(1L).toFloat()
    val playedFrac = (positionMs / total).coerceIn(0f, 1f)
    val bufferedFrac = (bufferedMs / total).coerceIn(playedFrac, 1f)

    Column(modifier) {
        Box(
            modifier = Modifier.fillMaxWidth().height(14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            // whole length
            Box(
                Modifier.fillMaxWidth().height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.22f))
            )
            // loaded (buffered) part
            Box(
                Modifier.fillMaxWidth(bufferedFrac).height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.55f))
            )
            // watched part
            Box(
                Modifier.fillMaxWidth(playedFrac).height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(CyanPrimary)
            )
            // knob at the current position
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .offset(x = (maxWidth - 10.dp) * playedFrac)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(CyanPrimary)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(clockText(positionMs), color = Color.White, fontSize = 12.sp)
            Text(
                if (loading) "Loading…" else "",
                color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
            Text(clockText(durationMs), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        }
    }
}

/** 00:18 style (the reference shows minutes:seconds). */
private fun clockText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format("%02d:%02d", s / 60, s % 60)
}

private fun compactCount(n: Int): String = when {
    n >= 1_000_000 -> String.format("%.1fM", n / 1_000_000f)
    n >= 1_000 -> String.format("%.1fK", n / 1_000f)
    else -> n.toString()
}

private fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 60) "${s / 60}m ${s % 60}s" else "${s}s"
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
