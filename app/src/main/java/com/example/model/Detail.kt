package com.example.model

import kotlinx.serialization.Serializable

/** Censor / magnify region. x, y = centre (0..1 of canvas); size = half-width as a fraction of canvas width. */
@Serializable
data class DetailRegion(
    val type: Int = 0, val shape: Int = 0,
    val x: Float = 0.5f, val y: Float = 0.5f, val size: Float = 0.2f,
    val strength: Float = 0.5f, val opacity: Float = 1f,
    val aspect: Float = 1f, val color: Long = 0xFFFFFFFF, val border: Float = 0.06f,
    val startMs: Long = 0L, val endMs: Long = 0L,
    /** Opacity keyframes of this Detail timeline, local time from [startMs]. */
    val keyframes: List<DetailKeyframe> = emptyList(),
    val id: String = java.util.UUID.randomUUID().toString()
){
    fun visibleAt(ms: Long) = ms >= startMs && (endMs == 0L || ms <= endMs)

    /** Opacity at timeline [ms]: the keyframed opacity when keyframes exist, else [opacity]. */
    fun opacityAt(ms: Long): Float {
        if (keyframes.isEmpty()) return opacity
        val local = (ms - startMs).coerceAtLeast(0L)
        val sorted = keyframes.sortedBy { it.timeMs }
        val a = sorted.lastOrNull { it.timeMs <= local } ?: sorted.first()
        val b = sorted.firstOrNull { it.timeMs >= local } ?: sorted.last()
        if (b.timeMs <= a.timeMs) return a.opacity
        val p = ((local - a.timeMs).toFloat() / (b.timeMs - a.timeMs)).coerceIn(0f, 1f)
        return a.opacity + (b.opacity - a.opacity) * p
    }

    /** The opacity keyframe at local [localMs] (within tolerance), if any. */
    fun keyframeAtLocal(localMs: Long): DetailKeyframe? =
        keyframes.firstOrNull { kotlin.math.abs(it.timeMs - localMs) <= 40L }

    /**
     * Opacity edited to [value] at timeline [playheadMs]: with keyframes the change is
     * stored as the keyframe at the playhead (auto-key), so the opacity animates;
     * without keyframes the static opacity changes, exactly as before.
     */
    fun withOpacityEdit(value: Float, playheadMs: Long): DetailRegion {
        val v = value.coerceIn(0f, 1f)
        if (keyframes.isEmpty()) return copy(opacity = v)
        val local = (playheadMs - startMs).coerceAtLeast(0L)
        val existing = keyframeAtLocal(local)
        val next = if (existing != null) {
            keyframes.map { if (it.id == existing.id) it.copy(opacity = v) else it }
        } else {
            (keyframes + DetailKeyframe(timeMs = local, opacity = v)).sortedBy { it.timeMs }
        }
        return copy(opacity = v, keyframes = next)
    }
    fun rgba() = floatArrayOf((color shr 16 and 255) / 255f, (color shr 8 and 255) / 255f, (color and 255) / 255f, 1f)
}

/** One opacity keyframe of a Detail timeline: the opacity at [timeMs] from the Detail's start. */
@Serializable
data class DetailKeyframe(
    val id: String = java.util.UUID.randomUUID().toString(),
    val timeMs: Long,
    val opacity: Float = 1f
)

/** One shader body shared by preview (AGSL) and export (GLSL). Coordinates are pixels, top-left origin. */
object DetailShader {
    val types = listOf("Mosaic", "Triangle", "Dot", "Blur", "Glass", "Magnifier")
    val shapes = listOf("■", "●", "♥", "▬", "💧")

    const val BODY = """
uniform float2 uRes; uniform float2 uCenter; uniform float2 uR; uniform float4 uColor; uniform float uK, uA, uB; uniform float uType, uShape;
bool inside(float2 q) {
  if (uShape < 0.5) return max(abs(q.x), abs(q.y)) <= 1.0;
  if (uShape < 1.5) return length(q) <= 1.0;
  if (uShape < 2.5) { float x = q.x*1.2; float y = 0.15 - q.y*1.2; float a = x*x+y*y-1.0; return a*a*a - x*x*y*y*y <= 0.0; }
  if (uShape < 3.5) return length(float2(max(abs(q.x)-0.4, 0.0), q.y)) <= 0.6;
  return length(q - float2(0.0, 0.3)) <= 0.7 || (q.y < 0.0 && q.y > -1.0 && abs(q.x) < (q.y+1.0)*0.64);
}
float4 effectAt(float2 p) {
  float2 q = (p - uCenter) / uR;
  float4 base = S(p);
  if (!inside(q)) return base;
  float cell = max(uR.x*(0.06 + 0.3*uK), 2.0);
  float2 g = floor((p-uCenter)/cell);
  float2 o = uCenter + g*cell;
  float4 c = base;
  if (uType < 0.5) c = S(o + cell*0.5);
  else if (uType < 1.5) { float2 f = (p-o)/cell; c = S(o + cell*(f.x+f.y < 1.0 ? float2(0.33,0.33) : float2(0.67,0.67))); }
  else if (uType < 2.5) { c = S(o + cell*0.5); if (length(p-o-cell*0.5) > cell*0.55) c.rgb *= 0.85; }
  else if (uType < 3.5) {
    c = float4(0.0);
    for (int i = -4; i <= 4; i++) for (int j = -4; j <= 4; j++) c += S(p + float2(float(i), float(j))*cell*0.25);
    c /= 81.0;
  } else if (uType < 4.5) {
    float2 n = fract(sin(float2(dot(floor(p/3.0), float2(127.1,311.7)), dot(floor(p/3.0), float2(269.5,183.3))))*43758.5);
    c = S(p + (n-0.5)*cell);
  } else {
    c = S(uCenter + (p-uCenter)/(1.2 + 1.8*uK));
    if (uB > 0.001 && !inside(q/(1.0-uB))) c = uColor;
  }
  return mix(base, c, uA);
}
"""
    const val AGSL = "uniform shader content;\nfloat4 S(float2 p) { return content.eval(p); }\n" + BODY +
        "half4 main(float2 p) { return half4(effectAt(p)); }"
    const val VERTEX = "attribute vec4 aPos; varying vec2 vUv; void main() { gl_Position = aPos; vUv = aPos.xy*0.5+0.5; }"
    const val FRAGMENT = "precision highp float;\n#define float2 vec2\n#define float4 vec4\nuniform sampler2D uTex; varying vec2 vUv; uniform vec2 uSize;\n" +
        "vec4 S(vec2 p) { return texture2D(uTex, vec2(p.x/uSize.x, 1.0 - p.y/uSize.y)); }\n" + BODY +
        "void main() { gl_FragColor = effectAt(vec2(vUv.x, 1.0 - vUv.y)*uRes); }"
}
