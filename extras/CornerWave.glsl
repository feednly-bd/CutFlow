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
