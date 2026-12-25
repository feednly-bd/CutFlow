package com.example.model

import kotlin.math.pow

/**
 * The ONE implementation of the Adjust look. The same function body runs
 *  - in the preview (AGSL RuntimeShader, Android 13+),
 *  - in the video export (GLSL, a Media3 GlEffect) and on overlay bitmaps (GLSL, offscreen),
 * so preview and export use identical parameters and identical maths.
 *
 * Processing order (fixed): Noise Reduction -> Exposure -> Brilliance -> Highlights -> Shadows -> Contrast ->
 * Brightness -> Black Point -> Saturation -> Vibrance -> Warmth -> Tint -> Definition -> Sharpness -> Vignette.
 * Every option only touches its own thing: tone options work on brightness, colour options on chroma, detail
 * options add a clamped high-pass taken from the ORIGINAL pixels (so they never undo or amplify a colour edit).
 *
 * Uniforms (all already divided by 100, so -1..1):
 *  uA = (exposure, brilliance, highlights, shadows)
 *  uB = (contrast, brightness, blackPoint, saturation)
 *  uC = (vibrance, warmth, tint, vignette)
 *  uD = (sharpness, definition, noiseReduction, unused)
 *  uRes = size in pixels of the picture the shader runs on
 */
object AdjustShader {

    /** Packs [p] (after Auto is mixed in) into the 16 uniform floats uA, uB, uC, uD. */
    fun uniforms(p: AdjustParams): FloatArray {
        val e = p.effective()
        val k = 0.01f
        return floatArrayOf(
            e.exposure * k, e.brilliance * k, e.highlights * k, e.shadows * k,
            e.contrast * k, e.brightness * k, e.blackPoint * k, e.saturation * k,
            e.vibrance * k, e.warmth * k, e.tint * k, e.vignette * k,
            e.sharpness * k, e.definition * k, e.noiseReduction * k, 0f
        )
    }

    /** Shared body. Needs `tap(vec2 pixel, vec2 offset)` (returns rgb) and the uniforms to exist before it. */
    private const val BODY = """
float adjLuma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

vec3 adjBlur(vec2 p, float r) {
    vec3 s = tap(p, vec2(r, 0.0)) + tap(p, vec2(-r, 0.0)) + tap(p, vec2(0.0, r)) + tap(p, vec2(0.0, -r));
    float d = r * 0.7071;
    s += tap(p, vec2(d, d)) + tap(p, vec2(-d, d)) + tap(p, vec2(d, -d)) + tap(p, vec2(-d, -d));
    return s / 8.0;
}

vec3 adjustPixel(vec2 p, vec3 src) {
    float ex = uA.x; float br = uA.y; float hi = uA.z; float sh = uA.w;
    float ct = uB.x; float bt = uB.y; float bp = uB.z; float sa = uB.w;
    float vi = uC.x; float wa = uC.y; float ti = uC.z; float vg = uC.w;
    float shp = uD.x; float def = uD.y; float nr = uD.z;
    // Detail radii follow the picture size, so a small preview and a big export look the same.
    float sc = clamp(max(uRes.x, uRes.y) / 1080.0, 0.5, 3.0);

    vec3 c = src;

    // 1. Noise reduction: edge-preserving (neighbours that differ a lot are not mixed in).
    if (nr > 0.002) {
        float r = (1.0 + 2.5 * nr) * sc;
        float inv = 1.0 / (0.0016 + 0.02 * nr);
        vec3 acc = src; float ws = 1.0; vec3 t; float w;
        t = tap(p, vec2(r, 0.0));    w = exp(-dot(t - src, t - src) * inv); acc += t * w; ws += w;
        t = tap(p, vec2(-r, 0.0));   w = exp(-dot(t - src, t - src) * inv); acc += t * w; ws += w;
        t = tap(p, vec2(0.0, r));    w = exp(-dot(t - src, t - src) * inv); acc += t * w; ws += w;
        t = tap(p, vec2(0.0, -r));   w = exp(-dot(t - src, t - src) * inv); acc += t * w; ws += w;
        float d = r * 0.7071;
        t = tap(p, vec2(d, d));      w = exp(-dot(t - src, t - src) * inv); acc += t * w; ws += w;
        t = tap(p, vec2(-d, d));     w = exp(-dot(t - src, t - src) * inv); acc += t * w; ws += w;
        t = tap(p, vec2(d, -d));     w = exp(-dot(t - src, t - src) * inv); acc += t * w; ws += w;
        t = tap(p, vec2(-d, -d));    w = exp(-dot(t - src, t - src) * inv); acc += t * w; ws += w;
        c = mix(src, acc / ws, clamp(0.3 + 0.7 * nr, 0.0, 1.0));
    }

    // 2. Light.
    if (abs(ex) > 0.0005) {
        c = pow(max(c, vec3(0.0)), vec3(2.2));
        c = c * exp2(ex * 1.5);
        c = clamp(pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)), 0.0, 1.0);
    }
    if (abs(br) > 0.0005) {
        float l = adjLuma(c);
        c = c + br * (0.22 * (1.0 - l) * (1.0 - l) - 0.12 * l * l);
    }
    if (abs(hi) > 0.0005) {
        float w = smoothstep(0.45, 1.0, adjLuma(c));
        c = c * (1.0 + hi * 0.45 * w);
    }
    if (abs(sh) > 0.0005) {
        float w = 1.0 - smoothstep(0.0, 0.55, adjLuma(c));
        float up = max(sh, 0.0);
        float dn = min(sh, 0.0);
        c = c + up * 0.28 * w * (1.0 - c);
        c = c * (1.0 + dn * 0.6 * w);
    }
    c = clamp(c, 0.0, 1.0);
    if (abs(ct) > 0.0005) {
        c = (c - 0.5) * (1.0 + ct * 0.85) + 0.5;
        c = clamp(c, 0.0, 1.0);
    }
    if (abs(bt) > 0.0005) {
        c = pow(c, vec3(exp2(-bt * 0.9)));
    }
    if (abs(bp) > 0.0005) {
        float k = bp * 0.15;
        c = clamp((c - k) / (1.0 - k), 0.0, 1.0);
    }

    // 3. Colour.
    if (abs(sa) > 0.0005) {
        c = clamp(mix(vec3(adjLuma(c)), c, 1.0 + sa), 0.0, 1.0);
    }
    if (abs(vi) > 0.0005) {
        float mx = max(c.r, max(c.g, c.b));
        float mn = min(c.r, min(c.g, c.b));
        float chroma = mx - mn;
        float vw = 1.0 - clamp(chroma * 1.6, 0.0, 1.0);
        // Orange / red skin tones get less of a boost.
        float skin = step(c.g, c.r) * step(c.b, c.g) * smoothstep(0.08, 0.3, c.r - c.b);
        vw = vw * (1.0 - 0.5 * skin * step(0.0, vi));
        float wv = mix(1.0 - vw, vw, step(0.0, vi));
        c = clamp(mix(vec3(adjLuma(c)), c, 1.0 + vi * wv * 1.2), 0.0, 1.0);
    }
    if (abs(wa) > 0.0005 || abs(ti) > 0.0005) {
        float l0 = adjLuma(c);
        c = c * vec3(1.0 + wa * 0.16, 1.0 + wa * 0.02, 1.0 - wa * 0.20);
        c = c * vec3(1.0 + ti * 0.06, 1.0 - ti * 0.14, 1.0 + ti * 0.06);
        float l1 = adjLuma(c);
        c = clamp(c * mix(1.0, l0 / max(l1, 0.02), 0.7), 0.0, 1.0);
    }

    // 4. Detail: a clamped high-pass of the ORIGINAL pixels, added on top.
    if (def > 0.002) {
        vec3 b = adjBlur(p, 6.0 * sc);
        float l = adjLuma(src);
        float mid = 4.0 * l * (1.0 - l);
        c = c + clamp(src - b, vec3(-0.25), vec3(0.25)) * def * 1.1 * mid;
    }
    if (shp > 0.002) {
        vec3 b = adjBlur(p, 1.0 * sc);
        c = c + clamp(src - b, vec3(-0.12), vec3(0.12)) * shp * 1.8;
    }

    // 5. Vignette: + darkens the edges, - lightens them.
    if (abs(vg) > 0.002) {
        vec2 q = (p / uRes - 0.5) * 2.0;
        float d = length(q) / 1.4142;
        float f = smoothstep(0.35, 1.0, d);
        float dk = max(vg, 0.0);
        float lt = max(-vg, 0.0);
        c = mix(c * (1.0 - f * dk * 0.85), vec3(1.0), f * lt * 0.75);
    }
    return clamp(c, 0.0, 1.0);
}
"""

    /** GLSL ES 2.0 fragment shader. [sampler] / [uv] name the texture and the varying of the vertex shader in use. */
    fun glFragment(sampler: String, uv: String = "vUv"): String = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D $sampler;
uniform vec4 uA;
uniform vec4 uB;
uniform vec4 uC;
uniform vec4 uD;
uniform vec2 uRes;
varying vec2 $uv;
vec3 tap(vec2 p, vec2 o) { return texture2D($sampler, clamp((p + o) / uRes, 0.0, 1.0)).rgb; }
$BODY
void main() {
    vec4 s = texture2D($sampler, $uv);
    vec3 rgb = s.a > 0.001 ? s.rgb / s.a : s.rgb;
    vec3 o = adjustPixel($uv * uRes, rgb);
    gl_FragColor = vec4(o * s.a, s.a);
}
"""

    /** AGSL (Android 13+) version for the live preview: same body, only the sampling differs. */
    val AGSL: String by lazy {
        val body = """
uniform shader content;
uniform float4 uA;
uniform float4 uB;
uniform float4 uC;
uniform float4 uD;
uniform float2 uRes;
float3 tap(float2 p, float2 o) { return content.eval(p + o).rgb; }
$BODY
half4 main(float2 fragCoord) {
    float4 s = content.eval(fragCoord);
    float3 rgb = s.a > 0.001 ? s.rgb / s.a : s.rgb;
    float3 o = adjustPixel(fragCoord, rgb);
    return half4(half3(o * s.a), half(s.a));
}
"""
        body.replace("vec2", "float2").replace("vec3", "float3").replace("vec4", "float4")
    }

    /**
     * Android colour matrix (4x5, offsets 0..255) that approximates the colour / tone options. Used ONLY by the
     * preview on Android 12 and older, where the live shader is not available; the export always uses the shader.
     * Neighbourhood options (Sharpness, Definition, Noise Reduction) and Vignette cannot be done with a matrix.
     */
    fun fallbackMatrix(p: AdjustParams): FloatArray {
        val e = p.effective()
        val gain = 2f.pow(e.exposure / 100f * 1.5f)
        val brightnessGamma = 2f.pow(-e.brightness / 100f * 0.9f)
        val mid = 0.5f.pow(brightnessGamma) // where mid grey lands after the Brightness gamma
        val contrast = 1f + e.contrast / 100f * 0.85f
        val bpK = e.blackPoint / 100f * 0.15f
        val bpScale = 1f / (1f - bpK)
        val lift = (e.shadows.coerceAtLeast(0f) * 0.04f + e.brilliance * 0.03f - e.highlights.coerceAtLeast(0f) * 0.0f) / 100f
        val hiPull = e.highlights.coerceAtMost(0f) / 100f * 0.12f
        val sat = 1f + e.saturation / 100f + e.vibrance / 100f * 0.5f
        val wa = e.warmth / 100f
        val ti = e.tint / 100f
        val rG = (1f + wa * 0.16f) * (1f + ti * 0.06f)
        val gG = (1f + wa * 0.02f) * (1f - ti * 0.14f)
        val bG = (1f - wa * 0.20f) * (1f + ti * 0.06f)
        val tone = gain * contrast * bpScale * (1f + hiPull) + 0f
        // out = (in * gain - 0.5) * contrast + 0.5, then brightness / black point as a linear shift.
        val shift = 255f * ((0.5f - 0.5f * contrast) + (mid - 0.5f) * 0.6f - bpK * bpScale + lift)
        val lr = 0.2126f; val lg = 0.7152f; val lb = 0.0722f
        val s = sat.coerceIn(0f, 2.2f)
        val sr = (1f - s) * lr; val sg = (1f - s) * lg; val sb = (1f - s) * lb
        // saturation matrix * (per channel gain) in one 3x3
        fun row(rc: Float, c0: Float, c1: Float, c2: Float): FloatArray = floatArrayOf(
            (sr + (if (c0 == 1f) s else 0f)) * rc, (sg + (if (c1 == 1f) s else 0f)) * rc, (sb + (if (c2 == 1f) s else 0f)) * rc
        )
        val r = row(tone * rG, 1f, 0f, 0f)
        val g = row(tone * gG, 0f, 1f, 0f)
        val b = row(tone * bG, 0f, 0f, 1f)
        return floatArrayOf(
            r[0], r[1], r[2], 0f, shift,
            g[0], g[1], g[2], 0f, shift,
            b[0], b[1], b[2], 0f, shift,
            0f, 0f, 0f, 1f, 0f
        )
    }
}
