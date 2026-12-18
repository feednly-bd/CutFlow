package com.example.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class AspectRatioPreset(val label: String, val ratioW: Float, val ratioH: Float) {
    // One shared size list: the Crop panel and the Canvas panel show exactly these sizes, in this order.
    RATIO_1_1("1:1", 1f, 1f),
    RATIO_4_5("4:5", 4f, 5f),
    RATIO_9_16("9:16", 9f, 16f),
    RATIO_16_9("16:9", 16f, 9f),
    RATIO_4_3("4:3", 4f, 3f),
    RATIO_21_9("21:9", 21f, 9f)
}

@Serializable
enum class ExportResolution(val label: String, val shortTag: String, val targetShortSide: Int) {
    HD_720P("720p HD", "720p", 720),
    FHD_1080P("1080p Full HD", "1080p", 1080),
    UHD_4K("AI UHD 4K", "AI UHD", 2160)
}

@Serializable
enum class ExportFps(val fps: Int) {
    FPS_24(24),
    FPS_30(30),
    FPS_60(60)
}

@Serializable
enum class ClipMediaType { VIDEO, IMAGE }

@Serializable
enum class LayerType { VIDEO, IMAGE, PIP_VIDEO, PIP_IMAGE, AUDIO, TEXT, STICKER }

@Serializable
enum class VoiceEffectType(val label: String, val pitch: Float, val speedMul: Float, val echoMix: Float) {
    NONE("Original", 1.0f, 1.0f, 0f),
    DEEP("Deep", 0.72f, 0.98f, 0.08f),
    CHIPMUNK("High", 1.48f, 1.04f, 0f),
    ROBOT("Robot", 0.90f, 1.0f, 0.35f),
    ECHO("Echo", 1.0f, 1.0f, 0.55f),
    RADIO("Radio", 1.08f, 1.0f, 0.12f),
    MEGAPHONE("Megaphone", 1.18f, 1.0f, 0.25f)
}

@Serializable
enum class StabilizerLevel(val label: String, val zoomMargin: Float, val smoothingFactor: Float) {
    OFF("Off", 1.0f, 0f),
    LOW("Low", 1.06f, 0.35f),
    STANDARD("Standard", 1.12f, 0.65f),
    HIGH("High", 1.20f, 0.90f)
}

@Serializable
enum class FilterPreset(val label: String) {
    NONE("Original"),
    VIVID("Vivid"),
    TEAL_ORANGE("Teal & Orange"),
    CINEMA("Cinema"),
    NOIR("B&W Noir"),
    RETRO("Retro 90s"),
    COOL("Arctic"),
    WARM("Golden"),
    CYBER("Cyber"),
    SEPIA("Vintage")
}

@Serializable
enum class VideoEffectPreset(val label: String) {
    NONE("None"),
    // GPU "look" effects (EffectShader.kt) - identical in the preview and in the exported file.
    MONOCHROME_POP("Monochrome Pop"),
    RIPPLE("Ripple"),
    ASTRAL("Astral"),
    GLITCHY_DIGITS("Glitchy Digits"),
    SHINY_BILLBOARD("Shiny Billboard"),
    INTO_STARDUST("Into Stardust"),
    STRANGE_WORLD("Strange World"),
    CYBER_TRACKING("Cyber Tracking"),
    RGB_SPLIT("RGB Split"),
    RETRO_VHS("Retro VHS"),
    FILM_GRAIN("Film Grain"),
    DREAMY_GLOW("Dreamy Glow"),
    PIXELATE("Pixelate"),
    KALEIDOSCOPE("Kaleidoscope"),
    STROBE("Flash"),
    LIGHT_LEAK("Light Leak"),
    FISHEYE("Fisheye"),
    WAVY("Dizzy Wave"),
    HEARTBEAT("Heartbeat"),
    SNOWFALL("Snowfall"),
    SHAKE_PRO("Shake"),
    RETRO_TV("Retro TV"),
    MIRROR("Mirror"),
    ZOOM_BURST("Zoom Burst"),
    NEON_OUTLINE("Neon Outline"),
    RAINBOW("Rainbow"),
    // Older presets (kept so saved projects still open)
    GLITCH("RGB Glitch"),
    VHS("VHS Tape"),
    SPARKLE("Starlight"),
    ZOOM_PULSE("Beat Zoom"),
    CHROMATIC("Chromatic"),
    SHAKE("Camera Shake"),
    NEON_EDGE("Neon Edge"),
    DREAM_GLOW("Soft Glow"),
    /** A downloaded effect that brings its OWN shader (see CustomEffects). Which one is stored next to it as effectRef. */
    CUSTOM("Custom")
}

@Serializable
enum class AnimationType(val label: String) {
    NONE("None"),
    FADE("Fade"),
    SLIDE_UP("Slide Up"),
    SLIDE_DOWN("Slide Down"),
    SLIDE_LEFT("Slide Left"),
    SLIDE_RIGHT("Slide Right"),
    ZOOM_IN("Zoom In"),
    ZOOM_OUT("Zoom Out"),
    SPIN("Spin"),
    BOUNCE("Bounce")
}

@Serializable
enum class MaskShape(val label: String) {
    NONE("None"),
    LINEAR("Linear"),
    MIRROR("Mirror"),
    CIRCLE("Circle"),
    RECTANGLE("Film Frame"),
    HEART("Heart"),
    STAR("Star")
}

@Serializable
enum class CutoutMode(val label: String) {
    OFF("Off"),
    SMART_SUBJECT("Smart Subject"),
    CHROMA_GREEN("Green Screen"),
    CHROMA_BLUE("Blue Screen"),
    LUMA_KEY("Luma Key")
}

@Serializable
enum class BackgroundMode(val label: String) {
    NONE("None"),
    BLUR("Blur"),
    COLOR("Color"),
    GRADIENT("Gradient"),
    IMAGE("Image")
}

@Serializable
data class NormalizedRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val width: Float get() = (right - left).coerceIn(0.1f, 1f)
    val height: Float get() = (bottom - top).coerceIn(0.1f, 1f)
}

@Serializable
data class EnhanceParams(
    val brightness: Float = 0f,     // -1f..1f
    val contrast: Float = 0f,       // -1f..1f
    val saturation: Float = 0f,     // -1f..1f
    val exposure: Float = 0f,       // -1f..1f
    val temperature: Float = 0f,    // -1f..1f
    val sharpness: Float = 0f,      // 0f..1f
    val vignette: Float = 0f        // 0f..1f
)

@Serializable
data class CutoutParams(
    val mode: CutoutMode = CutoutMode.OFF,
    val keyColorArgb: Long = 0xFF00CC44L,
    val tolerance: Float = 0.35f,
    val feather: Float = 0.15f
)

@Serializable
data class MaskParams(
    val shape: MaskShape = MaskShape.NONE,
    /** Mask centre, as a fraction of the layer (0..1) - it can be dragged anywhere on the screen. */
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val scale: Float = 0.7f,
    /** Turn in the screen plane, degrees. */
    val rotation: Float = 0f,
    /** Old, never-used field. Kept only so saved projects still load; see [featherAmount]. */
    val feather: Float = 0.12f,
    /** Soft edge, 0 (sharp) .. 1 (very soft): the user sets it with the feather handle or the Feather slider. */
    val featherAmount: Float = 0f,
    /** 3D turn around the horizontal axis (shape leans back / forward), degrees, -MAX_TILT..MAX_TILT. */
    val tiltX: Float = 0f,
    /** 3D turn around the vertical axis (shape swings left / right), degrees, -MAX_TILT..MAX_TILT. */
    val tiltY: Float = 0f,
    val inverted: Boolean = false
) {
    companion object {
        const val MAX_TILT = 60f
        const val MIN_SCALE = 0.1f
        const val MAX_SCALE = 2.5f
    }
}

@Serializable
data class AnimationParams(
    val inType: AnimationType = AnimationType.NONE,
    val outType: AnimationType = AnimationType.NONE,
    val durationMs: Long = 500L
)

/** Animation played at the cut between a main-track clip and the NEXT clip. */
@Serializable
enum class TransitionType(val label: String, val animation: AnimationType) {
    NONE("None", AnimationType.NONE),
    FADE("Fade", AnimationType.FADE),
    SLIDE_LEFT("Slide Left", AnimationType.SLIDE_LEFT),
    SLIDE_RIGHT("Slide Right", AnimationType.SLIDE_RIGHT),
    SLIDE_UP("Slide Up", AnimationType.SLIDE_UP),
    SLIDE_DOWN("Slide Down", AnimationType.SLIDE_DOWN),
    ZOOM_IN("Zoom In", AnimationType.ZOOM_IN),
    ZOOM_OUT("Zoom Out", AnimationType.ZOOM_OUT)
}

/** [durationMs] is the whole transition: half plays at the end of the clip, half at the start of the next. */
@Serializable
data class TransitionParams(
    val type: TransitionType = TransitionType.NONE,
    val durationMs: Long = 600L
)

@Serializable
data class BackgroundConfig(
    val mode: BackgroundMode = BackgroundMode.NONE,
    val blurLevel: Int = 2, // 1..4
    val solidColorArgb: Long = 0xFF0E1117L,
    val gradientStartArgb: Long = 0xFF0F2027L,
    val gradientEndArgb: Long = 0xFF2C5364L,
    val imageUri: String? = null
)

@Serializable
data class MediaClip(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val type: ClipMediaType,
    val title: String = "Clip",
    val sourceDurationMs: Long = 5000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 5000L,
    val isReversed: Boolean = false,
    /** Cached reversed render (picture + sound) of the source span [reverseSrcStartMs, reverseSrcEndMs]. */
    val reversedUri: String? = null,
    /** While [isReversed], [uri] IS the reversed file and these hold what to restore on un-reverse. */
    val originalUri: String? = null,
    val originalSourceDurationMs: Long = 0L,
    val originalProxyUri: String? = null,
    val reverseSrcStartMs: Long = 0L,
    val reverseSrcEndMs: Long = 0L,
    val isFreezeFrame: Boolean = false,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false,
    val speed: Float = 1.0f,
    val pitchPreserved: Boolean = true,
    val voiceEnhance: Boolean = false,
    val voiceEffect: VoiceEffectType = VoiceEffectType.NONE,
    val rotationDegrees: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val scale: Float = 1.0f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val cropRect: NormalizedRect = NormalizedRect(),
    val enhance: EnhanceParams = EnhanceParams(),
    val filter: FilterPreset = FilterPreset.NONE,
    val filterIntensity: Float = 1.0f,
    val effect: VideoEffectPreset = VideoEffectPreset.NONE,
    val effectIntensity: Float = 0.7f,
    val effectOffsetMs: Long = 0L, // effect start, relative to this item
    val effectDurationMs: Long = -1L, // -1 = up to this item's end
    // true = the effect was added with this item selected: it sits ON the item (own span, selectable / deletable /
    // changeable right there) instead of in the effect lane.
    val effectOnClip: Boolean = false,
    // On-item effects only: how much of the effect has already played when this item starts (after a split the
    // second half carries on exactly where the first half stopped).
    val effectLeadMs: Long = 0L,
    // Extra effect controls (see effectControls()): animation speed, the effect's own size/amount knob, blend with the original.
    val effectSpeed: Float = 1f,
    val effectSize: Float = 1f,
    val effectBlend: Float = 1f,
    /** Catalog id of the downloaded effect when [effect] is CUSTOM (empty otherwise). */
    val effectRef: String = "",
    val stabilizer: StabilizerLevel = StabilizerLevel.OFF,
    val cutout: CutoutParams = CutoutParams(),
    val mask: MaskParams = MaskParams(),
    val opacity: Float = 1.0f,
    val animation: AnimationParams = AnimationParams(),
    val transition: TransitionParams = TransitionParams(),
    val background: BackgroundConfig = BackgroundConfig(),
    val thumbnailUris: List<String> = emptyList(),
    val keyframes: List<Keyframe> = emptyList(),
    /** The clip's OWN pixel size (after rotation). 0 = unknown. It is never changed by the canvas. */
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    /**
     * Permanent link to the lower-resolution editing proxy of [uri] (null = no proxy). The original file is never
     * modified or replaced; the proxy is only ever used for preview / timeline work, never for export.
     */
    val proxyUri: String? = null,
    /** Frame rate of the source video (0 = unknown). Used for frame-accurate splitting. */
    val sourceFps: Float = 0f,
    /** Template slots only: the speed the template's creator used (0 = not a template slot). Replacing the media restarts from it. */
    val templateSpeed: Float = 0f,
    /** Template slot the creator marked as NOT replaceable (Disabled): its media comes from the template itself. */
    val templateLocked: Boolean = false
) {
    val sourceRatio: Float get() = if (sourceWidth > 0 && sourceHeight > 0) sourceWidth.toFloat() / sourceHeight else 0f
    /** ORIGINAL source (or its reversed render). Export always reads this - never the proxy. */
    val activeUri: String get() = if (isReversed && !reversedUri.isNullOrBlank()) reversedUri else uri
    /** What preview / timeline decoding should read: the proxy when it exists and is readable, else the original. */
    val playbackUri: String
        get() = if (isReversed && !reversedUri.isNullOrBlank()) reversedUri
        else if (type == ClipMediaType.VIDEO && !isFreezeFrame) ProxyLink.resolve(uri, proxyUri) else uri
    val rawSpanMs: Long get() = (trimEndMs - trimStartMs).coerceAtLeast(200L)
    val timelineDurationMs: Long
        get() = if (type == ClipMediaType.IMAGE || isFreezeFrame) {
            rawSpanMs
        } else if (keyframes.isEmpty()) {
            (rawSpanMs / speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(200L)
        } else {
            KeyframeEngine.durationForSpanMs(baseTransform(), keyframes, rawSpanMs).coerceAtLeast(200L)
        }
}

/**
 * Turns the clip into its reversed version. The clip then simply points at the reversed file (picture and sound are
 * both already backwards in it), so preview, trimming, splitting and export need no special handling.
 * Reversed time t' maps to source time (srcEnd - t'), so the current trim is mirrored into the new file.
 */
fun MediaClip.asReversed(revUri: String, srcStartMs: Long, srcEndMs: Long): MediaClip {
    val span = (srcEndMs - srcStartMs).coerceAtLeast(200L)
    val ns = (srcEndMs - trimEndMs).coerceIn(0L, span - 200L)
    val ne = (srcEndMs - trimStartMs).coerceIn(ns + 200L, span)
    return copy(
        isReversed = true,
        reversedUri = revUri,
        originalUri = uri,
        originalSourceDurationMs = sourceDurationMs,
        originalProxyUri = proxyUri,
        reverseSrcStartMs = srcStartMs,
        reverseSrcEndMs = srcEndMs,
        uri = revUri,
        proxyUri = null,
        sourceDurationMs = span,
        trimStartMs = ns,
        trimEndMs = ne
    )
}

/** Back to the original file; the (possibly changed) trim is mirrored back onto the source timeline. */
fun MediaClip.asOriginal(): MediaClip {
    val o = originalUri ?: return copy(isReversed = false)
    val full = originalSourceDurationMs.coerceAtLeast(200L)
    val s = (reverseSrcEndMs - trimEndMs).coerceIn(0L, full - 200L)
    val e = (reverseSrcEndMs - trimStartMs).coerceIn(s + 200L, full)
    return copy(
        isReversed = false,
        uri = o,
        proxyUri = originalProxyUri,
        sourceDurationMs = full,
        originalUri = null,
        trimStartMs = s,
        trimEndMs = e
    )
}

@Serializable
data class PipLayer(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val isVideo: Boolean,
    val title: String = "Overlay",
    val startTimeMs: Long = 0L,
    val sourceDurationMs: Long = 4000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 4000L,
    val offsetX: Float = 0f, // normalized -0.5..0.5
    val offsetY: Float = 0f,
    val scale: Float = 0.45f,
    val rotationDegrees: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val opacity: Float = 1.0f,
    /** How this overlay blends with what is under it (see PipBlend). */
    val blendMode: PipBlend = PipBlend.NORMAL,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false,
    val speed: Float = 1.0f,
    val cropRect: NormalizedRect = NormalizedRect(),
    val enhance: EnhanceParams = EnhanceParams(),
    val filter: FilterPreset = FilterPreset.NONE,
    val filterIntensity: Float = 1.0f,
    val effect: VideoEffectPreset = VideoEffectPreset.NONE,
    val effectIntensity: Float = 0.7f,
    val effectOffsetMs: Long = 0L, // effect start, relative to this item
    val effectDurationMs: Long = -1L, // -1 = up to this item's end
    // true = the effect was added with this item selected: it sits ON the item (own span, selectable / deletable /
    // changeable right there) instead of in the effect lane.
    val effectOnClip: Boolean = false,
    // On-item effects only: how much of the effect has already played when this item starts (after a split the
    // second half carries on exactly where the first half stopped).
    val effectLeadMs: Long = 0L,
    // Extra effect controls (see effectControls()): animation speed, the effect's own size/amount knob, blend with the original.
    val effectSpeed: Float = 1f,
    val effectSize: Float = 1f,
    val effectBlend: Float = 1f,
    /** Catalog id of the downloaded effect when [effect] is CUSTOM (empty otherwise). */
    val effectRef: String = "",
    val cutout: CutoutParams = CutoutParams(),
    val mask: MaskParams = MaskParams(),
    val animation: AnimationParams = AnimationParams(),
    val rotationX: Float = 0f, // 3D tilt (degrees)
    val rotationY: Float = 0f,
    val keyframes: List<Keyframe> = emptyList(),
    /** 0 = no extension. Otherwise the total timeline length when the layer was stretched past its source. */
    val loopedDurationMs: Long = 0L,
    /** Permanent link to this layer's editing proxy (null = none). Preview only; export uses [uri]. */
    val proxyUri: String? = null,
    /** Frame rate of the source video (0 = unknown). Used for frame-accurate splitting. */
    val sourceFps: Float = 0f,
    /** Template slots only: the speed the template's creator used (0 = not a template slot). */
    val templateSpeed: Float = 0f,
    /** Template slot the creator marked as NOT replaceable (Disabled): its media comes from the template itself. */
    val templateLocked: Boolean = false,
    /**
     * Template recipes only: index of the main clip this overlay starts inside (-1 = not anchored, [startTimeMs] is
     * absolute). With [anchorOffsetMs] it keeps the overlay glued to its clip (e.g. exactly at the cut between two
     * clips) even when a user's media changes the clip lengths.
     */
    val anchorClipIndex: Int = -1,
    val anchorOffsetMs: Long = 0L,
    /** The main clip this overlay was before "Switch" moved it here (null = it never was one). See [ClipSwitch]. */
    val mainClip: MediaClip? = null,
    /**
     * Timeline row of this overlay (0 = top row). The row IS the layer order: an overlay on a higher row is drawn
     * above the ones below it. -1 = not placed yet (older projects / just added); see [resolveOverlayRows].
     */
    val trackIndex: Int = -1
) {
    /** Preview-side source: proxy when available, otherwise the original. Export reads [uri]. */
    val playbackUri: String get() = if (isVideo) ProxyLink.resolve(uri, proxyUri) else uri

    /** Length of ONE copy of the media on the timeline (trim window / speed). */
    val naturalDurationMs: Long
        get() {
            val span = (trimEndMs - trimStartMs).coerceAtLeast(300L)
            return if (!isVideo) span
            else if (keyframes.isEmpty()) (span / speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(300L)
            else KeyframeEngine.durationForSpanMs(baseTransform(), keyframes, span).coerceAtLeast(300L)
        }

    /**
     * Total length on the timeline = the trimmed media length. The layer never repeats (duplicates) its media;
     * [loopedDurationMs] is kept only so older saved projects still load, and is ignored.
     */
    val timelineDurationMs: Long get() = naturalDurationMs
    val endTimeMs: Long get() = startTimeMs + timelineDurationMs

    /** Always 1: overlays are never repeated. */
    val copyCount: Int get() = 1

    /** Time inside the media for a moment [localMs] after the layer started (clamped, never wraps). */
    fun loopedLocalMs(localMs: Long): Long =
        localMs.coerceIn(0L, (naturalDurationMs - 1L).coerceAtLeast(0L))
}

@Serializable
data class AudioLayer(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val title: String = "Audio Track",
    val startTimeMs: Long = 0L,
    val sourceDurationMs: Long = 8000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 8000L,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val speed: Float = 1.0f,
    val voiceEnhance: Boolean = false,
    val voiceEffect: VoiceEffectType = VoiceEffectType.NONE,
    val waveformSamples: List<Float> = emptyList(),
    /** Volume / speed keyframes, measured from the START of the layer (they move with it). */
    val keyframes: List<Keyframe> = emptyList()
) {
    val timelineDurationMs: Long
        get() = if (keyframes.isEmpty()) {
            ((trimEndMs - trimStartMs).coerceAtLeast(300L) / speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(300L)
        } else {
            KeyframeEngine.durationForSpanMs(baseTransform(), keyframes, (trimEndMs - trimStartMs).coerceAtLeast(300L))
                .coerceAtLeast(300L)
        }
    val endTimeMs: Long get() = startTimeMs + timelineDurationMs
}

@Serializable
enum class TextBgStyle(val label: String) {
    NONE("None"), BOX("Box"), SQUARE("Square"), PILL("Pill"), HIGHLIGHT("Highlight"), OUTLINE("Outline");

    val hasCorner: Boolean get() = this == BOX || this == HIGHLIGHT || this == OUTLINE
}

@Serializable
data class TextLayer(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "Double tap to edit",
    val startTimeMs: Long = 0L,
    val durationMs: Long = 3000L,
    val offsetX: Float = 0f,
    val offsetY: Float = 0.2f,
    val scale: Float = 1.0f,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 1.0f,
    val fontKey: String = "jakarta",
    val fontSizeSp: Float = 26f,
    val colorArgb: Long = 0xFFFFFFFFL,
    val bgColorArgb: Long = 0x00000000L,
    val strokeColorArgb: Long = 0xFF000000L,
    // Style: everything is off by default, so new text is plain
    val boldEnabled: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    // Shadow: OFF by default. (A new key on purpose: old projects stored "hasShadow": true automatically,
    // and that key is now ignored.) Blur and offsets are in layout units (dp of the canvas).
    val shadowEnabled: Boolean = false,
    val shadowColorArgb: Long = 0xFF000000L,
    val shadowBlur: Float = 6f,
    val shadowOpacity: Float = 0.7f,
    val shadowOffsetX: Float = 2f,
    val shadowOffsetY: Float = 3f,
    // Background behind the text; the colour is bgColorArgb (its alpha is replaced by bgOpacity)
    val bgStyle: TextBgStyle = TextBgStyle.NONE,
    val bgOpacity: Float = 1f,
    val bgPadding: Float = 0f,
    val bgCorner: Float = 8f,
    /** Line alignment inside the text box (matters for several lines). */
    val textAlign: TextAlignMode = TextAlignMode.LEFT,
    val animation: AnimationParams = AnimationParams(),
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val keyframes: List<Keyframe> = emptyList()
) {
    val endTimeMs: Long get() = startTimeMs + durationMs

    /** Shadow colour with the chosen opacity applied. */
    val shadowArgb: Int get() = withAlpha(shadowColorArgb, shadowOpacity)

    /** Background colour with the chosen opacity applied. */
    val backgroundArgb: Int get() = withAlpha(bgColorArgb, bgOpacity)

    /** Extra room around the text that the background "Size" control adds (0 without a background). */
    val bgExtra: Float get() = if (bgStyle == TextBgStyle.NONE) 0f else bgPadding

    private fun withAlpha(argb: Long, alpha: Float): Int =
        ((alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or (argb.toInt() and 0x00FFFFFF)
}

@Serializable
data class StickerLayer(
    val id: String = UUID.randomUUID().toString(),
    val stickerId: String,
    val glyph: String,
    val label: String,
    val startTimeMs: Long = 0L,
    val durationMs: Long = 3000L,
    val offsetX: Float = 0f,
    val offsetY: Float = -0.15f,
    val scale: Float = 1.0f,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 1.0f,
    val animation: AnimationParams = AnimationParams(),
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val keyframes: List<Keyframe> = emptyList(),
    /** Picture of a sticker downloaded from the catalog (private app file). Null / missing file: [glyph] is drawn. */
    val imagePath: String? = null
) {
    val endTimeMs: Long get() = startTimeMs + durationMs
}

/** The four horizontal lanes of the timeline. Their on-screen order is user-controlled. */
@Serializable
enum class TrackLane {
    MAIN, PIP, AUDIO, TEXT, EFFECT;

    companion object {
        val defaultOrder: List<TrackLane> = listOf(MAIN, PIP, AUDIO, TEXT, EFFECT)

        /** Guarantees every lane appears exactly once, whatever was stored. */
        fun normalize(order: List<TrackLane>): List<TrackLane> {
            val distinct = order.distinct()
            return distinct + entries.filter { it !in distinct }
        }
    }
}

/**
 * The timeline shows ONLY the lane(s) of the section the user picked in the bottom toolbar
 * (never every layer at once). The single "+" button of the toolbar adds to the shown section.
 */
/** Crop frame aspect presets of the freeform crop tool. */
enum class CropRatio(val label: String, val aspect: Float?) {
    FREE("Free", null),
    ORIGINAL("Original", null),
    R1_1("1:1", 1f),
    R4_5("4:5", 4f / 5f),
    R9_16("9:16", 9f / 16f),
    R16_9("16:9", 16f / 9f),
    R4_3("4:3", 4f / 3f),
    R21_9("21:9", 21f / 9f);

    /** Fixed-size presets (everything except the Free / Original crop modes), identical to the Canvas sizes. */
    val isSize: Boolean get() = aspect != null
}

enum class TimelineSection(val label: String, val lane: TrackLane) {
    VIDEO("Video", TrackLane.MAIN),
    OVERLAY("Overlay", TrackLane.PIP),
    AUDIO("Audio", TrackLane.AUDIO),
    TEXT("Text", TrackLane.TEXT),
    STICKER("Sticker", TrackLane.TEXT),
    EFFECT("Effect", TrackLane.EFFECT);

    companion object {
        /** The section that holds [target] (used to jump the timeline to a layer picked on the canvas). */
        fun forSelection(target: SelectionTarget): TimelineSection? = when (target) {
            SelectionTarget.None -> null
            is SelectionTarget.MainClip -> VIDEO
            is SelectionTarget.Pip -> OVERLAY
            is SelectionTarget.Audio -> AUDIO
            is SelectionTarget.Text -> TEXT
            is SelectionTarget.Sticker -> STICKER
        }
    }
}

/**
 * The bottom toolbar's own sections: one per timeline, plus Filter (it has no lane of its own and shares the main
 * timeline). Picking a section replaces the whole toolbar with ONLY that section's tools ([tools]).
 * Tools that act on a selected layer are listed by [EditorTool.toolsFor] and are shown once a layer is selected.
 */
enum class ToolbarSection(val label: String, val timeline: TimelineSection) {
    MAIN("Edit", TimelineSection.VIDEO),
    OVERLAY("Overlay", TimelineSection.OVERLAY),
    AUDIO("Audio", TimelineSection.AUDIO),
    TEXT("Text", TimelineSection.TEXT),
    STICKER("Stickers", TimelineSection.STICKER),
    EFFECT("Effects", TimelineSection.EFFECT),
    FILTER("Filters", TimelineSection.VIDEO);

    /**
     * Section-level tools (nothing selected). Every section has its own, separate toolbar:
     * - MAIN: only the "<" button (the "+" lives at the end of the main timeline itself)
     * - OVERLAY / TEXT: one centered "+" with its name (drawn by the toolbar, not a tool)
     * - AUDIO: Extract, Sounds, Record
     * - STICKER: opens its own panel directly, nothing else
     */
    val tools: List<EditorTool>
        get() = when (this) {
            MAIN, OVERLAY, TEXT, STICKER -> emptyList()
            AUDIO -> listOf(EditorTool.EXTRACT_AUDIO, EditorTool.SOUNDS, EditorTool.RECORD)
            EFFECT -> listOf(EditorTool.EFFECT)
            FILTER -> listOf(EditorTool.FILTER, EditorTool.ENHANCE)
        }

    /** Effect and Filter act on the clip under the playhead / selected clip, so they keep their own toolbar. */
    val ownsToolbarWhileSelected: Boolean get() = this == EFFECT || this == FILTER

    companion object {
        fun forSelection(target: SelectionTarget): ToolbarSection? = when (target) {
            SelectionTarget.None -> null
            is SelectionTarget.MainClip -> MAIN
            is SelectionTarget.Pip -> OVERLAY
            is SelectionTarget.Audio -> AUDIO
            is SelectionTarget.Text -> TEXT
            is SelectionTarget.Sticker -> STICKER
        }
    }
}

@Serializable
data class EditorProject(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Untitled Project",
    val updatedAt: Long = System.currentTimeMillis(),
    val coverUri: String? = null,
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
    val fitModeFill: Boolean = false,
    /** Canvas size in pixels taken from the first media (or typed by the user). 0 = use [aspectRatio] preset. */
    val customCanvasW: Int = 0,
    val customCanvasH: Int = 0,
    /** Once the user picks a canvas size by hand it is never replaced automatically again. */
    val canvasUserChosen: Boolean = false,
    val globalBackground: BackgroundConfig = BackgroundConfig(),
    val clips: List<MediaClip> = emptyList(),
    val pipLayers: List<PipLayer> = emptyList(),
    val audioLayers: List<AudioLayer> = emptyList(),
    val textLayers: List<TextLayer> = emptyList(),
    val stickerLayers: List<StickerLayer> = emptyList(),
    val details: List<DetailRegion> = emptyList(),
    /** Effects added to the Effect lane: each one is its own timeline item with its own window. */
    val effectLayers: List<EffectLayer> = emptyList(),
    val trackOrder: List<TrackLane> = TrackLane.defaultOrder,
    /**
     * Line (row, 0 = top) of every Audio / Text / Sticker / Effect item, by item id: what dragging an item up or down
     * changes. See [LaneTracks]. Items without an entry are packed onto the first free line.
     */
    val laneRows: Map<String, Int> = emptyMap(),
    /**
     * True for a project created from an online template: the user may only fill the template's media slots
     * and export. The editor opens in a read-only mode and the project can't be re-published as a template.
     */
    val isTemplateLocked: Boolean = false
) {
    /**
     * The unified canvas specification (original canvas resolution): the custom size (taken from the first media
     * or typed by the user) when set, otherwise the preset ratio at 1080 px. Older saved projects that only have
     * a preset (customCanvasW/H = 0) therefore keep working with a valid, never zero-size canvas.
     * Preview, tools, overlays and export ALL derive their geometry from this value.
     */
    val canvasSpec: CanvasSpec
        get() = CanvasSpec.orNull(customCanvasW, customCanvasH) ?: CanvasSpec.fromPreset(aspectRatio)

    /** Width / height of the canvas (see [canvasSpec]). */
    val canvasRatio: Float get() = canvasSpec.aspectRatio
    val hasCustomCanvas: Boolean get() = customCanvasW > 0 && customCanvasH > 0

    val mainTrackDurationMs: Long get() = clips.sumOf { it.timelineDurationMs }

    /** The playhead may never leave the main layer: its length, or the whole project while there is no clip yet. */
    val playheadLimitMs: Long get() = if (clips.isEmpty()) totalDurationMs else mainTrackDurationMs
    /** How far the playhead may be scrolled / parked: to the end of the last item on ANY timeline. */
    val seekLimitMs: Long get() = maxOf(playheadLimitMs, playbackEndMs)
    /**
     * End of the LAST item on any timeline (main, overlay, audio, text, sticker, effect). Playback may run past the
     * end of the main layer up to here; equals [mainTrackDurationMs] when nothing sticks out beyond the main layer.
     */
    val playbackEndMs: Long
        get() = maxOf(
            mainTrackDurationMs,
            pipLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            audioLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            textLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            stickerLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            effectLayers.maxOfOrNull { it.endMs } ?: 0L
        )
    val totalDurationMs: Long
        get() = maxOf(
            mainTrackDurationMs,
            pipLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            audioLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            textLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            stickerLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            1000L
        )
}

sealed interface SelectionTarget {
    data object None : SelectionTarget
    data class MainClip(val clipId: String, val isVideo: Boolean) : SelectionTarget
    data class Pip(val layerId: String, val isVideo: Boolean) : SelectionTarget
    data class Audio(val layerId: String) : SelectionTarget
    data class Text(val layerId: String) : SelectionTarget
    data class Sticker(val layerId: String) : SelectionTarget

    val layerType: LayerType?
        get() = when (this) {
            None -> null
            is MainClip -> if (isVideo) LayerType.VIDEO else LayerType.IMAGE
            is Pip -> if (isVideo) LayerType.PIP_VIDEO else LayerType.PIP_IMAGE
            is Audio -> LayerType.AUDIO
            is Text -> LayerType.TEXT
            is Sticker -> LayerType.STICKER
        }
}

/**
 * All 29 mandatory tools + contextual edit trigger, strictly mapped per layer type
 * so irrelevant tools are NEVER shown on a selected layer.
 */
enum class EditorTool(val label: String) {
    // Root / Project Tools & Layer Addition
    CANVAS("Canvas"),
    AUDIO("Audio"),
    TEXT("Text"),
    STICKER("Stickers"),
    PIP("Overlay"),
    EFFECT("Effects"),
    FILTER("Filters"),
    BACKGROUND("Background"),
    CAPTURE("Capture"),

    // Clip / Layer Contextual Tools
    EDIT_TEXT("Edit Text"),
    TEXT_STYLE("Style"),
    TEXT_SHADOW("Shadow"),
    TEXT_BACKGROUND("Text BG"),
    CHANGE_STICKER("Change"),
    SPLIT("Split"),
    PRECUT("Precut"),
    VOLUME("Volume"),
    SPEED("Speed"),
    ANIMATION("Animations"),
    TRANSITION("Transition"),
    ENHANCE("Adjust"),
    STABILIZER("Stabilizer"),
    CROP("Crop"),
    ROTATE("Rotate"),
    OPACITY("Opacity"),
    BLEND("Blend"),
    FIT_FILL("Fit / Fill"),
    CUTOUT("Cutout"),
    MASK("Mask"),
    SWITCH("Switch"),
    REPLACE("Replace"),
    DUPLICATE("Duplicate"),
    COPY("Copy"),
    KEYFRAME("Keyframe"),
    FREEZE("Freeze"),
    REVERSE("Reverse"),
    VOICE_ENHANCE("Enhance Voice"),
    VOICE_EFFECT("Audio Effects"),
    DELETE("Delete"),

    // Placeholders: UI slot + icon exist, the feature itself is not built yet (see isPlaceholder).
    TRANSFORM("Transform"),
    AUTO_REFRAME("Auto Reframe"),
    EXTRACT_AUDIO("Extract Audio"),
    ISOLATE_VOICE("Isolate Voice"),
    REDUCE_NOISE("Reduce Noise"),

    // Selected audio layer: opens the audio editor (waveform, trim, fade in / out)
    EDIT_AUDIO("Edit"),

    // Audio section toolbar actions
    SOUNDS("Sounds"),
    RECORD("Record");

    /** True while the feature is not implemented yet; tapping it only shows a "coming soon" banner. */
    val isPlaceholder: Boolean
        get() = this == AUTO_REFRAME || this == ISOLATE_VOICE || this == REDUCE_NOISE

    companion object {
        /** Root toolbar order: Edit, Overlay, Audio, Text, Effects, Filters, Stickers, Canvas, Background
         *  ("Edit" is the main-timeline section, not a tool, so it is added by the toolbar itself). */
        val rootTools: List<EditorTool> = listOf(
            PIP, AUDIO, TEXT, EFFECT, FILTER, STICKER, CANVAS, BACKGROUND
        )

        fun toolsFor(layerType: LayerType?): List<EditorTool> = when (layerType) {
            null -> rootTools
            // Main timeline clip: the requested order first, then the existing extras that are not in
            // the requested list (so no current feature disappears).
            LayerType.VIDEO -> listOf(
                SPLIT, VOLUME, ANIMATION, EFFECT, DELETE, SPEED, CROP, DUPLICATE, REPLACE, PIP,
                ENHANCE, FILTER, OPACITY, TRANSFORM, AUTO_REFRAME, EXTRACT_AUDIO, ISOLATE_VOICE,
                REDUCE_NOISE, VOICE_EFFECT, VOICE_ENHANCE, FREEZE, REVERSE, MASK,
                PRECUT, TRANSITION, STABILIZER, ROTATE, CUTOUT, SWITCH, BACKGROUND, CAPTURE
            )
            LayerType.IMAGE -> listOf(
                SPLIT, ANIMATION, TRANSITION, EFFECT, FILTER, ENHANCE, CROP, ROTATE,
                OPACITY, CUTOUT, MASK, BACKGROUND, SWITCH, REPLACE,
                DUPLICATE, CAPTURE, DELETE
            )
            LayerType.PIP_VIDEO -> listOf(
                SPLIT, VOLUME, SPEED, ANIMATION, EFFECT, FILTER, ENHANCE,
                CROP, FIT_FILL, ROTATE, OPACITY, BLEND, CUTOUT, MASK, SWITCH, REPLACE, COPY, DUPLICATE, DELETE
            )
            LayerType.PIP_IMAGE -> listOf(
                SPLIT, ANIMATION, EFFECT, FILTER, ENHANCE, CROP, FIT_FILL, ROTATE,
                OPACITY, BLEND, CUTOUT, MASK, SWITCH, REPLACE, COPY, DUPLICATE, DELETE
            )
            LayerType.AUDIO -> listOf(
                EDIT_AUDIO, SPLIT, VOLUME, SPEED, VOICE_ENHANCE, ISOLATE_VOICE, REDUCE_NOISE, VOICE_EFFECT,
                REPLACE, COPY, DUPLICATE, DELETE
            )
            LayerType.TEXT -> listOf(
                EDIT_TEXT, TEXT_STYLE, TEXT_SHADOW, TEXT_BACKGROUND, ANIMATION, OPACITY, ROTATE, SPLIT, COPY, DUPLICATE, DELETE
            )
            LayerType.STICKER -> listOf(
                CHANGE_STICKER, ANIMATION, OPACITY, ROTATE, SPLIT, COPY, DUPLICATE, DELETE
            )
        }
    }
}
