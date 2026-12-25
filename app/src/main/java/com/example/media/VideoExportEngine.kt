package com.example.media

import com.example.model.mainColorPieces
import com.example.model.ownerAt

import com.example.model.mainEffects
import com.example.model.at
import android.content.ContentValues
import android.content.Context
import com.example.model.AnimationParams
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
import com.example.model.hasMusicSync
import com.example.model.ExportCombination
import com.example.model.ExportFps
import com.example.model.ExportResolution
import com.example.model.exportCombination
import com.example.model.exportFallbackOrder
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
     * How one export attempt is configured. The selected resolution and frame rate are
     * exact and are always attempted first — every option is offered and a pick beyond
     * the hardware encoder's capability exports at exactly the selected quality by
     * FORCING the software encoder (Media3's own fallback may quietly choose a
     * smaller supported size, which is why beyond-capability picks used to fail).
     * Attempts for one combination all export at exactly the selected frame size and
     * frame rate, changing only HOW the same video is encoded (hardware / software
     * encoder, H.264 then H.265, bitrate mode / bitrate). Only if every encoder
     * still refuses the selected combination itself does the export step down to
     * the next combination this device supports (never above the selection, with a
     * notice saying so) instead of ending in an error.
     */
    private class Plan(
        val bitrateMode: Int,
        val bitrateScale: Float,
        /** Force the software encoder at the SAME size and frame rate. */
        val software: Boolean = false,
        val mimeType: String = MimeTypes.VIDEO_H264
    )

    private fun plansFor(candidate: ExportCombination, supported: List<ExportCombination>): List<Plan> {
        val vbr = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
        val cbr = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
        val hardware = listOf(
            Plan(vbr, 1f), Plan(cbr, 1f), Plan(vbr, 0.7f), Plan(cbr, 0.5f), Plan(vbr, 0.35f)
        )
        // Software H.264 at the exact selected size/rate, bitrates the software
        // encoder accepts; then software H.265 (same MP4, same size/rate) for
        // devices whose software H.264 encoder caps below the selection.
        val software = listOf(
            Plan(vbr, 0.5f, software = true),
            Plan(vbr, 0.35f, software = true),
            Plan(cbr, 0.25f, software = true),
            Plan(vbr, 0.5f, software = true, mimeType = MimeTypes.VIDEO_H265),
            Plan(vbr, 0.35f, software = true, mimeType = MimeTypes.VIDEO_H265),
            Plan(cbr, 0.25f, software = true, mimeType = MimeTypes.VIDEO_H265)
        )
        // Beyond the hardware encoder the software plans go FIRST, so the selected
        // quality is reached directly instead of after five hardware refusals.
        return if (supported.contains(candidate)) hardware + software else software + hardware
    }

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
        // The exported video is exactly the main timeline: it ends where the last main clip
        // ends. Nothing is appended after it — an overlay / text / effect item that runs past
        // the main track used to add a black tail clip here, so exports ended with extra
        // black background (even from a small overshoot of a filter/effect item's end).
        Thread({
            // Music-synced effects / visualizers: analyse the music first so every
            // exported frame reads the same beat the preview showed.
            if (project.hasMusicSync()) {
                val uris = (project.audioLayers.map { it.uri } +
                    project.clips.filter { it.type == ClipMediaType.VIDEO }.map { it.activeUri }).distinct()
                runCatching {
                    kotlinx.coroutines.runBlocking {
                        uris.forEach { MusicAnalyzer.ensure(context, it) }
                    }
                }
            }
            // The combinations to try, best first: the selected one EXACTLY (even when
            // it is beyond this device's hardware encoder — the software encoder is
            // forced for it, see plansFor), then the step-downs this
            // device supports if every encoder refuses the selection itself. The
            // selection is never quietly replaced before it has really been attempted.
            val selected = exportCombination(project.canvasSpec, resolution, fps)
            val supported = ExportCapability.supportedCombinations(project.canvasSpec)
            val candidates = listOf(selected) +
                exportFallbackOrder(supported, selected.resolution, selected.fps)
            mainHandler.post {
                if (!cancelled && id == exportId) {
                    attempt(project, candidates, supported, 0, stage, 0, onProgress, onCompleted, onError, onNotice)
                }
            }
        }, "cutflow-export-prepare").start()
    }

    /**
     * Runs plan [n] for candidate [candidateIndex]; when it fails (and was not cancelled)
     * the next plan starts by itself, then the next candidate combination, so the export
     * finishes at the best combination this device will really encode instead of erroring.
     */
    private fun attempt(
        project: EditorProject,
        candidates: List<ExportCombination>,
        supported: List<ExportCombination>,
        candidateIndex: Int,
        stage: PreviewStageInfo,
        n: Int,
        onProgress: (Int) -> Unit,
        onCompleted: (Uri, String) -> Unit,
        onError: (String) -> Unit,
        onNotice: (String) -> Unit
    ) {
        val candidate = candidates[candidateIndex]
        val plans = plansFor(candidate, supported)
        val plan = plans[n]
        val resolution = candidate.resolution
        val fps = candidate.fps
        val id = exportId
        val failed: (String) -> Unit = { reason ->
            Log.w(TAG, "Export ${resolution.label} ${fps.fps}fps attempt ${n + 1}/${plans.size} failed: $reason")
            if (cancelled || id != exportId) {
                // the user stopped it: nothing to report
            } else if (n + 1 < plans.size) {
                mainHandler.post {
                    if (!cancelled && id == exportId) {
                        attempt(project, candidates, supported, candidateIndex, stage, n + 1, onProgress, onCompleted, onError, onNotice)
                    }
                }
            } else if (candidateIndex + 1 < candidates.size) {
                val next = candidates[candidateIndex + 1]
                onNotice(
                    "This device could not encode ${candidates.first().resolution.label} at " +
                        "${candidates.first().fps.fps} fps, so the video was exported at " +
                        "${next.resolution.label} · ${next.fps.fps} fps instead."
                )
                mainHandler.post {
                    if (!cancelled && id == exportId) {
                        attempt(project, candidates, supported, candidateIndex + 1, stage, 0, onProgress, onCompleted, onError, onNotice)
                    }
                }
            } else {
                // Every combination this device supports was refused: only a broken source
                // file or full storage gets here, never the resolution / frame-rate choice.
                onError(
                    "Export could not be completed on this device. " +
                        "Check the video file and free space, then try again. ($reason)"
                )
            }
        }

        releaseOverlayRenderer()

        // Export size comes from the SAME canvas spec the preview uses: identical aspect ratio, both sides derived
        // proportionally, even numbers for the encoder. The selected resolution is exact — 2K really is a
        // 1440 px short side and AI UHD 4K really is 2160 px, never capped back to 1080 — and it only
        // changes the quality (size), never the project's canvas aspect ratio.
        val targetW = candidate.width and 1.inv()
        val targetH = candidate.height and 1.inv()
        val outFps = fps.fps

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

    /**
     * The full export composition: main track, overlays, text, stickers, effects,
     * filters, details and background — everything the preview shows. Shared by
     * video export and by cover-frame rendering, so a cover can never miss a layer.
     * Returns the composition and the cover JPEG (video export only).
     */
    private fun buildComposition(
        project: EditorProject,
        fps: Int,
        targetW: Int,
        targetH: Int,
        renderer: OverlayFrameRenderer?,
        includeCover: Boolean
    ): Pair<Composition, ByteArray?> {
        val timeline = ExportTimeline(project.clips)
        val mainEditedItems = project.clips.mapIndexed { index, clip ->
            buildEditedMainItem(clip, fps, project, index, timeline, targetW, targetH)
        }
        val mainSequence = EditedMediaItemSequence.Builder(mainEditedItems).build()

        val sequences = listOf(mainSequence)

        // Whole-video effects. Every clip already arrives at the export size (ClipComposeEffect).
        val globalVideoEffects = mutableListOf<Effect>()
        // Clip speed first: everything after it (overlays, details) then runs on the editor's timeline.
        if (timeline.needsRetime) globalVideoEffects.add(RetimeEffect(timeline::toTimelineUs))
        // The selected frame rate is made exact at the very end of the chain (below),
        // after overlays and effects: frames are duplicated when the selected rate is
        // above the source and dropped when it is below, so the finished file really is
        // the selected frame rate, whatever the uploaded video's own rate was.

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
        // "All videos" look: ONE pass over the finished canvas (background, video, overlays), in the same window and
        // clock as the preview (clock = time since the effect started on the timeline).
        project.mainEffects().filter { it.canvas && com.example.model.EffectShader.isShaderEffect(it.owner.effect) }.forEach { fx ->
            globalVideoEffects.add(LookEffect(
                effect = fx.owner.effect,
                power = fx.owner.effectIntensity,
                fromUs = fx.range.startMs * 1000L,
                toUs = fx.range.endMs * 1000L,
                timeOffsetUs = -fx.range.startMs * 1000L,
                speed = fx.owner.effectSpeed,
                size = fx.owner.effectSize,
                blend = fx.owner.effectBlend,
                ref = fx.owner.effectRef,
                musicSync = fx.owner.effectMusicSync,
                vizSensitivity = fx.owner.effectVizSensitivity, vizHue = fx.owner.effectVizHue,
                vizPosX = fx.owner.effectVizPosX, vizPosY = fx.owner.effectVizPosY,
                musicReaction = fx.owner.effectMusicReaction,
                musicFrameAt = { ms -> MusicAnalyzer.cachedFrame(context, project, ms) }
            ))
        }
        // Like the preview, Details act on the finished picture, overlays included.
        project.details.forEach { globalVideoEffects.add(DetailGlEffect(it)) }

        // Only a cover the person selected/uploaded by hand is permanent: it is the
        // very last layer, on the first frame only, and also the file's cover art.
        // With no manual cover nothing is embedded — the first frame shown in the
        // app is display-only and the video keeps its own first frame.
        val cover = if (includeCover && project.coverLocked) {
            project.coverUri?.let { CoverArt.frame(it, targetW, targetH) }
        } else null
        val coverJpeg = cover?.let { CoverArt.jpeg(it) }
        if (cover != null) globalVideoEffects.add(OverlayEffect(listOf(CoverFrameOverlay(cover))))

        // Last: exactly the selected frame rate in the finished file (duplicate / drop).
        globalVideoEffects.add(FrameRateEffect(fps))

        val composition = Composition.Builder(sequences)
            .setEffects(androidx.media3.transformer.Effects(emptyList(), globalVideoEffects))
            .build()

        return composition to coverJpeg
    }

    /**
     * Renders ONE frame of [slicedProject] (see sliceForCoverAt) exactly as the
     * preview shows it, through the export composition, and returns it as a
     * bitmap. Null when rendering failed. Used for cover photos so text,
     * overlays, effects and stickers are all included — never just the main clip.
     */
    fun renderStillFrame(
        slicedProject: EditorProject,
        targetW: Int,
        targetH: Int,
        onDone: (android.graphics.Bitmap?) -> Unit
    ) {
        val fps = 30
        val w = targetW and 1.inv()
        val h = targetH and 1.inv()
        val hasOverlays = slicedProject.pipLayers.isNotEmpty() ||
            slicedProject.textLayers.isNotEmpty() || slicedProject.stickerLayers.isNotEmpty()
        fun launch(renderer: OverlayFrameRenderer?) {
            val outFile = File(context.cacheDir, "cover_${System.nanoTime()}.mp4")
            val (composition, _) = buildComposition(slicedProject, fps, w, h, renderer, includeCover = false)
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setMaxDelayBetweenMuxerSamplesMs(120_000L)
                .setEncoderFactory(
                    DefaultEncoderFactory.Builder(context)
                        .setEnableFallback(true)
                        .setRequestedVideoEncoderSettings(
                            VideoEncoderSettings.Builder()
                                .setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                                .setBitrate(ExportCapability.bitrateFor(w, h, fps, 1f))
                                .build()
                        )
                        .build()
                )
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        renderer?.release()
                        Thread({
                            val bitmap = extractFrame(outFile, 100L)
                            outFile.delete()
                            mainHandler.post { onDone(bitmap) }
                        }, "cutflow-cover-frame").start()
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        renderer?.release()
                        outFile.delete()
                        Log.w(TAG, "Cover frame render failed", exportException)
                        onDone(null)
                    }
                })
                .build()
            runCatching { transformer.start(composition, outFile.absolutePath) }
                .onFailure {
                    renderer?.release()
                    outFile.delete()
                    onDone(null)
                }
        }
        if (!hasOverlays) {
            mainHandler.post { launch(null) }
            return
        }
        val renderer = OverlayFrameRenderer(context, slicedProject, w, h, PreviewStageInfo.DEFAULT, fps)
        Thread({
            val prepared = runCatching { renderer.prepare() }
            mainHandler.post {
                if (prepared.isFailure) {
                    renderer.release()
                    onDone(null)
                } else launch(renderer)
            }
        }, "cutflow-cover-prepare").start()
    }

    private fun extractFrame(file: File, atMs: Long): android.graphics.Bitmap? {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.getFrameAtTime(
                atMs * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST
            ) ?: retriever.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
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

        val (composition, coverJpeg) =
            buildComposition(project, fps, targetW, targetH, renderer, includeCover = true)

        val builder = Transformer.Builder(context)
            .setVideoMimeType(plan.mimeType)
            // Heavy per-frame effects (overlays, looks, masks) can be slow on some phones: allow a long wait between
            // two frames instead of the 10 s default, which turns a slow frame into a "Muxer error".
            .setMaxDelayBetweenMuxerSamplesMs(120_000L)
        // Software plans FORCE the software encoder at the exact selected size and
        // frame rate (Media3 fallback alone may shrink to a supported size). The
        // finished file's size is verified before delivery, so no attempt can
        // quietly deliver a different resolution than selected.
        val bitrate = ExportCapability.bitrateFor(targetW, targetH, fps, plan.bitrateScale)
        builder.setEncoderFactory(
            DefaultEncoderFactory.Builder(context)
                .setEnableFallback(false)
                .apply {
                    if (plan.software) {
                        setVideoEncoderSelector(ExportCapability.softwareEncoderSelector())
                    }
                }
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrateMode(plan.bitrateMode)
                        .setBitrate(bitrate)
                        .build()
                )
                .build()
        )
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
                    addSound(
                        project, coverJpeg, sound, videoOnly, outFile, safeTitle, id,
                        targetW, targetH, onProgress, onCompleted, onFailed, onNotice
                    )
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
        coverJpeg: ByteArray?,
        sound: FutureTask<File?>,
        videoOnly: File,
        outFile: File,
        safeTitle: String,
        id: Int,
        targetW: Int,
        targetH: Int,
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
                // Verify the finished file really is the selected size before delivering it.
                // A mismatch fails this attempt (the next encoder configuration is tried)
                // instead of silently handing over a different resolution than selected.
                val actualSize = outputVideoSize(outFile)
                if (actualSize != null &&
                    !(actualSize.first == targetW && actualSize.second == targetH) &&
                    !(actualSize.first == targetH && actualSize.second == targetW)
                ) {
                    throw IllegalStateException(
                        "encoded ${actualSize.first} × ${actualSize.second} instead of $targetW × $targetH"
                    )
                }
                coverJpeg?.let { jpeg ->
                    // A thumbnail extra: the finished video is delivered even if it cannot be added.
                    runCatching { Mp4CoverArt.embed(outFile, jpeg) }
                        .onFailure { Log.w(TAG, "Cover art not embedded", it) }
                }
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
        clip: MediaClip, fps: Int, project: EditorProject, index: Int, timeline: ExportTimeline,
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
                    .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 1L))
                    .build()
            )
        }

        val videoEffects = mutableListOf<Effect>()
        val source = sourceInfo(clip)
        // setFrameRate() alone does not drop frames of a VIDEO input: without this a 60 fps
        // clip selected at 25 fps would still export all 60. Thin each clip to the selected
        // rate here (before the expensive effects), and again on the timeline as a whole.
        val isVideo = clip.type != ClipMediaType.IMAGE && !clip.isFreezeFrame
        // A sped-up clip needs fewer source frames for the same output rate.
        val keepFps = fps * clip.timelineDurationMs.toFloat() / clip.rawSpanMs
        // A speed curve changes speed along the clip: frames are thinned AFTER the retime instead (see the whole-video effects).
        val onCurve = KeyframeEngine.variesSpeed(clip.baseTransform(), clip.keyframes)
        // 2% tolerance so a 29.97 fps source selected at 30 fps keeps every frame, while a
        // 25 fps source selected at 24 fps really is thinned to 24.
        if (isVideo && !onCurve && source != null && source.fps > keepFps * 1.02f) {
            videoEffects.add(FrameDropEffect.createDefaultFrameDropEffect(keepFps))
        }
        val crop = clip.cropRect
        // Same threshold as the preview: even a small crop is a real crop, and the
        // effects after it must run on the cropped picture only.
        if (crop.left > 0.001f || crop.top > 0.001f || crop.right < 0.999f || crop.bottom < 0.999f) {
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

        // Filter, then Adjust (same shader as the preview), then the look effects, then placement on the canvas.
        ColorGradeEffect.of(clip)?.let { videoEffects.add(it) }
        AdjustGlEffect.of(clip.adjust)?.let { videoEffects.add(it) }
        // Filter / Adjust ITEMS of the timeline: every piece of this clip they cover gets its own windowed pass, so a
        // filter that starts or ends in the middle of a clip (or runs over several clips) is exact.
        run {
            if (clip.id == BLANK_TAIL_ID) return@run
            val cs = project.clips.take(index).sumOf { it.timelineDurationMs }
            val ce = cs + clip.timelineDurationMs
            project.mainColorPieces(cs, ce).forEach { piece ->
                val to = if (piece.endMs >= ce) Long.MAX_VALUE else (piece.endMs - cs) * 1000L
                val window = LookWindow((piece.startMs - cs) * 1000L, to) { timeline.clipClock(index) }
                piece.look.filters.forEach { fl ->
                    val m = com.example.data.PresetCatalog.filterLookMatrix(fl).values.copyOf()
                    videoEffects.add(ColorGradeEffect(m, window))
                }
                piece.look.adjust?.let { videoEffects.add(AdjustGlEffect.windowed(it, window)) }
            }
        }

        // GPU look effect (Monochrome Pop, Ripple, Astral, ...): same shader and clip-local time as the preview.
        // Every effect window that overlaps this clip, cut into pieces where windows start or end.
        val clipStart = project.clips.take(index).sumOf { it.timelineDurationMs }
        val clipEnd = clipStart + clip.timelineDurationMs
        // The empty part after the main track takes no main-track effects.
        // "All videos" effects are not per-clip: they run once over the finished canvas (see below).
        val spans = if (clip.id == BLANK_TAIL_ID) emptyList() else project.mainEffects().filter { !it.canvas }
        val kfCuts = spans.flatMap { fx -> fx.layer?.keyframes?.map { fx.range.startMs + it.timeMs } ?: emptyList() }
        val baseCuts = (spans.flatMap { listOf(it.range.startMs, it.range.endMs) } + kfCuts + clipStart + clipEnd)
            .filter { it in clipStart..clipEnd }.distinct().sorted()
        // Keyframed settings change continuously: export in 100 ms steps so they move smoothly.
        val cuts = if (spans.none { it.layer?.keyframes?.isNotEmpty() == true }) baseCuts
            else (baseCuts.zipWithNext()
                .flatMap { (a, b) -> generateSequence(a) { it + 100L }.takeWhile { it < b }.toList() } + clipEnd)
                .distinct().sorted()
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
                        val o = fx.ownerAt((a + b) / 2)
                        looks.add(LookSpec(
                            o.effect, o.effectIntensity, (a - clipStart) * 1000L, to, clockOffsetUs,
                            o.effectSpeed, o.effectSize, o.effectBlend,
                            ref = o.effectRef,
                            musicSync = o.effectMusicSync,
                            vizSensitivity = o.effectVizSensitivity, vizHue = o.effectVizHue,
                            vizPosX = o.effectVizPosX, vizPosY = o.effectVizPosY,
                            musicReaction = o.effectMusicReaction,
                            timelineStartMs = clipStart,
                            musicFrameAt = { ms -> MusicAnalyzer.cachedFrame(context, project, ms) }
                        ))
                    }
                }
        }

        videoEffects.add(ClipComposeEffect(project, index, timeline, targetW, targetH, looks))

        return EditedMediaItem.Builder(builder.build())
            .setRemoveAudio(true) // sound is mixed by AudioMixExporter
            // The selected frame rate, always: images are generated at it, and for video it
            // caps the output rate (FrameRateEffect then makes the file exactly this rate,
            // duplicating frames when the selected rate is above the source).
            .setFrameRate(fps)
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

    /** Pixel size of the video track in a finished export file; null when it cannot be read. */
    private fun outputVideoSize(file: File): Pair<Int, Int>? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            val format = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: return null
            val w = format.getInteger(MediaFormat.KEY_WIDTH)
            val h = format.getInteger(MediaFormat.KEY_HEIGHT)
            if (w > 0 && h > 0) w to h else null
        } catch (e: Exception) {
            Log.w(TAG, "Could not verify exported size", e)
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
