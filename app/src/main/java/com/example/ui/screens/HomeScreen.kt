package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.auth.AuthUiState
import com.example.auth.AuthViewModel
import com.example.templates.TemplatesViewModel
import com.example.data.PresetCatalog
import com.example.model.AspectRatioPreset
import com.example.model.EditorProject
import com.example.model.EditorTool
import com.example.model.FilterPreset
import com.example.ui.theme.*
import com.example.viewmodel.HomeViewModel
import java.io.File

private enum class HomeTab(val label: String, val icon: ImageVector) {
    EDIT("Edit", Icons.Rounded.ContentCut),
    TEMPLATES("Templates", Icons.Outlined.AutoAwesomeMotion),
    LAB("Effects Lab", Icons.Outlined.AutoAwesome),
    LIBRARY("Library", Icons.Outlined.Folder),
    ME("Me", Icons.Outlined.PersonOutline)
}

private data class QuickStudioTool(
    val title: String,
    val icon: ImageVector,
    val targetTool: EditorTool?,
    val isPhotoMode: Boolean = false,
    val isCaptureMode: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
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

    var currentTab by remember { mutableStateOf(HomeTab.EDIT) }
    var showSearchBar by remember { mutableStateOf(false) }
    var pendingToolForNewProject by remember { mutableStateOf<EditorTool?>(null) }
    var showNewProjectSheet by remember { mutableStateOf(false) }
    var captureOutputUri by remember { mutableStateOf<Uri?>(null) }

    val multiMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val pairs = uris.map { uri ->
                val mime = context.contentResolver.getType(uri) ?: ""
                uri to mime.startsWith("video")
            }
            val toolName = pendingToolForNewProject?.name
            pendingToolForNewProject = null
            viewModel.createProjectFromUris(pairs) { id ->
                onOpenProject(id, toolName)
            }
        }
    }

    val singlePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val toolName = pendingToolForNewProject?.name
            pendingToolForNewProject = null
            viewModel.createProjectFromUris(listOf(uri to false), projectName = "Photo Edit") { id ->
                onOpenProject(id, toolName)
            }
        }
    }

    val captureVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uri = captureOutputUri
        if (success && uri != null) {
            viewModel.createProjectFromUris(listOf(uri to true), projectName = "Camera Clip") { id ->
                onOpenProject(id, null)
            }
        }
    }

    val quickTools = remember {
        listOf(
            QuickStudioTool("Auto Cut", Icons.Outlined.AutoFixHigh, EditorTool.PRECUT),
            QuickStudioTool("Enhance", Icons.Outlined.Tune, EditorTool.ENHANCE),
            QuickStudioTool("Filters", Icons.Outlined.FilterVintage, EditorTool.FILTER),
            QuickStudioTool("Photo tools", Icons.Outlined.AddPhotoAlternate, EditorTool.CROP, isPhotoMode = true),
            QuickStudioTool("Shoot & record", Icons.Outlined.RadioButtonChecked, null, isCaptureMode = true),
            QuickStudioTool("Speed FX", Icons.Outlined.Speed, EditorTool.SPEED),
            QuickStudioTool("Cover maker", Icons.Outlined.Style, EditorTool.TEXT),
            QuickStudioTool("Text & Title", Icons.Outlined.ClosedCaption, EditorTool.TEXT),
            QuickStudioTool("Smart Cut", Icons.Outlined.ContentCut, EditorTool.SPLIT),
            QuickStudioTool("Cutout", Icons.Outlined.PersonRemove, EditorTool.CUTOUT),
            QuickStudioTool("Background", Icons.Outlined.Wallpaper, EditorTool.BACKGROUND),
            QuickStudioTool("Audio & Voice", Icons.Outlined.GraphicEq, EditorTool.AUDIO)
        )
    }

    val filteredProjects = remember(projects, searchQuery) {
        if (searchQuery.isBlank()) projects
        else projects.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }

    Scaffold(
        containerColor = HomeBg,
        bottomBar = {
            NavigationBar(
                containerColor = HomeSurface,
                tonalElevation = 0.dp
            ) {
                HomeTab.entries.forEach { tab ->
                    val selected = tab == currentTab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { currentTab = tab },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) HomeTextPrimary else HomeTextSecondary
                            )
                        },
                        label = {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) HomeTextPrimary else HomeTextSecondary,
                                maxLines = 1
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = HomeActionCardBg
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            when (currentTab) {
                HomeTab.EDIT -> {
                    EditHomeContent(
                        projects = filteredProjects,
                        quickTools = quickTools,
                        showSearchBar = showSearchBar,
                        searchQuery = searchQuery,
                        onToggleSearch = { showSearchBar = !showSearchBar },
                        onSearchChange = viewModel::updateSearchQuery,
                        onNewVideoClick = { showNewProjectSheet = true },
                        onEditPhotoClick = {
                            pendingToolForNewProject = EditorTool.ENHANCE
                            singlePhotoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onQuickToolClick = { tool ->
                            when {
                                tool.isCaptureMode -> {
                                    val file = File(context.cacheDir, "cam_${System.currentTimeMillis()}.mp4")
                                    val uri = FileProvider.getUriForFile(
                                        context, "${context.packageName}.fileprovider", file
                                    )
                                    captureOutputUri = uri
                                    captureVideoLauncher.launch(uri)
                                }
                                tool.isPhotoMode -> {
                                    pendingToolForNewProject = tool.targetTool
                                    singlePhotoLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                projects.any { !it.isTemplateLocked } -> {
                                    onOpenProject(projects.first { !it.isTemplateLocked }.id, tool.targetTool?.name)
                                }
                                else -> showNewProjectSheet = true   // no project yet: import media first
                            }
                        },
                        onOpenProject = { id -> onOpenProject(id, null) },
                        onOpenLibraryTab = { currentTab = HomeTab.LIBRARY }
                    )
                }
                HomeTab.TEMPLATES -> {
                    TemplateFeed(
                        vm = templatesViewModel,
                        authVm = authViewModel,
                        projects = projects,
                        onOpenProject = { id -> onOpenProject(id, null) },
                        onPublishProject = { id -> onOpenProject(id, PUBLISH_TEMPLATE_TOOL) }
                    )
                }
                HomeTab.LAB -> {
                    EffectsLabTabContent(
                        projects = projects,
                        onLaunchEffect = { tool ->
                            if (projects.any { !it.isTemplateLocked }) {
                                onOpenProject(projects.first { !it.isTemplateLocked }.id, tool.name)
                            } else {
                                showNewProjectSheet = true   // no project yet: import media first
                            }
                        }
                    )
                }
                HomeTab.LIBRARY -> {
                    LibraryTabContent(
                        projects = filteredProjects,
                        onOpenProject = { id -> onOpenProject(id, null) },
                        onDuplicate = viewModel::duplicateProject,
                        onDelete = viewModel::deleteProject,
                        onCreateNew = { showNewProjectSheet = true }
                    )
                }
                HomeTab.ME -> {
                    StudioSettingsTabContent(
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
            }
        }
    }

    if (showNewProjectSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNewProjectSheet = false },
            containerColor = StudioSurface,
            contentColor = StudioTextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Create Video Project",
                    style = MaterialTheme.typography.headlineSmall,
                    color = StudioTextPrimary
                )
                Button(
                    onClick = {
                        showNewProjectSheet = false
                        multiMediaLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("pick_gallery_media_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPrimary,
                        contentColor = StudioBg
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Select Videos & Photos from Device", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun EditHomeContent(
    projects: List<EditorProject>,
    quickTools: List<QuickStudioTool>,
    showSearchBar: Boolean,
    searchQuery: String,
    onToggleSearch: () -> Unit,
    onSearchChange: (String) -> Unit,
    onNewVideoClick: () -> Unit,
    onEditPhotoClick: () -> Unit,
    onQuickToolClick: (QuickStudioTool) -> Unit,
    onOpenProject: (String) -> Unit,
    onOpenLibraryTab: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // Atmospheric Hero Header matching Screenshot 2
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_home_hero),
                    contentDescription = "CutFlow Studio Hero",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.15f),
                                    HomeBg.copy(alpha = 0.95f)
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.38f),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = CyanPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "CutFlow Pro • 29 Tools",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }

                        IconButton(
                            onClick = onToggleSearch,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.38f))
                                .testTag("home_search_button")
                        ) {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = "Search projects",
                                tint = Color.White
                            )
                        }
                    }

                    Column {
                        Text(
                            text = "CutFlow Studio",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White.copy(alpha = 0.92f)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Max precision, zero limits",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (showSearchBar) {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search drafts...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        // Dual Action Cards: "New video" + "Edit photo" (Screenshot 2)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    onClick = onNewVideoClick,
                    shape = RoundedCornerShape(18.dp),
                    color = HomeActionCardBg,
                    modifier = Modifier
                        .weight(1.45f)
                        .height(112.dp)
                        .testTag("home_new_video_card")
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = HomeTextPrimary,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "New video",
                            style = MaterialTheme.typography.titleMedium,
                            color = HomeTextPrimary
                        )
                    }
                }

                Surface(
                    onClick = onEditPhotoClick,
                    shape = RoundedCornerShape(18.dp),
                    color = HomeActionCardBgAlt,
                    modifier = Modifier
                        .weight(1f)
                        .height(112.dp)
                        .testTag("home_edit_photo_card")
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Surface(
                            color = HomeSurface.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 6.dp)
                        ) {
                            Text(
                                "Studio FX",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = HomeTextPrimary
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Rounded.Image,
                                contentDescription = null,
                                tint = HomeTextPrimary,
                                modifier = Modifier.size(30.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Edit photo",
                                style = MaterialTheme.typography.titleMedium,
                                color = HomeTextPrimary
                            )
                        }
                    }
                }
            }
        }

        // Recent Projects Thumbnail Strip (Screenshot 2)
        item {
            Spacer(Modifier.height(10.dp))
            if (projects.isEmpty()) {
                Surface(
                    onClick = onNewVideoClick,
                    shape = RoundedCornerShape(16.dp),
                    color = HomeSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("home_empty_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CyanPrimary.copy(alpha = 0.18f),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = CyanPrimaryDark)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Start your first project",
                                style = MaterialTheme.typography.titleSmall,
                                color = HomeTextPrimary
                            )
                            Text(
                                "Import videos or photos from your device",
                                style = MaterialTheme.typography.bodySmall,
                                color = HomeTextSecondary
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = HomeTextSecondary)
                    }
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(projects.take(6), key = { it.id }) { proj ->
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(StudioPanel)
                                .clickable { onOpenProject(proj.id) }
                                .testTag("recent_project_${proj.id}")
                        ) {
                            val thumb = proj.coverUri ?: proj.clips.firstOrNull()?.thumbnailUris?.firstOrNull()
                            if (thumb != null) {
                                AsyncImage(
                                    model = thumb,
                                    contentDescription = proj.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                        )
                                    )
                            )
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.ContentCut,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = proj.name,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    item {
                        Surface(
                            onClick = onOpenLibraryTab,
                            shape = RoundedCornerShape(14.dp),
                            color = HomeActionCardBg,
                            modifier = Modifier.size(76.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = "All projects",
                                    tint = HomeTextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3x4 Quick Studio Tools Grid (Screenshot 2)
        item {
            Spacer(Modifier.height(18.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                quickTools.chunked(3).forEach { rowTools ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        rowTools.forEach { item ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onQuickToolClick(item) }
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title,
                                    tint = HomeTextPrimary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HomeTextPrimary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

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
        contentPadding = PaddingValues(16.dp),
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
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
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
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(44.dp), tint = HomeTextSecondary)
                        Spacer(Modifier.height(8.dp))
                        Text("No saved drafts yet", style = MaterialTheme.typography.titleMedium, color = HomeTextPrimary)
                        Text("Tap New video to import media from your device.", style = MaterialTheme.typography.bodySmall, color = HomeTextSecondary)
                    }
                }
            }
        } else {
            items(projects, key = { it.id }) { proj ->
                Surface(
                    onClick = { onOpenProject(proj.id) },
                    shape = RoundedCornerShape(16.dp),
                    color = HomeSurface,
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
                            val thumb = proj.coverUri ?: proj.clips.firstOrNull()?.thumbnailUris?.firstOrNull()
                            if (thumb != null) {
                                AsyncImage(
                                    model = thumb,
                                    contentDescription = proj.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(proj.name, style = MaterialTheme.typography.titleMedium, color = HomeTextPrimary)
                            Text(
                                "${proj.clips.size} clips • ${String.format("%.1fs", proj.totalDurationMs / 1000f)} • ${proj.canvasSpec.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = HomeTextSecondary
                            )
                        }
                        IconButton(onClick = { onDuplicate(proj) }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Duplicate project", tint = HomeTextSecondary)
                        }
                        IconButton(onClick = { onDelete(proj.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete project", tint = CoralDanger)
                        }
                    }
                }
            }
        }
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
            .padding(16.dp),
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
