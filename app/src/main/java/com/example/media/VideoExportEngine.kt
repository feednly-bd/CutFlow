package com.example.media

import com.example.model.mainEffects
import com.example.model.at
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import com.example.model.AnimationParams
import com.example.model.TransitionParams
import com.example.model.VideoEffectPreset
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean
import androidx.media3.effect.FrameDropEffect
import android.util.Log
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.model.ClipMediaType
import com.example.model.KeyframeEngine
import com.example.model.baseTransform
import com.example.model.TransitionType
import com.example.model.EditorProject
import com.example.model.ExportFps
import com.example.model.ExportResolution
import com.example.model.MediaClip
import java.io.File

@OptIn(UnstableApi::class)
class VideoExportEngine(private val context: Context) {

    private companion object { const val TAG = "CutFlowExport" }

    private var activeTransformer: Transformer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var progressRunnable: Runnable? = null
    private var overlayRenderer: OverlayFrameRenderer? = null
    @Volatile private var cancelled = false
    @Volatile private var exportId = 0

    /**
     * How one export attempt is configured. Export is one action ("Export MP4"); when a device's codec / muxer
     * refuses a configuration, the engine quietly moves on to the next, safer one instead of showing an error.
     * Attempt 1 is the normal path. Later attempts change only HOW the same video is encoded (frame-rate handling,
     * encoder settings, and as a last resort a smaller size); the edit itself is never changed.
     */
    private class Plan(
        val frameRateOnVideo: Boolean,   // apply the chosen fps to video clips too (images always need it)
        val encoder: Int,                // 0 = Media3 default, otherwise a requested VideoEncoderSettings bitrate mode
        val sizeScale: Float,
        val fpsCap: Int?
    )

    private val plans = listOf(
        Plan(frameRateOnVideo = true, encoder = 0, sizeScale = 1f, fpsCap = null),
        Plan(frameRateOnVideo = false, encoder = 0, sizeScale = 1f, fpsCap = null),
        Plan(frameRateOnVideo = false, encoder = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR, sizeScale = 1f, fpsCap = 30),
        Plan(frameRateOnVideo = false, encoder = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR, sizeScale = 0.667f, fpsCap = 30)
    )

    fun startExport(
        project: EditorProject,
        resolution: ExportResolution,
        fps: ExportFps,
        stage: PreviewStageInfo = PreviewStageInfo.DEFAULT,
        onProgress: (Int) -> Unit,
        onCompleted: (Uri, String) -> Unit,
        onError: (String) -> Unit,
        onNotice: (String) -> Unit = {}
    ) {
        if (project.clips.isEmpty()) {
            onError("Add at least one video or photo clip before exporting.")
            return
        }
        cancelled = false
        exportId++
        val id = exportId
        // Overlays, text, stickers or effects may run past the main video. The editor shows only them there, on an
        // empty canvas, so the export does the same instead of cutting them off.
        Thread({
            val full = runCatching { withTail(project) }.getOrElse {
                Log.w(TAG, "Could not extend the video to the last layer", it)
                null
            }
            mainHandler.post {
                if (!cancelled && id == exportId) {
                    if (full == null) onError("The end of the video could not be prepared, so the export was stopped. Please try again.")
                    else attempt(full, resolution, fps, stage, 0, onProgress, onCompleted, onError, onNotice)
                }
            }
        }, "cutflow-export-tail").start()
    }

    /** Appends a plain black clip when other timelines run past the main one. */
    private fun withTail(project: EditorProject): EditorProject {
        val end = maxOf(
            project.pipLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            project.textLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            project.stickerLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            project.effectLayers.maxOfOrNull { it.endMs } ?: 0L
        )
        val gap = end - project.mainTrackDurationMs
        if (gap < 50L) return project
        val file = File(context.cacheDir, "blank_tail.png")
        val black = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
        file.outputStream().use { check(black.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        black.recycle()
        val span = gap.coerceAtLeast(200L)
        val tail = MediaClip(
            id = BLANK_TAIL_ID,
            uri = Uri.fromFile(file).toString(),
            type = ClipMediaType.IMAGE,
            trimEndMs = span,
            sourceDurationMs = span
        )
        // No transition out of the last real clip: its picture must not carry over into the empty part.
        val last = project.clips.last().copy(transition = TransitionParams())
        return project.copy(clips = project.clips.dropLast(1) + last + tail)
    }

    /** Runs attempt [n] of [plans]; when it fails (and was not cancelled) the next one starts by itself. */
    private fun attempt(
        project: EditorProject,
        resolution: ExportResolution,
        fps: ExportFps,
        stage: PreviewStageInfo,
        n: Int,
        onProgress: (Int) -> Unit,
        onCompleted: (Uri, String) -> Unit,
        onError: (String) -> Unit,
        onNotice: (String) -> Unit
    ) {
        val plan = plans[n]
        val id = exportId
        val failed: (String) -> Unit = { reason ->
            Log.w(TAG, "Export attempt ${n + 1}/${plans.size} failed: $reason")
            if (cancelled || id != exportId) {
                // the user stopped it: nothing to report
            } else if (n + 1 < plans.size) {
                mainHandler.post {
                    if (!cancelled && id == exportId) {
                        if (n + 1 == plans.lastIndex) onNotice("Exported at a smaller size for compatibility with this device.")
                        attempt(project, resolution, fps, stage, n + 1, onProgress, onCompleted, onError, onNotice)
                    }
                }
            } else {
                onError("This video could not be exported on this device ($reason). Please try again.")
            }
        }

        releaseOverlayRenderer()

        // Export size comes from the SAME canvas spec the preview uses: identical aspect ratio, both sides derived
        // proportionally, even numbers for the encoder. The selected resolution only changes the quality (size),
        // never the project's canvas aspect ratio.
        val shortSide = (resolution.targetShortSide.coerceAtMost(1080) * plan.sizeScale).toInt().coerceAtLeast(240)
        val canvas = project.canvasSpec
        val exportSize = canvas.exportSize(shortSide)
        val targetW = exportSize.width and 1.inv()
        val targetH = exportSize.height and 1.inv()
        val outFps = plan.fpsCap?.let { minOf(it, fps.fps) } ?: fps.fps

        val hasOverlays = project.pipLayers.isNotEmpty() || project.textLayers.isNotEmpty() ||
            project.stickerLayers.isNotEmpty()
        if (!hasOverlays) {
            launchTransformer(project, outFps, plan, targetW, targetH, null, onProgress, onCompleted, failed, onNotice)
            return
        }

        // Overlay assets (PIP images / video retrievers / text layout) are prepared off the main thread.
        val renderer = OverlayFrameRenderer(context, project, targetW, targetH, stage, outFps)
        overlayRenderer = renderer
        Thread({
            val prepared = runCatching { renderer.prepare() }
            mainHandler.post {
                when {
                    cancelled || overlayRenderer !== renderer -> renderer.release()
                    prepared.isFailure -> {
                        releaseOverlayRenderer()
                        failed(prepared.exceptionOrNull()?.localizedMessage ?: "overlays could not be prepared")
                    }
                    else -> launchTransformer(project, outFps, plan, targetW, targetH, renderer, onProgress, onCompleted, failed, onNotice)
                }
            }
        }, "cutflow-export-prepare").start()
    }

    private fun releaseOverlayRenderer() {
        overlayRenderer?.release()
        overlayRenderer = null
    }

    private fun launchTransformer(
        project: EditorProject,
        fps: Int,
        plan: Plan,
        targetW: Int,
        targetH: Int,
        renderer: OverlayFrameRenderer?,
        onProgress: (Int) -> Unit,
        onCompleted: (Uri, String) -> Unit,
        onFailed: (String) -> Unit,
        onNotice: (String) -> Unit
    ) {
        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeTitle = project.name.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "CutFlow" }
        val outFile = File(exportDir, "${safeTitle}_${System.currentTimeMillis()}.mp4")
        val videoOnly = File(context.cacheDir, "video_${System.currentTimeMillis()}.mp4")
        val id = exportId
        val abandoned = AtomicBoolean(false)   // this attempt's picture failed: stop its sound mix

        val timeline = ExportTimeline(project.clips)
        val mainEditedItems = project.clips.mapIndexed { index, clip ->
            buildEditedMainItem(clip, fps, project, index, timeline, plan.frameRateOnVideo, targetW, targetH)
        }
        val mainSequence = EditedMediaItemSequence.Builder(mainEditedItems).build()

        val sequences = listOf(mainSequence)

        // Whole-video effects. Every clip already arrives at the export size (ClipComposeEffect).
        val globalVideoEffects = mutableListOf<Effect>()
        // Clip speed first: everything after it (overlays, details) then runs on the editor's timeline.
        if (timeline.needsRetime) globalVideoEffects.add(RetimeEffect(timeline::toTimelineUs))

        // Frame-by-frame overlays: a fresh bitmap is rendered for every video frame from its
        // presentation time (keyframes, in/out animation, 3D tilt, PIP video frames).
        if (renderer != null) {
            // Overlays with a blend mode are mixed into the video first (one pass each, in layer order); the normal
            // overlay frame (text, stickers, normal overlays) goes on top.
            com.example.model.OverlayTracks.drawOrder(project.pipLayers).filter { it.blendMode != com.example.model.PipBlend.NORMAL }.forEach {
                globalVideoEffects.add(PipBlendGlEffect(renderer, it.id, it.blendMode))
            }
            globalVideoEffects.add(OverlayEffect(listOf(KeyframedFrameOverlay(renderer))))
        }
        // Like the preview, Details act on the finished picture, overlays included.
        project.details.forEach { globalVideoEffects.add(DetailGlEffect(it)) }

        val composition = Composition.Builder(sequences)
            .setEffects(androidx.media3.transformer.Effects(emptyList(), globalVideoEffects))
            .build()

        val builder = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            // Heavy per-frame effects (overlays, looks, masks) can be slow on some phones: allow a long wait between
            // two frames instead of the 10 s default, which turns a slow frame into a "Muxer error".
            .setMaxDelayBetweenMuxerSamplesMs(120_000L)
        if (plan.encoder != 0) {
            val bitrate = (targetW.toLong() * targetH * fps / 8).coerceIn(2_000_000L, 16_000_000L).toInt()
            builder.setEncoderFactory(
                DefaultEncoderFactory.Builder(context)
                    .setEnableFallback(true)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrateMode(plan.encoder).setBitrate(bitrate).build()
                    )
                    .build()
            )
        }
        // Sound is mixed while the picture is encoding, not after it.
        val sound = FutureTask {
            val file = File(context.cacheDir, "sound_${System.nanoTime()}.m4a")
            val mixer = AudioMixExporter(context) { cancelled || id != exportId || abandoned.get() }
            runCatching { if (mixer.mixToFile(project, file)) file else null }
                .onFailure { file.delete() }
                .getOrThrow()
        }

        val transformer = builder
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopPolling()
                    releaseOverlayRenderer()
                    addSound(project, sound, videoOnly, outFile, safeTitle, id, onProgress, onCompleted, onFailed, onNotice)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    stopPolling()
                    releaseOverlayRenderer()
                    abandoned.set(true)
                    videoOnly.delete()
                    if (sound.isDone) runCatching { sound.get()?.delete() }
                    onFailed("${exportException.errorCodeName}: ${exportException.localizedMessage ?: "export failed"}")
                }
            })
            .build()

        activeTransformer = transformer
        transformer.start(composition, videoOnly.absolutePath)
        Thread(sound, "cutflow-export-mix").start()

        val holder = ProgressHolder()
        val runnable = object : Runnable {
            override fun run() {
                val t = activeTransformer ?: return
                val state = t.getProgress(holder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress((holder.progress * 85 / 100).coerceIn(0, 85))
                }
                if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    mainHandler.postDelayed(this, 250L)
                }
            }
        }
        progressRunnable = runnable
        mainHandler.post(runnable)
    }

    /**
     * Second pass: mixes all sound and joins it with the picture, off the main thread. If the sound cannot be
     * mixed the picture is still delivered (with a short notice) rather than failing the whole export.
     */
    private fun addSound(
        project: EditorProject,
        sound: FutureTask<File?>,
        videoOnly: File,
        outFile: File,
        safeTitle: String,
        id: Int,
        onProgress: (Int) -> Unit,
        onCompleted: (Uri, String) -> Unit,
        onFailed: (String) -> Unit,
        onNotice: (String) -> Unit
    ) {
        val stopped = { cancelled || id != exportId }
        Thread({
            var notice: String? = null
            val result = runCatching {
                val mixer = AudioMixExporter(context, stopped)
                var mixError: Throwable? = null
                for (tryNo in 1..2) {   // one quiet retry before giving up on the sound
                    mixError = runCatching {
                        val audio = if (tryNo == 1) sound.get() else {
                            File(context.cacheDir, "sound_${System.nanoTime()}.m4a")
                                .takeIf { mixer.mixToFile(project, it) }
                        }
                        mainHandler.post { if (!stopped()) onProgress(95) }
                        try {
                            if (audio == null) videoOnly.copyTo(outFile, overwrite = true)
                            else mixer.join(videoOnly, audio, outFile)
                        } finally {
                            audio?.delete()
                        }
                    }.exceptionOrNull()
                    if (mixError == null || stopped()) break
                    Log.w(TAG, "Sound mix attempt $tryNo failed", mixError)
                    runCatching { outFile.delete() }
                }
                if (mixError != null && !stopped()) {
                    // the picture is complete: deliver it without the extra sound track
                    videoOnly.copyTo(outFile, overwrite = true)
                    notice = "The sound could not be added on this device, so the video was exported without it."
                }
                check(!stopped()) { "cancelled" }
                saveExportToMediaStore(outFile, safeTitle) ?: Uri.fromFile(outFile)
            }
            videoOnly.delete()
            mainHandler.post {
                if (stopped()) {
                    outFile.delete()
                } else {
                    result.onSuccess {
                        notice?.let(onNotice)
                        onProgress(100)
                        onCompleted(it, outFile.absolutePath)
                    }.onFailure {
                        outFile.delete()
                        onFailed("file: ${it.localizedMessage ?: it.javaClass.simpleName}")
                    }
                }
            }
        }, "cutflow-export-audio").start()
    }

    fun cancelExport() {
        cancelled = true
        stopPolling()
        releaseOverlayRenderer()
        activeTransformer?.cancel()
        activeTransformer = null
    }

    private fun stopPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun buildEditedMainItem(
        clip: MediaClip, fps: Int, project: EditorProject, index: Int, timeline: ExportTimeline, frameRateOnVideo: Boolean,
        targetW: Int, targetH: Int
    ): EditedMediaItem {
        // Source relinking: export always reads the ORIGINAL media (or its reversed render of the original),
        // never the editing proxy, so quality, audio streams and frame rate come from the source file.
        val builder = MediaItem.Builder().setUri(Uri.parse(clip.activeUri))
        if (clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame) {
            builder.setImageDurationMs(clip.timelineDurationMs)
        } else {
            builder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.trimStartMs)
                    .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 200L))
                    .build()
            )
        }

        val videoEffects = mutableListOf<Effect>()
        val source = sourceInfo(clip)
        // setFrameRate() does not drop frames of a VIDEO input: without this a 60 fps clip exports all 60.
        val isVideo = clip.type != ClipMediaType.IMAGE && !clip.isFreezeFrame
        // A sped-up clip needs fewer source frames for the same output rate.
        val keepFps = fps * clip.timelineDurationMs.toFloat() / clip.rawSpanMs
        if (isVideo && source != null && source.fps > keepFps * 1.1f) {
            videoEffects.add(FrameDropEffect.createDefaultFrameDropEffect(keepFps))
        }
        val crop = clip.cropRect
        if (crop.left > 0.01f || crop.top > 0.01f || crop.right < 0.99f || crop.bottom < 0.99f) {
            videoEffects.add(
                Crop(
                    crop.left * 2f - 1f,
                    crop.right * 2f - 1f,
                    1f - crop.bottom * 2f,
                    1f - crop.top * 2f
                )
            )
        }

        // Shrink a source that is larger than the output needs BEFORE the per-frame effects, so they do not run at
        // 4K only to be scaled down at the end. Zoom (keyframes / stabilizer / transition) keeps extra pixels.
        if (source != null) {
            val cw = source.width * (crop.right - crop.left).coerceIn(0.05f, 1f)
            val ch = source.height * (crop.bottom - crop.top).coerceIn(0.05f, 1f)
            val fit = if (project.fitModeFill) maxOf(targetW / cw, targetH / ch) else minOf(targetW / cw, targetH / ch)
            var zoom = maxOf(1f, clip.stabilizer.zoomMargin, clip.baseTransform().scale)
            clip.keyframes.forEach {
                zoom = maxOf(zoom, KeyframeEngine.resolve(clip.baseTransform(), clip.keyframes, it.timeMs).scale)
            }
            if (clip.transition.type != TransitionType.NONE ||
                project.clips.getOrNull(index - 1)?.transition?.type.let { it != null && it != TransitionType.NONE } ||
                clip.animation != AnimationParams()
            ) zoom *= 1.5f
            val k = fit * zoom
            if (k < 0.9f) videoEffects.add(Presentation.createForHeight(((ch * k).toInt() + 1) and 1.inv()))
        }

        // Filter / Adjust / Vignette, then the look effects, then placement on the canvas (the preview's order).
        ColorGradeEffect.of(clip)?.let { videoEffects.add(it) }

        // GPU look effect (Monochrome Pop, Ripple, Astral, ...): same shader and clip-local time as the preview.
        // Every effect window that overlaps this clip, cut into pieces where windows start or end.
        val clipStart = project.clips.take(index).sumOf { it.timelineDurationMs }
        val clipEnd = clipStart + clip.timelineDurationMs
        // The empty part after the main track takes no main-track effects.
        val spans = if (clip.id == BLANK_TAIL_ID) emptyList() else project.mainEffects()
        val cuts = (spans.flatMap { listOf(it.range.startMs, it.range.endMs) } + clipStart + clipEnd)
            .filter { it in clipStart..clipEnd }.distinct().sorted()
        // The looks are not separate steps any more: ClipComposeEffect runs them on the clip picture only and builds
        // the blurred background from the untouched frame (as the preview does).
        val looks = mutableListOf<LookSpec>()
        cuts.zipWithNext().forEach { (a, b) ->
            // EVERY effect running in this piece is applied (oldest first) - they stack, none replaces another.
            spans.filter { a >= it.range.startMs && a < it.range.endMs }
                .sortedBy { it.range.startMs }
                .forEach { fx ->
                    if (com.example.model.EffectShader.isShaderEffect(fx.owner.effect)) {
                        val to = if (b == clipEnd) Long.MAX_VALUE else (b - clipStart) * 1000L
                        // Clock = timeline time since the effect started (never clip-local), so it runs on over every cut.
                        val clockOffsetUs = (clipStart - fx.range.startMs + fx.leadMs) * 1000L
                        looks.add(LookSpec(
                            fx.owner.effect, fx.owner.effectIntensity, (a - clipStart) * 1000L, to, clockOffsetUs,
                            fx.owner.effectSpeed, fx.owner.effectSize, fx.owner.effectBlend,
                            ref = fx.owner.effectRef
                        ))
                    }
                }
        }

        videoEffects.add(ClipComposeEffect(project, index, timeline, targetW, targetH, looks))

        val still = clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame
        return EditedMediaItem.Builder(builder.build())
            .setRemoveAudio(true) // sound is mixed by AudioMixExporter
            .apply { if (still || frameRateOnVideo) setFrameRate(fps) }   // images always need a frame rate
            .setEffects(androidx.media3.transformer.Effects(emptyList(), videoEffects))
            .build()
    }

    /** Displayed size (rotation applied) and frame rate of a video clip; fps 0 = unknown. */
    private class SourceInfo(val width: Int, val height: Int, val fps: Float)

    private fun sourceInfo(clip: MediaClip): SourceInfo? {
        if (clip.type == ClipMediaType.IMAGE || clip.isFreezeFrame) return null
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, Uri.parse(clip.activeUri), null)
            val format = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .first { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            var w = format.getInteger(MediaFormat.KEY_WIDTH)
            var h = format.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = if (format.containsKey("rotation-degrees")) format.getInteger("rotation-degrees") else 0
            if (rotation == 90 || rotation == 270) { val t = w; w = h; h = t }
            val rate = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                .recoverCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }
                .getOrDefault(0f)
            SourceInfo(w, h, rate).takeIf { w > 0 && h > 0 }
        } catch (e: Exception) {
            null
        } finally {
            extractor.release()
        }
    }

    private fun saveExportToMediaStore(file: File, safeTitle: String): Uri? {
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "${safeTitle}_${System.currentTimeMillis()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/CutFlow")
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                }
            }
            uri
        }.getOrNull()
    }
}
