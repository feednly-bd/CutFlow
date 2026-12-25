package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.example.auth.AuthUiState
import com.example.auth.AuthViewModel
import com.example.model.EditorProject
import com.example.model.EditorTool
import com.example.templates.TemplatesViewModel
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.CyanPrimaryDark
import com.example.ui.theme.HomeActionCardBg
import com.example.ui.theme.HomeSurface
import com.example.ui.theme.HomeTextPrimary
import com.example.ui.theme.HomeTextSecondary
import com.example.ui.theme.StudioPanel
import com.example.viewmodel.HomeViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/*
 * Home page, rebuilt to the reference screenshots:
 *  - dark page (Studio theme, like every other page), rounded-square buttons
 *    (menu · search · notifications with orange dot · options),
 *  - projects as a two-column staggered (masonry) grid of rounded covers
 *    with the file name and date/time under each cover,
 *  - no projects -> the code-drawn animated mascot over pastel doodles
 *    (see HomeEmptyAnimation.kt; no PNG is used),
 *  - dark floating bottom bar: Home · Templates · (+) · Library · Profile.
 * Every control is wired: menu drawer, live search, notifications sheet,
 * sort options, tab switching, new-project picker, tap to open a project
 * and long-press for duplicate / delete.
 */

private enum class HomeTab { EDIT, TEMPLATES, LAB, LIBRARY, ME }

private enum class ProjectSort(val label: String) {
    RECENT("Recently updated"),
    OLDEST("Oldest first"),
    NAME("Name (A–Z)")
}

// Dark palette, matching the Studio theme of the other pages
private val HomePageBg = Color(0xFF0A0B0E)          // StudioBg
private val HomeChrome = Color(0xFF23262F)          // StudioPanelElevated: top buttons
private val HomeNavBar = Color(0xFF1A1C22)          // StudioPanel: bottom bar / + button
private val HomeDotOrange = Color(0xFFF5A623)       // notification dot
private val HomeCardPlaceholder = Color(0xFF1A1C22) // StudioPanel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    authViewModel: AuthViewModel,
    templatesViewModel: TemplatesViewModel,
    onOpenProject: (String, String?) -> Unit
) {
    val context = LocalContext.current
    val authState by authViewModel.state.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

    var currentTabName by rememberSaveable { mutableStateOf(HomeTab.EDIT.name) }
    val currentTab = HomeTab.valueOf(currentTabName)
    fun selectTab(tab: HomeTab) { currentTabName = tab.name }

    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var sortName by rememberSaveable { mutableStateOf(ProjectSort.RECENT.name) }
    val sort = ProjectSort.valueOf(sortName)
    var hasUnread by rememberSaveable { mutableStateOf(true) }
    var showNotifications by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var pendingToolForNewProject by remember { mutableStateOf<EditorTool?>(null) }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val mediaPicker = LocalMediaPicker.current

    // New project from several photos / videos: the shared gallery picker.
    val pickProjectMedia: () -> Unit = {
        mediaPicker.pick(PickKind.IMAGE_AND_VIDEO, NO_PICK_LIMIT) { picks ->
            val toolName = pendingToolForNewProject?.name
            pendingToolForNewProject = null
            if (picks.isNotEmpty()) {
                viewModel.createProjectFromUris(picks.map { it.uri to it.isVideo }) { id ->
                    onOpenProject(id, toolName)
                }
            }
        }
    }

    // Edit photo: one photo from the shared gallery picker, straight into Adjust.
    val pickSinglePhoto: () -> Unit = {
        pendingToolForNewProject = EditorTool.ENHANCE
        mediaPicker.pick(PickKind.IMAGE_ONLY, 1) { picks ->
            val toolName = pendingToolForNewProject?.name
            pendingToolForNewProject = null
            picks.firstOrNull()?.let { pick ->
                viewModel.createProjectFromUris(
                    listOf(pick.uri to false),
                    projectName = "Photo Edit"
                ) { id -> onOpenProject(id, toolName) }
            }
        }
    }

    val visibleProjects = remember(projects, searchQuery, sort) {
        val filtered = if (searchQuery.isBlank()) projects
        else projects.filter { it.name.contains(searchQuery, ignoreCase = true) }
        when (sort) {
            ProjectSort.RECENT -> filtered.sortedByDescending { it.updatedAt }
            ProjectSort.OLDEST -> filtered.sortedBy { it.updatedAt }
            ProjectSort.NAME -> filtered.sortedBy { it.name.lowercase(Locale.getDefault()) }
        }
    }

    // Import progress / problems while a new project is being created.
    val importProgress by viewModel.importProgress.collectAsStateWithLifecycle()
    val importMessage by viewModel.importMessage.collectAsStateWithLifecycle()
    LaunchedEffect(importMessage) {
        importMessage?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
            viewModel.consumeImportMessage()
        }
    }
    importProgress?.let { (done, total) ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false, dismissOnClickOutside = false
            )
        ) {
            Column(
                Modifier.clip(RoundedCornerShape(16.dp)).background(HomeSurface).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                androidx.compose.material3.CircularProgressIndicator(color = CyanPrimary)
                Spacer(Modifier.height(14.dp))
                Text("Importing $done / $total", color = HomeTextPrimary, fontWeight = FontWeight.Medium)
            }
        }
    }

    // Back: close search first, then fall back to the Home tab.
    BackHandler(enabled = showSearchBar && currentTab == HomeTab.EDIT) {
        showSearchBar = false
        viewModel.updateSearchQuery("")
    }
    BackHandler(enabled = currentTab != HomeTab.EDIT) { selectTab(HomeTab.EDIT) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = currentTab != HomeTab.TEMPLATES,
        drawerContent = {
            HomeMenuDrawer(
                projectCount = projects.size,
                currentTab = currentTab,
                onSelectTab = { tab ->
                    selectTab(tab)
                    scope.launch { drawerState.close() }
                },
                onNewVideo = {
                    scope.launch { drawerState.close() }
                    pickProjectMedia()
                },
                onEditPhoto = {
                    scope.launch { drawerState.close() }
                    pickSinglePhoto()
                },
                onSearch = {
                    selectTab(HomeTab.EDIT)
                    showSearchBar = true
                    scope.launch { drawerState.close() }
                }
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (currentTab == HomeTab.TEMPLATES) Color.Black else HomePageBg)
        ) {
            when (currentTab) {
                HomeTab.EDIT -> EditHomeContent(
                    projects = visibleProjects,
                    hasAnyProject = projects.isNotEmpty(),
                    showSearchBar = showSearchBar,
                    searchQuery = searchQuery,
                    hasUnread = hasUnread,
                    onMenu = { scope.launch { drawerState.open() } },
                    onToggleSearch = {
                        showSearchBar = !showSearchBar
                        if (!showSearchBar) viewModel.updateSearchQuery("")
                    },
                    onSearchChange = viewModel::updateSearchQuery,
                    onNotifications = {
                        showNotifications = true
                        hasUnread = false
                    },
                    onOptions = { showOptions = true },
                    onNewProject = { pickProjectMedia() },
                    onOpenProject = { id -> onOpenProject(id, null) },
                    onDuplicate = viewModel::duplicateProject,
                    onDelete = viewModel::deleteProject
                )
                HomeTab.TEMPLATES -> TemplateFeed(
                    vm = templatesViewModel,
                    authVm = authViewModel,
                    projects = projects,
                    onOpenProject = { id -> onOpenProject(id, null) },
                    onPublishProject = { id -> onOpenProject(id, PUBLISH_TEMPLATE_TOOL) },
                    modifier = Modifier.padding(bottom = 104.dp)
                )
                HomeTab.LAB -> EffectsLabTabContent(
                    projects = projects,
                    onLaunchEffect = { tool ->
                        val target = projects.firstOrNull { !it.isTemplateLocked }
                        if (target != null) {
                            onOpenProject(target.id, tool.name)
                        } else {
                            // No project yet: import media first, then open on this tool.
                            pendingToolForNewProject = tool
                            pickProjectMedia()
                        }
                    }
                )
                HomeTab.LIBRARY -> LibraryTabContent(
                    projects = visibleProjects,
                    onOpenProject = { id -> onOpenProject(id, null) },
                    onDuplicate = viewModel::duplicateProject,
                    onDelete = viewModel::deleteProject,
                    onCreateNew = { pickProjectMedia() }
                )
                HomeTab.ME -> StudioSettingsTabContent(
                    projectCount = projects.size,
                    auth = authState,
                    onLogin = authViewModel::login,
                    onRegister = authViewModel::register,
                    onSignOut = authViewModel::signOut,
                    onSignOutEverywhere = authViewModel::signOutEverywhere,
                    onDeleteAccount = authViewModel::deleteAccount,
                    onAuthMessageShown = authViewModel::consumeMessage
                )
            }

            HomeBottomBar(
                currentTab = currentTab,
                onSelectTab = { selectTab(it) },
                onNewProject = { pickProjectMedia() },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    if (showNotifications) {
        NotificationsSheet(
            projects = projects,
            signedIn = authState.user != null,
            onDismiss = { showNotifications = false },
            onOpenLatest = {
                showNotifications = false
                projects.maxByOrNull { it.updatedAt }?.let { onOpenProject(it.id, null) }
            },
            onNewProject = {
                showNotifications = false
                pickProjectMedia()
            },
            onOpenTemplates = {
                showNotifications = false
                selectTab(HomeTab.TEMPLATES)
            },
            onOpenProfile = {
                showNotifications = false
                selectTab(HomeTab.ME)
            }
        )
    }

    if (showOptions) {
        HomeOptionsSheet(
            sort = sort,
            onSortChange = { sortName = it.name },
            onDismiss = { showOptions = false },
            onEditPhoto = {
                showOptions = false
                pickSinglePhoto()
            },
            onOpenLab = {
                showOptions = false
                selectTab(HomeTab.LAB)
            },
            onOpenLibrary = {
                showOptions = false
                selectTab(HomeTab.LIBRARY)
            }
        )
    }
}

/* ------------------------------------------------------------------ */
/* Home tab                                                            */
/* ------------------------------------------------------------------ */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EditHomeContent(
    projects: List<EditorProject>,
    hasAnyProject: Boolean,
    showSearchBar: Boolean,
    searchQuery: String,
    hasUnread: Boolean,
    onMenu: () -> Unit,
    onToggleSearch: () -> Unit,
    onSearchChange: (String) -> Unit,
    onNotifications: () -> Unit,
    onOptions: () -> Unit,
    onNewProject: () -> Unit,
    onOpenProject: (String) -> Unit,
    onDuplicate: (EditorProject) -> Unit,
    onDelete: (String) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        // Empty state artwork sits behind everything, like the screenshot.
        if (!hasAnyProject) {
            HomeDoodleBackground()
        }

        Column(Modifier.fillMaxSize()) {
            HomeTopBar(
                hasUnread = hasUnread,
                onMenu = onMenu,
                onSearch = onToggleSearch,
                onNotifications = onNotifications,
                onOptions = onOptions
            )

            AnimatedVisibility(
                visible = showSearchBar,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search projects…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        IconButton(onClick = onToggleSearch) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close search")
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .focusRequester(focusRequester)
                        .testTag("home_search_field")
                )
            }

            when {
                !hasAnyProject -> {
                    // No projects: animated mascot, centred, tap to create.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = 96.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        HomeEmptyMascot(
                            modifier = Modifier
                                .fillMaxWidth(0.92f)
                                .aspectRatio(1f)
                                .testTag("home_empty_mascot"),
                            onClick = onNewProject
                        )
                    }
                }
                projects.isEmpty() -> {
                    // Projects exist but the search matched none.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(start = 32.dp, end = 32.dp, bottom = 96.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = null,
                            tint = HomeTextSecondary,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "No projects match “$searchQuery”",
                            style = MaterialTheme.typography.titleMedium,
                            color = HomeTextPrimary
                        )
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = { onSearchChange("") }) { Text("Clear search") }
                    }
                }
                else -> {
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("home_project_grid"),
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = 14.dp, bottom = 118.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalItemSpacing = 20.dp
                    ) {
                        items(projects, key = { it.id }) { project ->
                            ProjectGridCard(
                                project = project,
                                onOpen = { onOpenProject(project.id) },
                                onDuplicate = { onDuplicate(project) },
                                onDelete = { onDelete(project.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeTopBar(
    hasUnread: Boolean,
    onMenu: () -> Unit,
    onSearch: () -> Unit,
    onNotifications: () -> Unit,
    onOptions: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TopBarButton(
            icon = Icons.Rounded.Menu,
            contentDescription = "Menu",
            testTag = "home_menu_button",
            onClick = onMenu
        )
        Spacer(Modifier.weight(1f))
        TopBarButton(
            icon = Icons.Rounded.Search,
            contentDescription = "Search projects",
            testTag = "home_search_button",
            onClick = onSearch
        )
        Spacer(Modifier.width(10.dp))
        TopBarButton(
            icon = Icons.Rounded.Notifications,
            contentDescription = "Notifications",
            testTag = "home_notifications_button",
            showDot = hasUnread,
            onClick = onNotifications
        )
        Spacer(Modifier.width(10.dp))
        TopBarButton(
            icon = Icons.Rounded.Tune,
            contentDescription = "Home options",
            testTag = "home_options_button",
            onClick = onOptions
        )
    }
}

@Composable
private fun TopBarButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    showDot: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(54.dp)
            .shadow(elevation = 3.dp, shape = RoundedCornerShape(17.dp))
            .clip(RoundedCornerShape(17.dp))
            .background(HomeChrome)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(27.dp)
        )
        if (showDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-11).dp, y = 10.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(HomeDotOrange)
            )
        }
    }
}

/**
 * A project thumbnail that paints fast: the request is capped at [sizePx] (the card
 * is about half the screen wide, so decoding a full-resolution cover/photo was the
 * slow part), crossfade is off, and Coil's memory + disk caches keep it instant on
 * scroll-back and on the next app entry. With no manually picked cover the source
 * is the first clip itself and its first frame is decoded for display only.
 */
@Composable
private fun ProjectThumb(
    thumb: String,
    isVideo: Boolean,
    sizePx: Int,
    contentDescription: String?,
    frameMs: Long = 0L
) {
    val context = LocalContext.current
    val request = remember(thumb, isVideo, sizePx, frameMs) {
        ImageRequest.Builder(context)
            .data(thumb)
            .size(sizePx)
            .crossfade(false)
            .memoryCacheKey("$thumb@$sizePx@$frameMs")
            .diskCacheKey(thumb)
            .apply {
                if (isVideo) {
                    decoderFactory(VideoFrameDecoder.Factory())
                    videoFrameMillis(frameMs)
                }
            }
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
    )
}

/* ------------------------------------------------------------------ */
/* Project card (staggered grid)                                       */
/* ------------------------------------------------------------------ */

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ProjectGridCard(
    project: EditorProject,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var showActions by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.testTag("home_project_${project.id}")) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(project.coverAspectRatio())
                .clip(RoundedCornerShape(24.dp))
                .background(HomeCardPlaceholder)
                .combinedClickable(
                    onClick = onOpen,
                    onLongClick = { showActions = true }
                )
        ) {
            // Manual cover if picked, else the first clip's first frame (display only).
            val thumb = project.displayCoverUri
            if (thumb != null) {
                ProjectThumb(
                    thumb = thumb,
                    isVideo = project.displayCoverIsVideo,
                    sizePx = 512,
                    contentDescription = project.name,
                    frameMs = project.displayCoverFrameMs
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF23262F), Color(0xFF1A1C22))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.VideoLibrary,
                        contentDescription = null,
                        tint = HomeTextSecondary,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = project.name,
            fontSize = 15.sp,
            color = HomeTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 2.dp)
        )
        Text(
            text = formatProjectDate(project.updatedAt),
            fontSize = 14.sp,
            color = HomeTextSecondary,
            maxLines = 1,
            modifier = Modifier.padding(start = 2.dp)
        )
    }

    if (showActions) {
        ModalBottomSheet(onDismissRequest = { showActions = false }) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(
                    project.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = HomeTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${project.clips.size} clips • ${formatProjectDate(project.updatedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = HomeTextSecondary
                )
                Spacer(Modifier.height(12.dp))
                SheetActionRow(Icons.AutoMirrored.Rounded.ArrowForward, "Open project") {
                    showActions = false
                    onOpen()
                }
                SheetActionRow(Icons.Outlined.ContentCopy, "Duplicate") {
                    showActions = false
                    onDuplicate()
                }
                SheetActionRow(Icons.Outlined.DeleteOutline, "Delete", tint = CoralDanger) {
                    showActions = false
                    confirmDelete = true
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete project?") },
            text = { Text("“${project.name}” will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("Delete", color = CoralDanger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

/** Cover shape follows the first clip, clamped so the masonry stays tidy. */
private fun EditorProject.coverAspectRatio(): Float {
    val clip = clips.firstOrNull()
    val ratio = when {
        clip != null && clip.sourceWidth > 0 && clip.sourceHeight > 0 ->
            clip.sourceWidth.toFloat() / clip.sourceHeight.toFloat()
        customCanvasW > 0 && customCanvasH > 0 ->
            customCanvasW.toFloat() / customCanvasH.toFloat()
        else -> aspectRatio.ratioW / aspectRatio.ratioH
    }
    return ratio.coerceIn(0.62f, 1.50f)
}

private fun formatProjectDate(updatedAt: Long): String =
    SimpleDateFormat("d MMM yyyy • h:mm a", Locale.getDefault()).format(Date(updatedAt))

/* ------------------------------------------------------------------ */
/* Bottom bar                                                          */
/* ------------------------------------------------------------------ */

private enum class NavIcon { GRID, TEMPLATES, LIBRARY, PROFILE }

@Composable
private fun HomeBottomBar(
    currentTab: HomeTab,
    onSelectTab: (HomeTab) -> Unit,
    onNewProject: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .height(88.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .shadow(elevation = 10.dp, shape = RoundedCornerShape(22.dp))
                .clip(RoundedCornerShape(22.dp))
                .background(HomeNavBar)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavBarItem(
                icon = NavIcon.GRID, label = "Home",
                selected = currentTab == HomeTab.EDIT,
                modifier = Modifier.weight(1f),
                testTag = "nav_home"
            ) { onSelectTab(HomeTab.EDIT) }
            NavBarItem(
                icon = NavIcon.TEMPLATES, label = "Templates",
                selected = currentTab == HomeTab.TEMPLATES,
                modifier = Modifier.weight(1f),
                testTag = "nav_templates"
            ) { onSelectTab(HomeTab.TEMPLATES) }
            Spacer(Modifier.weight(1f))
            NavBarItem(
                icon = NavIcon.LIBRARY, label = "Library",
                selected = currentTab == HomeTab.LIBRARY,
                modifier = Modifier.weight(1f),
                testTag = "nav_library"
            ) { onSelectTab(HomeTab.LIBRARY) }
            NavBarItem(
                icon = NavIcon.PROFILE, label = "Profile",
                selected = currentTab == HomeTab.ME,
                modifier = Modifier.weight(1f),
                testTag = "nav_profile"
            ) { onSelectTab(HomeTab.ME) }
        }

        // Centre (+) button, raised above the bar with a page-coloured ring.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(72.dp)
                .shadow(elevation = 8.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(HomePageBg)
                .padding(6.dp)
                .clip(CircleShape)
                .background(HomeNavBar)
                .clickable(onClick = onNewProject)
                .semantics { contentDescription = "New project" }
                .testTag("nav_new_project"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(34.dp)) {
                val stroke = size.minDimension * 0.16f
                drawLine(
                    Color.White,
                    Offset(size.width / 2f, stroke / 2f),
                    Offset(size.width / 2f, size.height - stroke / 2f),
                    strokeWidth = stroke, cap = StrokeCap.Round
                )
                drawLine(
                    Color.White,
                    Offset(stroke / 2f, size.height / 2f),
                    Offset(size.width - stroke / 2f, size.height / 2f),
                    strokeWidth = stroke, cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun NavBarItem(
    icon: NavIcon,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(68.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        NavIconCanvas(icon, color = Color.White.copy(alpha = if (selected) 1f else 0.72f))
    }
}

/** Bottom-bar icons drawn to match the screenshot (no image assets). */
@Composable
private fun NavIconCanvas(icon: NavIcon, color: Color) {
    Canvas(Modifier.size(32.dp)) {
        val w = size.width
        val h = size.height
        when (icon) {
            NavIcon.GRID -> {
                val cell = w * 0.36f
                val gap = w * 0.10f
                val corner = CornerRadius(cell * 0.28f, cell * 0.28f)
                listOf(0f, cell + gap).forEach { x ->
                    listOf(0f, cell + gap).forEach { y ->
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(w * 0.09f + x, h * 0.09f + y),
                            size = Size(cell, cell),
                            cornerRadius = corner
                        )
                    }
                }
            }
            NavIcon.TEMPLATES -> {
                val stroke = w * 0.085f
                // wide card on top
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.10f, h * 0.12f),
                    size = Size(w * 0.80f, h * 0.34f),
                    cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
                    style = Stroke(width = stroke)
                )
                // two small cards below
                listOf(w * 0.10f, w * 0.56f).forEach { x ->
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, h * 0.58f),
                        size = Size(w * 0.34f, h * 0.30f),
                        cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                        style = Stroke(width = stroke)
                    )
                }
            }
            NavIcon.LIBRARY -> {
                val stroke = w * 0.085f
                // two upright books
                drawLine(
                    color, Offset(w * 0.24f, h * 0.16f), Offset(w * 0.24f, h * 0.84f),
                    strokeWidth = stroke, cap = StrokeCap.Round
                )
                drawLine(
                    color, Offset(w * 0.44f, h * 0.16f), Offset(w * 0.44f, h * 0.84f),
                    strokeWidth = stroke, cap = StrokeCap.Round
                )
                // one leaning book
                rotate(degrees = 14f, pivot = Offset(w * 0.70f, h * 0.84f)) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(w * 0.58f, h * 0.16f),
                        size = Size(w * 0.24f, h * 0.68f),
                        cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
                        style = Stroke(width = stroke)
                    )
                }
            }
            NavIcon.PROFILE -> {
                val stroke = w * 0.085f
                drawCircle(
                    color = color,
                    radius = w * 0.17f,
                    center = Offset(w / 2f, h * 0.30f),
                    style = Stroke(width = stroke)
                )
                drawArc(
                    color = color,
                    startAngle = 200f, sweepAngle = 140f, useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.44f),
                    size = Size(w * 0.72f, h * 0.62f),
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* Drawer + sheets                                                     */
/* ------------------------------------------------------------------ */

@Composable
private fun HomeMenuDrawer(
    projectCount: Int,
    currentTab: HomeTab,
    onSelectTab: (HomeTab) -> Unit,
    onNewVideo: () -> Unit,
    onEditPhoto: () -> Unit,
    onSearch: () -> Unit
) {
    ModalDrawerSheet(drawerContainerColor = HomeSurface) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp)) {
            Text(
                "CutFlow",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = HomeTextPrimary
            )
            Text(
                if (projectCount == 0) "No projects yet"
                else "$projectCount project${if (projectCount == 1) "" else "s"} on this device",
                style = MaterialTheme.typography.bodySmall,
                color = HomeTextSecondary
            )
        }
        DrawerRow("Home", currentTab == HomeTab.EDIT) { onSelectTab(HomeTab.EDIT) }
        DrawerRow("Templates", currentTab == HomeTab.TEMPLATES) { onSelectTab(HomeTab.TEMPLATES) }
        DrawerRow("Effects Lab", currentTab == HomeTab.LAB) { onSelectTab(HomeTab.LAB) }
        DrawerRow("Library", currentTab == HomeTab.LIBRARY) { onSelectTab(HomeTab.LIBRARY) }
        DrawerRow("Profile", currentTab == HomeTab.ME) { onSelectTab(HomeTab.ME) }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        DrawerRow("New video", false, onNewVideo)
        DrawerRow("Edit photo", false, onEditPhoto)
        DrawerRow("Search projects", false, onSearch)
    }
}

@Composable
private fun DrawerRow(label: String, selected: Boolean, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(label) },
        selected = selected,
        onClick = onClick,
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = HomeActionCardBg,
            unselectedContainerColor = Color.Transparent
        ),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationsSheet(
    projects: List<EditorProject>,
    signedIn: Boolean,
    onDismiss: () -> Unit,
    onOpenLatest: () -> Unit,
    onNewProject: () -> Unit,
    onOpenTemplates: () -> Unit,
    onOpenProfile: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState()
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                "Notifications",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = HomeTextPrimary
            )
            Spacer(Modifier.height(14.dp))
            if (projects.isEmpty()) {
                NotificationRow(
                    icon = Icons.Rounded.Add,
                    title = "Create your first project",
                    subtitle = "Tap + and pick videos or photos to start editing.",
                    onClick = onNewProject
                )
            } else {
                val latest = projects.maxByOrNull { it.updatedAt }
                if (latest != null) {
                    NotificationRow(
                        icon = Icons.Outlined.VideoLibrary,
                        title = "Continue “${latest.name}”",
                        subtitle = "Last edited ${formatProjectDate(latest.updatedAt)}",
                        onClick = onOpenLatest
                    )
                }
                NotificationRow(
                    icon = Icons.Outlined.Folder,
                    title = "${projects.size} project${if (projects.size == 1) "" else "s"} saved",
                    subtitle = "All drafts are stored on this device.",
                    onClick = onDismiss
                )
            }
            NotificationRow(
                icon = Icons.Rounded.AutoAwesome,
                title = "New templates to try",
                subtitle = "Browse ready-made templates and make them yours.",
                onClick = onOpenTemplates
            )
            NotificationRow(
                icon = Icons.Outlined.PersonOutline,
                title = if (signedIn) "You are signed in" else "Sign in to sync",
                subtitle = if (signedIn) "Your account is connected."
                else "Optional — the editor works fully as a guest.",
                onClick = onOpenProfile
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun NotificationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(HomeActionCardBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = HomeTextPrimary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = HomeTextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = HomeTextSecondary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeOptionsSheet(
    sort: ProjectSort,
    onSortChange: (ProjectSort) -> Unit,
    onDismiss: () -> Unit,
    onEditPhoto: () -> Unit,
    onOpenLab: () -> Unit,
    onOpenLibrary: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState()
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                "Home options",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = HomeTextPrimary
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "Sort projects",
                style = MaterialTheme.typography.titleSmall,
                color = HomeTextSecondary
            )
            Spacer(Modifier.height(6.dp))
            ProjectSort.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSortChange(option) }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = HomeTextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (option == sort) {
                        Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = CyanPrimaryDark)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            SheetActionRow(Icons.Outlined.Image, "Edit photo", onClick = onEditPhoto)
            SheetActionRow(Icons.Outlined.AutoAwesome, "Effects Lab", onClick = onOpenLab)
            SheetActionRow(Icons.Outlined.Folder, "Project library", onClick = onOpenLibrary)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = HomeTextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

/* ------------------------------------------------------------------ */
/* Other tabs (unchanged behaviour, padded clear of the bottom bar)    */
/* ------------------------------------------------------------------ */

@Composable
private fun EffectsLabTabContent(
    projects: List<EditorProject>,
    onLaunchEffect: (EditorTool) -> Unit
) {
    val labTools = listOf(
        EditorTool.EFFECT to "Glitch, VHS, Beat Zoom, Neon & Chromatic FX",
        EditorTool.CUTOUT to "Smart Subject & Chroma Key Green/Blue Removal",
        EditorTool.MASK to "Linear, Mirror, Circle, Heart & Star Masks",
        EditorTool.STABILIZER to "Camera Motion Stabilization Pipeline",
        EditorTool.VOICE_EFFECT to "Deep, Robot, Echo, Radio & Megaphone DSP",
        EditorTool.REVERSE to "Play the whole video & sound backwards"
    )
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 118.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Effects & DSP Lab", style = MaterialTheme.typography.displaySmall, color = HomeTextPrimary)
            Text(
                if (projects.isEmpty()) "Tap any lab tool, then import media to apply it."
                else "Opens directly in your latest project (${(projects.firstOrNull { !it.isTemplateLocked } ?: projects.first()).name}).",
                style = MaterialTheme.typography.bodyMedium,
                color = HomeTextSecondary
            )
        }
        items(labTools) { (tool, desc) ->
            Surface(
                onClick = { onLaunchEffect(tool) },
                shape = RoundedCornerShape(16.dp),
                color = HomeSurface,
                shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = CyanPrimary.copy(alpha = 0.16f),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = CyanPrimaryDark)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tool.label, style = MaterialTheme.typography.titleMedium, color = HomeTextPrimary)
                        Text(desc, style = MaterialTheme.typography.bodySmall, color = HomeTextSecondary)
                    }
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = HomeTextSecondary)
                }
            }
        }
    }
}

@Composable
private fun LibraryTabContent(
    projects: List<EditorProject>,
    onOpenProject: (String) -> Unit,
    onDuplicate: (EditorProject) -> Unit,
    onDelete: (String) -> Unit,
    onCreateNew: () -> Unit
) {
    var pendingDelete by remember { mutableStateOf<EditorProject?>(null) }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 118.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Project Library", style = MaterialTheme.typography.displaySmall, color = HomeTextPrimary)
                FilledTonalButton(onClick = onCreateNew) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("New")
                }
            }
        }
        if (projects.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = HomeSurface,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(44.dp), tint = HomeTextSecondary)
                        Spacer(Modifier.height(8.dp))
                        Text("No saved drafts yet", style = MaterialTheme.typography.titleMedium, color = HomeTextPrimary)
                        Text("Tap + to import media from your device.", style = MaterialTheme.typography.bodySmall, color = HomeTextSecondary)
                    }
                }
            }
        } else {
            items(projects, key = { it.id }) { proj ->
                Surface(
                    onClick = { onOpenProject(proj.id) },
                    shape = RoundedCornerShape(16.dp),
                    color = HomeSurface,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(StudioPanel)
                        ) {
                            val thumb = proj.displayCoverUri
                            if (thumb != null) {
                                ProjectThumb(
                                    thumb = thumb,
                                    isVideo = proj.displayCoverIsVideo,
                                    sizePx = 192,
                                    contentDescription = proj.name,
                                    frameMs = proj.displayCoverFrameMs
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                proj.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = HomeTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${proj.clips.size} clips • ${String.format(Locale.US, "%.1fs", proj.totalDurationMs / 1000f)} • ${formatProjectDate(proj.updatedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = HomeTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onDuplicate(proj) }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Duplicate project", tint = HomeTextSecondary)
                        }
                        IconButton(onClick = { pendingDelete = proj }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete project", tint = CoralDanger)
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { proj ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete project?") },
            text = { Text("“${proj.name}” will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDelete(proj.id)
                }) { Text("Delete", color = CoralDanger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StudioSettingsTabContent(
    projectCount: Int,
    auth: AuthUiState,
    onLogin: (String, String) -> Unit,
    onRegister: (String, String) -> Unit,
    onSignOut: () -> Unit,
    onSignOutEverywhere: () -> Unit,
    onDeleteAccount: () -> Unit,
    onAuthMessageShown: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 118.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("CutFlow Studio", style = MaterialTheme.typography.displaySmall, color = HomeTextPrimary)
        AccountCard(
            auth = auth,
            onLogin = onLogin,
            onRegister = onRegister,
            onSignOut = onSignOut,
            onSignOutEverywhere = onSignOutEverywhere,
            onDeleteAccount = onDeleteAccount,
            onMessageShown = onAuthMessageShown
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = HomeSurface,
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Engine Capabilities", style = MaterialTheme.typography.titleMedium, color = HomeTextPrimary)
                Text("• Jetpack Media3 Transformer H.264 MP4 Export", style = MaterialTheme.typography.bodySmall, color = HomeTextSecondary)
                Text("• Real-time PCM Audio DSP (Voice Enhance & Voice FX)", style = MaterialTheme.typography.bodySmall, color = HomeTextSecondary)
                Text("• 29 Layer-Aware Tools across Video, Photo, Audio, PIP, Text & Stickers", style = MaterialTheme.typography.bodySmall, color = HomeTextSecondary)
                Text("• Saved Local Drafts: $projectCount", style = MaterialTheme.typography.bodySmall, color = CyanPrimaryDark)
            }
        }
    }
}
