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
import com.example.model.FilterPreset
import com.example.model.MediaClip
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProjectRepository(AppDatabase.getInstance(application).projectDao())

    val projects: StateFlow<List<EditorProject>> = repository.projects.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )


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

    /** (done, total) while media is being imported into a new project, else null. */
    private val _importProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val importProgress: StateFlow<Pair<Int, Int>?> = _importProgress.asStateFlow()

    /** One-shot message for the UI (import problems). */
    private val _importMessage = MutableStateFlow<String?>(null)
    val importMessage: StateFlow<String?> = _importMessage.asStateFlow()
    fun consumeImportMessage() { _importMessage.value = null }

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
            try {
                val ctx = getApplication<Application>()
                var firstInfo: com.example.media.InspectedMedia? = null
                val clips = ArrayList<MediaClip>(uris.size)
                var failed = 0
                _importProgress.value = 0 to uris.size
                // One by one: a single unreadable / huge file is skipped, it never stops the others or the app.
                uris.forEachIndexed { idx, (uri, isVideo) ->
                    try {
                        val info = MediaUtils.inspectMedia(ctx, uri, isVideo)
                        if (firstInfo == null) firstInfo = info
                        val clipId = java.util.UUID.randomUUID().toString()
                        // Filmstrip pictures are drawn later in the editor, silently;
                        // creating the project never waits for them.
                        val thumbs = emptyList<String>()
                        clips += MediaClip(
                            id = clipId,
                            uri = uri.toString(),
                            type = if (isVideo) ClipMediaType.VIDEO else ClipMediaType.IMAGE,
                            title = info.title,
                            sourceDurationMs = if (isVideo) info.durationMs else com.example.model.NewItemDuration.stillSourceMs(),
                            trimStartMs = 0L,
                            trimEndMs = if (isVideo) info.durationMs else com.example.model.NewItemDuration.DEFAULT_MS,
                            filter = initialFilter,
                            thumbnailUris = thumbs,
                            sourceWidth = info.width,
                            sourceHeight = info.height
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        failed++
                    }
                    _importProgress.value = (idx + 1) to uris.size
                }
                if (clips.isEmpty()) {
                    _importMessage.value = "Could not read the selected media."
                    return@launch
                }
                if (failed > 0) _importMessage.value = "$failed item${if (failed == 1) "" else "s"} could not be imported."
            val title = projectName ?: "CutFlow-${(10..99).random()}"
            val project = EditorProject(
                name = title,
                // No stored cover until the person picks one by hand: history and
                // Export show the first clip's first frame (display only).
                coverUri = null,
                aspectRatio = aspectRatio,
                // Canvas = real size of the first media; stays 0 (-> preset ratio) when it could not be read.
                customCanvasW = if (aspectRatioChosen) 0 else firstInfo?.takeIf { it.hasValidSize }?.width ?: 0,
                customCanvasH = if (aspectRatioChosen) 0 else firstInfo?.takeIf { it.hasValidSize }?.height ?: 0,
                canvasUserChosen = aspectRatioChosen,
                clips = clips
            )
                repository.saveProject(project)
                onCreated(project.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                _importMessage.value = "Import failed. Please try again."
            } finally {
                _importProgress.value = null
            }
        }
    }
}
