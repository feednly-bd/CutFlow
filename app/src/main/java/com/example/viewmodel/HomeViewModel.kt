package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.ProjectRepository
import com.example.media.MediaUtils
import com.example.model.AspectRatioPreset
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import com.example.model.EditorTool
import com.example.model.FilterPreset
import com.example.model.MediaClip
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProjectRepository(AppDatabase.getInstance(application).projectDao())

    val projects: StateFlow<List<EditorProject>> = repository.projects.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    init {
        removeLegacyDemoData()
    }

    /** One-time clean-up of demo projects / generated sample videos created by older versions of the app. */
    private fun removeLegacyDemoData() {
        viewModelScope.launch {
            val dir = java.io.File(getApplication<Application>().filesDir, "samples")
            val marker = dir.absolutePath
            runCatching {
                repository.projects.first()
                    .filter { p -> p.clips.any { it.uri.contains(marker) || it.uri.contains("/files/samples/") } }
                    .forEach { repository.deleteProject(it.id) }
            }
            runCatching { dir.deleteRecursively() }
        }
    }

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun deleteProject(id: String) {
        viewModelScope.launch {
            repository.deleteProject(id)
        }
    }

    fun duplicateProject(project: EditorProject) {
        viewModelScope.launch {
            val copy = project.copy(
                id = java.util.UUID.randomUUID().toString(),
                name = "${project.name} Copy",
                updatedAt = System.currentTimeMillis()
            )
            repository.saveProject(copy)
        }
    }

    fun createProjectFromUris(
        uris: List<Pair<Uri, Boolean>>,
        projectName: String? = null,
        initialFilter: FilterPreset = FilterPreset.NONE,
        aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
        /** True when the caller (e.g. a template) deliberately picked [aspectRatio]: it then replaces media-derived size. */
        aspectRatioChosen: Boolean = false,
        onCreated: (String) -> Unit
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            var firstInfo: com.example.media.InspectedMedia? = null
            val clips = uris.mapIndexed { idx, (uri, isVideo) ->
                val info = MediaUtils.inspectMedia(ctx, uri, isVideo)
                if (firstInfo == null) firstInfo = info
                val clipId = java.util.UUID.randomUUID().toString()
                val thumbs = MediaUtils.extractFilmstripThumbnails(
                    ctx, clipId, uri.toString(), isVideo, 0L, info.durationMs, count = 6
                )
                MediaClip(
                    id = clipId,
                    uri = uri.toString(),
                    type = if (isVideo) ClipMediaType.VIDEO else ClipMediaType.IMAGE,
                    title = info.title,
                    sourceDurationMs = info.durationMs,
                    trimStartMs = 0L,
                    trimEndMs = info.durationMs,
                    filter = initialFilter,
                    thumbnailUris = thumbs,
                    sourceWidth = info.width,
                    sourceHeight = info.height
                )
            }
            val title = projectName ?: "CutFlow-${(10..99).random()}"
            val project = EditorProject(
                name = title,
                coverUri = clips.firstOrNull()?.thumbnailUris?.firstOrNull() ?: clips.firstOrNull()?.uri,
                aspectRatio = aspectRatio,
                // Canvas = real size of the first media; stays 0 (-> preset ratio) when it could not be read.
                customCanvasW = if (aspectRatioChosen) 0 else firstInfo?.takeIf { it.hasValidSize }?.width ?: 0,
                customCanvasH = if (aspectRatioChosen) 0 else firstInfo?.takeIf { it.hasValidSize }?.height ?: 0,
                canvasUserChosen = aspectRatioChosen,
                clips = clips
            )
            repository.saveProject(project)
            onCreated(project.id)
        }
    }
}
