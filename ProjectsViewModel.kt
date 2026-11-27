package com.example.ui.projects

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.CineCutDatabase
import com.example.data.local.ProjectRepository
import com.example.data.local.StudioProject
import com.example.data.model.AspectRatioPreset
import com.example.media.MediaProbeAndThumbnails
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ProjectsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProjectRepository(
        context = application,
        dao = CineCutDatabase.getInstance(application).projectDao()
    )

    val projects: StateFlow<List<StudioProject>> = repository.projects.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _isCreating = MutableStateFlow(false)
    val isCreating: StateFlow<Boolean> = _isCreating.asStateFlow()

    fun createNewProject(
        aspectRatio: AspectRatioPreset = AspectRatioPreset.LANDSCAPE_16_9,
        initialMediaUris: List<Uri> = emptyList(),
        onCreated: (String) -> Unit
    ) {
        if (_isCreating.value) return
        viewModelScope.launch {
            _isCreating.value = true
            try {
                val baseProject = repository.createEmptyProject(
                    title = "Studio Cut ${projects.value.size + 1}",
                    aspectRatio = aspectRatio
                )
                if (initialMediaUris.isNotEmpty()) {
                    val app = getApplication<Application>()
                    val clips = initialMediaUris.map { uri ->
                        runCatching {
                            app.contentResolver.takePersistableUriPermission(
                                uri,
                                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        MediaProbeAndThumbnails.probePickedMedia(app, uri)
                    }
                    repository.saveProject(
                        baseProject.copy(
                            timeline = baseProject.timeline.copy(clips = clips)
                        )
                    )
                }
                onCreated(baseProject.id)
            } finally {
                _isCreating.value = false
            }
        }
    }

    fun createSampleReel(onCreated: (String) -> Unit) {
        if (_isCreating.value) return
        viewModelScope.launch {
            _isCreating.value = true
            try {
                val project = repository.createSampleReelProject()
                onCreated(project.id)
            } finally {
                _isCreating.value = false
            }
        }
    }

    fun renameProject(id: String, newTitle: String) {
        viewModelScope.launch {
            repository.renameProject(id, newTitle)
        }
    }

    fun duplicateProject(id: String) {
        viewModelScope.launch {
            repository.duplicateProject(id)
        }
    }

    fun deleteProject(id: String) {
        viewModelScope.launch {
            repository.deleteProject(id)
        }
    }
}
