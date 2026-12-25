// Reads an effect file made by a creator and returns the shader the app must run, EXACTLY as written.
//
// Accepted files
//   .kt                  an "object XyzEffect { ... const val GLSL = \"\"\"...\"\"\" ... }" file (GLSL, SIZE_LABEL, DEFAULT_* are read;
//                        SHADER / AGSL names and .trimIndent() are accepted too, as is any triple-quoted block
//                        that contains the vec3 fxName(...) entry function)
//   .glsl / .frag / .fx / .shader / .txt / .fs  plain shader code
//   .json                { "shader" | "glsl": "...", "entry": "fxName", "sizeLabel": "...", "power": .., "speed": .., "size": .., "blend": .. }
//
// The shader code has to define  vec3 fxName(vec2 uv, float t, float pw)  (the LAST such function is the entry unless the
// file names one). Helper functions are fine. The app plugs the code into the one shader program it already uses for
// every built-in effect, so the preview and the exported video run the same code with the same inputs:
//   src(uv)  - picture colour at uv (0..1, origin top-left)      t  - clip time x Speed (seconds)      pw - Power
//   uSize (Size slider), uRes (picture size in px), uBlend (Blend) are available as well.
// Comments are removed (they cannot change what the code does, and non-ASCII text in comments makes some GPU drivers
// refuse a shader). Nothing else in the code is touched.

export const MAX_GLSL = 24000;
export const MAX_FILE_TEXT = 200 * 1024;

const ENTRY_RE = /vec3\s+([A-Za-z_]\w*)\s*\(\s*vec2\s+\w+\s*,\s*float\s+\w+\s*,\s*float\s+\w+\s*\)\s*\{/g;
const FORBIDDEN = /#\s*(extension|version|pragma)|\b(uniform|attribute|varying|discard|texture2D|sampler2D)\b|\bmain\s*\(|\bfxCustom\b/;

export function stripComments(s) {
  return s.replace(/\/\*[\s\S]*?\*\//g, " ").replace(/\/\/[^\n\r]*/g, " ");
}

// Names the app's shared shader program already defines. A creator's helper with one of these names is renamed (name_c)
// everywhere in the creator's own code, which changes nothing about what it does but avoids a "redefinition" compile error.
const RESERVED = new Set(["applyEffect", "digitCell", "fxAstral", "fxBillboard", "fxBurst", "fxCrt", "fxCyber", "fxDream", "fxFilm",
  "fxFisheye", "fxGlitchDigits", "fxHeart", "fxKaleido", "fxLeak", "fxMirror", "fxMonoPop", "fxNeon", "fxPixel", "fxRainbow",
  "fxRgbSplit", "fxRipple", "fxShake", "fxSnow", "fxStardust", "fxStrange", "fxStrobe", "fxVhs", "fxWavy", "hash11", "hash21",
  "hueRot", "luma", "rectEdge", "src", "vnoise", "sampleSrc", "sampleSrcAgsl", "content"]);
const FN_DEF = /^\s*(?:float|vec2|vec3|vec4|int|bool|void|mat2|mat3)\s+([A-Za-z_]\w*)\s*\(/gm;

/** { shader, entry } (comment-free code) or { error }. */
export function checkShader(code, preferredEntry) {
  let glsl = stripComments(String(code ?? "").replace(/^\uFEFF/, "")).replace(/[ \t]+\n/g, "\n").replace(/\n{3,}/g, "\n\n").trim();
  // a local variable called `main` (legal, but `main` is the program's entry point name) gets a safe name
  glsl = glsl.replace(/\bmain\b(?!\s*\()/g, "main_");
  if (!glsl) return { error: "ইফেক্ট ফাইলে শেডার কোড পাওয়া যায়নি" };
  if (glsl.length > MAX_GLSL) return { error: `শেডার কোড ${MAX_GLSL} অক্ষরের বেশি` };
  if (/[^\x09\x0a\x0d\x20-\x7e]/.test(glsl)) return { error: "শেডার কোডে (কমেন্টের বাইরে) শুধু ইংরেজি অক্ষর/চিহ্ন চলে" };
  const bad = FORBIDDEN.exec(glsl);
  if (bad) return { error: `শেডার কোডে “${bad[0].trim()}” ব্যবহার করা যায় না — ইফেক্ট শুধু src(uv), t, pw, uSize, uRes, uBlend ব্যবহার করবে` };
  const clash = new Set([...glsl.matchAll(FN_DEF)].map((m) => m[1]).filter((n) => RESERVED.has(n)));
  for (const n of clash) glsl = glsl.replace(new RegExp("\\b" + n + "\\b", "g"), n + "_c");
  if (preferredEntry && clash.has(preferredEntry)) preferredEntry += "_c";
  const names = [...glsl.matchAll(ENTRY_RE)].map((m) => m[1]);
  if (!names.length) return { error: "শেডারে `vec3 fxনাম(vec2 uv, float t, float pw)` ফাংশন পাওয়া যায়নি" };
  const entry = preferredEntry && names.includes(preferredEntry) ? preferredEntry : names[names.length - 1];
  // braces must balance, or the app would refuse the program later
  let depth = 0;
  for (const ch of glsl) { if (ch === "{") depth++; else if (ch === "}" && --depth < 0) break; }
  if (depth !== 0) return { error: "শেডার কোডের { } মিলছে না" };
  return { shader: glsl, entry };
}

const num = (v) => { const n = Number(v); return Number.isFinite(n) ? n : undefined; };

/** Reads one uploaded effect file. Returns { shader, entry, sizeLabel, power?, speed?, size?, blend? } or { error }. */
export function parseEffectFile(name, text) {
  name = String(name || "");
  text = String(text ?? "");
  if (text.length > MAX_FILE_TEXT) return { error: "ইফেক্ট ফাইল খুব বড়" };
  const ext = (/\.([a-z0-9]+)$/i.exec(name) || [])[1]?.toLowerCase();
  let code, preferred, sizeLabel = "", defaults = {};
  if (ext === "kt") {
    // The shader block: prefer a named GLSL / SHADER / AGSL triple-quoted string, otherwise
    // any triple-quoted block that actually contains the entry function.
    const named = /\b(?:GLSL|SHADER|AGSL)\b[^=\n]*=\s*"""([\s\S]*?)"""/.exec(text);
    let block = named?.[1];
    if (block === undefined) {
      for (const m of text.matchAll(/"""([\s\S]*?)"""/g)) {
        if (/vec3\s+[A-Za-z_]\w*\s*\(\s*vec2\s+\w+\s*,\s*float\s+\w+\s*,\s*float\s+\w+\s*\)\s*\{/.test(m[1])) { block = m[1]; break; }
      }
    }
    if (block === undefined) return { error: "এই .kt ফাইলে শেডার পাওয়া যায়নি — `const val GLSL = \"\"\"...\"\"\"` আকারে শেডারটি রাখুন" };
    if (/\$\{|\$[A-Za-z_]/.test(block)) return { error: "GLSL-এর ভেতরে Kotlin টেমপ্লেট ($) চলবে না" };
    code = block;
    sizeLabel = (/\bSIZE_LABEL\s*=\s*"([^"]*)"/.exec(text) || [])[1] || "";
    for (const k of ["POWER", "SPEED", "SIZE", "BLEND"]) {
      const m = new RegExp("\\bDEFAULT_" + k + "\\s*=\\s*([0-9]*\\.?[0-9]+)f?").exec(text);
      if (m) defaults[k.toLowerCase()] = num(m[1]);
    }
  } else if (ext === "json") {
    let j; try { j = JSON.parse(text); } catch { return { error: "JSON ফাইলটি পড়া যায়নি" }; }
    code = j.shader ?? j.glsl ?? j.code; preferred = typeof j.entry === "string" ? j.entry : undefined;
    sizeLabel = typeof j.sizeLabel === "string" ? j.sizeLabel : "";
    for (const k of ["power", "speed", "size", "blend"]) if (num(j[k]) !== undefined) defaults[k] = num(j[k]);
    if (typeof code !== "string") return { error: "JSON-এ `shader` (বা `glsl` / `code`) লেখা নেই" };
  } else if (ext === "glsl" || ext === "frag" || ext === "fx" || ext === "shader" || ext === "txt" || ext === "fs") {
    code = text;
  } else {
    return { error: "এই ধরনের ফাইল থেকে শেডার পড়া যায় না (.kt, .glsl, .frag, .fx, .shader, .txt বা .json দিন)" };
  }
  const c = checkShader(code, preferred);
  if (c.error) return c;
  const clamp = (v, lo, hi) => (v === undefined ? undefined : Math.min(hi, Math.max(lo, v)));
  return {
    shader: c.shader, entry: c.entry, sizeLabel: sizeLabel.replace(/[\u0000-\u001f]/g, " ").trim().slice(0, 24),
    power: clamp(defaults.power, 0.1, 1), speed: clamp(defaults.speed, 0.25, 3),
    size: clamp(defaults.size, 0.5, 2), blend: clamp(defaults.blend, 0, 1),
  };
}
