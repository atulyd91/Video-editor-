package com.example.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.EditorViewModel
import com.example.ui.projects.ProjectsScreen
import com.example.ui.projects.ProjectsViewModel
import kotlinx.serialization.Serializable

@Serializable
data object ProjectsRoute

@Serializable
data class EditorRoute(val projectId: String)

@Composable
fun CineCutNavGraph() {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = ProjectsRoute
    ) {
        composable<ProjectsRoute> {
            val projectsViewModel: ProjectsViewModel = viewModel()
            ProjectsScreen(
                viewModel = projectsViewModel,
                onOpenProject = { projectId ->
                    navController.navigate(EditorRoute(projectId))
                }
            )
        }

        composable<EditorRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<EditorRoute>()
            val editorViewModel: EditorViewModel = viewModel()
            EditorScreen(
                projectId = route.projectId,
                viewModel = editorViewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
