package com.example.templates

import android.content.Context
import android.net.Uri
import com.example.media.MediaUtils
import com.example.model.AudioLayer
import java.io.File

/**
 * The music of a template project. A template stores no separate music file: its sound is the sound of the exported
 * MP4 the creator uploaded. When a user fills the template, that sound track is copied out of the downloaded MP4
 * (no re-encoding) into the project's own folder and becomes an ordinary audio layer ("Original music") that starts
 * at 0, so everything the creator timed to the music lines up with the user's clips again.
 */
object TemplateMusic {
    const val FILE_NAME = "original_music.m4a"
    const val TITLE = "Original music"

    /** Where a project keeps the template's original music. */
    fun file(context: Context, projectId: String): File =
        File(context.filesDir, "templates/$projectId/$FILE_NAME")

    /** Copies the audio track of [video] into [out]. Returns null when the video has no sound. */
    suspend fun extract(context: Context, video: File, out: File): AudioLayer? {
        out.parentFile?.mkdirs()
        val ok = MediaUtils.extractAudioTrackToFile(context, Uri.fromFile(video), 0L, Long.MAX_VALUE / 1000L, out)
        if (!ok || !out.exists() || out.length() == 0L) {
            runCatching { out.delete() }
            return null
        }
        return layerFrom(context, out)
    }

    /** The "Original music" layer for an already extracted file; null when the file is missing. */
    suspend fun layerFrom(context: Context, file: File): AudioLayer? {
        if (!file.exists() || file.length() == 0L) return null
        val uri = Uri.fromFile(file)
        val ms = MediaUtils.inspectMedia(context, uri, true).durationMs.coerceAtLeast(300L)
        return AudioLayer(
            uri = uri.toString(),
            title = TITLE,
            startTimeMs = 0L,
            sourceDurationMs = ms,
            trimStartMs = 0L,
            trimEndMs = ms,
            waveformSamples = MediaUtils.extractAudioWaveform(context, uri, 48)
        )
    }
}
