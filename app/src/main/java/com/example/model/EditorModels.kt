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
    // Shown in exactly this order on the Export screen. [targetShortSide] is the SHORT side of the
    // exported frame in pixels, so the same option is 1920x1080 on a 16:9 canvas and 1080x1920 on 9:16.
    HD_720P("720p HD", "720p", 720),
    FHD_1080P("1080p Full HD", "1080p", 1080),
    QHD_2K("2K", "2K", 1440),
    UHD_4K("AI UHD 4K", "AI UHD", 2160)
}

@Serializable
enum class ExportFps(val fps: Int) {
    // Shown in exactly this order on the Export screen.
    FPS_24(24),
    FPS_25(25),
    FPS_30(30),
    FPS_50(50),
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
    // More presets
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
    BOUNCE("Bounce"),
    // Appended last so existing ordinals never shift. Staged bar/separator/text
    // reveal drawn inside the text renderers; see CinematicBarReveal.
    BAR_REVEAL("Bar Reveal"),
    // Letters appear one by one (entrance) / disappear one by one (exit),
    // drawn inside the text renderers like BAR_REVEAL.
    TYPEWRITER("Typewriter")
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

/**
 * Width / height of the CROPPED part of media whose own ratio is [sourceRatio].
 * Canvas Fit and Fit / Fill must work from this cropped size, never the original.
 */
fun croppedRatio(sourceRatio: Float, crop: NormalizedRect): Float =
    if (sourceRatio > 0f) sourceRatio * crop.width / crop.height else 0f

@Serializable
data class CutoutParams(
    val mode: CutoutMode = CutoutMode.OFF,
    val keyColorArgb: Long = 0xFF00CC44L,
    val tolerance: Float = 0.35f,
    val feather: Float = 0.15f,
    /** Image background removal: the picture before removal (for Restore) and the transparent PNG. */
    val originalUri: String = "",
    val resultUri: String = ""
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
    val inverted: Boolean = false,
    /**
     * "Radius": rounds ONLY the corners of the picture / video itself, whatever the mask shape is (also with no
     * shape). 0 = square corners .. 1 = as round as possible (half of the shorter side). Not animated by keyframes.
     */
    val cornerRadius: Float = 0f
) {
    companion object {
        const val MAX_TILT = 60f
        const val MIN_SCALE = 0.1f
        const val MAX_SCALE = 10f
    }
}

/**
 * The settings of ONE animation (one direction + one type): how long it runs,
 * how long it waits before it starts, and how strong the motion is
 * (1 = the gallery motion exactly, 0 = no travel, 2 = twice the travel).
 * Every animation keeps its own [AnimationSetting]; changing one animation's
 * sliders never changes another animation's.
 */
@Serializable
data class AnimationSetting(
    val durationMs: Long = 500L,
    val delayMs: Long = 0L,
    val intensity: Float = 1f,
    /** LINEAR | EASE_IN | EASE_OUT | EASE_IN_OUT (see OverlayAnimation). */
    val easing: String = "LINEAR"
) {
    fun clamped(): AnimationSetting = AnimationSetting(
        durationMs = durationMs.coerceIn(50L, 10000L),
        delayMs = delayMs.coerceIn(0L, 5000L),
        intensity = intensity.coerceIn(0f, 2f),
        easing = if (easing in EASINGS) easing else "LINEAR"
    )

    companion object {
        val EASINGS = setOf("LINEAR", "EASE_IN", "EASE_OUT", "EASE_IN_OUT")
    }
}

@Serializable
data class AnimationParams(
    val inType: AnimationType = AnimationType.NONE,
    val outType: AnimationType = AnimationType.NONE,
    /** Entrance duration. Kept as the first duration field so old projects load unchanged. */
    val durationMs: Long = 500L,
    val delayMs: Long = 0L,
    val intensity: Float = 1f,
    val easing: String = "LINEAR",
    /** Exit settings; null = the exit uses the entrance values (old projects). */
    val outDurationMs: Long? = null,
    val outDelayMs: Long? = null,
    val outIntensity: Float? = null,
    val outEasing: String? = null,
    /**
     * Each animation's own remembered settings, keyed "IN:<type>" / "OUT:<type>".
     * Selecting an animation restores ITS settings from here (or the defaults);
     * the previously selected animation's sliders are never carried over.
     */
    val settingsByType: Map<String, AnimationSetting> = emptyMap()
) {
    val inSetting: AnimationSetting
        get() = AnimationSetting(durationMs, delayMs, intensity, easing).clamped()

    val outSetting: AnimationSetting
        get() = AnimationSetting(
            outDurationMs ?: durationMs, outDelayMs ?: delayMs, outIntensity ?: intensity,
            outEasing ?: easing
        ).clamped()

    fun setting(out: Boolean): AnimationSetting = if (out) outSetting else inSetting

    fun typeOf(out: Boolean): AnimationType = if (out) outType else inType

    private fun key(out: Boolean, type: AnimationType): String =
        (if (out) "OUT:" else "IN:") + type.name

    /** This animation with [setting] for the entrance ([out] = false) or the exit. */
    fun withSetting(out: Boolean, setting: AnimationSetting): AnimationParams {
        val s = setting.clamped()
        val type = typeOf(out)
        val remembered = if (type == AnimationType.NONE) settingsByType
            else settingsByType + (key(out, type) to s)
        return if (out) {
            copy(
                outDurationMs = s.durationMs, outDelayMs = s.delayMs,
                outIntensity = s.intensity, outEasing = s.easing,
                settingsByType = remembered
            )
        } else {
            // Materialise the exit first, so changing the entrance can never
            // move an exit that was still sharing the entrance values.
            val o = outSetting
            copy(
                durationMs = s.durationMs, delayMs = s.delayMs, intensity = s.intensity,
                easing = s.easing,
                outDurationMs = if (outType == AnimationType.NONE) outDurationMs else o.durationMs,
                outDelayMs = if (outType == AnimationType.NONE) outDelayMs else o.delayMs,
                outIntensity = if (outType == AnimationType.NONE) outIntensity else o.intensity,
                outEasing = if (outType == AnimationType.NONE) outEasing else o.easing,
                settingsByType = remembered
            )
        }
    }

    /**
     * Select [type] as the entrance ([out] = false) or exit animation. The
     * animation being left keeps its settings in [settingsByType]; the newly
     * selected one starts from ITS OWN remembered settings, or the defaults
     * when it was never adjusted — never from the previous animation's values.
     */
    fun withType(out: Boolean, type: AnimationType): AnimationParams {
        val current = typeOf(out)
        if (current == type) return this
        var remembered = settingsByType
        if (current != AnimationType.NONE) {
            remembered = remembered + (key(out, current) to setting(out))
        }
        val restored = remembered[key(out, type)]?.clamped() ?: when (type) {
            // Staged animations start at their own natural length, not 500 ms.
            AnimationType.BAR_REVEAL ->
                AnimationSetting(CinematicBarReveal.DEFAULT_DURATION_MS)
            AnimationType.TYPEWRITER -> AnimationSetting(1400L)
            else -> AnimationSetting()
        }
        val base = copy(settingsByType = remembered)
        return if (out) {
            base.copy(
                outType = type,
                outDurationMs = restored.durationMs, outDelayMs = restored.delayMs,
                outIntensity = restored.intensity, outEasing = restored.easing
            )
        } else {
            val o = outSetting
            base.copy(
                inType = type,
                durationMs = restored.durationMs, delayMs = restored.delayMs,
                intensity = restored.intensity, easing = restored.easing,
                outDurationMs = if (outType == AnimationType.NONE) outDurationMs else o.durationMs,
                outDelayMs = if (outType == AnimationType.NONE) outDelayMs else o.delayMs,
                outIntensity = if (outType == AnimationType.NONE) outIntensity else o.intensity,
                outEasing = if (outType == AnimationType.NONE) outEasing else o.easing
            )
        }
    }
}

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
    ZOOM_OUT("Zoom Out", AnimationType.ZOOM_OUT),
    // Newer transitions: their motion / light comes from TransitionFx, [animation] is only a placeholder for them.
    MIX("Mix", AnimationType.FADE),
    SOFT_FLASH("Soft Flash", AnimationType.FADE),
    BLACK_FADE("Black Fade", AnimationType.FADE),
    GLARE_II("Glare II", AnimationType.FADE),
    ZOOM_SWIPE("Zoom Swipe", AnimationType.FADE),
    PULL_OUT("Pull Out", AnimationType.FADE),
    ECHO_SHIFT("Echo Shift", AnimationType.FADE),
    PAGE_FOLD("Page Fold", AnimationType.FADE),
    VERTICAL_BLUR_II("Vertical Blur II", AnimationType.FADE)
}

/** [durationMs] is the whole transition: half plays at the end of the clip, half at the start of the next. */
@Serializable
data class TransitionParams(
    val type: TransitionType = TransitionType.NONE,
    val durationMs: Long = 600L
)

/**
 * Background blur levels, weakest first: No Blur (the normal background, sharp),
 * Light Blur (a slight blur, half of level 1), then the existing levels 1..4
 * exactly as before. Stored as a float so the two new levels slot in without
 * renumbering the old ones; projects saved with an integer level still load.
 */
object BackgroundBlur {
    const val NO = 0f
    const val LIGHT = 0.5f
    val levels: List<Float> = listOf(NO, LIGHT, 1f, 2f, 3f, 4f)

    fun label(level: Float): String = when (level) {
        NO -> "No Blur"
        LIGHT -> "Light Blur"
        else -> "Blur ${level.toInt()}"
    }

    /** Gaussian sigma of a level (preview video and export shader share this scale). */
    fun sigma(level: Float): Float = level.coerceIn(0f, 4f) * 2.5f

    /**
     * Long side (px) a still background is shrunk to for its software blur, or null
     * for No Blur (the picture stays sharp). Light shrinks half as much as level 1.
     */
    fun smallSide(level: Float): Int? =
        if (level <= 0f) null else (96f / level.coerceAtMost(4f)).toInt().coerceAtLeast(1)
}

@Serializable
data class BackgroundConfig(
    val mode: BackgroundMode = BackgroundMode.NONE,
    /** One of [BackgroundBlur.levels]: 0 = No Blur, 0.5 = Light Blur, 1..4 = the blur levels. */
    val blurLevel: Float = 2f,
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
    /** Speed > Curve (preset / custom). The speed keyframes derived from it do the real work; see SpeedCurves. */
    val speedCurve: SpeedCurve? = null,
    val voiceEnhance: Boolean = false,
    val voiceEffect: VoiceEffectType = VoiceEffectType.NONE,
    val rotationDegrees: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val scale: Float = 1.0f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val cropRect: NormalizedRect = NormalizedRect(),
    val adjust: AdjustParams = AdjustParams(),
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
    /** Opacity (blend) keyframes of this on-item effect, local time from the effect's start. */
    val effectKeyframes: List<EffectKeyframe> = emptyList(),
    /** Catalog id of the downloaded effect when [effect] is CUSTOM (empty otherwise). */
    val effectRef: String = "",
    /** The effect moves with the music (see MusicSync). */
    val effectMusicSync: Boolean = false,
    /** Visualizer settings carried by an owner clip (see EffectLayer.vizSensitivity etc.). */
    val effectVizSensitivity: Float = 1f,
    val effectVizHue: Float = 0f,
    val effectVizPosX: Float = 0f,
    val effectVizPosY: Float = 0f,
    val effectMusicReaction: MusicReaction = MusicReaction.ALL,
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
    /**
     * Canvas size that exactly fits this clip as shown: its own size, or its cropped size when
     * [cropRect] cuts part of it away. Null while the clip's pixel size is unknown.
     */
    val fitCanvasSpec: CanvasSpec? get() = CanvasSpec.fitToMedia(sourceWidth, sourceHeight, cropRect)
    /** ORIGINAL source (or its reversed render). Export always reads this - never the proxy. */
    val activeUri: String get() = if (isReversed && !reversedUri.isNullOrBlank()) reversedUri else uri
    /** What preview / timeline decoding should read: the proxy when it exists and is readable, else the original. */
    val playbackUri: String
        get() = if (isReversed && !reversedUri.isNullOrBlank()) reversedUri
        else if (type == ClipMediaType.VIDEO && !isFreezeFrame) ProxyLink.resolve(uri, proxyUri) else uri
    val rawSpanMs: Long get() = (trimEndMs - trimStartMs).coerceAtLeast(1L)
    val timelineDurationMs: Long by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (type == ClipMediaType.IMAGE || isFreezeFrame) {
            rawSpanMs
        } else if (keyframes.isEmpty()) {
            (rawSpanMs / speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(1L)
        } else {
            KeyframeEngine.durationForSpanMs(baseTransform(), keyframes, rawSpanMs).coerceAtLeast(1L)
        }
    }
}

/**
 * Turns the clip into its reversed version. The clip then simply points at the reversed file (picture and sound are
 * both already backwards in it), so preview, trimming, splitting and export need no special handling.
 * Reversed time t' maps to source time (srcEnd - t'), so the current trim is mirrored into the new file.
 */
fun MediaClip.asReversed(revUri: String, srcStartMs: Long, srcEndMs: Long): MediaClip {
    val span = (srcEndMs - srcStartMs).coerceAtLeast(1L)
    val ns = (srcEndMs - trimEndMs).coerceIn(0L, (span - 1L).coerceAtLeast(0L))
    val ne = (srcEndMs - trimStartMs).coerceIn(ns + 1L, span.coerceAtLeast(ns + 1L))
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
    val full = originalSourceDurationMs.coerceAtLeast(1L)
    val s = (reverseSrcEndMs - trimEndMs).coerceIn(0L, (full - 1L).coerceAtLeast(0L))
    val e = (reverseSrcEndMs - trimStartMs).coerceIn(s + 1L, full.coerceAtLeast(s + 1L))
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
    val adjust: AdjustParams = AdjustParams(),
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
    /** Opacity (blend) keyframes of this on-item effect, local time from the effect's start. */
    val effectKeyframes: List<EffectKeyframe> = emptyList(),
    /** Catalog id of the downloaded effect when [effect] is CUSTOM (empty otherwise). */
    val effectRef: String = "",
    /** The effect moves with the music (see MusicSync). */
    val effectMusicSync: Boolean = false,
    /** Visualizer settings carried by an owner clip (see EffectLayer.vizSensitivity etc.). */
    val effectVizSensitivity: Float = 1f,
    val effectVizHue: Float = 0f,
    val effectVizPosX: Float = 0f,
    val effectVizPosY: Float = 0f,
    val effectMusicReaction: MusicReaction = MusicReaction.ALL,
    val cutout: CutoutParams = CutoutParams(),
    val mask: MaskParams = MaskParams(),
    val animation: AnimationParams = AnimationParams(),
    val rotationX: Float = 0f, // 3D tilt (degrees)
    val rotationY: Float = 0f,
    val keyframes: List<Keyframe> = emptyList(),
    /** 0 = no extension. Otherwise the total timeline length when the layer was stretched past its source. */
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
     * above the ones below it. -1 = not placed yet (just added); see [resolveOverlayRows].
     */
    val trackIndex: Int = -1,
    /** Source media pixel size (0 = unknown, older projects). Lets the filmstrip size its tiles
     *  correctly from the first frame, like a main clip, instead of guessing 16:9 until a stored
     *  frame loads and then changing tile width (frames shifting) after a split/remount. */
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0
) {
    /** Media's own width / height (0 = unknown). */
    val sourceRatio: Float get() = if (sourceWidth > 0 && sourceHeight > 0) sourceWidth.toFloat() / sourceHeight else 0f

    /** Preview-side source: proxy when available, otherwise the original. Export reads [uri]. */
    val playbackUri: String get() = if (isVideo) ProxyLink.resolve(uri, proxyUri) else uri

    /** Length of ONE copy of the media on the timeline (trim window / speed). */
    val naturalDurationMs: Long
        get() {
            val span = (trimEndMs - trimStartMs).coerceAtLeast(1L)
            return if (!isVideo) span
            else if (keyframes.isEmpty()) (span / speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(1L)
            else KeyframeEngine.durationForSpanMs(baseTransform(), keyframes, span).coerceAtLeast(1L)
        }

    /**
     * Total length on the timeline = the trimmed media length. The layer never repeats (duplicates) its media;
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
    /** Volume / speed keyframes, measured from the START of the layer (they move with it). */
    val keyframes: List<Keyframe> = emptyList()
) {
    val timelineDurationMs: Long
        get() = if (keyframes.isEmpty()) {
            ((trimEndMs - trimStartMs).coerceAtLeast(1L) / speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(1L)
        } else {
            KeyframeEngine.durationForSpanMs(baseTransform(), keyframes, (trimEndMs - trimStartMs).coerceAtLeast(1L))
                .coerceAtLeast(1L)
        }
    val endTimeMs: Long get() = startTimeMs + timelineDurationMs
}

@Serializable
enum class TextBgStyle(val label: String) {
    NONE("None"), BOX("Box"), SQUARE("Square"), PILL("Pill"), HIGHLIGHT("Highlight"), OUTLINE("Outline");

    val hasCorner: Boolean get() = this == BOX || this == HIGHLIGHT || this == OUTLINE
}

/** One motion-tracking sample: at [timeMs] after the text starts, its centre sits at
 *  canvas offset ([offsetX], [offsetY]) — fractions of the canvas from its centre. */
@Serializable
data class TextTrackPoint(
    val timeMs: Long,
    val offsetX: Float,
    val offsetY: Float
)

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
    /**
     * Optional left-to-right background gradient: bgColorArgb is the left stop,
     * these are the middle / right stops (their stored alpha is kept and scaled
     * by bgOpacity). Null (every old project) = the old one-colour background.
     */
    val bgGradientMidArgb: Long? = null,
    val bgGradientEndArgb: Long? = null,
    val bgPadding: Float = 0f,
    val bgCorner: Float = 8f,
    // Border: outline drawn around the letters themselves (Style > Border). Off by default;
    // the colour is strokeColorArgb, width in layout units.
    val borderEnabled: Boolean = false,
    val borderWidth: Float = 2f,
    val borderOpacity: Float = 1f,
    // Glow: a soft halo of colour around the letters (Style > Glow). Off by default.
    val glowEnabled: Boolean = false,
    val glowColorArgb: Long = 0xFF1BE3DAL,
    val glowBlur: Float = 12f,
    val glowOpacity: Float = 0.9f,
    /**
     * Motion tracking (Tracking tool): where the tracked object is, over time, as canvas
     * offsets of the text centre. Empty = not tracked. When set, the text centre follows
     * these points in the preview and the export, whatever the keyframes say about position.
     */
    val trackPoints: List<TextTrackPoint> = emptyList(),
    /** Line alignment inside the text box (matters for several lines). */
    val textAlign: TextAlignMode = TextAlignMode.LEFT,
    /**
     * Width of the text box in layout units (0 = auto: as wide as the longest line). Set by dragging
     * the box's left / right handles: the font size never changes, the text reflows into fewer or
     * more lines inside this width.
     */
    val boxWidthDp: Float = 0f,
    /** Extra space between letters, in layout units (0 = the font's own spacing). */
    val letterSpacingSp: Float = 0f,
    /** Height of one line in layout units; 0 = the legacy 26-unit line box. */
    val lineHeightSp: Float = 0f,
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

    /**
     * The 3 gradient stops (left, middle, right) with bgOpacity applied, or null
     * for a one-colour background. A stop whose stored alpha is 0 or opaque is
     * treated as fully opaque before bgOpacity; the Cinematic Bar template
     * stores 0.93 / 0.87 / 0.77 alphas so the reference translucency is exact.
     */
    val backgroundGradientArgb: IntArray?
        get() {
            val mid = bgGradientMidArgb ?: return null
            val end = bgGradientEndArgb ?: return null
            return intArrayOf(scaledAlpha(bgColorArgb), scaledAlpha(mid), scaledAlpha(end))
        }

    private fun scaledAlpha(argb: Long): Int {
        // A stop the file made transparent stays transparent.
        val stored = ((argb ushr 24) and 0xFFL).toInt()
        val a = (stored / 255f * bgOpacity.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (a shl 24) or (argb.toInt() and 0x00FFFFFF)
    }

    /** Border colour with the chosen opacity applied. */
    val borderArgb: Int get() = withAlpha(strokeColorArgb, borderOpacity)

    /** Glow colour with the chosen opacity applied. */
    val glowArgb: Int get() = withAlpha(glowColorArgb, glowOpacity)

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
    val imagePath: String? = null,
    /** A hand-drawn doodle (Stickers > Doodle). Null = an ordinary glyph / picture sticker. */
    val doodle: DoodleData? = null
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
    EFFECT("Effect", TrackLane.EFFECT),
    /** Filter / Adjust items live in the Effect lane; this section shows that lane under its own name. */
    FILTER("Filter", TrackLane.EFFECT),
    /** Visualizer items live in the Effect lane data, shown on their own Visualizer timeline. */
    VISUALIZER("Visualizer", TrackLane.EFFECT);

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
 * The bottom toolbar's own sections: one per timeline. Filter / Adjust items are timed items of the Effect
 * lane, so the Filters section shows that lane (its items are seen, selected, moved and trimmed there).
 * Picking a section replaces the whole toolbar with ONLY that section's tools ([tools]).
 * Tools that act on a selected layer are listed by [EditorTool.toolsFor] and are shown once a layer is selected.
 */
enum class ToolbarSection(val label: String, val timeline: TimelineSection) {
    MAIN("Edit", TimelineSection.VIDEO),
    OVERLAY("Overlay", TimelineSection.OVERLAY),
    AUDIO("Audio", TimelineSection.AUDIO),
    TEXT("Text", TimelineSection.TEXT),
    STICKER("Stickers", TimelineSection.STICKER),
    EFFECT("Effects", TimelineSection.EFFECT),
    VISUALIZER("Visualizer", TimelineSection.VISUALIZER),
    FILTER("Filters", TimelineSection.FILTER);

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
            VISUALIZER -> listOf(EditorTool.VISUALIZER)
            FILTER -> listOf(EditorTool.FILTER, EditorTool.ENHANCE)
        }

    /** Effect and Filter act on the clip under the playhead / selected clip, so they keep their own toolbar. */
    val ownsToolbarWhileSelected: Boolean get() = this == EFFECT || this == FILTER || this == VISUALIZER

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
    /** True once the person picked a cover: it then stays (also over undo) and goes into exported videos. */
    val coverLocked: Boolean = false,
    /**
     * Moments already chosen by long-press cover analysis ("clipId:offsetMs"), so
     * every long-press sets a NEW best-quality cover instead of the same frame again.
     */
    val coverMomentKeys: List<String> = emptyList(),
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_9_16,
    val fitModeFill: Boolean = false,
    /** Exact canvas size in pixels (from the first media, or the Fit option). 0 = use [aspectRatio] preset. */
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
     * What is SHOWN as the thumbnail/cover (home history, Export page): the cover the
     * person selected/uploaded by hand, or — when none was picked — the first frame of
     * the first clip. The first frame is display-only: it is never analysed, never
     * stored as a cover, and never embedded into the exported video. Only a manually
     * picked cover ([coverLocked]) is permanent in the exported file.
     */
    val displayCoverUri: String?
        get() = if (coverLocked) coverUri else clips.firstOrNull()?.activeUri

    /** True when [displayCoverUri] is a video whose first frame should be shown. */
    val displayCoverIsVideo: Boolean
        get() = !coverLocked && clips.firstOrNull()?.let {
            it.type == ClipMediaType.VIDEO && !it.isFreezeFrame
        } == true

    /** Source time of the first clip's first timeline frame (its trim start). */
    val displayCoverFrameMs: Long
        get() = if (coverLocked) 0L else clips.firstOrNull()?.trimStartMs ?: 0L

    /**
     * The unified canvas specification (original canvas resolution): the exact size (taken from the first media
     * or set by the Fit option) when set, otherwise the preset ratio at 1080 px. Older saved projects that only have
     * a preset (customCanvasW/H = 0) therefore keep working with a valid, never zero-size canvas.
     * Preview, tools, overlays and export ALL derive their geometry from this value.
     */
    val canvasSpec: CanvasSpec
        get() = CanvasSpec.orNull(customCanvasW, customCanvasH) ?: CanvasSpec.fromPreset(aspectRatio)

    /** Width / height of the canvas (see [canvasSpec]). */
    val canvasRatio: Float get() = canvasSpec.aspectRatio

    val mainTrackDurationMs: Long get() = clips.sumOf { it.timelineDurationMs }

    /** The playhead may never leave the main layer: its length, or the whole project while there is no clip yet. */
    val playheadLimitMs: Long get() = if (clips.isEmpty()) totalDurationMs else mainTrackDurationMs
    /** How far the playhead may be scrolled / parked: to the end of the last content item on any timeline. */
    val seekLimitMs: Long get() = maxOf(playheadLimitMs, playbackEndMs)
    /**
     * End of the LAST content item on any timeline (main, overlay, audio, text, sticker). Playback may run past the
     * end of the main layer up to here; equals [mainTrackDurationMs] when nothing sticks out beyond the main layer.
     *
     * Effect / Filter / Adjust lane items deliberately do NOT count: they only modify content under them, so an
     * effect item left extending past the end (e.g. the main clip's tail was split off and deleted while an
     * effect covering the whole video stayed timed to the old end) must not keep the project "playing" over a
     * black preview. It also made the playhead look stuck: [totalDurationMs] never counted effect items, so the
     * timeline could not scroll past the real end while the time counter kept running to the effect's end
     * (e.g. showing 00:22 / 00:14). The effect item itself is kept, so it applies again if content is added back.
     */
    val playbackEndMs: Long
        get() = maxOf(
            mainTrackDurationMs,
            pipLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            audioLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            textLayers.maxOfOrNull { it.endTimeMs } ?: 0L,
            stickerLayers.maxOfOrNull { it.endTimeMs } ?: 0L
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
    VISUALIZER("Visualizer"),
    FILTER("Filters"),
    BACKGROUND("Background"),
    CAPTURE("Capture"),

    // Clip / Layer Contextual Tools
    EDIT_TEXT("Edit Text"),
    TEXT_STYLE("Style"),
    TEXT_SHADOW("Shadow"),
    TEXT_BACKGROUND("Text BG"),
    TEXT_EFFECT("Effect"),
    EFFECT_ANIMATIONS("Animations"),
    TEXT_TEMPLATE("Template"),
    TEXT_ALIGN("Align"),
    TEXT_FONT("Font"),
    TEXT_TRACKING("Tracking"),
    CHANGE_STICKER("Change"),
    SPLIT("Split"),
    PRECUT("Precut"),
    COVER("Cover"),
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
            PIP, AUDIO, TEXT, EFFECT, VISUALIZER, FILTER, STICKER, CANVAS, BACKGROUND
        )

        fun toolsFor(layerType: LayerType?): List<EditorTool> = when (layerType) {
            null -> rootTools
            // Main timeline clip: the requested order first, then the existing extras that are not in
            // the requested list (so no current feature disappears).
            LayerType.VIDEO -> listOf(
                // Precut first, at the very start of the video clip toolbar.
                PRECUT,
                SPLIT, VOLUME, ANIMATION, EFFECT, DELETE, SPEED, CROP, DUPLICATE, REPLACE, PIP,
                ENHANCE, FILTER, OPACITY, TRANSFORM, AUTO_REFRAME, EXTRACT_AUDIO, ISOLATE_VOICE,
                REDUCE_NOISE, VOICE_EFFECT, VOICE_ENHANCE, FREEZE, REVERSE, MASK,
                TRANSITION, STABILIZER, ROTATE, CUTOUT, SWITCH, BACKGROUND, CAPTURE
            )
            LayerType.IMAGE -> listOf(
                SPLIT, ANIMATION, TRANSITION, EFFECT, FILTER, ENHANCE, CROP, ROTATE,
                OPACITY, CUTOUT, MASK, BACKGROUND, SWITCH, REPLACE,
                DUPLICATE, CAPTURE, DELETE
            )
            LayerType.PIP_VIDEO -> listOf(
                SPLIT, VOLUME, SPEED, FREEZE, ANIMATION, EFFECT, FILTER, ENHANCE, EXTRACT_AUDIO,
                CROP, FIT_FILL, ROTATE, OPACITY, BLEND, CUTOUT, MASK, SWITCH, REPLACE, COPY, DUPLICATE, DELETE
            )
            LayerType.PIP_IMAGE -> listOf(
                SPLIT, ANIMATION, EFFECT, FILTER, ENHANCE, CROP, FIT_FILL, ROTATE,
                OPACITY, BLEND, CUTOUT, MASK, SWITCH, REPLACE, COPY, DUPLICATE, DELETE
            )
            LayerType.AUDIO -> listOf(
                EDIT_AUDIO, SPLIT, VOLUME, OPACITY, SPEED, VOICE_ENHANCE, ISOLATE_VOICE, REDUCE_NOISE, VOICE_EFFECT,
                REPLACE, COPY, DUPLICATE, DELETE
            )
            // Text toolbar, in exactly this order and nothing else:
            // Edit Text | Split, Style, Effect, Animations, Template | Delete, Duplicate |
            // Align, Font, Tracking, Rotate. Effect (ready-made text looks) and
            // Animations (entrance/exit motion) are two separate options.
            LayerType.TEXT -> listOf(
                EDIT_TEXT, SPLIT, TEXT_STYLE, TEXT_EFFECT, EFFECT_ANIMATIONS, TEXT_TEMPLATE,
                DELETE, DUPLICATE, TEXT_ALIGN, TEXT_FONT, TEXT_TRACKING, ROTATE
            )
            LayerType.STICKER -> listOf(
                CHANGE_STICKER, ANIMATION, OPACITY, ROTATE, SPLIT, COPY, DUPLICATE, DELETE
            )
        }
    }
}
