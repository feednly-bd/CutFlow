package com.example.model

/**
 * One GPU shader for every "look" effect (Monochrome Pop, Ripple, Astral, Glitchy Digits, Shiny Billboard,
 * Into Stardust, Strange World, Cyber Tracking).
 *
 * The very same shader body runs in
 *  - the live preview  (AGSL RuntimeShader, Android 13+, see ui/editor/EffectPreviewShader.kt) and
 *  - the exporter      (OpenGL ES 2.0 fragment shader inside a Media3 GlEffect, see media/EffectGlEffect.kt),
 * and it is driven only by (effect id, clip-local time, power) - so preview and exported file match frame by frame.
 *
 * The body is written against two tiny hooks supplied by each backend:
 *     vec4 sampleSrc(vec2 uv)   // video colour at uv, uv in 0..1, origin TOP-left
 *     uniform float uTime, uPower, uMode; uniform vec2 uRes;
 */
object EffectShader {

    /** Numeric id used by the shader for each effect (0 = untouched). */
    fun modeOf(effect: VideoEffectPreset): Int = when (effect) {
        VideoEffectPreset.MONOCHROME_POP -> 1
        VideoEffectPreset.RIPPLE -> 2
        VideoEffectPreset.ASTRAL -> 3
        VideoEffectPreset.GLITCHY_DIGITS -> 4
        VideoEffectPreset.SHINY_BILLBOARD -> 5
        VideoEffectPreset.INTO_STARDUST -> 6
        VideoEffectPreset.STRANGE_WORLD -> 7
        VideoEffectPreset.CYBER_TRACKING -> 8
        VideoEffectPreset.RGB_SPLIT -> 9
        VideoEffectPreset.RETRO_VHS -> 10
        VideoEffectPreset.FILM_GRAIN -> 11
        VideoEffectPreset.DREAMY_GLOW -> 12
        VideoEffectPreset.PIXELATE -> 13
        VideoEffectPreset.KALEIDOSCOPE -> 14
        VideoEffectPreset.STROBE -> 15
        VideoEffectPreset.LIGHT_LEAK -> 16
        VideoEffectPreset.FISHEYE -> 17
        VideoEffectPreset.WAVY -> 18
        VideoEffectPreset.HEARTBEAT -> 19
        VideoEffectPreset.SNOWFALL -> 20
        VideoEffectPreset.SHAKE_PRO -> 21
        VideoEffectPreset.RETRO_TV -> 22
        VideoEffectPreset.MIRROR -> 23
        VideoEffectPreset.ZOOM_BURST -> 24
        VideoEffectPreset.NEON_OUTLINE -> 25
        VideoEffectPreset.RAINBOW -> 26
        // A downloaded effect with its own shader (CustomEffects): the same shader body, plugged in at the end of CORE.
        VideoEffectPreset.CUSTOM -> 27
        // Older presets reuse the closest shader, so they also reach overlays and the exported file.
        VideoEffectPreset.GLITCH, VideoEffectPreset.CHROMATIC -> 9
        VideoEffectPreset.VHS -> 10
        VideoEffectPreset.SPARKLE -> 6
        VideoEffectPreset.ZOOM_PULSE -> 19
        VideoEffectPreset.SHAKE -> 21
        VideoEffectPreset.NEON_EDGE -> 25
        VideoEffectPreset.DREAM_GLOW -> 12
        else -> 0
    }

    fun isShaderEffect(effect: VideoEffectPreset): Boolean = modeOf(effect) != 0

    /** Shared GLSL body. Needs `sampleSrc`, `uTime`, `uPower`, `uMode`, `uRes` declared before it. */
    const val CORE = """
// One spectrum band (0..31) of the music, packed into vec4 uniforms: a uniform
// float array + indexing loop made the export shader fail to compile on low-end GPUs.
float bandAt(float idx) {
    vec4 b = uB0;
    if (idx >= 28.0) b = uB7;
    else if (idx >= 24.0) b = uB6;
    else if (idx >= 20.0) b = uB5;
    else if (idx >= 16.0) b = uB4;
    else if (idx >= 12.0) b = uB3;
    else if (idx >= 8.0) b = uB2;
    else if (idx >= 4.0) b = uB1;
    float f = fract(idx * 0.25) * 4.0;
    if (f < 0.5) return b.x;
    if (f < 1.5) return b.y;
    if (f < 2.5) return b.z;
    return b.w;
}
// Visualizer colour setting: rotate a colour's hue by uVizHue degrees.
vec3 vizColor(vec3 c) {
    float a = uVizHue * 0.0174533;
    float ca = cos(a); float sa = sin(a);
    mat3 m = mat3(
        0.299 + 0.701 * ca + 0.168 * sa, 0.587 - 0.587 * ca + 0.330 * sa, 0.114 - 0.114 * ca - 0.500 * sa,
        0.299 - 0.299 * ca - 0.328 * sa, 0.587 + 0.413 * ca + 0.035 * sa, 0.114 - 0.114 * ca + 0.292 * sa,
        0.299 - 0.300 * ca + 1.250 * sa, 0.587 - 0.588 * ca - 1.050 * sa, 0.114 + 0.886 * ca - 0.203 * sa);
    return clamp(m * c, 0.0, 1.0);
}
float hash11(float n) { return fract(sin(n * 127.1) * 43758.5453); }
float hash21(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}
float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
vec4 src(vec2 uv) { return sampleSrc(clamp(uv, vec2(0.0005), vec2(0.9995))); }
float rectEdge(vec2 p, vec2 lo, vec2 hi, float w) {
    vec2 inner = step(lo, p) * step(p, hi);
    vec2 core = step(lo + w, p) * step(p, hi - w);
    return inner.x * inner.y * (1.0 - core.x * core.y);
}

// ---------------------------------------------------------------- 1 Monochrome Pop
vec3 fxMonoPop(vec2 uv, float t, float pw) {
    vec3 c = src(uv).rgb;
    float ph = mod(t * uSize, 2.4);
    float env = smoothstep(0.0, 0.12, ph) * (1.0 - smoothstep(0.9, 1.5, ph));
    float l = luma(c);
    float post = floor(l * 3.0 + 0.5) / 3.0;
    vec3 duo = mix(vec3(0.10, 0.08, 0.0), vec3(1.0, 0.86, 0.12), post);
    float skin = smoothstep(0.02, 0.10, c.r - c.b) * smoothstep(0.0, 0.05, c.r - c.g)
               * (1.0 - smoothstep(0.30, 0.55, c.r - c.b)) * smoothstep(0.18, 0.4, l);
    float flash = (1.0 - smoothstep(0.0, 0.10, ph)) * 0.35 * pw;
    vec3 outc = mix(c, duo, env * pw * (1.0 - 0.85 * skin));
    return outc + vec3(flash);
}

// ---------------------------------------------------------------- 2 Ripple
vec3 fxRipple(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    vec2 d = (uv - vec2(0.5)) * vec2(asp, 1.0);
    float r = length(d);
    vec2 dir = d / max(r, 0.0001);
    float fall = exp(-r * 1.4);
    float w = sin(r * 34.0 / uSize - t * 7.0);
    vec2 off = dir * w * 0.020 * pw * fall;
    off.x = off.x / asp;
    vec3 c = src(uv + off).rgb;
    c += vec3(w * 0.035 * pw * fall);
    return c;
}

// ---------------------------------------------------------------- 3 Astral
vec3 fxAstral(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    vec2 cen = vec2(0.5, 0.46);
    vec2 d = uv - cen;
    float pulse = 0.55 + 0.45 * sin(t * 2.4);
    float dist = length(d * vec2(asp, 1.0));
    float amt = 0.085 * uSize * pw * pulse * smoothstep(0.10, 0.70, dist);
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 8; i++) {
        float k = float(i) / 8.0;
        float s = 1.0 - amt * k;
        vec2 p = cen + d * s;
        acc.r += src(cen + d * (s - 0.012 * pw * pulse)).r;
        acc.g += src(p).g;
        acc.b += src(cen + d * (s + 0.012 * pw * pulse)).b;
    }
    acc /= 8.0;
    vec3 ghost = src(cen + d * (0.955 - 0.02 * sin(t * 1.7))).rgb;
    vec3 c = mix(acc, ghost, 0.28 * pw);
    c = c * (1.0 + 0.10 * pw * pulse) + vec3(0.04, 0.05, 0.09) * pw * pulse;
    float glow = smoothstep(0.55, 1.0, luma(c));
    c += glow * vec3(0.06, 0.08, 0.14) * pw;
    return c;
}

// ---------------------------------------------------------------- 4 Glitchy Digits
vec3 digitCell(vec2 cell, vec2 local, float seed) {
    // tiny 3x5 pseudo-digit: lit pixels picked by hash
    vec2 g = floor(local * vec2(3.0, 5.0));
    float on = step(0.45, hash21(g + cell * 1.7 + seed));
    float edge = step(0.12, fract(local.x * 3.0)) * step(0.12, fract(local.y * 5.0));
    return vec3(on * edge);
}
vec3 fxGlitchDigits(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    float tt = floor(t * 14.0);
    float burst = step(0.55 - 0.25 * pw, hash11(floor(t * 3.0) * 1.37 + 3.0));
    float rows = 26.0;
    float row = floor(uv.y * rows);
    float rr = hash21(vec2(row, tt));
    float act = step(0.80 - 0.25 * pw, rr) * (0.35 + 0.65 * burst);
    float sh = (hash21(vec2(row * 1.3, tt + 9.0)) - 0.5) * 0.20 * pw * act;
    float split = (0.004 + 0.016 * burst) * pw * (0.5 + act);
    vec2 p = vec2(uv.x + sh, uv.y);
    vec3 c;
    c.r = src(p + vec2(split, 0.0)).r;
    c.g = src(p).g;
    c.b = src(p - vec2(split, 0.0)).b;
    // digit blocks
    vec2 grid = vec2(18.0 * asp, 18.0) / uSize;
    vec2 cell = floor(uv * grid);
    float cr = hash21(cell + tt * 0.37);
    float lit = step(0.985 - 0.02 * pw, cr) * (0.4 + 0.6 * burst);
    vec3 dig = digitCell(cell, fract(uv * grid), tt);
    vec3 tint = mix(vec3(0.1, 1.0, 0.75), vec3(1.0, 0.2, 0.85), step(0.5, hash21(cell + 4.0)));
    c = mix(c, tint, lit * dig.x * 0.95 * pw);
    c = mix(c, c * 0.55, lit * (1.0 - dig.x) * 0.5 * pw);
    // scan noise
    c += (hash21(uv * uRes + tt) - 0.5) * 0.07 * pw * act;
    return c;
}

// ---------------------------------------------------------------- 5 Shiny Billboard
vec3 fxBillboard(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    float sway = sin(t * 0.9) * 0.035;
    vec2 q = (uv - vec2(0.5)) * vec2(asp, 1.0);
    float ca = cos(-0.13 + sway);
    float sa = sin(-0.13 + sway);
    q = vec2(ca * q.x - sa * q.y, sa * q.x + ca * q.y);
    float persp = 1.0 + 0.55 * q.y + 0.18 * q.x * sin(t * 0.6);
    vec2 s = q / persp;
    float hw = 0.40 * asp;
    float hh = 0.30;
    vec2 a = abs(s) / vec2(hw, hh);
    float inside = step(a.x, 1.0) * step(a.y, 1.0);
    float frameBand = step(a.x, 1.09) * step(a.y, 1.12) * (1.0 - inside);

    // stage background: deep blue ceiling with rows of lights and truss
    float vgrad = clamp(uv.y, 0.0, 1.0);
    vec3 bg = mix(vec3(0.02, 0.10, 0.20), vec3(0.10, 0.32, 0.52), 1.0 - vgrad * 0.9);
    vec2 g = vec2(q.x * 13.0 / persp, (q.y / persp) * 8.0 + t * 0.35);
    vec2 gi = floor(g);
    vec2 gf = fract(g) - vec2(0.5);
    float on = step(0.45, hash21(gi + 7.0));
    float tw = 0.65 + 0.35 * sin(t * 4.0 + hash21(gi) * 6.28);
    float dotL = smoothstep(0.20, 0.0, length(gf)) * on * tw;
    float halo = smoothstep(0.55, 0.0, length(gf)) * on * 0.25 * tw;
    bg += vec3(0.55, 0.85, 1.0) * dotL + vec3(0.10, 0.35, 0.65) * halo;
    float truss = step(0.5, fract((q.x / persp) * 5.0 + (q.y / persp) * 5.0)) * 0.05
                + step(0.5, fract((q.x / persp) * 5.0 - (q.y / persp) * 5.0)) * 0.05;
    float side = smoothstep(0.62 * asp * 0.7, 0.9 * asp * 0.7, abs(s.x));
    bg = mix(bg, vec3(0.03, 0.05, 0.08) + truss, side * 0.9);
    // frame rim
    vec3 rim = mix(vec3(0.05, 0.07, 0.10), vec3(0.55, 0.78, 1.0), 0.5 * step(0.5, fract(s.x * 40.0)));
    bg = mix(bg, rim, frameBand);

    vec2 vuv = vec2(s.x / (2.0 * hw) + 0.5, s.y / (2.0 * hh) + 0.5);
    vec3 vid = src(vuv).rgb;
    // glossy reflection streak across the screen
    float streak = smoothstep(0.035, 0.0, abs(vuv.y - (0.28 + 0.38 * vuv.x)));
    vid = vid * (0.96 + 0.06 * sin(t * 1.3)) + vec3(0.25, 0.35, 0.45) * streak * 0.35;
    vid *= 1.0 - 0.18 * smoothstep(0.7, 1.0, max(a.x, a.y));
    vec3 outc = mix(bg, vid, inside);
    // light sweep
    float sweep = smoothstep(0.08, 0.0, abs(uv.x - fract(t * 0.22) * 1.4 + 0.2));
    outc += vec3(0.25, 0.4, 0.6) * sweep * 0.15 * (1.0 - inside) * pw;
    return outc;
}

// ---------------------------------------------------------------- 6 Into Stardust
vec3 fxStardust(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    float T = 3.6;
    float ph = mod(t, T) / T;
    float prog = 1.0 - abs(ph * 2.0 - 1.0);          // 0 -> 1 -> 0
    prog = smoothstep(0.0, 1.0, prog) * 0.82;
    float edge = uv.x * 0.72 + vnoise(uv * vec2(asp, 1.0) * 5.0 + 3.0) * 0.28;
    float th = prog * 1.45 - 0.2;
    float gone = smoothstep(th - 0.14, th, edge);        // 1 = pixel still solid, 0 = already dust
    float dustAmt = 1.0 - gone;
    vec3 solid = src(uv).rgb;
    // dust: grains pulled from a point toward the sweep origin, drifting up/right
    vec2 cell = floor(uv * uRes / (3.0 * uSize));
    float gr = hash21(cell + floor(t * 12.0));
    vec2 drift = vec2(0.22, -0.12 - 0.12 * gr) * dustAmt * (0.4 + gr);
    vec3 dust = src(uv - drift).rgb;
    float keep = step(0.42 + 0.3 * dustAmt, gr + 0.25);
    vec3 dc = dust * keep * (1.0 - 0.25 * dustAmt) + vec3(0.9, 0.8, 0.6) * keep * dustAmt * 0.2;
    vec3 base = mix(solid, dc, step(0.001, dustAmt) * smoothstep(0.0, 0.2, dustAmt));
    float rim = smoothstep(0.14, 0.0, abs(edge - th + 0.07)) * step(0.02, prog) * step(prog, 0.98);
    vec3 glow = vec3(1.0, 0.82, 0.5) * rim * 0.65 * pw;
    float spark = step(0.992, hash21(cell * 1.7 + floor(t * 8.0))) * dustAmt * smoothstep(0.0, 0.3, dustAmt);
    return base * 0.92 + glow + vec3(1.0, 0.95, 0.8) * spark * pw;
}

// ---------------------------------------------------------------- 7 Strange World
vec3 fxStrange(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    vec2 d = (uv - vec2(0.5)) * vec2(asp, 1.0);
    float r = length(d);
    float ang = pw * 0.85 * uSize * sin(t * 1.4) * exp(-r * 2.6);
    float cs = cos(ang);
    float sn = sin(ang);
    vec2 dr = vec2(cs * d.x - sn * d.y, sn * d.x + cs * d.y);
    float bar = 0.93 + pw * 0.08 * sin(t * 1.1) * r * r;
    dr *= bar;
    vec2 p = vec2(dr.x / asp, dr.y) + vec2(0.5);
    vec3 c = src(p).rgb;
    vec3 c2 = src(p + vec2(0.012, -0.006) * pw).rgb;
    c = vec3(c.r, c2.g, mix(c.b, c2.b, 0.5));
    float mixAmt = pw * (0.45 + 0.30 * sin(t * 2.0));
    vec3 shifted = c.gbr;
    c = mix(c, shifted, mixAmt);
    float l = luma(c);
    c = mix(vec3(l), c, 1.0 + 0.55 * pw);
    c = (c - 0.5) * (1.0 + 0.22 * pw) + 0.5;
    c += vec3(0.05, 0.0, 0.08) * pw * (0.5 + 0.5 * sin(t * 2.7));
    return c;
}

// ---------------------------------------------------------------- 8 Cyber Tracking
vec3 fxCyber(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    float tt = floor(t * 9.0);
    vec2 centre = vec2(0.5 + 0.03 * sin(t * 1.3), 0.45 + 0.02 * cos(t * 1.7));
    vec2 rel = (uv - centre) * vec2(asp, 1.0);
    float inFace = 1.0 - smoothstep(0.22, 0.30, length(rel * vec2(1.0, 0.85)));
    // displaced blocks inside the face area
    vec2 bg = vec2(7.0 * asp, 9.0) / uSize;
    vec2 bc = floor(uv * bg);
    float br = hash21(bc + tt * 3.1);
    float moved = step(0.58 - 0.25 * pw, br) * inFace;
    float flip = step(0.5, hash21(bc + tt + 11.0));
    vec2 offv = vec2((hash21(bc + tt + 5.0) - 0.5) * 0.16 * pw, (hash21(bc + tt + 8.0) - 0.5) * 0.06 * pw);
    vec2 p = uv + offv * moved;
    if (flip > 0.5 && moved > 0.5) p.x = 2.0 * (floor(uv.x * bg.x) + 0.5) / bg.x - p.x;
    vec3 c = src(p).rgb;
    c = mix(c, c * vec3(1.1, 1.0, 0.75) + vec3(0.04, 0.03, 0.0), moved * 0.5);
    // yellow tracking boxes + data text
    vec3 hud = vec3(1.0, 0.84, 0.10);
    float lines = 0.0;
    float text = 0.0;
    for (int i = 0; i < 7; i++) {
        float fi = float(i);
        float st = floor(t * (3.0 + fi * 0.4) + fi * 1.7);
        vec2 pos = vec2(hash21(vec2(fi, st)), hash21(vec2(fi + 20.0, st)));
        pos = centre + (pos - 0.5) * vec2(0.9, 0.85);
        vec2 sz = vec2(0.05 + 0.13 * hash21(vec2(fi + 40.0, st)), 0.04 + 0.12 * hash21(vec2(fi + 60.0, st)));
        vec2 lo = pos - sz * 0.5;
        vec2 hi = pos + sz * 0.5;
        vec2 pp = vec2(uv.x * asp, uv.y);
        vec2 lo2 = vec2(lo.x * asp, lo.y);
        vec2 hi2 = vec2(hi.x * asp, hi.y);
        float wpx = 1.2 / uRes.y;
        lines = max(lines, rectEdge(pp, lo2, hi2, wpx));
        // tiny pseudo text above the box
        vec2 tl = vec2(lo2.x, lo2.y - 0.025);
        vec2 tp = (pp - tl) / vec2(0.15, 0.02);
        float inT = step(0.0, tp.x) * step(tp.x, 1.0) * step(0.0, tp.y) * step(tp.y, 1.0);
        vec2 tg = floor(tp * vec2(22.0, 3.0));
        float lit = step(0.45, hash21(tg + fi * 3.0 + st)) * step(0.22, fract(tp.x * 22.0)) * step(0.25, fract(tp.y * 3.0));
        text = max(text, inT * lit);
    }
    float crossH = (1.0 - step(1.2 / uRes.y, abs(uv.y - centre.y))) * step(abs(uv.x - centre.x), 0.03)
                + (1.0 - step(1.2 / uRes.x, abs(uv.x - centre.x))) * step(abs(uv.y - centre.y), 0.03);
    float h = clamp(lines + text * 0.9 + crossH * 0.6, 0.0, 1.0) * (0.55 + 0.45 * pw);
    c = mix(c, hud, h);
    c += (hash21(uv * uRes + tt) - 0.5) * 0.03 * pw;
    return c;
}

// ---------------------------------------------------------------- 9 RGB Split
// The chosen sound reaction: 0 BEAT, 1 BASS, 2 LEVEL, 3 MID, 4 TREBLE, 5 ALL.
float reactVal() {
    if (uReact < 0.5) return uBeat;
    if (uReact < 1.5) return uBass;
    if (uReact < 2.5) return uLevel;
    if (uReact < 3.5) return uMid;
    if (uReact < 4.5) return uTreble;
    return clamp(uBeat * 0.7 + uBass * 0.3, 0.0, 1.5);
}
vec3 fxRgbSplit(vec2 uv, float t, float pw) {
    float rv = uMusicSync > 0.5 ? reactVal() : 0.0;
    float ang = t * (1.6 + rv * 2.4);
    vec2 dir = vec2(cos(ang), sin(ang)) * vec2(1.0, uRes.x / uRes.y);
    float amt = 0.013 * uSize * pw * (0.6 + 0.4 * sin(t * 5.0)) * (uMusicSync > 0.5 ? (0.25 + 1.9 * rv) : 1.0);
    vec3 c;
    c.r = src(uv + dir * amt).r;
    c.g = src(uv).g;
    c.b = src(uv - dir * amt).b;
    return (c - 0.5) * (1.0 + 0.08 * pw) + 0.5;
}

// ---------------------------------------------------------------- 10 Retro VHS
vec3 fxVhs(vec2 uv, float t, float pw) {
    float band = fract(t * 0.22);
    float nearBand = smoothstep(0.10, 0.0, abs(uv.y - band));
    float x = uv.x + sin(uv.y * 38.0 + t * 6.0) * 0.0018 * pw + nearBand * 0.025 * pw * sin(uv.y * 120.0 + t * 30.0);
    float jit = (hash11(floor(t * 20.0)) - 0.5) * 0.002 * pw;
    vec2 p = vec2(x + jit, uv.y);
    vec3 c;
    c.r = src(p + vec2(0.0045 * uSize * pw, 0.0)).r;
    c.g = src(p).g;
    c.b = src(p - vec2(0.0045 * uSize * pw, 0.0)).b;
    float l = luma(c);
    c = mix(vec3(l), c, 0.8);
    c *= 0.9 + 0.1 * sin(uv.y * uRes.y * 1.3);
    c += (hash21(uv * uRes + floor(t * 25.0)) - 0.5) * 0.10 * pw;
    c += vec3(0.05, 0.02, 0.07) * pw;
    float strip = smoothstep(0.06, 0.0, uv.y - 0.94) * step(0.94, uv.y);
    c = mix(c, vec3(hash21(vec2(uv.x * 90.0, floor(t * 30.0)))), strip * 0.8 * pw);
    return c;
}

// ---------------------------------------------------------------- 11 Film Grain
vec3 fxFilm(vec2 uv, float t, float pw) {
    float f = floor(t * 24.0);
    vec2 sh = (vec2(hash11(f), hash11(f + 3.0)) - 0.5) * 0.004 * pw;
    vec3 c = src(uv + sh).rgb;
    float l = luma(c);
    c = mix(c, vec3(l * 1.05, l * 0.95, l * 0.8), 0.22 * pw);
    c += (hash21(uv * uRes + f) - 0.5) * 0.20 * uSize * pw;
    c *= 1.0 + 0.05 * (hash11(f * 1.7) - 0.5);
    float dust = step(0.9993, hash21(floor(uv * vec2(60.0, 34.0)) + f)) * 0.8;
    float scratch = step(0.9985, hash21(vec2(floor(uv.x * 400.0), f))) * step(0.3, hash11(f + 9.0)) * 0.5;
    c += vec3(dust + scratch) * pw;
    vec2 d = uv - vec2(0.5);
    c *= 1.0 - dot(d, d) * 1.2 * pw;
    return c;
}

// ---------------------------------------------------------------- 12 Dreamy Glow
vec3 fxDream(vec2 uv, float t, float pw) {
    vec3 c = src(uv).rgb;
    float rad = (0.010 + 0.004 * sin(t * 1.5)) * pw * 1.4 * uSize;
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 12; i++) {
        float a = float(i) * 0.5236;
        float r = rad * (0.5 + 0.5 * float(i - (i / 4) * 4) / 3.0 + 0.4);
        acc += src(uv + vec2(cos(a), sin(a)) * r * vec2(uRes.y / uRes.x, 1.0)).rgb;
    }
    acc /= 12.0;
    vec3 bloom = max(acc - vec3(0.7), vec3(0.0)) * 0.8;
    vec3 outc = mix(c, acc, 0.42 * pw) + bloom * pw;
    outc = outc * 0.97 + vec3(0.02, 0.01, 0.04) * pw;
    return outc;
}

// ---------------------------------------------------------------- 13 Pixelate
vec3 fxPixel(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    float pulse = 0.5 + 0.5 * sin(t * 2.6);
    float n = mix(220.0, 22.0, pulse * pw) / uSize;
    vec2 g = vec2(n, n / asp);
    vec2 q = (floor(uv * g) + 0.5) / g;
    return src(q).rgb;
}

// ---------------------------------------------------------------- 14 Kaleidoscope
vec3 fxKaleido(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    vec2 p = (uv - vec2(0.5)) * vec2(asp, 1.0);
    float r = length(p);
    float a = atan(p.y, p.x) + t * 0.25;
    float sector = 6.2831853 / max(2.0, floor(6.0 * uSize + 0.5));
    a = mod(a, sector);
    a = abs(a - sector * 0.5);
    vec2 k = vec2(cos(a), sin(a)) * r * (0.9 + 0.15 * sin(t));
    vec3 kal = src(k / vec2(asp, 1.0) + vec2(0.5)).rgb;
    return mix(src(uv).rgb, kal, clamp(0.35 + pw, 0.0, 1.0));
}

// ---------------------------------------------------------------- 15 Flash / Strobe
vec3 fxStrobe(vec2 uv, float t, float pw) {
    vec3 c = src(uv).rgb;
    float ph = fract(t * 2.0 * uSize);
    float f = exp(-ph * 9.0) * pw;
    float alt = step(0.5, fract(t));
    vec3 tint = mix(vec3(1.0), vec3(1.0, 0.85, 0.9), alt);
    return c * (1.0 + f * 0.5) + tint * f * 0.55;
}

// ---------------------------------------------------------------- 16 Light Leak
vec3 fxLeak(vec2 uv, float t, float pw) {
    vec3 c = src(uv).rgb;
    float asp = uRes.x / uRes.y;
    float m = vnoise(vec2(uv.x * 1.6 / uSize + t * 0.35, uv.y * 1.2 / uSize - t * 0.2));
    float diag = smoothstep(0.35, 1.0, (1.0 - uv.x) * 0.8 + uv.y * 0.2 + m * 0.55 - 0.25 + 0.2 * sin(t * 0.9));
    vec3 col = mix(vec3(1.0, 0.45, 0.12), vec3(1.0, 0.2, 0.45), vnoise(uv * 3.0 + t * 0.3));
    vec3 leak = col * diag * pw * 1.1;
    return vec3(1.0) - (vec3(1.0) - c) * (vec3(1.0) - clamp(leak, 0.0, 1.0));
}

// ---------------------------------------------------------------- 17 Fisheye
vec3 fxFisheye(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    vec2 p = (uv - vec2(0.5)) * vec2(asp, 1.0);
    float r2 = dot(p, p);
    float k = 0.6 * uSize * pw * (0.65 + 0.35 * sin(t * 1.4));
    vec2 q = p * (1.0 + k * (r2 - 0.3)) ;
    vec3 c = src(q / vec2(asp, 1.0) + vec2(0.5)).rgb;
    return c * (1.0 - r2 * 0.6 * pw);
}

// ---------------------------------------------------------------- 18 Wavy / Dizzy
vec3 fxWavy(vec2 uv, float t, float pw) {
    vec2 p = uv;
    p.x += sin(uv.y * 18.0 / uSize + t * 4.0) * 0.013 * pw;
    p.y += cos(uv.x * 14.0 / uSize + t * 3.3) * 0.010 * pw;
    vec3 c = src(p).rgb;
    float ch = 0.004 * pw;
    c.r = src(p + vec2(ch, 0.0)).r;
    c.b = src(p - vec2(ch, 0.0)).b;
    return c;
}

// ---------------------------------------------------------------- 19 Heartbeat
vec3 fxHeart(vec2 uv, float t, float pw) {
    float ph = fract(t * uSize / 0.95);
    float dd = (ph - 0.26) * 10.0;
    float pulse = exp(-ph * 9.0) + 0.6 * exp(-dd * dd);
    float z = 1.0 - 0.065 * pw * pulse;
    vec2 p = vec2(0.5) + (uv - vec2(0.5)) * z;
    vec3 c;
    c.r = src(p + vec2(0.003 * pulse * pw, 0.0)).r;
    c.g = src(p).g;
    c.b = src(p - vec2(0.003 * pulse * pw, 0.0)).b;
    vec2 d = uv - vec2(0.5);
    float edge = smoothstep(0.1, 0.6, dot(d, d) * 2.2);
    c += vec3(0.9, 0.1, 0.15) * edge * pulse * 0.45 * pw;
    return c * (1.0 + 0.06 * pulse * pw);
}

// ---------------------------------------------------------------- 20 Snowfall
vec3 fxSnow(vec2 uv, float t, float pw) {
    float asp = uRes.x / uRes.y;
    vec3 c = src(uv).rgb;
    c = mix(c, c * vec3(0.93, 0.98, 1.06), 0.5 * pw);
    float flakes = 0.0;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float sc = 7.0 + fi * 6.0;
        vec2 g = uv * vec2(asp, 1.0) * sc;
        g.y -= t * (0.7 + fi * 0.5) * 1.2;
        g.x += sin(t * 0.8 + fi * 2.0 + g.y * 0.5) * 0.35;
        vec2 gi = floor(g);
        vec2 gf = fract(g);
        vec2 fp = vec2(hash21(gi + fi * 11.0), hash21(gi + 5.0 + fi * 7.0)) * 0.6 + 0.2;
        float d = length(gf - fp);
        float sz = (0.10 - fi * 0.025) * uSize;
        float on = step(0.45, hash21(gi + 9.0 + fi));
        flakes += smoothstep(sz, sz * 0.2, d) * on;
    }
    return c + vec3(flakes) * pw;
}

// ---------------------------------------------------------------- 21 Camera Shake
vec3 fxShake(vec2 uv, float t, float pw) {
    vec2 off = vec2(vnoise(vec2(t * 16.0 * uSize, 1.0)) - 0.5, vnoise(vec2(t * 16.0 * uSize, 7.0)) - 0.5) * 0.045 * pw;
    vec2 vel = vec2(vnoise(vec2(t * 16.0 * uSize + 0.2, 1.0)) - vnoise(vec2(t * 16.0 * uSize, 1.0)),
                    vnoise(vec2(t * 16.0 * uSize + 0.2, 7.0)) - vnoise(vec2(t * 16.0 * uSize, 7.0))) * 0.25 * pw;
    vec2 c0 = vec2(0.5);
    vec2 p = c0 + (uv - c0) * (1.0 / (1.04 + 0.03 * pw)) + off;
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 5; i++) {
        float k = float(i) / 4.0 - 0.5;
        acc += src(p + vel * k).rgb;
    }
    return acc / 5.0;
}

// ---------------------------------------------------------------- 22 Retro TV (CRT)
vec3 fxCrt(vec2 uv, float t, float pw) {
    vec2 p = uv * 2.0 - 1.0;
    p *= 1.0 + dot(p, p) * 0.07 * pw;
    vec2 q = p * 0.5 + 0.5;
    float inside = step(0.0, q.x) * step(q.x, 1.0) * step(0.0, q.y) * step(q.y, 1.0);
    vec3 c;
    c.r = src(q + vec2(0.0025 * pw, 0.0)).r;
    c.g = src(q).g;
    c.b = src(q - vec2(0.0025 * pw, 0.0)).b;
    float scan = 0.82 + 0.18 * sin(q.y * uRes.y * 1.6 * uSize);
    float mask = 0.9 + 0.1 * sin(q.x * uRes.x * 3.0);
    c *= mix(1.0, scan * mask, pw);
    c *= 1.0 + 0.03 * sin(t * 60.0);
    c *= 1.0 - dot(p, p) * 0.25 * pw;
    c += vec3(0.0, 0.025, 0.03) * pw;
    return c * inside;
}

// ---------------------------------------------------------------- 23 Mirror
vec3 fxMirror(vec2 uv, float t, float pw) {
    float axis = 0.5 + 0.08 * uSize * sin(t * 0.9) * pw;
    float x = uv.x < axis ? uv.x : 2.0 * axis - uv.x;
    vec3 c = src(vec2(x, uv.y)).rgb;
    float seam = smoothstep(0.004, 0.0, abs(uv.x - axis));
    return c + vec3(0.8) * seam * 0.5;
}

// ---------------------------------------------------------------- 24 Zoom Burst
vec3 fxBurst(vec2 uv, float t, float pw) {
    float ph = fract(t / 1.2);
    float s = exp(-ph * 5.0) * pw;
    vec2 cen = vec2(0.5);
    vec2 d = uv - cen;
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 10; i++) {
        float k = float(i) / 10.0;
        acc += src(cen + d * (1.0 - s * 0.22 * uSize * k)).rgb;
    }
    acc /= 10.0;
    return acc * (1.0 + s * 0.25);
}

// ---------------------------------------------------------------- 25 Neon Outline
vec3 fxNeon(vec2 uv, float t, float pw) {
    vec2 px = vec2(1.6 * uSize) / uRes;
    float l00 = luma(src(uv + px * vec2(-1.0, -1.0)).rgb);
    float l10 = luma(src(uv + px * vec2(0.0, -1.0)).rgb);
    float l20 = luma(src(uv + px * vec2(1.0, -1.0)).rgb);
    float l01 = luma(src(uv + px * vec2(-1.0, 0.0)).rgb);
    float l21 = luma(src(uv + px * vec2(1.0, 0.0)).rgb);
    float l02 = luma(src(uv + px * vec2(-1.0, 1.0)).rgb);
    float l12 = luma(src(uv + px * vec2(0.0, 1.0)).rgb);
    float l22 = luma(src(uv + px * vec2(1.0, 1.0)).rgb);
    float gx = -l00 - 2.0 * l01 - l02 + l20 + 2.0 * l21 + l22;
    float gy = -l00 - 2.0 * l10 - l20 + l02 + 2.0 * l12 + l22;
    float e = clamp(length(vec2(gx, gy)) * 2.4, 0.0, 1.0);
    float hue = t * 0.6 + uv.x * 1.5 + uv.y;
    vec3 neon = 0.5 + 0.5 * vec3(cos(hue), cos(hue + 2.094), cos(hue + 4.188));
    vec3 c = src(uv).rgb * (0.30 - 0.12 * pw);
    return c + neon * e * (0.8 + 0.8 * pw);
}

// ---------------------------------------------------------------- 26 Rainbow
vec3 hueRot(vec3 c, float a) {
    float cs = cos(a);
    float sn = sin(a);
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    float i = dot(c, vec3(0.596, -0.274, -0.322));
    float q = dot(c, vec3(0.211, -0.523, 0.312));
    float i2 = i * cs - q * sn;
    float q2 = i * sn + q * cs;
    return vec3(y + 0.956 * i2 + 0.621 * q2, y - 0.272 * i2 - 0.647 * q2, y - 1.106 * i2 + 1.703 * q2);
}
vec3 fxRainbow(vec2 uv, float t, float pw) {
    vec3 c = src(uv).rgb;
    float a = t * 2.2 + uv.x * 2.0 * uSize * pw;
    vec3 h = hueRot(c, a);
    float l = luma(h);
    return mix(c, mix(vec3(l), h, 1.35), 0.4 + 0.6 * pw);
}

//@@CUSTOM_FX@@
vec4 applyEffect(vec2 uv) {
    float pw = clamp(uPower, 0.1, 1.0);
    float t = uTime * uSpeed;
    float musicGate = 1.0;
    // Music Sync ON: the default free-running animation is COMPLETELY off. The clock
    // no longer advances with uTime at all, so the effect cannot move on its own or
    // without music; its phase is only the chosen music value (reactVal: BEAT / BASS /
    // LEVEL / MID / TREBLE), so it moves solely in time with that part of the music.
    // The gate also fades the effect out entirely in silence (no music = the original
    // picture), instead of the old always-on animation with music strength on top.
    // Visualizer shaders still read bandAt(i) / uBeat / uBass / uMid / uTreble /
    // uLevel directly (all 0..1, silent when no music).
    if (uMusicSync > 0.5) {
        float rv = reactVal();
        t = rv * 1.5 * uSpeed;
        pw = clamp(pw * (0.55 + 0.65 * rv), 0.05, 1.0);
        musicGate = clamp(max(rv * 1.6, uLevel * 1.2), 0.0, 1.0);
    }
    float m = uMode;
    // The picture's own alpha is kept: empty / transparent parts of the layer (PNG holes, masked or letterboxed
    // areas) must stay empty so the background shows through, instead of turning into an opaque black (or
    // effect-coloured) fill. Colours are premultiplied, so they can never exceed alpha.
    vec4 fxS0 = src(uv);
    float fxSa = clamp(fxS0.a, 0.0, 1.0);
    vec3 c = fxS0.rgb;
    vec3 orig = c;
    if (m < 0.5) { return fxS0; }
    else if (m < 1.5) { c = fxMonoPop(uv, t, pw); }
    else if (m < 2.5) { c = fxRipple(uv, t, pw); }
    else if (m < 3.5) { c = fxAstral(uv, t, pw); }
    else if (m < 4.5) { c = fxGlitchDigits(uv, t, pw); }
    else if (m < 5.5) { c = fxBillboard(uv, t, pw); }
    else if (m < 6.5) { c = fxStardust(uv, t, pw); }
    else if (m < 7.5) { c = fxStrange(uv, t, pw); }
    else if (m < 8.5) { c = fxCyber(uv, t, pw); }
    else if (m < 9.5) { c = fxRgbSplit(uv, t, pw); }
    else if (m < 10.5) { c = fxVhs(uv, t, pw); }
    else if (m < 11.5) { c = fxFilm(uv, t, pw); }
    else if (m < 12.5) { c = fxDream(uv, t, pw); }
    else if (m < 13.5) { c = fxPixel(uv, t, pw); }
    else if (m < 14.5) { c = fxKaleido(uv, t, pw); }
    else if (m < 15.5) { c = fxStrobe(uv, t, pw); }
    else if (m < 16.5) { c = fxLeak(uv, t, pw); }
    else if (m < 17.5) { c = fxFisheye(uv, t, pw); }
    else if (m < 18.5) { c = fxWavy(uv, t, pw); }
    else if (m < 19.5) { c = fxHeart(uv, t, pw); }
    else if (m < 20.5) { c = fxSnow(uv, t, pw); }
    else if (m < 21.5) { c = fxShake(uv, t, pw); }
    else if (m < 22.5) { c = fxCrt(uv, t, pw); }
    else if (m < 23.5) { c = fxMirror(uv, t, pw); }
    else if (m < 24.5) { c = fxBurst(uv, t, pw); }
    else if (m < 25.5) { c = fxNeon(uv, t, pw); }
    else if (m < 26.5) { c = fxRainbow(uv, t, pw); }
    else { c = fxCustom(uv, t, pw); }
    vec3 outc = clamp(mix(orig, c, clamp(uBlend, 0.0, 1.0) * musicGate), 0.0, 1.0);
    return vec4(min(outc, vec3(fxSa)), fxSa);
}
"""

    /** What fxCustom does when no downloaded shader is plugged in: the picture is left exactly as it is. */
    private const val CUSTOM_MARK = "//@@CUSTOM_FX@@"
    private const val CUSTOM_NONE = "vec3 fxCustom(vec2 uv, float t, float pw) { return src(uv).rgb; }"

    /** CORE with a downloaded effect's own shader code plugged in ([custom] = its GLSL + the entry function name). */
    fun coreWith(custom: Pair<String, String>?): String = CORE.replace(
        CUSTOM_MARK,
        if (custom == null) CUSTOM_NONE
        else custom.first + "\nvec3 fxCustom(vec2 uv, float t, float pw) { return " + custom.second + "(uv, t, pw); }"
    )

    /** AGSL program for the preview (RuntimeShader). `src` child shader = the rendered layer content. */
    val AGSL: String = agslProgram(null)

    fun agslProgram(custom: Pair<String, String>?): String = """
uniform shader content;
uniform float2 uRes;
uniform float uTime;
uniform float uPower;
uniform float uMode;
uniform float uSpeed;
uniform float uSize;
uniform float uBlend;
uniform float uMusicSync;
uniform float uBeat;
uniform float uBass;
uniform float uMid;
uniform float uTreble;
uniform float uLevel;
uniform vec4 uB0;
uniform vec4 uB1;
uniform vec4 uB2;
uniform vec4 uB3;
uniform vec4 uB4;
uniform vec4 uB5;
uniform vec4 uB6;
uniform vec4 uB7;
uniform float uVizHue;
uniform float uReact;
uniform vec2 uVizPos;
half4 sampleSrcAgsl(float2 uv) { return content.eval(uv * uRes); }
""".trimIndent() + "\n" + coreWith(custom).replace("sampleSrc(", "sampleSrcAgsl(") +
        """
half4 main(float2 fragCoord) {
    return half4(applyEffect(fragCoord / uRes));
}
"""

    const val GL_VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vUv;
void main() {
    gl_Position = aFramePosition;
    vUv = vec2(aFramePosition.x * 0.5 + 0.5, 0.5 - aFramePosition.y * 0.5);
}
"""

    /** GLSL ES 2.0 fragment shader for the exporter. uv has its origin at the top-left, like AGSL. */
    val GL_FRAGMENT: String = glProgram(null)

    fun glProgram(custom: Pair<String, String>?): String = """
precision highp float;
varying vec2 vUv;
uniform sampler2D uTexSampler;
uniform vec2 uRes;
uniform float uTime;
uniform float uPower;
uniform float uMode;
uniform float uSpeed;
uniform float uSize;
uniform float uBlend;
uniform float uMusicSync;
uniform float uBeat;
uniform float uBass;
uniform float uMid;
uniform float uTreble;
uniform float uLevel;
uniform vec4 uB0;
uniform vec4 uB1;
uniform vec4 uB2;
uniform vec4 uB3;
uniform vec4 uB4;
uniform vec4 uB5;
uniform vec4 uB6;
uniform vec4 uB7;
uniform float uVizHue;
uniform float uReact;
uniform vec2 uVizPos;
vec4 sampleSrc(vec2 uv) { return texture2D(uTexSampler, vec2(uv.x, 1.0 - uv.y)); }
""".trimIndent() + "\n" + coreWith(custom) + """
void main() {
    gl_FragColor = applyEffect(vUv);
}
"""
}
