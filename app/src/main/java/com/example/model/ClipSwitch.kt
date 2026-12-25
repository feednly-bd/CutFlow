package com.example.model

import com.example.viewmodel.EditorTimelineHelpers

/**
 * The "Switch" tool: moves the selected item between the main and the overlay timeline. The id stays the same,
 * and the picture keeps its size, position and edits on the canvas.
 *
 * [sourceRatio] is the media's width / height (0 = unknown). It is needed because a main clip's scale 1 means
 * "fitted to the canvas", while an overlay's scale 1 means its own small box.
 */
object ClipSwitch {

    private fun overlayScalePerMainScale(p: EditorProject, sourceRatio: Float, crop: NormalizedRect): Float =
        OverlayFit.scaleFor(
            if (p.fitModeFill) OverlayFitMode.FILL else OverlayFitMode.FIT, p.canvasSpec, sourceRatio, crop
        )

    /** Main clip -> overlay at the same time, on the top overlay row. */
    fun toOverlay(p: EditorProject, clipId: String, sourceRatio: Float): EditorProject {
        val clip = p.clips.firstOrNull { it.id == clipId } ?: return p
        val k = overlayScalePerMainScale(p, sourceRatio, clip.cropRect)
        val layer = PipLayer(
            id = clip.id,
            uri = clip.uri,
            isVideo = clip.type == ClipMediaType.VIDEO && !clip.isFreezeFrame,
            title = clip.title,
            startTimeMs = p.mainClipStartMs(clip.id),
            sourceDurationMs = clip.sourceDurationMs,
            trimStartMs = clip.trimStartMs,
            trimEndMs = clip.trimEndMs,
            offsetX = clip.offsetX,
            offsetY = clip.offsetY,
            scale = clip.scale * k,
            rotationDegrees = clip.rotationDegrees,
            flipH = clip.flipH,
            flipV = clip.flipV,
            opacity = clip.opacity,
            volume = clip.volume,
            isMuted = clip.isMuted,
            speed = clip.speed,
            cropRect = clip.cropRect,
            adjust = clip.adjust,
            filter = clip.filter,
            filterIntensity = clip.filterIntensity,
            effect = clip.effect,
            effectIntensity = clip.effectIntensity,
            effectOffsetMs = clip.effectOffsetMs,
            effectDurationMs = clip.effectDurationMs,
            effectOnClip = clip.effectOnClip,
            effectLeadMs = clip.effectLeadMs,
            effectSpeed = clip.effectSpeed,
            effectSize = clip.effectSize,
            effectBlend = clip.effectBlend,
            effectRef = clip.effectRef,
            cutout = clip.cutout,
            mask = clip.mask,
            animation = clip.animation,
            keyframes = clip.keyframes.map { it.copy(transform = it.transform.copy(scale = it.transform.scale * k)) },
            proxyUri = clip.proxyUri,
            sourceFps = clip.sourceFps,
            sourceWidth = clip.sourceWidth,
            sourceHeight = clip.sourceHeight,
            templateSpeed = clip.templateSpeed,
            mainClip = clip
        )
        return p.copy(clips = p.clips.filterNot { it.id == clipId }, pipLayers = p.pipLayers + layer)
    }

    /** Overlay -> main clip, inserted at the main-timeline cut nearest to where the overlay started. */
    fun toMain(p: EditorProject, layerId: String, sourceRatio: Float, thumbnails: List<String>): EditorProject {
        val l = p.pipLayers.firstOrNull { it.id == layerId } ?: return p
        val k = overlayScalePerMainScale(p, sourceRatio, l.cropRect)
        // Settings only a main clip has (transition, background, stabilizer, reverse...) come back if this
        // overlay was a main clip before and still shows the same media.
        val base = l.mainClip?.takeIf { it.uri == l.uri } ?: MediaClip(
            uri = l.uri,
            type = if (l.isVideo) ClipMediaType.VIDEO else ClipMediaType.IMAGE,
            sourceWidth = if (sourceRatio > 0f) (sourceRatio * 1000).toInt() else 0,
            sourceHeight = if (sourceRatio > 0f) 1000 else 0
        )
        val clip = base.copy(
            id = l.id,
            title = l.title,
            sourceDurationMs = l.sourceDurationMs,
            trimStartMs = l.trimStartMs,
            trimEndMs = l.trimEndMs,
            offsetX = l.offsetX,
            offsetY = l.offsetY,
            scale = l.scale / k,
            rotationDegrees = l.rotationDegrees,
            flipH = l.flipH,
            flipV = l.flipV,
            opacity = l.opacity,
            volume = l.volume,
            isMuted = l.isMuted,
            speed = l.speed,
            cropRect = l.cropRect,
            adjust = l.adjust,
            filter = l.filter,
            filterIntensity = l.filterIntensity,
            effect = l.effect,
            effectIntensity = l.effectIntensity,
            effectOffsetMs = l.effectOffsetMs,
            effectDurationMs = l.effectDurationMs,
            effectOnClip = l.effectOnClip,
            effectLeadMs = l.effectLeadMs,
            effectSpeed = l.effectSpeed,
            effectSize = l.effectSize,
            effectBlend = l.effectBlend,
            effectRef = l.effectRef,
            cutout = l.cutout,
            mask = l.mask,
            animation = l.animation,
            keyframes = l.keyframes.map { it.copy(transform = it.transform.copy(scale = it.transform.scale / k)) },
            proxyUri = l.proxyUri,
            sourceFps = l.sourceFps,
            templateSpeed = l.templateSpeed,
            thumbnailUris = thumbnails.ifEmpty { base.thumbnailUris }
        )
        val at = EditorTimelineHelpers.insertionIndexForPlayhead(p.clips, l.startTimeMs)
        return p.copy(
            clips = p.clips.toMutableList().apply { add(at, clip) },
            pipLayers = p.pipLayers.filterNot { it.id == layerId },
            // Lane effects that were aimed at this overlay now aim at the main picture.
            effectLayers = p.effectLayers.map { fx ->
                if (fx.pipId != layerId && fx.objects?.contains(layerId) != true) fx
                else fx.copy(
                    pipId = fx.pipId?.takeIf { it != layerId },
                    objects = fx.objects?.map { if (it == layerId) FX_MAIN else it }?.distinct()
                )
            }
        )
    }
}
