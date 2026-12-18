package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.auth.AuthViewModel
import com.example.templates.TemplatesViewModel
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.HomeScreen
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
        com.example.data.CustomFonts.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            CutFlowTheme(darkTheme = false) {
                val navController = rememberNavController()
                // Optional login state, activity-scoped. Never gates navigation.
                val authViewModel: AuthViewModel = viewModel()
                val templatesViewModel: TemplatesViewModel = viewModel()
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
            }
        }
    }
}
