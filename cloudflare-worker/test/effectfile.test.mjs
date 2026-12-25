import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, existsSync } from "node:fs";
import { parseEffectFile, checkShader } from "../src/effectfile.js";

const KT = `object E {
  const val SIZE_LABEL = "Beat Rate"
  const val DEFAULT_POWER = 0.7f
  const val DEFAULT_SPEED = 1f
  const val GLSL = """
// comment with বাংলা and uniform
vec3 helper(float x) { return vec3(x); }
vec3 fxHeartEcho(vec2 uv, float t, float pw) {
    vec2 d = uv - vec2(0.5);
    return src(vec2(0.5) + d / 1.2).rgb * pw;
}
"""
}`;

test(".kt file: code, entry, label and defaults are read; comments removed", () => {
  const r = parseEffectFile("E.kt", KT);
  assert.equal(r.error, undefined);
  assert.equal(r.entry, "fxHeartEcho");
  assert.equal(r.sizeLabel, "Beat Rate");
  assert.equal(r.power, 0.7);
  assert.ok(r.shader.includes("vec3 helper(float x)"));
  assert.ok(!/[^\x09\x0a\x0d\x20-\x7e]/.test(r.shader));
  assert.ok(!r.shader.includes("comment"));
});

test("code that is not plain drawing code is refused", () => {
  assert.ok(checkShader("uniform float a;\nvec3 fxA(vec2 uv, float t, float pw) { return vec3(a); }").error);
  assert.ok(checkShader("vec3 fxA(vec2 uv, float t, float pw) { discard; }").error);
  assert.ok(checkShader("float f(float x){return x;}").error);
  assert.ok(checkShader("vec3 fxA(vec2 uv, float t, float pw) { return vec3(0.0);").error);
  assert.ok(parseEffectFile("x.zip", "abc").error);
});

test("the sample effect file (if present) is accepted", () => {
  const f = new URL("./EffectHeartbeatEcho.kt", import.meta.url);
  if (!existsSync(f)) return;
  const r = parseEffectFile("EffectHeartbeatEcho.kt", readFileSync(f, "utf8"));
  assert.equal(r.error, undefined);
  assert.equal(r.entry, "fxHeartEcho");
  assert.equal(r.sizeLabel, "Beat Rate");
});

test("names that clash with the app's shader program are renamed, behaviour unchanged", () => {
  const r = checkShader("float luma(float x) { return x * 0.5; }\nvec3 fxFoo(vec2 uv, float t, float pw) { vec3 main = vec3(luma(pw)); return main; }");
  assert.equal(r.error, undefined);
  assert.ok(r.shader.includes("luma_c(float x)") && r.shader.includes("luma_c(pw)"));
  assert.ok(!/\bmain\b/.test(r.shader));
  assert.equal(r.entry, "fxFoo");
  const r2 = checkShader("vec3 fxRipple(vec2 uv, float t, float pw) { return src(uv).rgb; }");
  assert.equal(r2.entry, "fxRipple_c");
});

test(".kt variants: SHADER name, trimIndent, unnamed shader block", () => {
  const shader = "vec3 fxCornerWave(vec2 uv, float t, float pw) { return src(uv).rgb * pw; }";
  const named = `object CornerWaveEffect {\n  const val SIZE_LABEL = "Wave Size"\n  const val SHADER = """\n${shader}\n""".trimIndent()\n}`;
  const r1 = parseEffectFile("CornerWaveEffect.kt", named);
  assert.equal(r1.error, undefined);
  assert.equal(r1.entry, "fxCornerWave");
  assert.equal(r1.sizeLabel, "Wave Size");

  const unnamed = `object CornerWaveEffect {\n  val code = """\n${shader}\n"""\n}`;
  const r2 = parseEffectFile("CornerWaveEffect.kt", unnamed);
  assert.equal(r2.error, undefined);
  assert.equal(r2.entry, "fxCornerWave");

  // A .kt file with no shader block at all is refused with a clear message.
  assert.ok(parseEffectFile("Empty.kt", "object Empty {}").error);
});

test("plain shader extensions and JSON code field are accepted", () => {
  const shader = "vec3 fxA(vec2 uv, float t, float pw) { return src(uv).rgb; }";
  for (const name of ["a.glsl", "a.frag", "a.fx", "a.shader", "a.txt", "a.fs"]) {
    assert.equal(parseEffectFile(name, shader).error, undefined, name);
  }
  assert.equal(parseEffectFile("a.json", JSON.stringify({ code: shader })).entry, "fxA");
});
