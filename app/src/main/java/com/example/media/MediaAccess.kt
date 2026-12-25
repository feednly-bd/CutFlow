package com.example.media

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import com.example.model.ClipMediaType
import com.example.model.EditorProject
import java.io.File

/**
 * Keeps imported media readable. A picker URI is only granted until the app process dies unless the grant is
 * persisted, which is why re-opened projects showed a black preview.
 */
object MediaAccess {

    fun persist(context: Context, uri: Uri) {
        if (uri.scheme != "content") return
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun canRead(context: Context, uri: String): Boolean = runCatching {
        val parsed = Uri.parse(uri)
        when (parsed.scheme) {
            "content" -> context.contentResolver.openAssetFileDescriptor(parsed, "r")?.use { true } ?: false
            "file" -> File(parsed.path.orEmpty()).canRead()
            null -> File(uri).canRead()
            else -> true
        }
    }.getOrDefault(false)

    /** The same file in the device gallery (needs the gallery permission), or null. */
    private fun findInGallery(context: Context, uri: String, title: String, isVideo: Boolean): String? {
        val collection = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        // A local photo-picker URI ends with the MediaStore id of the file.
        if (uri.contains("com.android.providers.media.photopicker")) {
            Uri.parse(uri).lastPathSegment?.toLongOrNull()?.let { id ->
                val candidate = ContentUris.withAppendedId(collection, id).toString()
                if (canRead(context, candidate)) return candidate
            }
        }
        return runCatching {
            context.contentResolver.query(
                collection, arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf(title), null
            )?.use { c ->
                // Only an unambiguous name match is safe to relink.
                if (c.count == 1 && c.moveToFirst()) ContentUris.withAppendedId(collection, c.getLong(0)).toString()
                else null
            }
        }.getOrNull()
    }

    /** Relinks unreadable clips / overlays. Returns the project and how many items are still missing. */
    fun relink(context: Context, project: EditorProject): Pair<EditorProject, Int> {
        var missing = 0
        fun fix(uri: String, title: String, isVideo: Boolean): String {
            if (canRead(context, uri)) {
                persist(context, Uri.parse(uri))
                return uri
            }
            return findInGallery(context, uri, title, isVideo) ?: uri.also { missing++ }
        }
        val clips = project.clips.map {
            val u = fix(it.uri, it.title, it.type == ClipMediaType.VIDEO)
            if (u == it.uri) it else it.copy(uri = u)
        }
        val pips = project.pipLayers.map {
            val u = fix(it.uri, it.title, it.isVideo)
            if (u == it.uri) it else it.copy(uri = u)
        }
        return project.copy(clips = clips, pipLayers = pips) to missing
    }
}
