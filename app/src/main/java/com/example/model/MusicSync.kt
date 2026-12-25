package com.example.model

/**
 * Music sync: one analysed moment of the project's music (all values 0..1), produced by
 * media/MusicAnalyzer from the BeatVisualizer system (MediaCodec decode + FFT bands +
 * bass-flux beat detection). Effects with musicSync on, and every Visualizer effect,
 * read these values in the shader as uBeat / uBass / uMid / uTreble / uLevel / bandAt(i).
 */
class MusicFrame(
    val bands: FloatArray = FloatArray(BANDS),
    val level: Float = 0f,
    val bass: Float = 0f,
    val mid: Float = 0f,
    val treble: Float = 0f,
    val beat: Float = 0f
) {
    companion object {
        const val BANDS = 32
        val SILENT = MusicFrame()
    }
}

/** Where the music at a timeline moment comes from: a file plus how timeline time maps into it. */
data class MusicSource(
    val uri: String,
    /** Timeline time this source starts at. */
    val timelineStartMs: Long,
    /** Source time at [timelineStartMs]. */
    val sourceStartMs: Long,
    val speed: Float = 1f,
    /** Timeline time this source ends at (Long.MAX_VALUE = to the end). */
    val timelineEndMs: Long = Long.MAX_VALUE
) {
    fun sourceMsAt(timelineMs: Long): Long =
        sourceStartMs + ((timelineMs - timelineStartMs) * speed.coerceIn(0.25f, 4f)).toLong()
}

/**
 * The music that drives visualizers / music-synced effects at [timelineMs]: an audio
 * (music) layer covering that moment wins; otherwise the main clip's own sound.
 */
fun EditorProject.musicSourceAt(timelineMs: Long): MusicSource? {
    audioLayers.firstOrNull {
        !it.isMuted && timelineMs >= it.startTimeMs && timelineMs < it.startTimeMs + it.timelineDurationMs
    }?.let { a ->
        return MusicSource(
            uri = a.uri,
            timelineStartMs = a.startTimeMs,
            sourceStartMs = a.trimStartMs,
            speed = a.speed,
            timelineEndMs = a.startTimeMs + a.timelineDurationMs
        )
    }
    var cursor = 0L
    for (c in clips) {
        val end = cursor + c.timelineDurationMs
        if (timelineMs in cursor until end) {
            if (c.type != ClipMediaType.VIDEO || c.isMuted) return null
            return MusicSource(
                uri = c.activeUri,
                timelineStartMs = cursor,
                sourceStartMs = c.trimStartMs,
                speed = c.speed,
                timelineEndMs = end
            )
        }
        cursor = end
    }
    return null
}

/** True when anything in the project reacts to the music (a visualizer or a music-synced effect). */
fun EditorProject.hasMusicSync(): Boolean =
    effectLayers.any { it.musicSync && it.effect != VideoEffectPreset.NONE } ||
        clips.any { it.effectMusicSync && it.effect != VideoEffectPreset.NONE } ||
        pipLayers.any { it.effectMusicSync && it.effect != VideoEffectPreset.NONE }

/**
 * Built-in visualizer effects, shown in the Visualizer panel before/without the database
 * list. They are ordinary custom-shader effects whose GLSL reads the music uniforms
 * (bandAt(i) / uBeat / uBass / uMid / uTreble / uLevel); database visualizers (catalog
 * kind "visualizer") use exactly the same contract and are added on top of these.
 */
object BuiltinVisualizers {
    data class Viz(val ref: String, val title: String, val glsl: String, val entry: String)

    val all: List<Viz> = listOf(
        Viz(
            "viz-bars", "Spectrum Bars",
            """
            vec3 vizBars(vec2 uv, float t, float pw) {
                vec3 c = src(uv).rgb;
                float n = 32.0;
                float idx = floor(uv.x * n);
                float band = bandAt(idx);
                float h = (0.04 + band * 0.55 * pw) * uSize;
                float bar = step(1.0 - h + uVizPos.y, uv.y) * step(uv.y, 1.0 + uVizPos.y) * step(0.15, fract(uv.x * n)) * step(fract(uv.x * n), 0.85);
                vec3 col = vizColor(mix(vec3(0.1, 0.9, 1.0), vec3(1.0, 0.25, 0.75), uv.x));
                return mix(c, col * (0.7 + 0.6 * uBeat), bar * 0.9);
            }
            """.trimIndent(), "vizBars"
        ),
        Viz(
            "viz-ring", "Beat Ring",
            """
            vec3 vizRing(vec2 uv, float t, float pw) {
                vec3 c = src(uv).rgb;
                vec2 p = uv - 0.5 - uVizPos;
                p.x *= uRes.x / uRes.y;
                float r = length(p);
                float ang = atan(p.y, p.x) / 6.28318 + 0.5;
                float idx = floor(ang * 32.0);
                float band = bandAt(idx);
                float base = (0.20 + 0.05 * uBeat * pw) * uSize;
                float ring = smoothstep(0.012, 0.0, abs(r - base - band * 0.16 * pw));
                vec3 col = vizColor(mix(vec3(0.2, 0.8, 1.0), vec3(1.0, 0.4, 0.9), ang));
                return mix(c, col, ring * 0.95);
            }
            """.trimIndent(), "vizRing"
        ),
        Viz(
            "viz-wave", "Wave Line",
            """
            vec3 vizWave(vec2 uv, float t, float pw) {
                vec3 c = src(uv).rgb;
                float idx = floor(uv.x * 32.0);
                float band = bandAt(idx);
                float y = 0.5 + uVizPos.y + (band - 0.35) * 0.55 * pw * uSize;
                float line = smoothstep(0.012, 0.0, abs(uv.y - y));
                float glow = smoothstep(0.09, 0.0, abs(uv.y - y)) * 0.35;
                vec3 col = vizColor(mix(vec3(0.3, 1.0, 0.6), vec3(0.2, 0.6, 1.0), uv.x));
                return mix(c, col, clamp(line + glow, 0.0, 1.0) * 0.95);
            }
            """.trimIndent(), "vizWave"
        ),
        Viz(
            "viz-pulse", "Beat Pulse",
            """
            vec3 vizPulse(vec2 uv, float t, float pw) {
                vec2 p = uv - 0.5 - uVizPos;
                float zoom = 1.0 - (uBeat * 0.10 + uBass * 0.04) * pw * uSize;
                vec3 c = src(0.5 + p * zoom).rgb;
                float vig = 1.0 - length(p) * (0.55 - 0.35 * uBeat);
                return c * clamp(vig, 0.35, 1.15) * (0.92 + 0.18 * uBeat * pw);
            }
            """.trimIndent(), "vizPulse"
        ),
        Viz(
            "viz-dots", "Dot Grid",
            """
            vec3 vizDots(vec2 uv, float t, float pw) {
                vec3 c = src(uv).rgb;
                vec2 g = vec2(16.0, 9.0);
                vec2 duv = uv - uVizPos;
                vec2 cell = floor(duv * g);
                vec2 f = fract(duv * g) - 0.5;
                float idx = mod(cell.x + cell.y * 3.0, 32.0);
                float band = bandAt(idx);
                float rad = (0.06 + band * 0.34 * pw) * uSize;
                float dot = smoothstep(rad, rad * 0.55, length(f));
                vec3 col = vizColor(mix(vec3(1.0, 0.75, 0.25), vec3(1.0, 0.3, 0.6), cell.y / g.y));
                return mix(c, col, dot * 0.85);
            }
            """.trimIndent(), "vizDots"
        )
    )

    private var registered = false

    /** Registers the built-in visualizer shaders (once) so preview/export can run them by ref. */
    fun register() {
        if (registered) return
        registered = true
        all.forEach { CustomEffects.register(CustomEffectDef(it.ref, it.title, it.glsl, it.entry)) }
    }
}
