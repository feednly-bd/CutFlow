package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.auth.AuthViewModel
import com.example.templates.TemplatesViewModel
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LocalMediaPicker
import com.example.ui.screens.MediaPickerHost
import com.example.ui.screens.MediaPickerState
import com.example.ui.theme.CutFlowTheme
import com.example.viewmodel.EditorViewModel
import com.example.viewmodel.HomeViewModel
import kotlinx.serialization.Serializable

@Serializable
object HomeRoute

@Serializable
data class EditorRoute(
    val projectId: String,
    val initialTool: String? = null
)

class MainActivity : ComponentActivity() {
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            com.example.media.FilmstripCache.clear()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // One shared image cache for the whole app: a picture (template cover,
        // author avatar, catalog preview) that loaded once is shown from
        // memory/disk afterwards, never downloaded again in this session or
        // after a restart, until the disk cache evicts the oldest pictures.
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(applicationContext)
                .memoryCache {
                    coil.memory.MemoryCache.Builder(applicationContext)
                        .maxSizePercent(0.25)
                        .build()
                }
                .diskCache {
                    coil.disk.DiskCache.Builder()
                        .directory(java.io.File(cacheDir, "image_cache"))
                        .maxSizeBytes(256L * 1024 * 1024)
                        .build()
                }
                .components { add(coil.decode.VideoFrameDecoder.Factory()) }
                .respectCacheHeaders(false)
                .crossfade(false)
                .build()
        )
        com.example.data.CustomFonts.init(applicationContext)
        com.example.catalog.UploadedItems.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            CutFlowTheme(darkTheme = true) {
                val navController = rememberNavController()
                // Optional login state, activity-scoped. Never gates navigation.
                val authViewModel: AuthViewModel = viewModel()
                val templatesViewModel: TemplatesViewModel = viewModel()
                // One gallery picker (Recent folders + All / Videos / Photos) shared by every screen.
                val mediaPicker = remember { MediaPickerState() }
                CompositionLocalProvider(LocalMediaPicker provides mediaPicker) {
                Box(Modifier.fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = HomeRoute
                ) {
                    composable<HomeRoute> {
                        val homeViewModel: HomeViewModel = viewModel()
                        HomeScreen(
                            viewModel = homeViewModel,
                            authViewModel = authViewModel,
                            templatesViewModel = templatesViewModel,
                            onOpenProject = { projectId, initialTool ->
                                navController.navigate(EditorRoute(projectId, initialTool))
                            }
                        )
                    }
                    composable<EditorRoute> { backStackEntry ->
                        val route = backStackEntry.toRoute<EditorRoute>()
                        val editorViewModel: EditorViewModel = viewModel()
                        EditorScreen(
                            projectId = route.projectId,
                            initialToolName = route.initialTool,
                            viewModel = editorViewModel,
                            authViewModel = authViewModel,
                            templatesViewModel = templatesViewModel,
                            onClose = { navController.popBackStack() }
                        )
                    }
                }
                MediaPickerHost(mediaPicker)
                }
                }
            }
        }
    }
}
