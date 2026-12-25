package com.example.catalog

import kotlinx.serialization.Serializable

/** Control kind of one parameter a file declares in its own configuration. */
@Serializable
enum class UploadedParamType { FLOAT, INT, BOOL, COLOR, VEC2, ENUM }

/**
 * One parameter from an uploaded file's OWN configuration (its JSON schema, its shader
 * `uniform` declarations, its .kt constants, an ISF INPUTS list, a font design's fields...).
 * [values] is the file's original default: one number for FLOAT/INT/BOOL/ENUM, three for
 * COLOR (r,g,b 0..1), two for VEC2. The original is never overwritten; what the user changes
 * is stored separately (see [UploadedUserConfig]) so Reset can always bring the file's own
 * settings back.
 */
@Serializable
data class UploadedParam(
    val name: String,
    val label: String = "",
    val type: UploadedParamType = UploadedParamType.FLOAT,
    val values: List<Float> = listOf(0f),
    val min: Float = 0f,
    val max: Float = 1f,
    val options: List<String> = emptyList()
) {
    val displayLabel: String get() = label.ifBlank { name }
}

/**
 * One uploaded file's saved configuration, kept apart from the file itself:
 * [user] = the values the user saved, [previous] = the values before the last save
 * (Restore Previous). Empty [user] means the file runs on its original configuration.
 */
@Serializable
data class UploadedUserConfig(
    val user: Map<String, List<Float>> = emptyMap(),
    val previous: Map<String, List<Float>> = emptyMap()
)

/** The values a file runs with: its original defaults, overridden by the user's saved ones. */
fun effectiveValues(
    params: List<UploadedParam>,
    user: Map<String, List<Float>>
): Map<String, List<Float>> = params.associate { p ->
    p.name to (user[p.name]?.takeIf { it.size == p.values.size } ?: p.values)
}

/**
 * Shader code with the file's parameter values baked in as constants. The file declared
 * these as `uniform`s (or config entries); the app supplies them here, so changing a
 * parameter and re-registering the shader changes preview and export together, while
 * every other file keeps its own values.
 */
fun bakeParams(glsl: String, params: List<UploadedParam>, values: Map<String, List<Float>>): String {
    if (params.isEmpty()) return glsl
    fun f(v: Float): String {
        val s = String.format(java.util.Locale.US, "%.6f", v)
        return if (s.contains('.')) s else "$s.0"
    }
    val decls = params.mapNotNull { p ->
        val v = values[p.name] ?: p.values
        when (p.type) {
            UploadedParamType.FLOAT -> "const float ${p.name} = ${f(v.getOrElse(0) { 0f })};"
            UploadedParamType.INT, UploadedParamType.ENUM ->
                "const int ${p.name} = ${(v.getOrElse(0) { 0f }).toInt()};"
            UploadedParamType.BOOL -> "const bool ${p.name} = ${if ((v.getOrElse(0) { 0f }) > 0.5f) "true" else "false"};"
            UploadedParamType.COLOR ->
                "const vec3 ${p.name} = vec3(${f(v.getOrElse(0) { 0f })}, ${f(v.getOrElse(1) { 0f })}, ${f(v.getOrElse(2) { 0f })});"
            UploadedParamType.VEC2 ->
                "const vec2 ${p.name} = vec2(${f(v.getOrElse(0) { 0f })}, ${f(v.getOrElse(1) { 0f })});"
        }
    }
    return decls.joinToString("\n") + "\n" + glsl
}
