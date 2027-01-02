#version 460 core
#include <flutter/runtime_effect.glsl>

// iPhone-Photos-style Adjust, copied exactly from CutFlow (AdjustShader.kt):
// the same maths, the same processing order, the same uniforms.
// uA = (exposure, brilliance, highlights, shadows)
// uB = (contrast, brightness, blackPoint, saturation)
// uC = (vibrance, warmth, tint, vignette)
// uD = (sharpness, definition, noiseReduction, unused)
// uRes = size in pixels of the picture the shader runs on
// uDst = (left, top, width, height) of the picture on the canvas
// uSrc = (left, top, width, height) of the cropped part, in image pixels
uniform sampler2D uTexture;
uniform vec4 uA;
uniform vec4 uB;
uniform vec4 uC;
uniform vec4 uD;
uniform vec2 uRes;
uniform vec4 uDst;
uniform vec4 uSrc;
uniform vec2 uTexSize;
out vec4 fragColor;

vec3 tap(vec2 p, vec2 o) {
    vec2 uv = (uSrc.xy + (p + o) / uRes * uSrc.zw) / uTexSize;
    return texture(uTexture, clamp(uv, vec2(0.0), vec2(1.0))).rgb;
}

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

void main() {
    vec2 p = (FlutterFragCoord().xy - uDst.xy) / uDst.zw * uRes;
    vec2 uv = (uSrc.xy + p / uRes * uSrc.zw) / uTexSize;
    vec4 s = texture(uTexture, clamp(uv, vec2(0.0), vec2(1.0)));
    vec3 rgb = s.a > 0.001 ? s.rgb / s.a : s.rgb;
    vec3 o = adjustPixel(p, rgb);
    fragColor = vec4(o * s.a, s.a);
}
