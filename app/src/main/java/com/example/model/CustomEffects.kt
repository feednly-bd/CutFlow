package com.example.model

import java.util.concurrent.ConcurrentHashMap

/**
 * One downloaded effect that brings its OWN shader code (the file the creator made, unchanged).
 *
 * [glsl] is the creator's code exactly as published: helper functions plus one entry function with the signature
 * `vec3 name(vec2 uv, float t, float pw)`. [entry] is that function's name. The code is plugged into the same shader
 * program the built-in effects use ([EffectShader.coreWith]), so the preview (AGSL) and the exported file (GLSL ES 2.0)
 * run the very same code with the very same inputs (uv, clip time x Speed, Power, Size, Blend).
 *
 * Shader code runs on the GPU only: it cannot read files, use the network or reach any app data, and [isSafe] refuses
 * anything that is not plain drawing code.
 */
data class CustomEffectDef(
    val ref: String,
    val title: String,
    val glsl: String,
    val entry: String,
    /** What the effect's own "Size" slider is called (null = "Size"). */
    val sizeLabel: String? = null
)

object CustomEffects {
    private val defs = ConcurrentHashMap<String, CustomEffectDef>()
    private val agslCache = ConcurrentHashMap<String, String>()
    private val glCache = ConcurrentHashMap<String, String>()

    const val MAX_GLSL = 24_000

    private val ENTRY = Regex("""vec3\s+([A-Za-z_]\w*)\s*\(\s*vec2\s+\w+\s*,\s*float\s+\w+\s*,\s*float\s+\w+\s*\)\s*\{""")
    private val FORBIDDEN = Regex("""#\s*(extension|version|pragma)|\b(uniform|attribute|varying|discard|texture2D|sampler2D)\b|\bmain\s*\(|\bfxCustom\b""")

    /** The entry function: the LAST `vec3 f(vec2, float, float)` in the code, unless [preferred] names one that exists. */
    fun findEntry(glsl: String, preferred: String? = null): String? {
        val names = ENTRY.findAll(glsl).map { it.groupValues[1] }.toList()
        if (names.isEmpty()) return null
        return preferred?.takeIf { it in names } ?: names.last()
    }

    /** True when [glsl] is plain drawing code with a usable entry function. */
    fun isSafe(glsl: String, entry: String): Boolean =
        glsl.isNotBlank() && glsl.length <= MAX_GLSL && !FORBIDDEN.containsMatchIn(glsl) && findEntry(glsl, entry) == entry

    fun register(def: CustomEffectDef): Boolean {
        if (def.ref.isBlank() || !isSafe(def.glsl, def.entry)) return false
        if (defs[def.ref] != def) { agslCache.remove(def.ref); glCache.remove(def.ref) }
        defs[def.ref] = def
        return true
    }

    /** Removes a definition (its uploaded file was deleted): it no longer renders anywhere. */
    fun unregister(ref: String) {
        defs.remove(ref); agslCache.remove(ref); glCache.remove(ref)
    }

    fun get(ref: String): CustomEffectDef? = if (ref.isEmpty()) null else defs[ref]
    fun has(ref: String): Boolean = get(ref) != null

    /** Label of the effect's own Size slider. */
    fun sizeLabel(ref: String): String = get(ref)?.sizeLabel?.takeIf { it.isNotBlank() } ?: "Size"

    fun title(ref: String): String = get(ref)?.title?.takeIf { it.isNotBlank() } ?: VideoEffectPreset.CUSTOM.label

    /** Preview program of [ref]; null when its code is not on this device (the picture is then left untouched). */
    fun agsl(ref: String): String? = get(ref)?.let { d -> agslCache.getOrPut(ref) { EffectShader.agslProgram(d.glsl to d.entry) } }

    /** Export program of [ref]; null when its code is not on this device. */
    fun glFragment(ref: String): String? = get(ref)?.let { d -> glCache.getOrPut(ref) { EffectShader.glProgram(d.glsl to d.entry) } }
}

/** Name shown for an effect on the timeline and in panels. */
fun effectLabel(effect: VideoEffectPreset, ref: String): String =
    if (effect == VideoEffectPreset.CUSTOM) CustomEffects.title(ref) else effect.label
