package com.example.model

/**
 * CORNER WAVE - CutFlow-এর আপলোডযোগ্য সাধারণ ভিডিও ইফেক্ট।
 *
 * ছবির চার কোণ থেকে নরম ঢেউ বেরিয়ে ভেতরের দিকে এগোয়। ঢেউয়ের
 * চূড়ায় ছবি হালকা বেঁকে যায়, সঙ্গে খুব সামান্য রঙের বিচ্ছুরণ ও
 * ঠান্ডা আভা থাকে। মাঝখান তুলনামূলক শান্ত থাকে, তাই মুখ বা মূল
 * বিষয় বেশি বিকৃত হয় না। প্রিভিউ (AGSL) ও এক্সপোর্ট (GLSL ES 2.0)
 * দুটোতেই একই শেডার চলবে।
 *
 * অ্যাডমিন প্যানেলে:
 *   নাম: Corner Wave
 *   ক্যাটাগরি: More
 *   ফাইল: CornerWaveEffect.kt
 *
 * ডিফল্ট সেটিংস: Power 0.7, Speed 1, Wave Size 1, Blend 1।
 */
object CornerWaveEffect {

    /** ক্যাটালগ আইডি। */
    const val ID = "fx-corner-wave"

    /** ইফেক্ট প্যানেলে দেখানো নাম। */
    const val TITLE = "Corner Wave"
    const val LABEL = "Corner Wave"

    /** অ্যাডমিন প্যানেলের ক্যাটাগরি। */
    const val CATEGORY = "More"

    /** Size স্লাইডারের নাম। বড় মান মানে বড় ও প্রশস্ত ঢেউ। */
    const val SIZE_LABEL = "Wave Size"

    // ---------------------------------------------------------------- ডিফল্ট সেটিংস
    const val DEFAULT_POWER = 0.7f
    const val DEFAULT_SPEED = 1f
    const val DEFAULT_SIZE = 1f
    const val DEFAULT_BLEND = 1f

    /** প্যানেলের স্লাইডার, দেখানোর ক্রমে: Power, Speed, Wave Size, Blend। */
    val CONTROLS: List<EffectControl> = listOf(
        EffectControl(EffectKnob.POWER, "Power", 0.1f, 1f, DEFAULT_POWER),
        EffectControl(EffectKnob.SPEED, "Speed", 0.25f, 3f, DEFAULT_SPEED),
        EffectControl(EffectKnob.SIZE, SIZE_LABEL, 0.5f, 2f, DEFAULT_SIZE),
        EffectControl(EffectKnob.BLEND, "Blend", 0f, 1f, DEFAULT_BLEND)
    )

    // ---------------------------------------------------------------- শেডার
    /**
     * CutFlow নিজে src(uv), uSize ও uRes সরবরাহ করে।
     * t = ক্লিপের সময় × Speed, pw = Power।
     */
    const val GLSL = """
// Corner Wave: soft ripples travel inward from all four corners.
vec3 cornerWaveField(vec2 p, vec2 corner, float freq, float phase) {
    vec2 d = p - corner;
    float dist = length(d);
    vec2 dir = d / max(dist, 0.0001);
    float fall = exp(-dist * 2.35);
    float a = dist * freq - phase;
    float b = dist * freq * 0.52 - phase * 0.58 + 1.35;
    float wave = (sin(a) + 0.32 * sin(b)) * fall;
    vec2 grad = (cos(a) + 0.17 * cos(b)) * fall * dir;
    return vec3(grad, wave);
}

vec3 fxCornerWave(vec2 uv, float t, float pw) {
    float asp = uRes.x / max(uRes.y, 1.0);
    vec2 p = vec2(uv.x * asp, uv.y);
    float freq = 32.0 / max(uSize, 0.05);
    float phase = t * 5.4;

    vec3 field = vec3(0.0);
    field += cornerWaveField(p, vec2(0.0, 0.0), freq, phase);
    field += cornerWaveField(p, vec2(asp, 0.0), freq, phase);
    field += cornerWaveField(p, vec2(0.0, 1.0), freq, phase);
    field += cornerWaveField(p, vec2(asp, 1.0), freq, phase);

    vec2 grad = field.xy;
    float wave = clamp(field.z * 0.38, -1.0, 1.0);
    vec2 off = grad * (0.013 * pw);
    off.x = off.x / max(asp, 0.05);

    // A tiny channel offset follows the same wave, so the crests catch colour
    // without turning the whole picture into a glitch effect.
    vec2 split = off * 0.16;
    vec3 c;
    c.r = src(uv + off + split).r;
    c.g = src(uv + off).g;
    c.b = src(uv + off - split).b;

    float gray = dot(c, vec3(0.299, 0.587, 0.114));
    c = mix(vec3(gray), c, 1.0 + 0.08 * pw);
    c *= 1.0 + wave * 0.045 * pw;
    c += vec3(0.030, 0.042, 0.060) * max(wave, 0.0) * pw;
    return clamp(c, 0.0, 1.0);
}
"""
}
