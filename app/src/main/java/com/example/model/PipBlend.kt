package com.example.model

import kotlinx.serialization.Serializable

/**
 * How a PIP overlay is blended with everything underneath it (the main video and the layers below).
 * One definition drives the preview (Compose blend modes) and the export (GLSL below), so both look alike.
 *
 * ISOLATE_CONTRAST is the difference blend: equal colours go black, only the contrast between the two stays.
 * DIVIDE = backdrop / overlay (Android has no such mode; the preview gets the identical result from a colour dodge
 * with the overlay inverted, because dodge(b, 1 - s) = b / s).
 */
@Serializable
enum class PipBlend(val label: String) {
    NORMAL("Normal"),
    LIGHTEN("Lighten"),
    SCREEN("Screen"),
    DODGE("Dodge"),
    DARKEN("Darken"),
    MULTIPLY("Multiply"),
    OVERLAY("Overlay"),
    HARD("Hard"),
    ISOLATE_CONTRAST("Isolate Contrast"),
    DIVIDE("Divide");

    companion object {
        const val VERTEX = "attribute vec4 aPos; varying vec2 vUv; void main() { gl_Position = aPos; vUv = aPos.xy*0.5+0.5; }"

        /** cb = backdrop (video), cs = overlay colour (straight alpha), uMode = [ordinal]. Result is mixed by overlay alpha. */
        const val FRAGMENT = """
precision highp float;
uniform sampler2D uTex;
uniform sampler2D uOver;
uniform float uMode;
uniform float uOn;
varying vec2 vUv;
vec3 blendFn(vec3 cb, vec3 cs, float m) {
  if (m < 0.5) return cs;
  if (m < 1.5) return max(cb, cs);
  if (m < 2.5) return cb + cs - cb * cs;
  if (m < 3.5) return min(vec3(1.0), cb / max(vec3(1.0) - cs, vec3(0.0001)));
  if (m < 4.5) return min(cb, cs);
  if (m < 5.5) return cb * cs;
  if (m < 6.5) return mix(1.0 - 2.0 * (1.0 - cb) * (1.0 - cs), 2.0 * cb * cs, step(cb, vec3(0.5)));
  if (m < 7.5) return mix(1.0 - 2.0 * (1.0 - cb) * (1.0 - cs), 2.0 * cb * cs, step(cs, vec3(0.5)));
  if (m < 8.5) return abs(cb - cs);
  return min(vec3(1.0), cb / max(cs, vec3(0.0001)));
}
void main() {
  vec4 d = texture2D(uTex, vUv);
  vec4 o = texture2D(uOver, vec2(vUv.x, 1.0 - vUv.y));
  float a = o.a * uOn;
  vec3 cs = o.a > 0.0 ? o.rgb / o.a : vec3(0.0);
  gl_FragColor = vec4(mix(d.rgb, blendFn(d.rgb, cs, uMode), a), d.a);
}
"""
    }
}
