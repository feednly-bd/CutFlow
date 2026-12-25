package com.example.data

import com.example.model.EditorProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ProjectRepository(private val projectDao: ProjectDao) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val projects: Flow<List<EditorProject>> = projectDao.getAllProjects().map { list ->
        list.mapNotNull { entity ->
            runCatching { json.decodeFromString<EditorProject>(entity.projectJson) }.getOrNull()
        }
    }

    suspend fun getProject(id: String): EditorProject? {
        val entity = projectDao.getProjectById(id) ?: return null
        return runCatching { json.decodeFromString<EditorProject>(entity.projectJson) }.getOrNull()
    }

    suspend fun saveProject(project: EditorProject) = withContext(Dispatchers.IO) {
        // JSON encoding a whole project is real work: it must never run on the UI thread, where it
        // used to hitch the preview on every slider tick that committed an edit.
        val updated = project.copy(updatedAt = System.currentTimeMillis())
        val entity = ProjectEntity(
            id = updated.id,
            name = updated.name,
            updatedAt = updated.updatedAt,
            totalDurationMs = updated.totalDurationMs,
            coverUri = updated.coverUri ?: updated.clips.firstOrNull()?.uri,
            clipCount = updated.clips.size,
            projectJson = json.encodeToString(updated)
        )
        projectDao.upsertProject(entity)
    }

    suspend fun deleteProject(id: String) {
        projectDao.deleteProjectById(id)
    }
}
