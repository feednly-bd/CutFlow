package com.example.model

/**
 * HEARTBEAT ECHO - সম্পূর্ণ ইফেক্ট এই একটাই ফাইলে (শেডার + ডিফল্ট সেটিংস + স্লাইডার + ক্যাটালগ ডেফিনিশন)।
 *
 * ভিডিও থেকে মাপা আচরণ (প্রতি ০.৫ সেকেন্ডে একটা "ধক"):
 *  1. ধকের মুহূর্তে ছবি হঠাৎ ~১.৩৬x জুম-ইন হয়, তারপর ~০.১৫ সেকেন্ড টাইম-কনস্ট্যান্টে নরম হয়ে স্বাভাবিক সাইজে ফেরে।
 *  2. একই মুহূর্তে একটা ভুতুড়ে "ইকো" কপি বের হয়: মূল ছবির মতো সাইজে শুরু হয়ে দ্রুত বড় হতে থাকে
 *     (প্রতি সেকেন্ডে ~৭.৫x), আর স্বচ্ছতা ~৪০% থেকে ধীরে মিলিয়ে যায়।
 *  3. কেন্দ্র = ছবির মাঝখান। রং/ব্লার বদলায় না, শুধু জুম + ইকো।
 *
 * ডিফল্ট সেটিংসে (Power 0.7, Speed 1, Beat Rate 1, Blend 1) আউটপুট আপলোড করা ভিডিওর সঙ্গে মেলে।
 *
 * ──────────────── অ্যাপে চালু করতে (মোট ৬টা এক-লাইনের হুক, বাকি সবকিছু এই ফাইলেই) ────────────────
 *  1) model/EditorModels.kt   - enum VideoEffectPreset-এ RAINBOW("Rainbow"), এর পরে যোগ করুন:
 *         HEARTBEAT_ECHO(HeartbeatEchoEffect.LABEL),
 *  2) model/EffectShader.kt   - modeOf()-এ যোগ করুন:
 *         VideoEffectPreset.HEARTBEAT_ECHO -> HeartbeatEchoEffect.MODE
 *  3) model/EffectShader.kt   - CORE স্ট্রিং-এ `vec4 applyEffect(vec2 uv) {` লাইনের ঠিক আগে বসান:
 *         ${HeartbeatEchoEffect.GLSL}
 *     এবং applyEffect-এর শেষের  `else { c = fxRainbow(uv, t, pw); }`  লাইনটা বদলে দিন:
 *         else if (m < 26.5) { c = fxRainbow(uv, t, pw); }
 *         else { c = fxHeartEcho(uv, t, pw); }
 *  4) model/EffectControls.kt - sizeLabel()-এর when-এ যোগ করুন:
 *         27 -> HeartbeatEchoEffect.SIZE_LABEL
 *  5) ui/editor/ToolPanelsPart1.kt - Motion ট্যাবের লিস্টে "HEARTBEAT_ECHO" যোগ করুন
 *         (tab("Motion", ..., "HEARTBEAT", "HEARTBEAT_ECHO", ...)
 *  6) (শুধু সার্ভার ক্যাটালগ/অ্যাডমিন প্যানেল ব্যবহার করলে) cloudflare-worker/src/catalog.js-এর
 *         BASE_EFFECTS-এ "HEARTBEAT_ECHO" যোগ করুন, তারপর DEFINITION_JSON নিচের মতো POST করুন।
 */
object HeartbeatEchoEffect {

    /** VideoEffectPreset-এর নাম (catalog `baseEffect` এ এটাই যাবে)। */
    const val ID = "HEARTBEAT_ECHO"

    /** ইফেক্ট প্যানেলে যে নাম দেখাবে। */
    const val LABEL = "Heartbeat Echo"

    /** শেডারের মোড নম্বর (EffectShader-এ 26 পর্যন্ত নেওয়া আছে)। */
    const val MODE = 27

    /** Size স্লাইডারের নাম - এখানে সেটা বিটের গতি (১.০ = প্রতি সেকেন্ডে ২টা ধক)। */
    const val SIZE_LABEL = "Beat Rate"

    // ---------------------------------------------------------------- ডিফল্ট সেটিংস
    const val DEFAULT_POWER = 0.7f   // ০.৭ এ জুম ~১.৩৬x ও ইকো ~৪০% (ভিডিওর মতো); ১.০ এ আরও জোরালো
    const val DEFAULT_SPEED = 1f
    const val DEFAULT_SIZE = 1f      // Beat Rate
    const val DEFAULT_BLEND = 1f

    /** প্যানেলের স্লাইডার, দেখানোর ক্রমে: Power, Speed, Beat Rate, Blend (EffectControls.kt-এর নিয়মেই)। */
    val CONTROLS: List<EffectControl> = listOf(
        EffectControl(EffectKnob.POWER, "Power", 0.1f, 1f, DEFAULT_POWER),
        EffectControl(EffectKnob.SPEED, "Speed", 0.25f, 3f, DEFAULT_SPEED),
        EffectControl(EffectKnob.SIZE, SIZE_LABEL, 0.5f, 2f, DEFAULT_SIZE),
        EffectControl(EffectKnob.BLEND, "Blend", 0f, 1f, DEFAULT_BLEND)
    )

    /** সার্ভার ক্যাটালগে আপলোড করার ডেফিনিশন (POST /catalog)। */
    const val DEFINITION_JSON =
        """{"id":"fx-heartbeat-echo","kind":"effect","title":"Heartbeat Echo","category":"Motion","baseEffect":"HEARTBEAT_ECHO","power":0.7,"speed":1,"size":1,"blend":1}"""

    // ---------------------------------------------------------------- শেডার (প্রিভিউ AGSL + এক্সপোর্ট GLSL ES 2.0, একই কোড)
    /**
     * `src`, `uSize`, `uRes` আগে থেকেই EffectShader.CORE-এ ঘোষণা করা আছে।
     * t = clip-local সময় × Speed। কোনো বাইরের টেক্সচার/ফাইল লাগে না।
     */
    const val GLSL = """
// ---------------------------------------------------------------- 27 Heartbeat Echo
vec3 fxHeartEcho(vec2 uv, float t, float pw) {
    float k = pw / 0.7;                          // 0.7 = ডিফল্ট Power
    float ph = fract(t * uSize * 2.0);           // 0..1 : একটা ধকের ফেজ (ডিফল্টে পিরিয়ড = 0.5 সেকেন্ড)
    float amp = 0.36 * k;                        // ধকের মুহূর্তের অতিরিক্ত জুম (১.৩৬x)
    // হঠাৎ জুম-ইন, তারপর নরম ঢালে স্বাভাবিক সাইজে ফেরা (পিরিয়ডের শেষে ঠিক ১.০)
    float m = 1.0 + amp * (exp(-ph * 3.29) - 0.0373) / 0.9627;
    // ইকো: মূল সাইজে শুরু, তারপর দ্রুত বড় হয় ও মিলিয়ে যায়
    float e = 1.0 + amp + 3.75 * ph;
    float a = min(0.75, 0.40 * k * clamp(1.0 - ph / 0.9, 0.0, 1.0));
    vec2 d = uv - vec2(0.5);
    vec3 main = src(vec2(0.5) + d / m).rgb;
    vec3 echo = src(vec2(0.5) + d / e).rgb;
    return mix(main, echo, a);
}
"""
}
