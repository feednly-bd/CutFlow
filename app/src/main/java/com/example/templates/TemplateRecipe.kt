package com.example.templates

import com.example.model.BackgroundConfig
import com.example.model.BackgroundMode
import com.example.model.EditorProject
import com.example.model.EffectLayer
import com.example.model.PipBlend
import kotlin.math.abs

/**
 * A template "recipe" is the edit structure of the exported video, kept as DATA ONLY. Nothing in it is a file:
 * the only thing uploaded for a template is the complete exported MP4. The recipe describes how that video was made:
 *  - every main-timeline clip is a media slot (timing, speed, trim length, crop/transform, filters, effects,
 *    transitions, animations, keyframes are kept);
 *  - every overlay (picture-in-picture) layer is a media slot too, with its position, size, rotation, start time,
 *    effects, masks, animation and keyframes;
 *  - text and sticker layers, effect layers, the canvas, blur/colour/gradient backgrounds and the lane order are
 *    kept as they are;
 *  - music / voiceover tracks keep their settings (start, trim, volume, fades) but not their file.
 *
 * Slot order (used when the user fills a template): main-timeline clips first, then overlays in layer order.
 */
object TemplateRecipe {

    /** Prefix of a reference to a file that is stored WITH the template (e.g. "tplasset:3"). */
    const val ASSET_PREFIX = "tplasset:"
    fun assetRef(index: Int) = "$ASSET_PREFIX$index"
    fun assetIndexOf(ref: String?): Int? =
        if (ref != null && ref.startsWith(ASSET_PREFIX)) ref.removePrefix(ASSET_PREFIX).toIntOrNull() else null

    /**
     * What the system decides by itself for every clip slot (main clips first, then overlays): true = Enabled (the
     * user may replace it), false = Disabled. An overlay that uses a Blend effect is always Disabled: it only makes
     * sense with the exact picture the creator used. Everything else starts Enabled.
     */
    fun autoEnabled(p: EditorProject): List<Boolean> =
        p.clips.map { true } + p.pipLayers.map { it.blendMode == PipBlend.NORMAL }

    /**
     * Builds the recipe. [enabled] = which slots the user may replace (null = all, the old behaviour). A Disabled
     * slot keeps its media: the file is handed to [assets] and the recipe only carries a "tplasset:N" reference.
     * When [assets] is given, sticker pictures and picture backgrounds are stored the same way instead of being dropped.
     */
    fun fromProject(
        p: EditorProject,
        enabled: List<Boolean>? = null,
        assets: MutableList<TemplateAsset>? = null
    ): EditorProject {
        val starts = clipStarts(p)
        val flags = enabled ?: List(p.clips.size + p.pipLayers.size) { true }
        require(flags.size == p.clips.size + p.pipLayers.size) { "The clip selection does not match the project." }
        val bySource = HashMap<String, Int>()
        /** Gives a file its place in the asset list (the same file is stored only once) and returns its reference. */
        fun asset(source: String?): String? {
            if (assets == null || source.isNullOrBlank()) return null
            val n = bySource.getOrPut(source) { assets.size.also { assets += TemplateAsset(it, source) } }
            return assetRef(n)
        }
        fun BackgroundConfig.stored(): BackgroundConfig {
            val ref = if (mode == BackgroundMode.IMAGE) asset(imageUri) else null
            return when {
                ref != null -> copy(imageUri = ref)
                else -> withoutPicture()
            }
        }
        val mainCount = p.clips.size
        return p.copy(
            id = "",
            name = "",
            coverUri = null,
            isTemplateLocked = false,
            // a downloaded sticker picture is a file of THIS device: it is stored with the template, or (without
            // assets) other devices draw the sticker's glyph instead
            stickerLayers = p.stickerLayers.map { it.copy(imagePath = asset(it.imagePath)) },
            pipLayers = p.pipLayers.mapIndexed { j, l ->
                if (flags[mainCount + j]) {
                    l.copy(uri = "", proxyUri = null, mainClip = null, templateLocked = false).anchored(p, starts)
                } else {
                    // Disabled overlay: its media travels with the template
                    val ref = asset(l.uri)
                    l.copy(uri = ref ?: "", proxyUri = null, mainClip = null, templateLocked = ref != null)
                        .anchored(p, starts)
                }
            },
            // settings only: the audio file is never stored (and neither is its drawn waveform)
            audioLayers = p.audioLayers.map { it.copy(uri = "", waveformSamples = emptyList()) },
            globalBackground = p.globalBackground.stored(),
            clips = p.clips.mapIndexed { i, c ->
                if (flags[i]) {
                    c.copy(
                        uri = "",
                        reversedUri = null,
                        originalUri = null,
                        isReversed = false,
                        proxyUri = null,
                        thumbnailUris = emptyList(),
                        isFreezeFrame = false,
                        templateLocked = false,
                        background = c.background.stored()
                    )
                } else {
                    // Disabled clip: the exact file the creator used (the reversed render when it is reversed)
                    val ref = asset(c.activeUri)
                    c.copy(
                        uri = ref ?: "",
                        reversedUri = null,
                        originalUri = null,
                        isReversed = false,
                        proxyUri = null,
                        thumbnailUris = emptyList(),
                        templateLocked = ref != null,
                        background = c.background.stored()
                    )
                }
            }
        )
    }

    /**
     * A picture background is a file, so it is not stored. It becomes a blurred background (the closest look that
     * needs no file); blur / colour / gradient settings are kept exactly.
     */
    private fun BackgroundConfig.withoutPicture() =
        if (mode == BackgroundMode.IMAGE) copy(mode = BackgroundMode.BLUR, imageUri = null) else copy(imageUri = null)

    /**
     * Effect layers point at overlays by id. When a user's project gets new overlay ids, every pointer must follow,
     * otherwise an effect that was aimed at an overlay would silently fall back to the main picture.
     */
    fun remapOverlayIds(layers: List<EffectLayer>, idMap: Map<String, String>): List<EffectLayer> =
        layers.map { l ->
            l.copy(
                pipId = l.pipId?.let { idMap[it] ?: it },
                objects = l.objects?.map { idMap[it] ?: it }
            )
        }

    /**
     * True when the length of the exported file fits this project. Catches cut-off or otherwise broken files: the
     * export is as long as the project (the main layer, or up to the last item that sticks out of it).
     */
    fun durationFitsProject(videoMs: Long, p: EditorProject): Boolean {
        if (videoMs <= 0L) return false
        val expected = listOf(p.mainTrackDurationMs, p.playbackEndMs, p.totalDurationMs)
        return expected.any { abs(videoMs - it) <= maxOf(1_500L, it / 20) }
    }

    /** Start (on the main timeline) of every main clip. */
    private fun clipStarts(p: EditorProject): List<Long> {
        var t = 0L
        return p.clips.map { c -> t.also { t += c.timelineDurationMs } }
    }

    /** Remembers which main clip an overlay starts in and how far into it, so it can follow that clip later. */
    private fun com.example.model.PipLayer.anchored(p: EditorProject, starts: List<Long>): com.example.model.PipLayer {
        if (p.clips.isEmpty()) return copy(anchorClipIndex = -1, anchorOffsetMs = 0L)
        val total = p.mainTrackDurationMs
        if (startTimeMs >= total) return copy(anchorClipIndex = -1, anchorOffsetMs = 0L)
        val idx = starts.indexOfLast { it <= startTimeMs }.coerceAtLeast(0)
        return copy(anchorClipIndex = idx, anchorOffsetMs = (startTimeMs - starts[idx]).coerceAtLeast(0L))
    }

    /**
     * Puts every anchored overlay back where it belongs relative to the CURRENT main clips. Needed whenever a clip's
     * length differs from the creator's (a short video can't always fill its slot, keyframes change a length):
     * an overlay that sat at the cut between two clips stays exactly at that cut instead of drifting.
     */
    fun reanchor(p: EditorProject): EditorProject {
        if (p.pipLayers.none { it.anchorClipIndex >= 0 }) return p
        val starts = clipStarts(p)
        return p.copy(pipLayers = p.pipLayers.map { l ->
            val i = l.anchorClipIndex
            if (i < 0 || i >= starts.size) l else l.copy(startTimeMs = starts[i] + l.anchorOffsetMs)
        })
    }

    /** Legacy: older templates embedded a picture background as "data:image/jpeg;base64,..." in the recipe. */
    const val BG_DATA_PREFIX = "data:image/jpeg;base64,"

    /** Legacy: templates published by older app versions refer to uploaded music as "tplaudio:N". */
    const val AUDIO_REF_PREFIX = "tplaudio:"
    fun audioIndexOf(uri: String): Int? =
        if (uri.startsWith(AUDIO_REF_PREFIX)) uri.removePrefix(AUDIO_REF_PREFIX).toIntOrNull() else null

    /** The slots a user fills, in order: main clips first, then overlays. Lengths are timeline lengths. */
    fun slots(p: EditorProject): List<com.example.templates.TemplateSlot> =
        p.clips.map {
            com.example.templates.TemplateSlot(
                it.timelineDurationMs, it.type == com.example.model.ClipMediaType.VIDEO, false, it.templateLocked
            )
        } + p.pipLayers.map {
            com.example.templates.TemplateSlot(it.timelineDurationMs, it.isVideo, true, it.templateLocked)
        }

    /** Number of clip slots in this recipe (Enabled and Disabled): main clips + overlay layers. */
    fun slotCount(p: EditorProject): Int = p.clips.size + p.pipLayers.size

    /** Number of media files a user has to supply: the Enabled slots only. */
    fun userSlotCount(p: EditorProject): Int =
        p.clips.count { !it.templateLocked } + p.pipLayers.count { !it.templateLocked }

    /** Nearest well-known aspect label for the feed badge. */
    fun aspectLabel(p: EditorProject): String {
        val r = p.canvasRatio
        val known = listOf("9:16" to 9f / 16, "16:9" to 16f / 9, "1:1" to 1f, "4:5" to 0.8f, "4:3" to 4f / 3, "3:4" to 0.75f)
        return known.minByOrNull { abs(it.second - r) }?.takeIf { abs(it.second - r) < 0.05f }?.first ?: "custom"
    }
}

/**
 * How a user's media is fitted into a template slot WITHOUT changing the slot's length on the timeline
 * (music, overlays, text and transitions are timed against it):
 *  - a long video uses the first part of itself (the user can move that window with Trim afterwards);
 *  - a video shorter than the slot is slowed down just enough to fill it (never slower than 0.25x);
 *  - a photo simply lasts as long as the slot.
 */
object TemplateFit {
    data class Fit(val sourceMs: Long, val trimEndMs: Long, val speed: Float)

    fun fit(
        isVideo: Boolean,
        sourceMs: Long,
        spanMs: Long,
        slotSpeed: Float,
        slotTimelineMs: Long,
        hasKeyframes: Boolean,
        minSpan: Long
    ): Fit {
        if (!isVideo) {
            val span = spanMs.coerceAtLeast(minSpan)
            return Fit(maxOf(sourceMs, span), span, 1f)
        }
        val src = sourceMs.coerceAtLeast(minSpan)
        if (src >= spanMs) return Fit(src, spanMs, slotSpeed)
        // shorter than the slot
        if (hasKeyframes || slotTimelineMs <= 0L) return Fit(src, src, slotSpeed)
        val speed = (src.toFloat() / slotTimelineMs).coerceIn(0.25f, 4f)
        return Fit(src, src, speed)
    }
}
